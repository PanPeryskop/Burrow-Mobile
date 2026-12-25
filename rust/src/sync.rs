use crate::vault::keep_phone_settings;
use crate::{Burrow, Reply, Topic};
use anyhow::{anyhow, bail};
use burrow_core::folder_sync;
use burrow_core::lan_sync::{self, Event, Peer, Summary, SyncData};
use burrow_core::model::{self, SyncMode, Vault, WarnLevel};
use std::path::PathBuf;

#[derive(Clone, Copy, PartialEq, uniffi::Enum)]
pub enum SyncWay {
    TwoWay,
    Receive,
    Send,
}

impl From<SyncMode> for SyncWay {
    fn from(m: SyncMode) -> Self {
        match m {
            SyncMode::TwoWay => SyncWay::TwoWay,
            SyncMode::Receive => SyncWay::Receive,
            SyncMode::Send => SyncWay::Send,
        }
    }
}

impl From<SyncWay> for SyncMode {
    fn from(m: SyncWay) -> Self {
        match m {
            SyncWay::TwoWay => SyncMode::TwoWay,
            SyncWay::Receive => SyncMode::Receive,
            SyncWay::Send => SyncMode::Send,
        }
    }
}

#[derive(Clone, uniffi::Record)]
pub struct SyncChoices {
    pub enabled: bool,
    pub way: SyncWay,
    pub password: String,
    pub auto: bool,
    pub addresses: Vec<String>,
    pub folder_password: String,
    pub folder_id: String,
}

#[derive(Clone, uniffi::Record)]
pub struct Computer {
    pub id: String,
    pub name: String,
    pub address: String,
    pub can_sync: bool,
    pub busy: bool,
    pub last: String,
    pub last_ok: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct SyncState {
    pub ready: bool,
    pub scanning: bool,
    pub error: Option<String>,
    pub wrong_password: bool,
    pub other_version: bool,
    pub computers: Vec<Computer>,
    pub address: String,
}

#[derive(Clone, uniffi::Record)]
pub struct FolderRound {
    pub taken: String,
    pub others: Vec<String>,
    pub problems: Vec<String>,
    pub own_file: String,
    pub written: bool,
}

#[derive(Clone, uniffi::Record)]
pub struct Habits {
    pub remember_commands: bool,
    pub suggest_commands: bool,
    pub offer_forwards: bool,
    pub confirm_paste: bool,
    pub warn_production: bool,
    pub warn_everywhere: bool,
    pub scrollback: u32,
}

#[uniffi::export]
impl Burrow {
    pub fn habits(&self) -> Habits {
        let v = self.vault.lock();
        let s = &v.settings;
        Habits {
            remember_commands: s.remember_commands,
            suggest_commands: s.suggest_commands,
            offer_forwards: s.offer_forwards,
            confirm_paste: s.confirm_paste,
            warn_production: s.warn_commands != WarnLevel::Off,
            warn_everywhere: s.warn_commands == WarnLevel::All,
            scrollback: s.scrollback as u32,
        }
    }

    pub fn set_habits(&self, h: Habits) -> Reply<()> {
        Ok(self.change(|v| {
            let s = &mut v.settings;
            s.remember_commands = h.remember_commands;
            s.suggest_commands = h.suggest_commands;
            s.offer_forwards = h.offer_forwards;
            s.confirm_paste = h.confirm_paste;
            s.warn_commands = match (h.warn_production, h.warn_everywhere) {
                (_, true) => WarnLevel::All,
                (true, _) => WarnLevel::Production,
                _ => WarnLevel::Off,
            };
            s.scrollback = h.scrollback.clamp(200, 50_000) as usize;
            Ok(())
        })?)
    }

    pub fn sync_choices(&self) -> SyncChoices {
        let s = self.vault.lock().settings.sync.clone();
        SyncChoices { enabled: s.enabled, way: s.mode.into(), password: s.password, auto: s.auto, addresses: s.addresses, folder_password: s.folder_password, folder_id: s.folder_id }
    }

    pub fn set_sync_choices(&self, c: SyncChoices) -> Reply<()> {
        if c.enabled && c.password.chars().count() < lan_sync::MIN_PASSWORD {
            return Err(anyhow!("The sync password needs at least {} characters", lan_sync::MIN_PASSWORD).into());
        }
        self.change(|v| {
            let s = &mut v.settings.sync;
            s.enabled = c.enabled;
            s.mode = c.way.into();
            s.password = c.password;
            s.auto = c.auto;
            s.addresses = c.addresses.iter().map(|a| a.trim().to_string()).filter(|a| !a.is_empty()).collect();
            s.folder_password = c.folder_password;
            Ok(())
        })?;
        self.keep_syncing();
        Ok(())
    }

    pub fn sync_state(&self) -> SyncState {
        let mode = self.vault.lock().settings.sync.mode;
        let peers = self.hub.peers();
        let g = self.hub.inner.lock();
        SyncState {
            ready: g.me.is_some() && g.port != 0,
            scanning: g.scanning || g.deriving,
            error: g.error.clone(),
            wrong_password: g.refused.values().any(|r| r.2),
            other_version: g.other_version,
            computers: peers
                .iter()
                .map(|p| {
                    let last = g.last.get(&p.id);
                    Computer {
                        id: p.id.clone(),
                        name: p.name.clone(),
                        address: p.addr.ip().to_string(),
                        can_sync: lan_sync::can_sync(mode, p),
                        busy: g.busy.contains(&p.id),
                        last: last.map(|l| l.0.clone()).unwrap_or_default(),
                        last_ok: last.is_none_or(|l| l.1),
                    }
                })
                .collect(),
            address: lan_sync::local_ipv4().map(|a| a.to_string()).unwrap_or_default(),
        }
    }

    pub fn look_for_computers(&self, wider: bool) {
        let addresses = self.vault.lock().settings.sync.addresses.clone();
        self.hub.inner.lock().swept = true;
        self.hub.scan(self.rt.handle(), &self.tap(Topic::Sync), &addresses, true, wider);
    }

    pub fn sync_with(&self, id: String) {
        if let Some(p) = self.hub.peers().into_iter().find(|p| p.id == id) {
            self.start_sync(&p);
        }
    }

    pub fn keep_syncing(&self) {
        let v = self.snapshot();
        if v.broken {
            return;
        }
        let (rt, tap) = (self.rt.handle().clone(), self.tap(Topic::Sync));
        let s = v.settings.sync.clone();
        self.hub.configure(&rt, &tap, &s);
        if !s.enabled || self.hub.inner.lock().me.is_none() {
            return;
        }
        let saved = model::vault_mtime();
        let stale = {
            let g = self.hub.inner.lock();
            g.snapshot.is_none() || g.snap_of != saved
        };
        if stale {
            let data = lan_sync::data_of(&v);
            let mut g = self.hub.inner.lock();
            g.snapshot = Some(data);
            g.snap_of = saved;
        }
        let swept = std::mem::replace(&mut self.hub.inner.lock().swept, true);
        if !swept {
            self.hub.scan(&rt, &tap, &s.addresses, true, false);
        }
        self.keep_addresses();
        let events = std::mem::take(&mut self.hub.inner.lock().events);
        for e in events {
            self.handle(e);
        }
        if s.auto && s.mode.accepts() {
            let todo: Vec<Peer> = {
                let peers = self.hub.peers();
                let mut g = self.hub.inner.lock();
                peers.into_iter().filter(|p| lan_sync::can_sync(s.mode, p) && g.auto_done.insert(p.id.clone())).collect()
            };
            for p in todo {
                self.start_sync(&p);
            }
        }
    }

    pub fn sync_again(&self) {
        self.hub.inner.lock().auto_done.clear();
        self.keep_syncing();
    }

    pub fn strong_password(&self) -> String {
        folder_sync::good_password()
    }

    pub fn folder_file(&self) -> String {
        folder_sync::file_of(&lan_sync::device_id())
    }

    pub fn set_folder(&self, on: bool, id: String) -> Reply<()> {
        Ok(self.change(|v| {
            let s = &mut v.settings.sync;
            if on && s.folder_password.chars().count() < folder_sync::MIN_PASSWORD {
                bail!("The folder password needs at least {} characters", folder_sync::MIN_PASSWORD);
            }
            s.folder_on = on;
            s.folder_id = id;
            Ok(())
        })?)
    }
}

impl Burrow {
    fn note(&self, peer: &str, text: String, ok: bool) {
        self.hub.inner.lock().last.insert(peer.to_string(), (text, ok, burrow_core::clock::unix()));
        self.bridge.changed(Topic::Sync);
    }

    fn keep_addresses(&self) {
        let found = std::mem::take(&mut self.hub.inner.lock().discovered);
        if found.is_empty() {
            return;
        }
        let _ = self.change(|v| {
            for a in &found {
                let text = if a.port() == lan_sync::PORT { a.ip().to_string() } else { a.to_string() };
                if !v.settings.sync.addresses.contains(&text) {
                    v.settings.sync.addresses.push(text);
                }
            }
            Ok(())
        });
    }

    fn start_sync(&self, peer: &Peer) {
        let v = self.snapshot();
        let (rt, tap) = (self.rt.handle(), self.tap(Topic::Sync));
        match v.settings.sync.mode {
            SyncMode::TwoWay if peer.mode.serves() => self.hub.fetch(rt, &tap, peer, peer.mode.accepts()),
            SyncMode::TwoWay | SyncMode::Send if peer.mode.accepts() => self.hub.push(rt, &tap, peer, lan_sync::data_of(&v)),
            SyncMode::Receive if peer.mode.serves() => self.hub.fetch(rt, &tap, peer, false),
            _ => self.note(&peer.id, format!("Nothing to do: {} {}", peer.name, peer.mode.short()), false),
        }
        self.bridge.changed(Topic::Sync);
    }

    fn settle(&self, next: Vault, renames: &lan_sync::Renames, risky: bool) -> anyhow::Result<()> {
        if risky || !renames.is_empty() {
            model::keep_vault_copy("before-sync").map_err(|e| anyhow!("a safety copy could not be saved ({e})"))?;
        }
        for (_, from, to) in renames.iter().filter(|r| r.0 == "hosts") {
            burrow_core::inventory::rename(from, to);
            self.commands.lock().rename_host(from, to);
        }
        self.change(|v| {
            let phone = v.settings.clone();
            *v = next;
            keep_phone_settings(v, &phone);
            Ok(())
        })
    }

    fn take_in(&self, peer: &str, name: &str, remote: &SyncData) -> anyhow::Result<Summary> {
        let v = self.snapshot();
        let saved_at = lan_sync::data_of(&v).saved_at;
        let t = lan_sync::combine(&v, saved_at, remote, lan_sync::load_bases().get(peer));
        if t.held > 0 {
            self.bridge.say(format!("{name} would have removed {} things here, so Burrow kept them. If you really deleted them there, delete them here too.", t.held), false);
        }
        if t.summary.total() > 0 || !t.renames.is_empty() {
            self.settle(t.vault, &t.renames, t.summary.updated + t.summary.removed > 0)?;
            lan_sync::remember_edit(lan_sync::digest(&lan_sync::items_of(&self.vault.lock())), saved_at.max(remote.saved_at));
        }
        lan_sync::save_base(peer, t.base);
        Ok(t.summary)
    }

    fn handle(&self, event: Event) {
        match event {
            Event::Incoming(id, name, data) => match self.take_in(&id, &name, &data) {
                Ok(sum) => self.note(&id, format!("{name} sent its data: {}", sum.describe()), true),
                Err(e) => self.note(&id, format!("Did not take the data from {name}: {e}"), false),
            },
            Event::Fetched(id, name, Ok(data), then_push) => {
                let sum = match self.take_in(&id, &name, &data) {
                    Ok(sum) => sum,
                    Err(e) => return self.note(&id, format!("Did not take the data from {name}: {e}"), false),
                };
                if sum.total() > 0 {
                    self.bridge.say(format!("Synced with {name}: {}", sum.describe()), true);
                }
                self.note(&id, sum.describe(), true);
                if then_push {
                    if let Some(p) = self.hub.peers().into_iter().find(|p| p.id == id) {
                        let mut out = lan_sync::data_of(&self.snapshot());
                        out.based_on = lan_sync::digest(&data.items);
                        self.hub.push(self.rt.handle(), &self.tap(Topic::Sync), &p, out);
                    }
                }
            }
            Event::Pushed(id, _, Ok(h)) => {
                lan_sync::save_base(&id, h);
                let before = self.hub.inner.lock().last.get(&id).filter(|l| l.1 && l.2 > burrow_core::clock::unix() - 30).map(|l| l.0.clone());
                self.note(&id, before.map(|p| format!("{p}; sent my data")).unwrap_or_else(|| "sent my data".into()), true);
            }
            Event::Fetched(id, _, Err(e), _) | Event::Pushed(id, _, Err(e)) => self.note(&id, e, false),
        }
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn sync_folder(&self, folder: String) -> Reply<FolderRound> {
        let v = self.snapshot();
        let s = v.settings.sync.clone();
        if !s.folder_on || s.folder_id.is_empty() {
            return Err(anyhow!("Choose the folder first").into());
        }
        let (dir, me, password) = (PathBuf::from(folder), lan_sync::device_id(), s.folder_password.clone());
        let old = folder_sync::load_memory(&s.folder_id);
        let (from, stamps, own, by, pass) = (dir.clone(), old.as_ref().map(|m| m.stamps.clone()), folder_sync::file_of(&me), me.clone(), password.clone());
        let seen = v.clone();
        let (read, round) = self
            .run(async move {
                tokio::task::spawn_blocking(move || {
                    let read = folder_sync::read_all(&from, &own, &by, &pass, Default::default())?;
                    let round = (stamps.is_some() || read.problems.is_empty()).then(|| folder_sync::round(&seen, stamps.as_ref(), &read.copies, &by, burrow_core::clock::unix()));
                    Ok((read, round))
                })
                .await?
            })
            .await?;
        let mut out = FolderRound { taken: String::new(), others: read.copies.iter().map(|c| c.name.clone()).collect(), problems: read.problems, own_file: folder_sync::file_of(&me), written: false };
        let Some(r) = round else { return Ok(out) };
        if r.held > 0 {
            self.bridge.say(format!("The shared folder would have removed {} things here, so Burrow kept them. If you really deleted them, delete them here too.", r.held), false);
        }
        if *self.vault.lock() != v {
            return Err(anyhow!("The vault changed in the meantime. Try again.").into());
        }
        if r.vault != v {
            self.settle(r.vault, &r.renames, r.summary.updated + r.summary.removed > 0)?;
            if r.summary.total() > 0 {
                out.taken = r.summary.describe();
            }
        }
        let mut memory = folder_sync::Memory { id: s.folder_id, stamps: r.stamps.clone(), written: old.map(|m| m.written).unwrap_or_default() };
        folder_sync::save_memory(&memory);
        let copy = folder_sync::Copy { by: me, name: lan_sync::computer_name(), items: lan_sync::items_of(&self.vault.lock()), stamps: r.stamps };
        let digest = folder_sync::digest(&copy);
        if digest != memory.written || !read.own_exists {
            let keys = read.keys;
            self.run(async move { tokio::task::spawn_blocking(move || folder_sync::write_own(&dir, &password, &copy, keys).map(|_| ())).await? }).await?;
            memory.written = digest;
            folder_sync::save_memory(&memory);
            out.written = true;
        }
        Ok(out)
    }
}
