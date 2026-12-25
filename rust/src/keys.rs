use crate::{Burrow, Reply};
use anyhow::{anyhow, bail};
use burrow_core::job;
use burrow_core::ssh;

#[derive(Clone, uniffi::Record)]
pub struct KeyItem {
    pub id: String,
    pub name: String,
    pub public_key: String,
    pub fingerprint: String,
    pub created: String,
    pub has_passphrase: bool,
    pub used_by: Vec<String>,
}

#[uniffi::export]
impl Burrow {
    pub fn keys(&self) -> Vec<KeyItem> {
        let v = self.vault.lock();
        v.keys
            .iter()
            .map(|k| KeyItem {
                id: k.id.clone(),
                name: k.name.clone(),
                public_key: k.public_key.clone(),
                fingerprint: k.fingerprint.clone(),
                created: k.created.clone(),
                has_passphrase: !k.passphrase.is_empty(),
                used_by: v.hosts.iter().filter(|h| h.key_id == k.id).map(|h| h.display_name()).collect(),
            })
            .collect()
    }

    pub fn make_key(&self, name: String, kind: String) -> Reply<String> {
        let key = ssh::generate_key(name.trim(), &kind)?;
        self.add_key(key)
    }

    pub fn import_key(&self, name: String, text: String, passphrase: String) -> Reply<String> {
        let key = ssh::key_from_pem(name.trim(), &text, &passphrase)?;
        self.add_key(key)
    }

    pub fn private_key(&self, id: String) -> Reply<String> {
        let v = self.vault.lock();
        Ok(v.keys.iter().find(|k| k.id == id).map(|k| k.private_key.clone()).ok_or_else(|| anyhow!("This key is no longer saved"))?)
    }

    pub fn rename_key(&self, id: String, name: String) -> Reply<()> {
        Ok(self.change(|v| {
            if let Some(k) = v.keys.iter_mut().find(|k| k.id == id) {
                k.name = name.trim().to_string();
            }
            Ok(())
        })?)
    }

    pub fn delete_key(&self, id: String) -> Reply<()> {
        Ok(self.change(|v| {
            let used: Vec<String> = v.hosts.iter().filter(|h| h.key_id == id).map(|h| h.display_name()).collect();
            if !used.is_empty() {
                bail!("This key is used by {}", used.join(", "));
            }
            v.keys.retain(|k| k.id != id);
            Ok(())
        })?)
    }
}

impl Burrow {
    fn add_key(&self, key: burrow_core::model::SshKey) -> Reply<String> {
        Ok(self.change(|v| {
            if let Some(old) = v.keys.iter().find(|k| !k.fingerprint.is_empty() && k.fingerprint == key.fingerprint) {
                bail!("This key is already saved as {}", old.name);
            }
            let id = key.id.clone();
            v.keys.push(key);
            Ok(id)
        })?)
    }
}

#[uniffi::export(async_runtime = "tokio")]
impl Burrow {
    pub async fn install_key(&self, key_id: String, host_id: String, use_it: bool) -> Reply<()> {
        let (h, v) = self.host(&host_id)?;
        let key = v.keys.iter().find(|k| k.id == key_id).cloned().ok_or_else(|| anyhow!("This key is no longer saved"))?;
        self.run(async move {
            let link = job::connect(&h, &v).await?;
            let r = ssh::install_public_key(&link.handle, &key.public_key).await?;
            if r.exit_code != Some(0) {
                bail!("{}", if r.stderr.trim().is_empty() { "The server did not accept the key" } else { r.stderr.trim() });
            }
            let mut with_key = h.clone();
            with_key.key_id = key.id.clone();
            with_key.password.clear();
            ssh::key_only(ssh::connect(&with_key, &v)).await.map_err(|e| anyhow!("The key was added, but logging in with it failed: {e}"))?;
            Ok(())
        })
        .await?;
        if use_it {
            self.change(|v| {
                if let Some(h) = v.hosts.iter_mut().find(|h| h.id == host_id) {
                    h.key_id = key_id;
                }
                Ok(())
            })?;
        }
        Ok(())
    }
}
