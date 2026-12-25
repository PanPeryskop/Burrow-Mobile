use crate::servers::ServiceKind;
use crate::{Burrow, Reply, Topic};
use burrow_core::alerts::{self, Problem};
use burrow_core::certs;
use burrow_core::model::Vault;
use std::sync::atomic::Ordering::Relaxed;

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum ProblemKind {
    Down,
    Disk,
    Service,
    Certificate,
    Site,
    Offline,
}

#[derive(Clone, uniffi::Record)]
pub struct ProblemItem {
    pub key: String,
    pub text: String,
    pub kind: ProblemKind,
    pub host_id: Option<String>,
    pub app_id: Option<String>,
    pub service: Option<String>,
    pub service_kind: Option<ServiceKind>,
}

#[derive(Clone, uniffi::Record)]
pub struct AlertRound {
    pub problems: Vec<ProblemItem>,
    pub fresh: Vec<ProblemItem>,
    pub recovered: Vec<String>,
}

#[derive(Clone, uniffi::Record)]
pub struct AlertChoices {
    pub enabled: bool,
    pub every_mins: u32,
    pub disk_percent: u32,
    pub down: bool,
    pub disk: bool,
    pub services: bool,
    pub certs: bool,
    pub apps: bool,
    pub skip_hosts: Vec<String>,
    pub ignored: Vec<String>,
}

#[derive(Clone, uniffi::Record)]
pub struct CertificateItem {
    pub domain: String,
    pub days_left: Option<i64>,
    pub problem: Option<String>,
    pub error: Option<String>,
    pub needs_attention: bool,
}

fn read(p: &Problem, v: &Vault) -> ProblemItem {
    let (what, rest) = p.key.split_once(':').unwrap_or((&p.key, ""));
    let (host, name) = rest.split_once(':').unwrap_or((rest, ""));
    let on_host = matches!(what, "down" | "disk" | "failed" | "docker" | "pm2");
    let service_kind = match what {
        "failed" => Some(ServiceKind::Systemd),
        "docker" => Some(ServiceKind::Docker),
        "pm2" => Some(ServiceKind::Pm2),
        _ => None,
    };
    let host_id = on_host.then(|| host.to_string());
    let app = match what {
        "app" | "cert" => v.apps.iter().find(|a| a.domain.trim().eq_ignore_ascii_case(rest)),
        "pm2" => v.apps.iter().find(|a| a.host_id == host && a.slug() == name),
        _ => None,
    };
    ProblemItem {
        key: p.key.clone(),
        text: p.text.replace("This computer seems", "This phone seems"),
        kind: match what {
            "down" => ProblemKind::Down,
            "disk" => ProblemKind::Disk,
            "cert" => ProblemKind::Certificate,
            "app" => ProblemKind::Site,
            "offline" => ProblemKind::Offline,
            _ => ProblemKind::Service,
        },
        host_id: host_id.or_else(|| app.map(|a| a.host_id.clone())),
        app_id: app.map(|a| a.id.clone()),
        service: service_kind.is_some().then(|| name.trim_end_matches(".service").to_string()),
        service_kind,
    }
}

#[uniffi::export]
impl Burrow {
    pub fn last_problems(&self) -> Vec<ProblemItem> {
        let v = self.vault.lock();
        if !v.settings.alerts.enabled && !self.checked.load(Relaxed) {
            return Vec::new();
        }
        let a = &v.settings.alerts;
        let shown = |p: &ProblemItem| !a.ignore.contains(&p.key) && !p.host_id.as_ref().is_some_and(|h| a.skip_hosts.contains(h));
        alerts::last_problems().iter().map(|p| read(p, &v)).filter(shown).collect()
    }

    pub fn alert_choices(&self) -> AlertChoices {
        let a = self.vault.lock().settings.alerts.clone();
        AlertChoices {
            enabled: a.enabled,
            every_mins: a.every_mins,
            disk_percent: a.disk_percent,
            down: a.down,
            disk: a.disk,
            services: a.services,
            certs: a.certs,
            apps: a.apps,
            skip_hosts: a.skip_hosts,
            ignored: a.ignore,
        }
    }

    pub fn set_alert_choices(&self, c: AlertChoices) -> Reply<()> {
        if self.vault.lock().settings.alerts.enabled && !c.enabled {
            self.checked.store(false, Relaxed);
        }
        self.change(|v| {
            let a = &mut v.settings.alerts;
            a.enabled = c.enabled;
            a.every_mins = c.every_mins;
            a.disk_percent = c.disk_percent.clamp(50, 99);
            a.down = c.down;
            a.disk = c.disk;
            a.services = c.services;
            a.certs = c.certs;
            a.apps = c.apps;
            a.skip_hosts = c.skip_hosts;
            a.ignore = c.ignored;
            Ok(())
        })?;
        self.bridge.changed(Topic::Alerts);
        Ok(())
    }

    pub fn watched_domains(&self) -> Vec<String> {
        self.vault.lock().settings.watched_domains.clone()
    }

    pub fn set_watched_domains(&self, domains: Vec<String>) -> Reply<()> {
        Ok(self.change(|v| {
            v.settings.watched_domains = domains.iter().filter_map(|d| certs::clean_domain(d)).map(|(h, p)| if p == 443 { h } else { format!("{h}:{p}") }).collect();
            Ok(())
        })?)
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn check_everything(&self, by_hand: bool) -> Reply<AlertRound> {
        let v = self.snapshot();
        let mut memory = self.alerts.lock().await;
        let before = alerts::last_problems();
        let mut round = {
            let _in = self.rt.enter();
            alerts::round(&v, by_hand, &mut memory)
        }
        .await;
        if !by_hand && memory.unsure(&round.problems) {
            tokio::time::sleep(std::time::Duration::from_secs(15)).await;
            round = alerts::round(&v, false, &mut memory).await;
        }
        drop(memory);
        let (fresh, back) = alerts::news(&before, &round.problems);
        self.checked.store(true, Relaxed);
        self.bridge.changed(Topic::Alerts);
        Ok(AlertRound {
            problems: round.problems.iter().map(|p| read(p, &v)).collect(),
            fresh: fresh.iter().map(|p| read(p, &v)).collect(),
            recovered: back.iter().filter_map(|b| b.text.split(" does not answer").next().map(String::from)).collect(),
        })
    }

    pub async fn certificates(&self) -> Reply<Vec<CertificateItem>> {
        let domains = certs::domains(&self.snapshot());
        self.run(async move {
            let work: Vec<_> = domains
                .into_iter()
                .map(|d| {
                    tokio::task::spawn_blocking(move || match certs::check(&d) {
                        Ok((expires, problem)) => certs::CertInfo { domain: d, expires: Some(expires), problem, error: None },
                        Err(e) => certs::CertInfo { domain: d, expires: None, problem: None, error: Some(e.to_string()) },
                    })
                })
                .collect();
            let mut out = vec![];
            for w in work {
                let c = w.await?;
                out.push(CertificateItem { days_left: c.days_left(), needs_attention: c.needs_attention(), domain: c.domain, problem: c.problem, error: c.error });
            }
            out.sort_by_key(|c| (!c.needs_attention, c.days_left.unwrap_or(i64::MAX)));
            Ok(out)
        })
        .await
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use burrow_core::model::AppDef;

    #[test]
    fn a_problem_leads_to_its_server_app_and_service() {
        let v = Vault { apps: vec![AppDef { id: "a1".into(), name: "shop".into(), host_id: "h1".into(), domain: "shop.example.com".into(), ..Default::default() }], ..Default::default() };
        let p = |key: &str| read(&Problem { key: key.into(), text: String::new(), near: false }, &v);
        let site = p("app:shop.example.com");
        assert_eq!((site.app_id.as_deref(), site.host_id.as_deref()), (Some("a1"), Some("h1")));
        let pm2 = p("pm2:h1:shop");
        assert_eq!((pm2.app_id.as_deref(), pm2.service.as_deref()), (Some("a1"), Some("shop")));
        let unit = p("failed:h2:nginx.service");
        assert_eq!((unit.host_id.as_deref(), unit.service.as_deref()), (Some("h2"), Some("nginx")));
        assert!(unit.service_kind == Some(ServiceKind::Systemd) && unit.app_id.is_none());
        assert!(p("offline").host_id.is_none());
        assert!(p("disk:h1:/").service.is_none());
    }
}
