use crate::{Burrow, Reply};
use anyhow::{anyhow, bail};
use burrow_core::files::{self, SaveProblem};
use burrow_core::ssh::{self, Progress, SftpConn};
use burrow_core::transfer;
use std::path::PathBuf;
use std::sync::atomic::Ordering;
use std::sync::Arc;

const MOST_TEXT: u64 = 2_000_000;

#[derive(Clone, uniffi::Record)]
pub struct FileItem {
    pub name: String,
    pub is_dir: bool,
    pub is_link: bool,
    pub size: u64,
    pub modified: String,
    pub permissions: String,
    pub mode: String,
}

#[derive(Clone, uniffi::Record)]
pub struct TextFile {
    pub text: String,
    pub stamp: Option<u32>,
}

#[derive(Clone, uniffi::Enum)]
pub enum Saved {
    Done { stamp: Option<u32> },
    ChangedOnServer,
}

#[derive(Default, uniffi::Object)]
pub struct Transfer {
    progress: Arc<Progress>,
}

#[derive(Clone, uniffi::Record)]
pub struct TransferState {
    pub done: u64,
    pub total: u64,
    pub files: u32,
}

#[uniffi::export]
impl Transfer {
    #[uniffi::constructor]
    pub fn new() -> Arc<Transfer> {
        Arc::new(Transfer::default())
    }

    pub fn state(&self) -> TransferState {
        let p = &self.progress;
        TransferState { done: p.done.load(Ordering::Relaxed), total: p.total.load(Ordering::Relaxed), files: p.files.load(Ordering::Relaxed) as u32 }
    }

    pub fn cancel(&self) {
        self.progress.cancel.store(true, Ordering::Relaxed);
    }
}

#[derive(uniffi::Object)]
pub struct Files {
    burrow: Arc<Burrow>,
    conn: Arc<SftpConn>,
}

fn new_name(name: &str) -> anyhow::Result<String> {
    let n = name.trim();
    if n.is_empty() || matches!(n, "." | "..") || n.contains('/') {
        bail!("This name can't be used");
    }
    Ok(n.to_string())
}

#[uniffi::export]
pub fn join_path(folder: String, name: String) -> String {
    ssh::join_remote(&folder, &name)
}

#[uniffi::export]
pub fn parent_path(path: String) -> String {
    ssh::parent_remote(&path)
}

#[uniffi::export]
pub fn size_text(bytes: u64) -> String {
    let text = files::human_size(bytes);
    let Some((number, unit)) = text.split_once(' ') else { return text };
    let digits = match number.parse::<f64>() {
        Ok(n) if number.contains('.') => match n {
            n if n >= 100.0 => format!("{n:.0}"),
            n if n >= 10.0 => format!("{n:.1}"),
            _ => return text,
        },
        _ => return text,
    };
    format!("{digits} {unit}")
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn open_files(self: Arc<Self>, host_id: String) -> Reply<Arc<Files>> {
        let (h, v) = self.host(&host_id)?;
        let events = self.events.lock().clone();
        let conn = self
            .run(async move {
                let (conn, known) = ssh::open_sftp(&h, &v).await?;
                let _ = events.send(ssh::AppEvent::Connected { host: h, known, kind: "Files", by_agent: false });
                Ok(conn)
            })
            .await?;
        Ok(Arc::new(Files { burrow: self, conn: Arc::new(conn) }))
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Files {
    pub async fn home(&self) -> Reply<String> {
        let c = self.conn.clone();
        self.burrow.run(async move { Ok(c.sftp.canonicalize(".").await?) }).await
    }

    pub async fn list(&self, path: String) -> Reply<Vec<FileItem>> {
        let c = self.conn.clone();
        self.burrow
            .run(async move {
                let list = ssh::list_dir(&c.sftp, &path).await?;
                Ok(list
                    .into_iter()
                    .filter(|e| !matches!(e.name.as_str(), "." | ".."))
                    .map(|e| FileItem {
                        mode: files::perm_to_octal(&e.permissions),
                        name: e.name,
                        is_dir: e.is_dir,
                        is_link: e.is_link,
                        size: e.size,
                        modified: e.modified,
                        permissions: e.permissions,
                    })
                    .collect())
            })
            .await
    }

    pub async fn read_text(&self, path: String) -> Reply<TextFile> {
        let c = self.conn.clone();
        self.burrow
            .run(async move {
                let meta = c.sftp.metadata(path.clone()).await?;
                if meta.size.unwrap_or(0) > MOST_TEXT {
                    bail!("This file is bigger than 2 MB. Download it instead.");
                }
                let data = c.sftp.read(path).await?;
                let text = String::from_utf8(data).map_err(|_| anyhow!("This is not a text file. Download it instead."))?;
                if text.contains('\0') {
                    bail!("This is not a text file. Download it instead.");
                }
                Ok(TextFile { text, stamp: meta.mtime })
            })
            .await
    }

    pub async fn save_text(&self, path: String, text: String, stamp: Option<u32>, force: bool) -> Reply<Saved> {
        let c = self.conn.clone();
        self.burrow
            .run(async move {
                match files::save_remote(&c, &path, &text, stamp, force).await {
                    Ok(stamp) => Ok(Saved::Done { stamp }),
                    Err(SaveProblem::Changed) => Ok(Saved::ChangedOnServer),
                    Err(SaveProblem::Failed(e)) => bail!("{e}"),
                }
            })
            .await
    }

    pub async fn make_folder(&self, folder: String, name: String) -> Reply<()> {
        let (c, full) = (self.conn.clone(), ssh::join_remote(&folder, &new_name(&name)?));
        self.burrow
            .run(async move {
                if c.sftp.symlink_metadata(full.clone()).await.is_ok() {
                    bail!("{full} already exists");
                }
                Ok(c.sftp.create_dir(full).await?)
            })
            .await
    }

    pub async fn make_file(&self, folder: String, name: String) -> Reply<String> {
        let (c, full) = (self.conn.clone(), ssh::join_remote(&folder, &new_name(&name)?));
        self.burrow
            .run(async move {
                if c.sftp.symlink_metadata(full.clone()).await.is_ok() {
                    bail!("{full} already exists");
                }
                ssh::write_remote(&c, &full, b"").await?;
                Ok(full)
            })
            .await
    }

    pub async fn rename(&self, folder: String, from: String, to: String) -> Reply<()> {
        let (c, to) = (self.conn.clone(), ssh::join_remote(&folder, &new_name(&to)?));
        let from = ssh::join_remote(&folder, &from);
        self.burrow
            .run(async move {
                if c.sftp.symlink_metadata(to.clone()).await.is_ok() {
                    bail!("{to} already exists");
                }
                Ok(c.sftp.rename(from, to).await?)
            })
            .await
    }

    pub async fn place(&self, sources: Vec<String>, folder: String, copy: bool) -> Reply<()> {
        let c = self.conn.clone();
        self.burrow
            .run(async move {
                for from in sources {
                    let name = from.rsplit('/').next().unwrap_or_default();
                    let to = ssh::join_remote(&folder, name);
                    if to == from || folder == from || folder.starts_with(&format!("{from}/")) {
                        bail!("{from} can't be put into itself");
                    }
                    if c.sftp.symlink_metadata(to.clone()).await.is_ok() {
                        bail!("{to} already exists");
                    }
                    if copy {
                        files::remote_sh(&c, &format!("cp -a -- {} {}", ssh::shell_quote(&from), ssh::shell_quote(&to))).await?;
                    } else {
                        files::remote_sh(&c, &format!("mv -n -- {} {}", ssh::shell_quote(&from), ssh::shell_quote(&to))).await?;
                    }
                }
                Ok(())
            })
            .await
    }

    pub async fn delete(&self, paths: Vec<String>) -> Reply<()> {
        let c = self.conn.clone();
        self.burrow
            .run(async move {
                for p in paths {
                    ssh::remove_tree(&c, &p).await?;
                }
                Ok(())
            })
            .await
    }

    pub async fn set_mode(&self, path: String, mode: String) -> Reply<()> {
        let c = self.conn.clone();
        if mode.len() < 3 || mode.len() > 4 || !mode.chars().all(|c| ('0'..='7').contains(&c)) {
            return Err(anyhow!("Permissions look like 644 or 755").into());
        }
        self.burrow.run(async move { files::remote_sh(&c, &format!("chmod {mode} -- {}", ssh::shell_quote(&path))).await.map(|_| ()) }).await
    }

    pub async fn compress(&self, folder: String, names: Vec<String>, archive: String, zip: bool) -> Reply<()> {
        let c = self.conn.clone();
        let archive = new_name(&files::swap_ext(&archive, if zip { ".zip" } else { ".tar.gz" }))?;
        self.burrow.run(async move { files::remote_sh(&c, &files::compress_cmd(&folder, &names, &archive, zip)).await.map(|_| ()) }).await
    }

    pub async fn extract(&self, folder: String, name: String) -> Reply<String> {
        let c = self.conn.clone();
        self.burrow.run(async move { Ok(files::remote_sh(&c, &files::extract_into_cmd(&folder, &name)).await?.trim().to_string()) }).await
    }

    pub async fn download(&self, remote: String, local: String, transfer: Arc<Transfer>) -> Reply<()> {
        let (c, p) = (self.conn.clone(), transfer.progress.clone());
        self.burrow.run(async move { transfer::download(&c, &remote, &PathBuf::from(local), &p).await }).await
    }

    pub async fn upload(&self, local: String, remote: String, transfer: Arc<Transfer>) -> Reply<()> {
        let (c, p) = (self.conn.clone(), transfer.progress.clone());
        self.burrow.run(async move { transfer::upload(&c, &PathBuf::from(local), &remote, &p).await }).await
    }

    pub fn is_open(&self) -> bool {
        !self.conn.handle.is_closed()
    }
}
