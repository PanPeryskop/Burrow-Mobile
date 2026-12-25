use crate::{Burrow, Reply, Topic};
use anyhow::anyhow;
use burrow_core::model::{ForwardKind, PortForward};
use burrow_core::ssh;
use std::sync::atomic::Ordering;

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum TunnelKind {
    Local,
    Socks,
    Remote,
}

#[derive(Clone, uniffi::Record)]
pub struct TunnelItem {
    pub id: String,
    pub name: String,
    pub host_id: String,
    pub host_name: String,
    pub kind: TunnelKind,
    pub bind_address: String,
    pub bind_port: u16,
    pub dest_host: String,
    pub dest_port: u16,
    pub auto_start: bool,
    pub running: bool,
    pub active: bool,
    pub status: String,
    pub connections: u32,
    pub open_url: String,
    pub address: String,
}

impl From<ForwardKind> for TunnelKind {
    fn from(k: ForwardKind) -> Self {
        match k {
            ForwardKind::Local => TunnelKind::Local,
            ForwardKind::Dynamic => TunnelKind::Socks,
            ForwardKind::Remote => TunnelKind::Remote,
        }
    }
}

impl From<TunnelKind> for ForwardKind {
    fn from(k: TunnelKind) -> Self {
        match k {
            TunnelKind::Local => ForwardKind::Local,
            TunnelKind::Socks => ForwardKind::Dynamic,
            TunnelKind::Remote => ForwardKind::Remote,
        }
    }
}

fn place(f: &PortForward, server: &str) -> (String, String) {
    let shown = |host: &str| if host.contains(':') { format!("[{host}]") } else { host.to_string() };
    if f.kind == ForwardKind::Remote {
        let host = if matches!(f.bind_address.as_str(), "" | "0.0.0.0" | "::" | "*") { server } else { f.bind_address.as_str() };
        return (format!("{}:{}", shown(host), f.bind_port), String::new());
    }
    let host = match f.bind_address.as_str() {
        "" | "0.0.0.0" | "*" => "127.0.0.1",
        "::" => "::1",
        a => a,
    };
    let at = format!("{}:{}", shown(host), f.bind_port);
    let web = if f.kind == ForwardKind::Dynamic { String::new() } else { format!("{}://{at}", if matches!(f.dest_port, 443 | 8443) { "https" } else { "http" }) };
    (at, web)
}

#[uniffi::export]
impl Burrow {
    pub fn tunnels(&self) -> Vec<TunnelItem> {
        let v = self.snapshot();
        let live = self.forwards.lock();
        v.forwards
            .iter()
            .map(|f| {
                let host = v.host_by_id(&f.host_id);
                let on = live.iter().rev().find(|a| a.forward.id == f.id);
                let status = on.map(|a| a.status.lock().clone()).unwrap_or_default();
                let (address, open_url) = place(on.map_or(f, |a| &a.forward), host.map_or("", |h| h.address.as_str()));
                TunnelItem {
                    id: f.id.clone(),
                    name: if f.name.trim().is_empty() { f.auto_name() } else { f.name.clone() },
                    host_id: f.host_id.clone(),
                    host_name: host.map(|h| h.display_name()).unwrap_or_default(),
                    kind: f.kind.into(),
                    bind_address: f.bind_address.clone(),
                    bind_port: f.bind_port,
                    dest_host: f.dest_host.clone(),
                    dest_port: f.dest_port,
                    auto_start: f.auto_start,
                    running: on.is_some_and(|a| a.running.load(Ordering::Relaxed)),
                    active: status.starts_with("Active"),
                    connections: on.map_or(0, |a| a.connections.load(Ordering::Relaxed) as u32),
                    status,
                    open_url,
                    address,
                }
            })
            .collect()
    }

    pub fn save_tunnel(&self, item: TunnelItem) -> Reply<String> {
        if item.host_id.is_empty() {
            return Err(anyhow!("Choose a server").into());
        }
        if item.bind_port == 0 || (item.kind != TunnelKind::Socks && item.dest_port == 0) {
            return Err(anyhow!("Ports must be between 1 and 65535").into());
        }
        Ok(self.change(|v| {
            let mut f = v.forwards.iter().find(|f| f.id == item.id).cloned().unwrap_or_default();
            f.name = item.name.trim().to_string();
            f.host_id = item.host_id;
            f.kind = item.kind.into();
            f.bind_address = item.bind_address.trim().to_string();
            f.bind_port = item.bind_port;
            f.dest_host = item.dest_host.trim().to_string();
            f.dest_port = item.dest_port;
            f.auto_start = item.auto_start;
            let id = f.id.clone();
            match v.forwards.iter_mut().find(|x| x.id == id) {
                Some(old) => *old = f,
                None => v.forwards.push(f),
            }
            Ok(id)
        })?)
    }

    pub fn delete_tunnel(&self, id: String) -> Reply<()> {
        self.stop_tunnel(id.clone());
        Ok(self.change(|v| {
            v.forwards.retain(|f| f.id != id);
            Ok(())
        })?)
    }

    pub fn start_tunnel(&self, id: String) -> Reply<()> {
        let v = self.snapshot();
        let f = v.forwards.iter().find(|f| f.id == id).cloned().ok_or_else(|| anyhow!("This tunnel is no longer saved"))?;
        self.begin(f);
        Ok(())
    }

    pub fn open_port(&self, host_id: String, port: u16) -> Reply<String> {
        let (h, _) = self.host(&host_id)?;
        let v = self.snapshot();
        if let Some(f) = v.forwards.iter().find(|f| f.host_id == host_id && f.kind == ForwardKind::Local && f.dest_port == port) {
            let id = f.id.clone();
            self.start_tunnel(id.clone())?;
            return Ok(id);
        }
        let taken = |p: u16| v.forwards.iter().any(|f| f.bind_port == p && f.kind != ForwardKind::Remote) || std::net::TcpListener::bind(("127.0.0.1", p)).is_err();
        let first = if port < 1024 { port + 8000 } else { port };
        let bind_port = (first..=u16::MAX).find(|p| !taken(*p)).ok_or_else(|| anyhow!("There is no free port on this phone"))?;
        let f = PortForward { name: format!("{} {port}", h.display_name()), host_id, bind_port, dest_port: port, ..Default::default() };
        let id = f.id.clone();
        self.change(|v| {
            v.forwards.push(f.clone());
            Ok(())
        })?;
        self.begin(f);
        Ok(id)
    }

    pub fn stop_tunnel(&self, id: String) {
        self.forwards.lock().retain(|a| {
            if a.forward.id != id {
                return true;
            }
            a.stop.notify_waiters();
            a.stop.notify_one();
            false
        });
        self.bridge.changed(Topic::Tunnels);
    }

    pub fn stop_all_tunnels(&self) {
        let ids: Vec<String> = self.forwards.lock().iter().map(|a| a.forward.id.clone()).collect();
        for id in ids {
            self.stop_tunnel(id);
        }
    }

    pub fn start_automatic_tunnels(&self) {
        for f in self.snapshot().forwards.into_iter().filter(|f| f.auto_start) {
            self.begin(f);
        }
    }

    pub fn live_tunnels(&self) -> u32 {
        self.forwards.lock().iter().filter(|a| a.running.load(Ordering::Relaxed)).count() as u32
    }
}

impl Burrow {
    fn begin(&self, f: PortForward) {
        {
            let mut live = self.forwards.lock();
            if live.iter().any(|a| a.forward.id == f.id && a.running.load(Ordering::Relaxed)) {
                return;
            }
            live.retain(|a| a.forward.id != f.id);
            let tap = self.tap(Topic::Tunnels);
            let events = self.events.lock().clone();
            live.push(ssh::start_forward(self.rt.handle(), f, self.snapshot(), events, move || tap.bridge.changed(tap.topic), false));
        }
        self.bridge.changed(Topic::Tunnels);
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn addresses_can_be_opened_on_the_phone() {
        let f = |kind, bind: &str, dest_port| PortForward { kind, bind_address: bind.into(), bind_port: 8080, dest_port, ..Default::default() };
        assert_eq!(place(&f(ForwardKind::Local, "0.0.0.0", 80), "x"), ("127.0.0.1:8080".into(), "http://127.0.0.1:8080".into()));
        assert_eq!(place(&f(ForwardKind::Local, "::1", 443), "x").1, "https://[::1]:8080");
        assert_eq!(place(&f(ForwardKind::Dynamic, "127.0.0.1", 0), "x").1, "");
        assert_eq!(place(&f(ForwardKind::Remote, "", 80), "192.0.2.4"), ("192.0.2.4:8080".into(), String::new()));
    }
}
