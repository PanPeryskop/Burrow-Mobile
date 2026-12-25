use crate::{Burrow, Reply};
use anyhow::anyhow;
use burrow_core::model::{self, Snippet};
use burrow_core::{fleet, job};
use std::sync::Arc;

#[derive(Clone, uniffi::Record)]
pub struct SnippetItem {
    pub id: String,
    pub name: String,
    pub command: String,
    pub description: String,
    pub tags: Vec<String>,
    pub stop_on_error: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct Blank {
    pub name: String,
    pub value: String,
}

#[derive(Clone, uniffi::Record)]
pub struct SameAnswer {
    pub hosts: Vec<String>,
    pub text: String,
    pub ok: bool,
}

fn pairs(blanks: Vec<Blank>) -> Vec<(String, String)> {
    blanks.into_iter().map(|b| (b.name, b.value)).collect()
}

#[uniffi::export]
impl Burrow {
    pub fn snippets(&self) -> Vec<SnippetItem> {
        self.vault
            .lock()
            .snippets
            .iter()
            .map(|s| SnippetItem { id: s.id.clone(), name: s.name.clone(), command: s.command.clone(), description: s.description.clone(), tags: s.tags.clone(), stop_on_error: s.stop_on_error })
            .collect()
    }

    pub fn save_snippet(&self, item: SnippetItem) -> Reply<()> {
        if item.name.trim().is_empty() || item.command.trim().is_empty() {
            return Err(anyhow!("A snippet needs a name and a command").into());
        }
        Ok(self.change(|v| {
            let mut s = v.snippets.iter().find(|s| s.id == item.id).cloned().unwrap_or_default();
            s.name = item.name.trim().to_string();
            s.command = item.command;
            s.description = item.description.trim().to_string();
            s.tags = item.tags;
            s.stop_on_error = item.stop_on_error;
            match v.snippets.iter_mut().find(|x| x.id == s.id) {
                Some(old) => *old = s,
                None => v.snippets.push(s),
            }
            Ok(())
        })?)
    }

    pub fn delete_snippet(&self, id: String) -> Reply<()> {
        Ok(self.change(|v| {
            v.snippets.retain(|s| s.id != id);
            Ok(())
        })?)
    }

    pub fn blanks(&self, command: String) -> Vec<Blank> {
        model::snippet_params(&command).into_iter().map(|(name, value)| Blank { name, value }).collect()
    }

    pub fn fill(&self, id: String, command: String, blanks: Vec<Blank>) -> String {
        let text = model::fill_snippet(&command, &pairs(blanks));
        let known = self.vault.lock().snippets.iter().find(|s| s.id == id).cloned();
        known.unwrap_or_else(Snippet::default).for_terminal(&text)
    }

    pub fn dangers(&self, command: String) -> Vec<String> {
        command.lines().flat_map(burrow_core::danger::check).map(String::from).collect()
    }

    pub fn past_commands(&self, host_id: Option<String>, search: String) -> Vec<String> {
        let g = self.commands.lock();
        let mut out: Vec<String> = vec![];
        for e in g.find(host_id.as_deref(), &search) {
            if !out.contains(&e.command) {
                out.push(e.command.clone());
            }
            if out.len() == 200 {
                break;
            }
        }
        out
    }

    pub fn forget_commands(&self, host_id: Option<String>) {
        let mut g = self.commands.lock();
        g.forget(host_id.as_deref(), None);
        g.save();
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn run_everywhere(&self, host_ids: Vec<String>, command: String, stop_on_error: bool) -> Reply<Vec<SameAnswer>> {
        let v = self.snapshot();
        let hosts: Vec<_> = host_ids.iter().filter_map(|id| v.host_by_id(id).cloned()).collect();
        let command = Snippet { stop_on_error, ..Default::default() }.for_exec(&command);
        self.run(async move {
            let gate = Arc::new(tokio::sync::Semaphore::new(8));
            let work = hosts.into_iter().map(|h| {
                let (gate, v, command) = (gate.clone(), v.clone(), command.clone());
                tokio::spawn(async move {
                    let _turn = gate.acquire().await;
                    let name = h.display_name();
                    match job::sh(&h, &v, &command, 300).await {
                        Ok(r) => {
                            let text = format!("{}{}", r.stdout, r.stderr).trim_end().to_string();
                            let ok = r.exit_code == Some(0) && !r.timed_out;
                            let text = match (r.timed_out, r.exit_code) {
                                (true, _) => format!("{text}\n[took longer than 5 minutes]"),
                                (_, Some(c)) if c != 0 => format!("{text}\n[exit code {c}]"),
                                _ => text,
                            };
                            (name, text, ok)
                        }
                        Err(e) => (name, e.to_string(), false),
                    }
                })
            });
            let mut results = vec![];
            for w in work.collect::<Vec<_>>() {
                results.push(w.await?);
            }
            Ok(fleet::group(&results).into_iter().map(|g| SameAnswer { hosts: g.hosts, text: g.output, ok: g.ok }).collect())
        })
        .await
    }
}
