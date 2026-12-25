use crate::{Burrow, Reply};
use anyhow::{anyhow, bail};
use burrow_core::diagnose::{self, Act};
use burrow_core::model::{self, Host};

#[derive(Clone, uniffi::Record)]
pub struct HostItem {
    pub id: String,
    pub label: String,
    pub name: String,
    pub address: String,
    pub port: u16,
    pub username: String,
    pub target: String,
    pub has_password: bool,
    pub key_id: String,
    pub group: String,
    pub tags: Vec<String>,
    pub color: u32,
    pub initials: String,
    pub notes: String,
    pub startup_snippet: String,
    pub favorite: bool,
    pub keepalive_secs: u32,
    pub jump_host: String,
    pub last_connected: String,
    pub connect_count: u32,
    pub production: bool,
    pub mac: String,
}

#[derive(Clone, uniffi::Record)]
pub struct HostEdit {
    pub id: String,
    pub label: String,
    pub address: String,
    pub port: u16,
    pub username: String,
    pub password: Option<String>,
    pub key_id: String,
    pub group: String,
    pub tags: Vec<String>,
    pub color: u32,
    pub notes: String,
    pub startup_snippet: String,
    pub favorite: bool,
    pub keepalive_secs: u32,
    pub jump_host: String,
    pub production: bool,
    pub mac: String,
}

#[derive(Clone, uniffi::Enum)]
pub enum TipAction {
    Edit,
    ForgetKnown,
    UsePort { port: u16 },
    Wake,
}

#[derive(Clone, uniffi::Record)]
pub struct Tip {
    pub text: String,
    pub label: String,
    pub action: Option<TipAction>,
}

#[derive(Clone, uniffi::Record)]
pub struct Visit {
    pub host_id: String,
    pub label: String,
    pub target: String,
    pub kind: String,
    pub at: String,
    pub by_agent: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct KnownServer {
    pub host: String,
    pub port: u16,
    pub key_type: String,
    pub fingerprint: String,
    pub added: String,
}

fn pack(c: [u8; 3]) -> u32 {
    0xff00_0000 | (c[0] as u32) << 16 | (c[1] as u32) << 8 | c[2] as u32
}

fn unpack(c: u32) -> [u8; 3] {
    [(c >> 16) as u8, (c >> 8) as u8, c as u8]
}

pub(crate) fn item(h: &Host) -> HostItem {
    HostItem {
        id: h.id.clone(),
        label: h.label.clone(),
        name: h.display_name(),
        address: h.address.clone(),
        port: h.port,
        username: h.username.clone(),
        target: h.target(),
        has_password: !h.password.is_empty(),
        key_id: h.key_id.clone(),
        group: h.group.clone(),
        tags: h.tags.clone(),
        color: pack(h.color),
        initials: h.initials(),
        notes: h.notes.clone(),
        startup_snippet: h.startup_snippet.clone(),
        favorite: h.favorite,
        keepalive_secs: h.keepalive_secs,
        jump_host: h.jump_host.clone(),
        last_connected: h.last_connected.clone(),
        connect_count: h.connect_count,
        production: h.production,
        mac: h.mac.clone(),
    }
}

fn tips(list: Vec<diagnose::Tip>) -> Vec<Tip> {
    list.into_iter()
        .map(|t| {
            let (label, action) = match t.act {
                Some((label, act)) => (
                    label,
                    Some(match act {
                        Act::Edit => TipAction::Edit,
                        Act::ForgetKnown => TipAction::ForgetKnown,
                        Act::UsePort(port) => TipAction::UsePort { port },
                        Act::Wake => TipAction::Wake,
                    }),
                ),
                None => (String::new(), None),
            };
            Tip { text: crate::on_phone(&t.text), label, action }
        })
        .collect()
}

#[uniffi::export]
impl Burrow {
    pub fn hosts(&self) -> Vec<HostItem> {
        self.vault.lock().hosts.iter().map(item).collect()
    }

    pub fn groups(&self) -> Vec<String> {
        self.vault.lock().groups()
    }

    pub fn read_quick(&self, text: String) -> Option<HostItem> {
        Host::parse_quick(&text).map(|h| item(&h))
    }

    pub fn save_host(&self, edit: HostEdit) -> Reply<String> {
        let address = edit.address.trim().to_string();
        if address.is_empty() {
            return Err(anyhow!("Write the address of the server").into());
        }
        if edit.port == 0 {
            return Err(anyhow!("The port must be between 1 and 65535").into());
        }
        Ok(self.change(|v| {
            let mut h = v.host_by_id(&edit.id).cloned().unwrap_or_default();
            h.label = edit.label.trim().to_string();
            h.address = address;
            h.port = edit.port;
            h.username = edit.username.trim().to_string();
            if let Some(p) = edit.password {
                h.password = p;
            }
            h.key_id = edit.key_id;
            h.group = edit.group.trim().to_string();
            h.tags = edit.tags.iter().map(|t| t.trim().to_string()).filter(|t| !t.is_empty()).collect();
            h.color = unpack(edit.color);
            h.notes = edit.notes;
            h.startup_snippet = edit.startup_snippet;
            h.favorite = edit.favorite;
            h.keepalive_secs = edit.keepalive_secs;
            h.jump_host = if edit.jump_host == h.id { String::new() } else { edit.jump_host };
            h.production = edit.production;
            h.mac = edit.mac.trim().to_string();
            let id = h.id.clone();
            match v.hosts.iter_mut().find(|x| x.id == id) {
                Some(old) => *old = h,
                None => v.hosts.push(h),
            }
            Ok(id)
        })?)
    }

    pub fn set_password(&self, id: String, password: String) -> Reply<()> {
        Ok(self.change(|v| {
            let Some(h) = v.hosts.iter_mut().find(|h| h.id == id) else { bail!("This server is no longer saved") };
            h.password = password;
            Ok(())
        })?)
    }

    pub fn delete_host(&self, id: String) -> Reply<()> {
        Ok(self.change(|v| {
            v.remove_host(&id);
            Ok(())
        })?)
    }

    pub fn copy_host(&self, id: String) -> Reply<String> {
        Ok(self.change(|v| {
            let Some(mut h) = v.host_by_id(&id).cloned() else { bail!("This server is no longer saved") };
            h.id = model::new_id();
            h.label = format!("{} copy", h.display_name());
            h.last_connected.clear();
            h.connect_count = 0;
            let id = h.id.clone();
            v.hosts.push(h);
            Ok(id)
        })?)
    }

    pub fn set_favorite(&self, id: String, on: bool) -> Reply<()> {
        Ok(self.change(|v| {
            if let Some(h) = v.hosts.iter_mut().find(|h| h.id == id) {
                h.favorite = on;
            }
            Ok(())
        })?)
    }

    pub fn use_port(&self, id: String, port: u16) -> Reply<()> {
        Ok(self.change(|v| {
            if let Some(h) = v.hosts.iter_mut().find(|h| h.id == id) {
                h.port = port;
            }
            Ok(())
        })?)
    }

    pub fn visits(&self) -> Vec<Visit> {
        self.vault
            .lock()
            .history
            .iter()
            .map(|e| Visit { host_id: e.host_id.clone(), label: e.label.clone(), target: e.target.clone(), kind: e.kind.clone(), at: e.at.clone(), by_agent: e.by_agent })
            .collect()
    }

    pub fn known_servers(&self) -> Vec<KnownServer> {
        self.vault
            .lock()
            .known_hosts
            .iter()
            .map(|k| KnownServer { host: k.host.clone(), port: k.port, key_type: k.key_type.clone(), fingerprint: k.fingerprint.clone(), added: k.added.clone() })
            .collect()
    }

    pub fn forget_server(&self, host: String, port: u16) -> Reply<()> {
        Ok(self.change(|v| {
            v.known_hosts.retain(|k| !(k.host.eq_ignore_ascii_case(&host) && k.port == port));
            Ok(())
        })?)
    }

    pub fn wake_host(&self, id: String) -> Reply<()> {
        let (h, _) = self.host(&id)?;
        Ok(burrow_core::wol::wake(&h)?)
    }

    pub fn tips_for(&self, id: String, error: String) -> Vec<Tip> {
        self.host(&id).ok().and_then(|(h, _)| diagnose::from_error(&error, &h)).map(tips).unwrap_or_default()
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn diagnose(&self, id: String) -> Reply<Vec<Tip>> {
        let (h, _) = self.host(&id)?;
        self.run(async move { Ok(tips(diagnose::probe(h).await)) }).await
    }

    pub async fn read_mac(&self, id: String) -> Reply<String> {
        let (h, v) = self.host(&id)?;
        self.run(async move {
            let out = burrow_core::job::sh_ok(&h, &v, burrow_core::wol::MAC_CMD, 20).await?;
            let mac = out.trim().to_string();
            burrow_core::wol::parse_mac(&mac).ok_or_else(|| anyhow!("The server did not give its network card address"))?;
            Ok(mac)
        })
        .await
    }
}
