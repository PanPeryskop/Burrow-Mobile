use crate::terminal::Watcher;
use crate::{Burrow, Reply};
use anyhow::{anyhow, bail};
use burrow_core::access::{self, Act, NewRule, Step, Tool};
use burrow_core::backup::{self, Found};
use burrow_core::dbbrowse;
use burrow_core::inventory;
use burrow_core::job::{self, SUDO};
use burrow_core::model::{BackupJob, BackupKind};
use burrow_core::scenarios::{self, Answer, End, Live, Now};
use burrow_core::security::{self, Fix};
use parking_lot::Mutex;
use std::path::PathBuf;
use std::sync::Arc;

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum Remedy {
    KeysOnly,
    NoRootPassword,
    Firewall,
    Fail2ban,
    AutoUpdates,
    Update,
    Reboot,
}

const REMEDIES: [(Remedy, Fix); 7] = [
    (Remedy::KeysOnly, Fix::KeysOnly),
    (Remedy::NoRootPassword, Fix::NoRootPassword),
    (Remedy::Firewall, Fix::Firewall),
    (Remedy::Fail2ban, Fix::Fail2ban),
    (Remedy::AutoUpdates, Fix::AutoUpdates),
    (Remedy::Update, Fix::Update),
    (Remedy::Reboot, Fix::Reboot),
];

#[derive(Clone, uniffi::Record)]
pub struct FindingItem {
    pub ok: bool,
    pub critical: bool,
    pub title: String,
    pub detail: String,
    pub remedy: Option<Remedy>,
    pub remedy_label: String,
    pub remedy_says: String,
}

#[derive(Clone, uniffi::Record)]
pub struct OpenPort {
    pub number: u16,
    pub udp: bool,
    pub program: String,
    pub open: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct Checkup {
    pub findings: Vec<FindingItem>,
    pub ports: Vec<OpenPort>,
    pub sudo: bool,
    pub updates: u32,
}

#[derive(Clone, uniffi::Record)]
pub struct UpdateResult {
    pub host: String,
    pub text: String,
    pub ok: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct LoginKey {
    pub kind: String,
    pub comment: String,
    pub fingerprint: String,
    pub blob: String,
    pub own: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct ServerUser {
    pub name: String,
    pub admin: bool,
    pub blocked: bool,
    pub me: bool,
    pub keys: Vec<LoginKey>,
}

#[derive(Clone, uniffi::Record)]
pub struct FirewallRule {
    pub action: String,
    pub text: String,
    pub note: String,
    pub raw: String,
}

#[derive(Clone, uniffi::Record)]
pub struct AccessState {
    pub sudo: bool,
    pub firewall: String,
    pub firewall_on: bool,
    pub ssh_port: u16,
    pub rules: Vec<FirewallRule>,
    pub users: Vec<ServerUser>,
}

#[derive(Clone, Copy, uniffi::Enum)]
pub enum RuleAction {
    Allow,
    Block,
    Limit,
}

#[derive(Clone, uniffi::Enum)]
pub enum AccessStep {
    AddRule { action: RuleAction, port: String, udp: bool, from: String, note: String },
    DropRule { raw: String },
    AddUser { name: String, admin: bool, key: String },
    DropUser { name: String, files: bool },
    Admin { name: String, on: bool },
    Block { name: String, on: bool },
    AddKey { name: String, key: String },
    DropKey { name: String, blob: String },
}

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum CopyKind {
    Postgres,
    Mysql,
    Folder,
}

impl From<BackupKind> for CopyKind {
    fn from(k: BackupKind) -> Self {
        match k {
            BackupKind::Postgres => CopyKind::Postgres,
            BackupKind::Mysql => CopyKind::Mysql,
            BackupKind::Folder => CopyKind::Folder,
        }
    }
}

impl From<CopyKind> for BackupKind {
    fn from(k: CopyKind) -> Self {
        match k {
            CopyKind::Postgres => BackupKind::Postgres,
            CopyKind::Mysql => BackupKind::Mysql,
            CopyKind::Folder => BackupKind::Folder,
        }
    }
}

#[derive(Clone, uniffi::Record)]
pub struct BackupItem {
    pub id: String,
    pub name: String,
    pub host_id: String,
    pub host_name: String,
    pub kind: CopyKind,
    pub target: String,
    pub container: String,
    pub every_hours: u32,
    pub keep: u32,
    pub last_at: String,
    pub last_ok: bool,
    pub last_note: String,
}

#[derive(Clone, uniffi::Record)]
pub struct BackupFile {
    pub path: String,
    pub name: String,
    pub bytes: u64,
}

#[derive(Clone, uniffi::Record)]
pub struct Database {
    pub kind: CopyKind,
    pub container: String,
    pub name: String,
}

#[derive(Clone, uniffi::Record)]
pub struct DbTable {
    pub schema: String,
    pub name: String,
    pub label: String,
    pub view: bool,
    pub bytes: u64,
}

#[derive(Clone, uniffi::Record)]
pub struct DbRows {
    pub head: Vec<String>,
    pub rows: Vec<Vec<Option<String>>>,
    pub cut: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct ScanChange {
    pub area: String,
    pub sign: String,
    pub text: String,
}

#[derive(Clone, uniffi::Record)]
pub struct Scan {
    pub at: String,
    pub os: String,
    pub kernel: String,
    pub uptime: String,
    pub services: Vec<String>,
    pub ports: Vec<String>,
    pub packages: u32,
    pub before: Option<String>,
    pub changes: Vec<ScanChange>,
}

#[derive(Clone, uniffi::Record)]
pub struct StepItem {
    pub name: String,
    pub command: String,
    pub check: String,
    pub text: String,
    pub ask: bool,
    pub go_on: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct ScenarioItem {
    pub id: String,
    pub name: String,
    pub description: String,
    pub steps: Vec<StepItem>,
    pub blanks: Vec<crate::snippets::Blank>,
}

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum StepState {
    Waiting,
    Asking,
    Running,
    Passed,
    Failed,
    Skipped,
}

#[derive(Clone, uniffi::Record)]
pub struct StepRow {
    pub host: String,
    pub title: String,
    pub command: String,
    pub state: StepState,
    pub why: String,
    pub output: String,
    pub secs: u64,
    pub risks: Vec<String>,
}

#[derive(Clone, uniffi::Record)]
pub struct PlayState {
    pub rows: Vec<StepRow>,
    pub asking: bool,
    pub end: Option<String>,
    pub ok: bool,
}

#[derive(Clone, Copy, uniffi::Enum)]
pub enum StepAnswer {
    Run,
    Skip,
    Stop,
}

fn found(d: &Database) -> Found {
    Found { kind: d.kind.into(), container: d.container.clone(), db: d.name.clone() }
}

fn step(s: AccessStep, rules: &[access::Rule]) -> anyhow::Result<Step> {
    Ok(match s {
        AccessStep::AddRule { action, port, udp, from, note } => {
            let act = match action {
                RuleAction::Allow => Act::Allow,
                RuleAction::Block => Act::Block,
                RuleAction::Limit => Act::Limit,
            };
            let r = NewRule { act, port: port.trim().into(), udp, from: from.trim().into(), note: note.trim().into() };
            r.check()?;
            Step::AddRule(r)
        }
        AccessStep::DropRule { raw } => Step::DropRule(rules.iter().find(|r| r.raw == raw).cloned().ok_or_else(|| anyhow!("This rule is already gone"))?),
        AccessStep::AddUser { name, admin, key } => Step::AddUser { name, admin, key },
        AccessStep::DropUser { name, files } => Step::DropUser { name, files },
        AccessStep::Admin { name, on } => Step::Admin { name, on },
        AccessStep::Block { name, on } => Step::Block { name, on },
        AccessStep::AddKey { name, key } => Step::AddKey { name, key },
        AccessStep::DropKey { name, blob } => Step::DropKey { name, blob },
    })
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn security(&self, host_id: String) -> Reply<Checkup> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let r = security::check(h.clone(), v).await?;
            let findings = security::findings(&r, &h)
                .into_iter()
                .map(|f| FindingItem {
                    ok: f.ok,
                    critical: f.critical,
                    title: f.title,
                    detail: crate::on_phone(&f.detail),
                    remedy: f.fix.and_then(|x| REMEDIES.iter().find(|r| r.1 == x)).map(|r| r.0),
                    remedy_label: f.fix.map(|x| x.label().to_string()).unwrap_or_default(),
                    remedy_says: f.fix.map(|x| x.explain().to_string()).unwrap_or_default(),
                })
                .collect();
            Ok(Checkup { findings, ports: r.ports.iter().map(|p| OpenPort { number: p.number, udp: p.udp, program: p.program.clone(), open: p.open }).collect(), sudo: r.sudo, updates: r.updates })
        })
        .await
    }

    pub async fn fix_security(&self, host_id: String, remedy: Remedy) -> Reply<String> {
        let (h, v) = self.host(&host_id)?;
        let fix = REMEDIES.iter().find(|r| r.0 == remedy).map(|r| r.1).ok_or_else(|| anyhow!("Unknown change"))?;
        self.run(async move {
            let r = security::check(h.clone(), v.clone()).await?;
            security::apply(h, v, fix, r).await
        })
        .await
    }

    pub async fn update_servers(&self, host_ids: Vec<String>) -> Reply<Vec<UpdateResult>> {
        let v = self.snapshot();
        let hosts = host_ids.iter().filter_map(|id| v.host_by_id(id).cloned()).collect();
        self.run(async move {
            let all = security::update_all(hosts, v, Default::default()).await?;
            Ok(all
                .into_iter()
                .map(|(host, r)| {
                    let ok = r.is_ok();
                    UpdateResult { host, text: r.unwrap_or_else(|e| e), ok }
                })
                .collect())
        })
        .await
    }

    pub async fn access(&self, host_id: String) -> Reply<AccessState> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let own: Vec<String> = v.keys.iter().filter_map(|k| security::key_blob(&k.public_key)).collect();
            let a = access::read(h.clone(), v).await?;
            let me = access::login_name(&h).to_string();
            Ok(AccessState {
                sudo: a.sudo,
                firewall: match a.tool {
                    Tool::Ufw => "ufw",
                    Tool::Firewalld => "firewalld",
                    Tool::Missing => "",
                }
                .into(),
                firewall_on: a.on,
                ssh_port: a.ssh_port,
                rules: a.rules.into_iter().map(|r| FirewallRule { action: r.act.label().into(), text: r.text, note: r.note, raw: r.raw }).collect(),
                users: a
                    .users
                    .into_iter()
                    .map(|u| ServerUser {
                        me: u.name == me,
                        name: u.name,
                        admin: u.admin,
                        blocked: u.blocked,
                        keys: u.keys.into_iter().map(|k| LoginKey { own: own.contains(&k.blob), kind: k.kind, comment: k.comment, fingerprint: k.fingerprint, blob: k.blob }).collect(),
                    })
                    .collect(),
            })
        })
        .await
    }

    pub async fn change_access(&self, host_id: String, change: AccessStep) -> Reply<String> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let now = access::read(h.clone(), v.clone()).await?;
            access::apply(h, v, now.tool, step(change, &now.rules)?).await
        })
        .await
    }

    pub async fn scan(&self, host_id: String) -> Reply<Scan> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let (now, before) = inventory::scan(&h, &v).await?;
            let changes = before.as_ref().map(|b| inventory::diff(b, &now)).unwrap_or_default();
            Ok(Scan {
                at: now.at,
                os: now.os,
                kernel: now.kernel,
                uptime: now.uptime,
                services: now.services,
                ports: now.ports,
                packages: now.packages.len() as u32,
                before: before.map(|b| b.at),
                changes: changes
                    .into_iter()
                    .map(|c| ScanChange {
                        area: c.area.into(),
                        sign: match c.kind {
                            inventory::Kind::Added => "+",
                            inventory::Kind::Removed => "-",
                            inventory::Kind::Changed => "~",
                        }
                        .into(),
                        text: c.text,
                    })
                    .collect(),
            })
        })
        .await
    }

    pub async fn databases(&self, host_id: String) -> Reply<Vec<Database>> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let out = job::sh(&h, &v, &format!("{SUDO}{}", backup::FIND_CMD), 60).await?;
            Ok(backup::parse_found(&out.stdout).into_iter().map(|f| Database { kind: f.kind.into(), container: f.container, name: f.db }).collect())
        })
        .await
    }

    pub async fn tables(&self, host_id: String, db: Database) -> Reply<Vec<DbTable>> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let all = dbbrowse::tables(&h, &v, &found(&db)).await?;
            Ok(all.into_iter().map(|t| DbTable { label: t.label(), schema: t.schema, name: t.name, view: t.view, bytes: t.size }).collect())
        })
        .await
    }

    pub async fn table_rows(&self, host_id: String, db: Database, table: DbTable, sort: Option<String>, down: bool, page: u32) -> Reply<DbRows> {
        let t = dbbrowse::Table { schema: table.schema, name: table.name, view: table.view, size: table.bytes };
        let sort = sort.map(|c| (c, down));
        let sql = format!("{} limit {} offset {}", dbbrowse::table_sql(&found(&db), &t, sort.as_ref()), dbbrowse::PAGE, page as usize * dbbrowse::PAGE);
        self.ask_db(host_id, db, sql).await
    }

    pub async fn query(&self, host_id: String, db: Database, sql: String) -> Reply<DbRows> {
        let sql = dbbrowse::check(&sql, db.kind == CopyKind::Mysql)?;
        self.ask_db(host_id, db, sql).await
    }

    pub async fn run_backup(&self, id: String) -> Reply<String> {
        let v = self.snapshot();
        let j = v.backups.iter().find(|b| b.id == id).cloned().ok_or_else(|| anyhow!("This backup is no longer saved"))?;
        let (h, v) = self.host(&j.host_id)?;
        let r = self.run(async move { backup::run(j, h, v).await }).await;
        let (ok, note) = match &r {
            Ok(n) => (true, n.clone()),
            Err(e) => (false, e.to_string()),
        };
        self.change(|v| {
            if let Some(j) = v.backups.iter_mut().find(|j| j.id == id) {
                j.last_at = burrow_core::model::now();
                j.last_ok = ok;
                j.last_note = note;
            }
            Ok(())
        })?;
        r
    }

    pub async fn restore_backup(&self, id: String, path: String, safety: bool) -> Reply<String> {
        let v = self.snapshot();
        let j = v.backups.iter().find(|b| b.id == id).cloned().ok_or_else(|| anyhow!("This backup is no longer saved"))?;
        let (h, v) = self.host(&j.host_id)?;
        self.run(async move { backup::restore(j, h, v, PathBuf::from(path), safety).await }).await
    }
}

impl Burrow {
    async fn ask_db(&self, host_id: String, db: Database, sql: String) -> Reply<DbRows> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let r = dbbrowse::ask(&h, &v, &found(&db), &sql).await?;
            Ok(DbRows { head: r.head, rows: r.rows, cut: r.cut })
        })
        .await
    }
}

#[uniffi::export]
impl Burrow {
    pub fn backups(&self) -> Vec<BackupItem> {
        let v = self.vault.lock();
        v.backups
            .iter()
            .map(|b| BackupItem {
                id: b.id.clone(),
                name: b.name.clone(),
                host_id: b.host_id.clone(),
                host_name: v.host_by_id(&b.host_id).map(|h| h.display_name()).unwrap_or_default(),
                kind: b.kind.into(),
                target: b.target.clone(),
                container: b.container.clone(),
                every_hours: b.every_hours,
                keep: b.keep,
                last_at: b.last_at.clone(),
                last_ok: b.last_ok,
                last_note: b.last_note.clone(),
            })
            .collect()
    }

    pub fn save_backup(&self, item: BackupItem) -> Reply<()> {
        if item.host_id.is_empty() || item.target.trim().is_empty() {
            return Err(anyhow!("Choose a server and what to copy").into());
        }
        let job = BackupJob { kind: item.kind.into(), target: item.target.trim().into(), container: item.container.clone(), ..Default::default() };
        backup::dump_cmd(&job)?;
        Ok(self.change(|v| {
            let old = v.backups.iter().find(|b| b.id == item.id).cloned();
            let base = old.clone().unwrap_or_default();
            let new = BackupJob {
                name: if item.name.trim().is_empty() { item.target.trim().to_string() } else { item.name.trim().to_string() },
                host_id: item.host_id,
                kind: job.kind,
                target: job.target,
                container: job.container,
                every_hours: item.every_hours,
                keep: item.keep.max(1),
                ..base
            };
            match v.backups.iter_mut().find(|b| b.id == new.id) {
                Some(b) => *b = new,
                None => v.backups.push(new),
            }
            Ok(())
        })?)
    }

    pub fn delete_backup(&self, id: String) -> Reply<()> {
        Ok(self.change(|v| {
            v.backups.retain(|b| b.id != id);
            Ok(())
        })?)
    }

    pub fn backup_files(&self, id: String) -> Vec<BackupFile> {
        let v = self.snapshot();
        let Some(j) = v.backups.iter().find(|b| b.id == id) else { return vec![] };
        backup::files(&backup::folder(&v, j)).into_iter().map(|(p, bytes, name)| BackupFile { path: p.to_string_lossy().to_string(), name, bytes }).collect()
    }

    pub fn due_backups(&self) -> Vec<String> {
        let now = burrow_core::clock::now();
        self.vault.lock().backups.iter().filter(|b| backup::due(b, now)).map(|b| b.id.clone()).collect()
    }

    pub fn scenarios(&self) -> Vec<ScenarioItem> {
        self.vault
            .lock()
            .scenarios
            .iter()
            .map(|s| ScenarioItem {
                id: s.id.clone(),
                name: s.name.clone(),
                description: s.description.clone(),
                steps: s.steps.iter().map(|x| StepItem { name: x.name.clone(), command: x.command.clone(), check: x.check.label().into(), text: x.text.clone(), ask: x.ask, go_on: x.go_on }).collect(),
                blanks: s.params().into_iter().map(|(name, value)| crate::snippets::Blank { name, value }).collect(),
            })
            .collect()
    }

    pub fn check_labels(&self) -> Vec<String> {
        scenarios::Check::ALL.iter().map(|c| c.label().to_string()).collect()
    }

    pub fn save_scenario(&self, item: ScenarioItem) -> Reply<()> {
        Ok(self.change(|v| {
            let mut s = v.scenarios.iter().find(|s| s.id == item.id).cloned().unwrap_or_default();
            s.name = item.name.trim().into();
            s.description = item.description.trim().into();
            s.steps = item
                .steps
                .into_iter()
                .map(|x| scenarios::Step {
                    name: x.name,
                    command: x.command,
                    check: scenarios::Check::ALL.into_iter().find(|c| c.label() == x.check).unwrap_or_default(),
                    text: x.text,
                    ask: x.ask,
                    go_on: x.go_on,
                })
                .collect();
            if let Some(why) = s.problem() {
                bail!("{why}");
            }
            match v.scenarios.iter_mut().find(|x| x.id == s.id) {
                Some(old) => *old = s,
                None => v.scenarios.push(s),
            }
            Ok(())
        })?)
    }

    pub fn delete_scenario(&self, id: String) -> Reply<()> {
        Ok(self.change(|v| {
            v.scenarios.retain(|s| s.id != id);
            Ok(())
        })?)
    }

    pub fn play_scenario(&self, id: String, host_ids: Vec<String>, blanks: Vec<crate::snippets::Blank>, watcher: Arc<dyn Watcher>) -> Reply<Arc<Play>> {
        let v = self.snapshot();
        let s = v.scenarios.iter().find(|s| s.id == id).cloned().ok_or_else(|| anyhow!("This scenario is no longer saved"))?;
        let hosts: Vec<_> = host_ids.iter().filter_map(|id| v.host_by_id(id).cloned()).collect();
        if hosts.is_empty() {
            return Err(anyhow!("Choose a server").into());
        }
        let values: Vec<(String, String)> = blanks.into_iter().map(|b| (b.name, b.value)).collect();
        let live = Arc::new(Mutex::new(Live::new(s.name.clone(), &hosts, s.filled(&values))));
        let playing = live.clone();
        let task = self.rt.spawn(async move {
            let exec = move |h: usize, command: String| -> scenarios::Answered {
                let (host, v) = (hosts[h].clone(), v.clone());
                Box::pin(async move { job::sh(&host, &v, &command, scenarios::STEP_LIMIT).await })
            };
            scenarios::play(playing, exec, move || watcher.updated()).await;
        });
        Ok(Arc::new(Play { live, task: task.abort_handle() }))
    }
}

#[derive(uniffi::Object)]
pub struct Play {
    live: Arc<Mutex<Live>>,
    task: tokio::task::AbortHandle,
}

#[uniffi::export]
impl Play {
    pub fn state(&self) -> PlayState {
        let l = self.live.lock();
        let mut rows = vec![];
        for (h, list) in l.rows.iter().enumerate() {
            for (n, r) in list.iter().enumerate() {
                let (state, why) = match &r.now {
                    Now::Waiting => (StepState::Waiting, String::new()),
                    Now::Asking => (StepState::Asking, String::new()),
                    Now::Running => (StepState::Running, String::new()),
                    Now::Passed => (StepState::Passed, String::new()),
                    Now::Failed(e) => (StepState::Failed, e.clone()),
                    Now::Skipped => (StepState::Skipped, String::new()),
                };
                rows.push(StepRow {
                    host: l.hosts[h].0.clone(),
                    title: l.steps[n].title(n),
                    command: l.steps[n].command.clone(),
                    state,
                    why,
                    output: r.output.clone(),
                    secs: r.secs,
                    risks: l.steps[n].risks().into_iter().map(String::from).collect(),
                });
            }
        }
        let (end, ok) = match &l.end {
            None => (None, true),
            Some(End::Done { failed: 0 }) => (Some("Everything worked".into()), true),
            Some(End::Done { failed }) => (Some(format!("Finished, {failed} steps did not work")), false),
            Some(End::Stopped(why)) => (Some(why.clone()), false),
        };
        PlayState { rows, asking: l.asking().is_some(), end, ok }
    }

    pub fn answer(&self, answer: StepAnswer) {
        let to = self.live.lock().answer.take();
        if let Some(tx) = to {
            let _ = tx.send(match answer {
                StepAnswer::Run => Answer::Run,
                StepAnswer::Skip => Answer::Skip,
                StepAnswer::Stop => Answer::Stop,
            });
        }
    }

    pub fn stop(&self) {
        self.task.abort();
        let mut l = self.live.lock();
        if l.end.is_none() {
            l.end = Some(End::Stopped("You stopped it".into()));
        }
    }
}

impl Drop for Play {
    fn drop(&mut self) {
        self.task.abort();
    }
}
