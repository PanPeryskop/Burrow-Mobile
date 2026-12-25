use crate::{Burrow, Reply, Topic};
use anyhow::anyhow;
use burrow_core::bundle::{self, Part};
use burrow_core::model::{self, Vault};
use burrow_core::vault_key::{self, Step};
use std::collections::HashSet;

#[derive(Clone, uniffi::Enum)]
pub enum Gate {
    Open,
    AskPassword,
    ChoosePassword { why: String },
    Lost { why: String },
}

#[derive(Clone, uniffi::Record)]
pub struct BundlePart {
    pub id: String,
    pub label: String,
    pub count: u32,
    pub secret: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct Imported {
    pub items: u32,
    pub notes: Vec<String>,
}

fn part_id(p: Part) -> String {
    format!("{p:?}")
}

fn chosen(ids: &[String]) -> HashSet<Part> {
    Part::ALL.into_iter().filter(|p| ids.iter().any(|i| *i == part_id(*p))).collect()
}

impl Burrow {
    fn pass(&self, step: Step) -> Reply<Gate> {
        Ok(match step {
            Step::Open(notes) => {
                let v = Vault::try_load()?;
                *self.vault.lock() = v;
                *self.commands.lock() = burrow_core::cmd_history::History::load();
                for (text, good) in notes {
                    self.bridge.say(text, good);
                }
                self.bridge.changed(Topic::Vault);
                Gate::Open
            }
            Step::AskPassword => Gate::AskPassword,
            Step::ChoosePassword(why) => Gate::ChoosePassword { why },
            Step::Lost(why) => Gate::Lost { why },
        })
    }
}

#[uniffi::export]
impl Burrow {
    pub fn open_vault(&self) -> Reply<Gate> {
        let step = vault_key::prepare(&model::data_dir(), vault_key::system_store().as_ref())?;
        self.pass(step)
    }

    pub fn unlock(&self, password: String) -> Reply<Gate> {
        let step = vault_key::unlock(&model::data_dir(), &password)?;
        self.pass(step)
    }

    pub fn choose_password(&self, password: String) -> Reply<Gate> {
        let step = vault_key::choose_password(&model::data_dir(), &password)?;
        self.pass(step)
    }

    pub fn start_over(&self) -> Reply<Gate> {
        vault_key::set_aside(&model::data_dir())?;
        self.open_vault()
    }

    pub fn is_open(&self) -> bool {
        !self.vault.lock().broken
    }

    pub fn has_password(&self) -> bool {
        vault_key::has_master_password()
    }

    pub fn check_password(&self, password: String) -> Reply<()> {
        Ok(vault_key::check_password(&model::data_dir(), &password)?)
    }

    pub fn add_password(&self, password: String) -> Reply<()> {
        Ok(vault_key::add_password(&model::data_dir(), vault_key::system_store().as_ref(), &password)?)
    }

    pub fn change_password(&self, old: String, new: String) -> Reply<()> {
        Ok(vault_key::change_password(&model::data_dir(), &old, &new)?)
    }

    pub fn remove_password(&self, password: String) -> Reply<()> {
        let store = vault_key::system_store();
        Ok(vault_key::remove_password(&model::data_dir(), Some(store.as_ref()), &password)?)
    }

    pub fn bundle_parts(&self) -> Vec<BundlePart> {
        let c = bundle::collect(&self.snapshot(), &Part::ALL.into_iter().collect());
        c.present().into_iter().map(|p| BundlePart { id: part_id(p), label: p.label().into(), count: c.count(p).unwrap_or(0) as u32, secret: p.secret() }).collect()
    }

    pub fn export_bundle(&self, parts: Vec<String>, secrets: bool, password: String) -> Reply<Vec<u8>> {
        let mut c = bundle::collect(&self.snapshot(), &chosen(&parts));
        if !secrets {
            bundle::strip_secrets(&mut c);
        }
        Ok(bundle::seal(&c, &password)?)
    }

    pub fn bundle_name(&self) -> String {
        bundle::default_name()
    }

    pub fn look_into_bundle(&self, data: Vec<u8>, password: String) -> Reply<Vec<BundlePart>> {
        let c = bundle::open(&data, &password)?;
        Ok(c.present().into_iter().map(|p| BundlePart { id: part_id(p), label: p.label().into(), count: c.count(p).unwrap_or(0) as u32, secret: p.secret() }).collect())
    }

    pub fn import_bundle(&self, data: Vec<u8>, password: String, parts: Vec<String>, replace: bool) -> Reply<Imported> {
        let c = bundle::open(&data, &password)?;
        model::keep_vault_copy("before-import")?;
        let phone = self.vault.lock().settings.clone();
        let done = self.change(|v| {
            let done = bundle::apply(v, c, &chosen(&parts), replace)?;
            keep_phone_settings(v, &phone);
            Ok(done)
        })?;
        Ok(Imported { items: done.items as u32, notes: done.notes })
    }

    pub fn import_servers(&self, name: String, text: String) -> Reply<Imported> {
        let found = servers_in(&name, &text)?;
        if found.is_empty() {
            return Err(anyhow!("There are no servers in this file").into());
        }
        let (added, notes) = self.change(|v| {
            let before = v.hosts.len();
            let done = burrow_core::imports::add(v, &found);
            for (i, h) in v.hosts.iter_mut().enumerate().skip(before) {
                h.color = COLORS[i % COLORS.len()];
            }
            Ok(done)
        })?;
        Ok(Imported { items: added as u32, notes })
    }
}

const COLORS: [[u8; 3]; 10] = [[91, 140, 255], [139, 92, 246], [217, 70, 181], [240, 86, 91], [240, 138, 60], [224, 177, 40], [95, 181, 72], [31, 165, 138], [34, 166, 214], [122, 134, 168]];

fn servers_in(name: &str, text: &str) -> anyhow::Result<Vec<burrow_core::imports::Found>> {
    if text.lines().any(|l| l.trim_start().to_lowercase().starts_with("host ")) {
        return Ok(burrow_core::imports::ssh_config(text, &|_| Vec::new()));
    }
    let lower = name.to_lowercase();
    let known = [".csv", ".tsv", ".yml", ".yaml", ".json"].iter().any(|end| lower.ends_with(end)) || text.trim_start().starts_with('{');
    if !known && reads_like_prose(text) {
        return Err(anyhow!("This file does not look like a list of servers"));
    }
    burrow_core::imports::file(name, text)
}

fn reads_like_prose(text: &str) -> bool {
    let mut variables = false;
    text.lines().map(str::trim).filter(|l| !l.is_empty() && !l.starts_with(['#', ';'])).any(|l| {
        if l.starts_with('[') {
            variables = l.contains(":vars");
            return false;
        }
        !variables && l.split_whitespace().nth(1).is_some_and(|w| !w.contains('=') && !w.starts_with('#'))
    })
}

pub(crate) fn keep_phone_settings(v: &mut Vault, phone: &model::Settings) {
    v.settings.sync.folder = phone.sync.folder.clone();
    v.settings.backup_dir = phone.backup_dir.clone();
    v.settings.lock = phone.lock.clone();
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn an_openssh_config_and_a_csv_bring_servers() {
        let config = servers_in("config", "Host web\n  HostName 192.0.2.10\n  User deploy\n  Port 2222\n").unwrap();
        assert_eq!((config.len(), config[0].target()), (1, "deploy@192.0.2.10:2222".into()));
        assert_eq!(servers_in("hosts.csv", "Label,Hostname/IP,Username\ndb,192.0.2.11,root\n").unwrap().len(), 1);
        let inventory = "# mine\n[web]\nweb-1 ansible_host=192.0.2.12 ansible_user=deploy\n[web:vars]\nansible_port = 2222\n";
        assert_eq!(servers_in("inventory", inventory).unwrap().len(), 1);
        assert!(servers_in("notes.txt", "nothing here").is_err());
    }
}
