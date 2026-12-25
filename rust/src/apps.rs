use crate::{Burrow, Reply, Topic};
use anyhow::anyhow;
use burrow_core::deploy::{self, Job};
use burrow_core::model::AppDef;
use std::sync::Arc;

#[derive(Clone, uniffi::Record)]
pub struct AppItem {
    pub id: String,
    pub name: String,
    pub host_id: String,
    pub host_name: String,
    pub kind: String,
    pub domain: String,
    pub port: u16,
    pub branch: String,
    pub preview: bool,
    pub current_release: String,
    pub last_deploy: String,
    pub last_status: String,
    pub remote_dir: String,
}

#[derive(Clone, uniffi::Record)]
pub struct AppStatus {
    pub lines: Vec<String>,
    pub responding: bool,
    pub current: String,
    pub releases: Vec<String>,
}

#[derive(Clone, uniffi::Record)]
pub struct Variable {
    pub name: String,
    pub value: String,
}

#[derive(Clone, uniffi::Record)]
pub struct WorkState {
    pub lines: Vec<String>,
    pub done: bool,
    pub error: Option<String>,
    pub can_stop: bool,
}

#[derive(uniffi::Object)]
pub struct Work {
    job: Arc<Job>,
}

#[uniffi::export]
impl Work {
    pub fn title(&self) -> String {
        self.job.title.clone()
    }

    pub fn state(&self) -> WorkState {
        let error = self.job.result().and_then(|r| r.err());
        WorkState { lines: self.job.lines(), done: self.job.is_done(), error, can_stop: self.job.can_stop() }
    }

    pub fn stop(&self) {
        self.job.stop();
    }
}

impl Burrow {
    fn app(&self, id: &str) -> anyhow::Result<(AppDef, burrow_core::model::Host, burrow_core::model::Vault)> {
        let v = self.snapshot();
        let app = v.apps.iter().find(|a| a.id == id).cloned().ok_or_else(|| anyhow!("This app is no longer saved"))?;
        let (h, v) = self.host(&app.host_id)?;
        Ok((app, h, v))
    }
}

#[uniffi::export]
impl Burrow {
    pub fn apps(&self) -> Vec<AppItem> {
        let v = self.vault.lock();
        v.apps
            .iter()
            .map(|a| AppItem {
                id: a.id.clone(),
                name: a.name.clone(),
                host_id: a.host_id.clone(),
                host_name: v.host_by_id(&a.host_id).map(|h| h.display_name()).unwrap_or_default(),
                kind: if a.kind == Default::default() { a.detected_kind } else { a.kind }.label().into(),
                domain: a.domain.clone(),
                port: a.port,
                branch: a.branch.clone(),
                preview: !a.preview_of.is_empty(),
                current_release: a.current_release.clone(),
                last_deploy: a.last_deploy.clone(),
                last_status: a.last_status.clone(),
                remote_dir: a.remote_dir.clone(),
            })
            .collect()
    }

    pub fn app_variables(&self, id: String) -> Vec<Variable> {
        self.vault.lock().apps.iter().find(|a| a.id == id).map(|a| a.env.iter().map(|(name, value)| Variable { name: name.clone(), value: value.clone() }).collect()).unwrap_or_default()
    }

    pub fn roll_back(&self, id: String, release: Option<String>) -> Reply<Arc<Work>> {
        let (app, h, v) = self.app(&id)?;
        let title = format!("Rolling back {}", app.name);
        let (vault, bridge) = (self.vault.clone(), self.bridge.clone());
        let job = deploy::spawn(self.rt.handle(), &title, |job| async move {
            let r = deploy::rollback(job, h, v, app, release).await;
            if let Ok(done) = &r {
                let _ = crate::change(&vault, |v| {
                    if let Some(a) = v.apps.iter_mut().find(|a| a.id == id) {
                        a.current_release = done["now_running"].as_str().unwrap_or_default().to_string();
                        a.last_status = if done["responding"] == true { "ok (rolled back)" } else { "rolled back, not responding" }.into();
                    }
                    Ok(())
                });
                bridge.changed(Topic::Vault);
            }
            r
        });
        Ok(Arc::new(Work { job }))
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn app_status(&self, id: String) -> Reply<AppStatus> {
        let (app, h, v) = self.app(&id)?;
        self.run(async move {
            let s = deploy::status(&h, &v, &app).await?;
            let releases = s["releases"].as_array().map(|r| r.iter().filter_map(|x| x.as_str().map(String::from)).collect()).unwrap_or_default();
            Ok(AppStatus { lines: deploy::tell(&s), responding: s["responding"] == true, current: s["current_release"].as_str().unwrap_or_default().into(), releases })
        })
        .await
    }

    pub async fn app_logs(&self, id: String, lines: u32) -> Reply<String> {
        let (app, h, v) = self.app(&id)?;
        self.run(async move { Ok(deploy::logs(&h, &v, &app, lines).await?.lines().map(burrow_core::logs::clean).collect::<Vec<_>>().join("\n")) }).await
    }

    pub async fn restart_app(&self, id: String) -> Reply<Vec<String>> {
        let (app, h, v) = self.app(&id)?;
        self.run(async move { Ok(deploy::tell(&deploy::restart(&h, &v, &app).await?)) }).await
    }

    pub async fn save_app_variables(&self, id: String, list: Vec<Variable>) -> Reply<String> {
        let env: Vec<(String, String)> = list.into_iter().filter(|x| !x.name.trim().is_empty()).map(|x| (x.name.trim().to_string(), x.value)).collect();
        deploy::check_env(&env)?;
        self.change(|v| {
            let app = v.apps.iter_mut().find(|a| a.id == id).ok_or_else(|| anyhow!("This app is no longer saved"))?;
            app.env = env;
            Ok(())
        })?;
        let (app, h, v) = self.app(&id)?;
        self.run(async move {
            let r = deploy::apply_env(&h, &v, &app).await?;
            Ok(match (r["note"].as_str(), r["responding"].as_bool()) {
                (Some(note), _) => note.to_string(),
                (_, Some(false)) => "Saved and restarted, but the app does not answer".into(),
                _ => "Saved and restarted".into(),
            })
        })
        .await
    }
}
