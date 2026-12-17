//! Trusted phones, stored as JSON in %APPDATA%\PhoneMirror\trusted.json.
use serde::{Deserialize, Serialize};
use std::path::{Path, PathBuf};

#[derive(Debug, Clone, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
struct Entry {
    id: String,
    name: String,
    added_at: u64,
}

#[derive(Debug)]
pub struct TrustStore {
    path: PathBuf,
    entries: Vec<Entry>,
}

impl TrustStore {
    /// Missing or unreadable file = empty store.
    pub fn load(path: &Path) -> TrustStore {
        let entries = std::fs::read(path)
            .ok()
            .and_then(|b| serde_json::from_slice(&b).ok())
            .unwrap_or_default();
        TrustStore { path: path.to_path_buf(), entries }
    }

    pub fn is_trusted(&self, id: &str) -> bool {
        self.entries.iter().any(|e| e.id == id)
    }

    pub fn trust(&mut self, id: &str, name: &str) -> std::io::Result<()> {
        if !self.is_trusted(id) {
            let added_at = std::time::SystemTime::now()
                .duration_since(std::time::UNIX_EPOCH)
                .map(|d| d.as_secs())
                .unwrap_or(0);
            self.entries.push(Entry { id: id.into(), name: name.into(), added_at });
        }
        if let Some(dir) = self.path.parent() {
            std::fs::create_dir_all(dir)?;
        }
        std::fs::write(&self.path, serde_json::to_vec_pretty(&self.entries)?)
    }
}

#[cfg(test)]
mod tests {
    use super::*;

    #[test]
    fn persists_across_reload() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("sub").join("trusted.json");
        let mut s = TrustStore::load(&path);
        assert!(!s.is_trusted("a"));
        s.trust("a", "Galaxy").unwrap();
        assert!(s.is_trusted("a"));
        let s2 = TrustStore::load(&path);
        assert!(s2.is_trusted("a"));
        assert!(!s2.is_trusted("b"));
    }

    #[test]
    fn corrupt_file_loads_empty() {
        let dir = tempfile::tempdir().unwrap();
        let path = dir.path().join("trusted.json");
        std::fs::write(&path, "not json").unwrap();
        assert!(!TrustStore::load(&path).is_trusted("a"));
    }
}
