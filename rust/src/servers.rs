use crate::terminal::Watcher;
use crate::{Burrow, Reply};
use anyhow::{anyhow, bail};
use burrow_core::cron::{self, Line};
use burrow_core::history::{self, What};
use burrow_core::job::{self, SUDO};
use burrow_core::model::{LogKind, LogSource};
use burrow_core::services::{self, Kind};
use burrow_core::ssh::shell_quote;
use burrow_core::{disk, docker, logs};
use parking_lot::Mutex;
use std::sync::Arc;

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum ServiceKind {
    Pm2,
    Docker,
    Systemd,
}

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum ServiceAction {
    Start,
    Stop,
    Restart,
}

impl From<ServiceKind> for Kind {
    fn from(k: ServiceKind) -> Kind {
        match k {
            ServiceKind::Pm2 => Kind::Pm2,
            ServiceKind::Docker => Kind::Docker,
            ServiceKind::Systemd => Kind::Systemd,
        }
    }
}

#[derive(Clone, uniffi::Record)]
pub struct Pulse {
    pub at: i64,
    pub load: f32,
    pub cpus: u32,
    pub cpu: f32,
    pub memory: f32,
    pub disk: f32,
    pub memory_used: u64,
    pub memory_total: u64,
    pub disk_used: u64,
    pub disk_total: u64,
    pub uptime: u64,
}

#[derive(Clone, uniffi::Record)]
pub struct Trend {
    pub points: Vec<Pulse>,
    pub forecast: Option<String>,
}

#[derive(Clone, uniffi::Record)]
pub struct ServiceItem {
    pub kind: ServiceKind,
    pub name: String,
    pub status: String,
    pub running: bool,
    pub failed: bool,
    pub cpu: Option<f32>,
    pub memory: Option<u64>,
    pub restarts: Option<u64>,
    pub uptime: String,
    pub detail: String,
    pub ports: Vec<u16>,
}

#[derive(Clone, uniffi::Record)]
pub struct ServiceList {
    pub items: Vec<ServiceItem>,
    pub problems: Vec<String>,
}

#[derive(Clone, uniffi::Record)]
pub struct DockerItem {
    pub id: String,
    pub name: String,
    pub size: Option<u64>,
    pub used: bool,
    pub about: String,
}

#[derive(Clone, uniffi::Record)]
pub struct ComposeService {
    pub service: String,
    pub container: String,
    pub status: String,
}

#[derive(Clone, uniffi::Record)]
pub struct ComposeProject {
    pub name: String,
    pub file: String,
    pub services: Vec<ComposeService>,
}

#[derive(Clone, uniffi::Record)]
pub struct DockerData {
    pub images: Vec<DockerItem>,
    pub volumes: Vec<DockerItem>,
    pub cache: u64,
    pub projects: Vec<ComposeProject>,
}

#[derive(Clone, uniffi::Enum)]
pub enum DockerStep {
    RemoveImage { item: DockerItem },
    RemoveVolume { id: String },
    UnusedImages,
    BuildCache,
}

#[derive(Clone, uniffi::Record)]
pub struct DiskItem {
    pub name: String,
    pub path: String,
    pub bytes: u64,
    pub is_dir: bool,
    pub protected: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct DiskListing {
    pub path: String,
    pub total: u64,
    pub items: Vec<DiskItem>,
    pub used: Option<u64>,
    pub size: Option<u64>,
}

#[derive(Clone, uniffi::Record)]
pub struct DiskHint {
    pub title: String,
    pub detail: String,
    pub bytes: u64,
    pub command: String,
}

#[derive(Clone, uniffi::Record)]
pub struct Planned {
    pub on: bool,
    pub when: String,
    pub command: String,
    pub says: String,
    pub next: String,
    pub line: u32,
}

#[derive(Clone, uniffi::Record)]
pub struct Plans {
    pub zone: String,
    pub raw: String,
    pub items: Vec<Planned>,
}

#[derive(Clone, uniffi::Record)]
pub struct Named {
    pub value: String,
    pub label: String,
}

fn readable(when: &str) -> bool {
    when.trim() == "@reboot" || cron::parse_spec(when.trim()).is_some()
}

fn pulse(s: &history::Sample, uptime: u64) -> Pulse {
    Pulse {
        at: s.at,
        load: s.load,
        cpus: s.cpus,
        cpu: s.share(What::Cpu),
        memory: s.share(What::Memory),
        disk: s.share(What::Disk),
        memory_used: s.mem.1,
        memory_total: s.mem.0,
        disk_used: s.disk.1,
        disk_total: s.disk.0,
        uptime,
    }
}

#[derive(uniffi::Object)]
pub struct LogTail {
    lines: Arc<Mutex<Vec<String>>>,
    ended: Arc<Mutex<Option<String>>>,
    task: tokio::task::AbortHandle,
}

const MOST_LINES: usize = 5000;

#[uniffi::export]
impl LogTail {
    pub fn take(&self) -> Vec<String> {
        std::mem::take(&mut *self.lines.lock())
    }

    pub fn ended(&self) -> Option<String> {
        self.ended.lock().clone()
    }

    pub fn stop(&self) {
        self.task.abort();
    }
}

impl Drop for LogTail {
    fn drop(&mut self) {
        self.task.abort();
    }
}

#[uniffi::export]
impl Burrow {
    pub fn trend(&self, host_id: String, days: u32) -> Trend {
        let all = history::load_from(&history::folder(), &host_id, burrow_core::clock::unix() - days as i64 * history::DAY);
        let step = (all.len() / 240).max(1);
        let forecast = history::full_in(&host_id).map(history::forecast_text);
        Trend { points: all.iter().step_by(step).map(|s| pulse(s, 0)).collect(), forecast }
    }

    pub fn follow_log(&self, host_id: String, kind: Option<ServiceKind>, name: String, watcher: Arc<dyn Watcher>) -> Reply<Arc<LogTail>> {
        let (h, v) = self.host(&host_id)?;
        let kind = match kind {
            None => LogKind::File,
            Some(ServiceKind::Pm2) => LogKind::Pm2,
            Some(ServiceKind::Docker) => LogKind::Docker,
            Some(ServiceKind::Systemd) => LogKind::Systemd,
        };
        let source = LogSource { host_id, kind, name, on: true, ..Default::default() };
        let lines = Arc::new(Mutex::new(Vec::<String>::new()));
        let ended = Arc::new(Mutex::new(None::<String>));
        let (into, end) = (lines.clone(), ended.clone());
        let task = self.rt.spawn(async move {
            let tell = watcher.clone();
            let r = logs::follow(&h, &v, &source, 300, move |line| {
                let mut all = into.lock();
                all.push(logs::clean(&line));
                let extra = all.len().saturating_sub(MOST_LINES);
                all.drain(..extra);
                drop(all);
                tell.updated();
                true
            })
            .await;
            *end.lock() = Some(r.err().map(|e| e.to_string()).unwrap_or_else(|| "The log has ended".into()));
            watcher.updated();
        });
        Ok(Arc::new(LogTail { lines, ended, task: task.abort_handle() }))
    }

    pub fn log_files(&self) -> Vec<String> {
        logs::FILES.iter().map(|f| f.to_string()).collect()
    }

    pub fn container_shell(&self, container: String) -> String {
        docker::shell_cmd(&container)
    }

    pub fn plan_choices(&self) -> Vec<Named> {
        cron::PRESETS.iter().map(|(label, value)| Named { value: value.to_string(), label: label.to_string() }).collect()
    }

    pub fn explain_plan(&self, when: String) -> Option<String> {
        readable(&when).then(|| cron::describe(&when))
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn pulse(&self, host_id: String) -> Reply<Pulse> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let out = job::sh(&h, &v, history::STATS_CMD, 20).await?;
            let (s, uptime) = history::parse(&out.stdout).ok_or_else(|| anyhow!("This server does not show its load"))?;
            let id = h.id.clone();
            tokio::task::spawn_blocking(move || history::record(&id, &s)).await?;
            Ok(pulse(&s, uptime))
        })
        .await
    }

    pub async fn services(&self, host_id: String, kinds: Vec<ServiceKind>) -> Reply<ServiceList> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let link = job::connect(&h, &v).await?;
            let wanted: Vec<Kind> = kinds.iter().map(|k| (*k).into()).collect();
            let found = services::fetch(&link.handle, &wanted).await;
            let mut out = ServiceList { items: vec![], problems: vec![] };
            for kind in kinds {
                match found.get(kind.into()) {
                    Some(Ok(list)) => out.items.extend(list.iter().map(|s| ServiceItem {
                        kind,
                        name: s.name.clone(),
                        status: s.status.clone(),
                        running: s.running,
                        failed: s.failed,
                        cpu: s.cpu,
                        memory: s.mem,
                        restarts: s.restarts,
                        uptime: s.uptime.clone(),
                        detail: s.detail.clone(),
                        ports: s.ports.iter().map(|p| p.port).collect(),
                    })),
                    Some(Err(e)) => out.problems.push(format!("{}: {e}", Kind::from(kind).label())),
                    None => {}
                }
            }
            Ok(out)
        })
        .await
    }

    pub async fn service_logs(&self, host_id: String, kind: ServiceKind, name: String, lines: u32) -> Reply<String> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let link = job::connect(&h, &v).await?;
            let text = services::logs(&link.handle, kind.into(), &name, lines).await?;
            Ok(text.lines().map(logs::clean).collect::<Vec<_>>().join("\n"))
        })
        .await
    }

    pub async fn service_action(&self, host_id: String, kind: ServiceKind, name: String, action: ServiceAction) -> Reply<String> {
        let (h, v) = self.host(&host_id)?;
        let act = match action {
            ServiceAction::Start => "start",
            ServiceAction::Stop => "stop",
            ServiceAction::Restart => "restart",
        };
        self.run(async move {
            let link = job::connect(&h, &v).await?;
            services::action(&link.handle, kind.into(), &name, act).await
        })
        .await
    }

    pub async fn docker(&self, host_id: String) -> Reply<DockerData> {
        let (h, v) = self.host(&host_id)?;
        let item = |i: docker::Item| DockerItem { id: i.id, name: i.name, size: i.size, used: i.used, about: i.about };
        self.run(async move {
            let d = docker::list(&h, &v).await?;
            Ok(DockerData {
                images: d.images.into_iter().map(item).collect(),
                volumes: d.volumes.into_iter().map(item).collect(),
                cache: d.cache,
                projects: d
                    .projects
                    .into_iter()
                    .map(|p| ComposeProject {
                        name: p.name,
                        file: p.file,
                        services: p.services.into_iter().map(|(service, container, status)| ComposeService { service, container, status }).collect(),
                    })
                    .collect(),
            })
        })
        .await
    }

    pub async fn docker_step(&self, host_id: String, step: DockerStep) -> Reply<()> {
        let (h, v) = self.host(&host_id)?;
        let cmd = match step {
            DockerStep::RemoveImage { item: i } => docker::remove_image(&docker::Item { id: i.id, name: i.name, size: i.size, used: i.used, about: i.about }),
            DockerStep::RemoveVolume { id } => format!("$D volume rm {}", shell_quote(&id)),
            DockerStep::UnusedImages => "$D image prune -af".into(),
            DockerStep::BuildCache => "$D builder prune -af".into(),
        };
        self.run(async move { docker::run(&h, &v, &cmd).await.map(|_| ()) }).await
    }

    pub async fn compose_file(&self, host_id: String, path: String) -> Reply<String> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move { docker::compose_file(&h, &v, &path).await }).await
    }

    pub async fn disk(&self, host_id: String, path: String) -> Reply<DiskListing> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let out = job::sh(&h, &v, &disk::list_cmd(&path), 180).await?;
            let l = disk::parse_listing(&path, &out.stdout);
            let base = disk::norm(&l.path);
            let full = |name: &str| disk::norm(&format!("{base}/{name}"));
            Ok(DiskListing {
                total: l.total,
                items: l.items.iter().map(|i| DiskItem { name: i.name.clone(), path: full(&i.name), bytes: i.bytes, is_dir: i.dir, protected: disk::protected(&full(&i.name)) }).collect(),
                used: l.fs.map(|f| f.1),
                size: l.fs.map(|f| f.0),
                path: base,
            })
        })
        .await
    }

    pub async fn disk_hints(&self, host_id: String) -> Reply<Vec<DiskHint>> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let out = job::sh(&h, &v, &format!("{SUDO}{}", disk::HINTS_CMD), 120).await?;
            Ok(disk::parse_hints(&out.stdout).into_iter().map(|x| DiskHint { title: x.title.into(), detail: x.detail.into(), bytes: x.bytes, command: x.command }).collect())
        })
        .await
    }

    pub async fn clean_up(&self, host_id: String, hint: DiskHint) -> Reply<()> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move { job::sh_ok(&h, &v, &hint.command, 600).await.map(|_| ()) }).await
    }

    pub async fn delete_big(&self, host_id: String, path: String) -> Reply<()> {
        let (h, v) = self.host(&host_id)?;
        if disk::protected(&path) {
            return Err(anyhow!("Burrow does not delete system folders").into());
        }
        self.run(async move { job::sh_ok(&h, &v, &format!("{SUDO}$S rm -rf -- {}", shell_quote(&disk::norm(&path))), 600).await.map(|_| ()) }).await
    }

    pub async fn plans(&self, host_id: String, root: bool) -> Reply<Plans> {
        let (h, v) = self.host(&host_id)?;
        self.run(async move {
            let r = job::sh(&h, &v, &cron::read_cmd(root), 30).await?;
            if r.exit_code != Some(0) {
                bail!("{}", r.stderr.trim());
            }
            let t = cron::parse_table(&r.stdout);
            let items = t
                .lines
                .iter()
                .enumerate()
                .filter_map(|(i, l)| match l {
                    Line::Job { on, when, command } => {
                        let next = t.now.filter(|_| *on).and_then(|now| cron::next_run(when, now).map(|at| cron::until(now, at))).unwrap_or_default();
                        Some(Planned { on: *on, when: when.clone(), command: command.clone(), says: cron::describe(when), next, line: i as u32 })
                    }
                    Line::Other(_) => None,
                })
                .collect();
            Ok(Plans { zone: t.zone, raw: t.raw, items })
        })
        .await
    }

    pub async fn save_plan(&self, host_id: String, root: bool, before: String, plan: Option<Planned>, replace: Option<u32>) -> Reply<()> {
        let (h, v) = self.host(&host_id)?;
        let mut lines = cron::parse(&before);
        let new = match plan {
            Some(p) => {
                if !readable(&p.when) {
                    return Err(anyhow!("This time can't be read. It looks like: 0 3 * * *").into());
                }
                if p.command.trim().is_empty() || p.command.contains('\n') {
                    return Err(anyhow!("Write one command in one line").into());
                }
                Some(Line::Job { on: p.on, when: p.when.trim().to_string(), command: p.command.trim().to_string() })
            }
            None => None,
        };
        match (replace.map(|i| i as usize).filter(|i| *i < lines.len()), new) {
            (Some(i), Some(line)) => lines[i] = line,
            (Some(i), None) => {
                lines.remove(i);
            }
            (None, Some(line)) => lines.push(line),
            (None, None) => {}
        }
        self.run(async move { cron::save(h, v, root, before, cron::render(&lines)).await }).await
    }
}
