mod alerts;
mod apps;
mod files;
mod hosts;
mod keys;
mod servers;
mod snippets;
mod sync;
mod terminal;
mod tools;
mod tunnels;
mod vault;

use anyhow::{anyhow, Result};
use burrow_core::model::{Host, Vault};
use burrow_core::platform::{self, Platform};
use burrow_core::ssh::{ActiveForward, AppEvent};
use burrow_core::vault_key::{Key, Store};
use burrow_core::wake::Wake;
use burrow_core::{ask, job, lan_sync};
use parking_lot::Mutex;
use std::path::PathBuf;
use std::sync::mpsc::Sender;
use std::sync::Arc;

uniffi::setup_scaffolding!("burrow");

#[derive(Debug, uniffi::Error)]
pub enum BurrowError {
    Failed { reason: String },
}

impl std::fmt::Display for BurrowError {
    fn fmt(&self, f: &mut std::fmt::Formatter) -> std::fmt::Result {
        let BurrowError::Failed { reason } = self;
        f.write_str(reason)
    }
}

impl From<anyhow::Error> for BurrowError {
    fn from(e: anyhow::Error) -> Self {
        BurrowError::Failed { reason: on_phone(&format!("{e:#}")) }
    }
}

pub(crate) fn on_phone(text: &str) -> String {
    if text.contains("docker: command not found") || text.contains("docker: not found") {
        return "Docker is not installed on this server.".into();
    }
    let parts = text.split_once(" (tried: ").and_then(|(start, rest)| rest.split_once(')').map(|(_, end)| format!("{start}{end}")));
    let text = parts.as_deref().unwrap_or(text);
    text.replace("Security > Keys > Install on server", "Tools > Keys").replace("Security > Known servers", "Tools > Known servers")
}

impl From<uniffi::UnexpectedUniFFICallbackError> for BurrowError {
    fn from(e: uniffi::UnexpectedUniFFICallbackError) -> Self {
        BurrowError::Failed { reason: e.reason }
    }
}

pub(crate) type Reply<T> = std::result::Result<T, BurrowError>;

#[derive(Clone, Copy, Debug, PartialEq, Eq, uniffi::Enum)]
pub enum Topic {
    Vault,
    Question,
    Tunnels,
    Sync,
    Alerts,
}

#[uniffi::export(with_foreign)]
pub trait Bridge: Send + Sync {
    fn changed(&self, topic: Topic);
    fn say(&self, text: String, good: bool);
    fn open_link(&self, link: String);
    fn get_key(&self, id: String) -> Reply<Option<Vec<u8>>>;
    fn set_key(&self, id: String, key: Vec<u8>) -> Reply<()>;
    fn remove_key(&self, id: String) -> Reply<()>;
}

#[derive(Clone, uniffi::Record)]
pub struct Places {
    pub data: String,
    pub files: String,
    pub device: String,
}

struct Phone {
    places: Places,
    bridge: Arc<dyn Bridge>,
}

struct Keystore(Arc<dyn Bridge>);

impl Store for Keystore {
    fn get(&self, id: &str) -> Result<Option<Key>> {
        let found = self.0.get_key(id.to_string()).map_err(|e| anyhow!("{e}"))?;
        found.map(|k| k.try_into().map_err(|_| anyhow!("the saved key is damaged"))).transpose()
    }

    fn set(&self, id: &str, key: &Key) -> Result<()> {
        self.0.set_key(id.to_string(), key.to_vec()).map_err(|e| anyhow!("{e}"))
    }

    fn remove(&self, id: &str) -> Result<()> {
        self.0.remove_key(id.to_string()).map_err(|e| anyhow!("{e}"))
    }
}

impl Platform for Phone {
    fn data_dir(&self) -> PathBuf {
        self.places.data.clone().into()
    }

    fn files_dir(&self) -> PathBuf {
        self.places.files.clone().into()
    }

    fn device_name(&self) -> String {
        self.places.device.clone()
    }

    fn open_link(&self, link: &str) {
        self.bridge.open_link(link.to_string());
    }

    fn key_store(&self) -> Box<dyn Store> {
        Box::new(Keystore(self.bridge.clone()))
    }
}

#[derive(Clone)]
pub(crate) struct Tap {
    pub bridge: Arc<dyn Bridge>,
    pub topic: Topic,
}

impl Wake for Tap {
    fn request_repaint(&self) {
        self.bridge.changed(self.topic);
    }
}

#[derive(uniffi::Object)]
pub struct Burrow {
    pub(crate) rt: tokio::runtime::Runtime,
    pub(crate) bridge: Arc<dyn Bridge>,
    pub(crate) vault: Arc<Mutex<Vault>>,
    pub(crate) events: Mutex<Sender<AppEvent>>,
    pub(crate) forwards: Mutex<Vec<ActiveForward>>,
    pub(crate) hub: lan_sync::Hub,
    pub(crate) alerts: tokio::sync::Mutex<burrow_core::alerts::Memory>,
    pub(crate) checked: std::sync::atomic::AtomicBool,
    pub(crate) commands: Mutex<burrow_core::cmd_history::History>,
}

impl Burrow {
    pub(crate) fn tap(&self, topic: Topic) -> Tap {
        Tap { bridge: self.bridge.clone(), topic }
    }

    pub(crate) fn snapshot(&self) -> Vault {
        self.vault.lock().clone()
    }

    pub(crate) fn host(&self, id: &str) -> Result<(Host, Vault)> {
        let v = self.snapshot();
        let h = v.host_by_id(id).cloned().ok_or_else(|| anyhow!("This server is no longer saved"))?;
        Ok((h, v))
    }

    pub(crate) fn change<T>(&self, f: impl FnOnce(&mut Vault) -> Result<T>) -> Result<T> {
        let out = change(&self.vault, f)?;
        self.bridge.changed(Topic::Vault);
        Ok(out)
    }

    pub(crate) async fn run<T, F>(&self, work: F) -> Reply<T>
    where
        T: Send + 'static,
        F: std::future::Future<Output = Result<T>> + Send + 'static,
    {
        let task = AbortOnDrop(self.rt.spawn(work));
        Ok(task.await.map_err(|e| anyhow!("The work was stopped: {e}"))??)
    }
}

struct AbortOnDrop<T>(tokio::task::JoinHandle<T>);

impl<T> std::future::Future for AbortOnDrop<T> {
    type Output = std::result::Result<T, tokio::task::JoinError>;

    fn poll(mut self: std::pin::Pin<&mut Self>, cx: &mut std::task::Context<'_>) -> std::task::Poll<Self::Output> {
        std::pin::Pin::new(&mut self.0).poll(cx)
    }
}

impl<T> Drop for AbortOnDrop<T> {
    fn drop(&mut self) {
        self.0.abort();
    }
}

pub(crate) fn change<T>(vault: &Mutex<Vault>, f: impl FnOnce(&mut Vault) -> Result<T>) -> Result<T> {
    let mut now = vault.lock();
    let mut next = now.clone();
    let out = f(&mut next)?;
    if next != *now {
        next.save()?;
        *now = next;
    }
    Ok(out)
}

#[uniffi::export]
impl Burrow {
    #[uniffi::constructor]
    pub fn new(places: Places, bridge: Arc<dyn Bridge>) -> Arc<Burrow> {
        platform::set(Phone { places, bridge: bridge.clone() });
        ask::start(&Tap { bridge: bridge.clone(), topic: Topic::Question });
        let rt = tokio::runtime::Builder::new_multi_thread().worker_threads(4).thread_stack_size(4 << 20).enable_all().build().expect("the runtime starts");
        let (tx, rx) = std::sync::mpsc::channel();
        job::set_events(tx.clone());
        let vault = Arc::new(Mutex::new(Vault { broken: true, ..Default::default() }));
        let (kept, tap) = (vault.clone(), bridge.clone());
        std::thread::spawn(move || {
            for event in rx {
                match event {
                    AppEvent::Connected { host, known, kind, by_agent } => {
                        let saved = change(&kept, |v| {
                            if let Some(k) = known {
                                if !v.known_hosts.iter().any(|x| x.host == k.host && x.port == k.port) {
                                    v.known_hosts.push(k);
                                }
                            }
                            v.record_history(&host, kind, by_agent);
                            Ok(())
                        });
                        if saved.is_ok() {
                            tap.changed(Topic::Vault);
                        }
                    }
                    AppEvent::Toast(text, good) => tap.say(text, good),
                }
            }
        });
        Arc::new(Burrow {
            rt,
            bridge,
            vault,
            events: Mutex::new(tx),
            forwards: Default::default(),
            hub: Default::default(),
            alerts: Default::default(),
            checked: Default::default(),
            commands: Default::default(),
        })
    }
}

#[derive(Clone, uniffi::Enum)]
pub enum Asking {
    NewServer { server: String, key_type: String, fingerprint: String },
    Login { server: String, instructions: String, prompt: String, hidden: bool },
}

#[derive(Clone, uniffi::Record)]
pub struct Question {
    pub id: u64,
    pub asking: Asking,
}

#[uniffi::export]
impl Burrow {
    pub fn question(&self) -> Option<Question> {
        let (id, q) = ask::first()?;
        let asking = match q {
            ask::Question::NewServer { server, key_type, fingerprint } => Asking::NewServer { server, key_type, fingerprint },
            ask::Question::Login { server, instructions, prompt, hidden } => Asking::Login { server, instructions, prompt, hidden },
        };
        Some(Question { id, asking })
    }

    pub fn answer(&self, id: u64, value: Option<String>) {
        if let Some((_, q)) = ask::first().filter(|f| f.0 == id) {
            ask::answer(id, &q, value);
        }
        self.bridge.changed(Topic::Question);
    }
}
