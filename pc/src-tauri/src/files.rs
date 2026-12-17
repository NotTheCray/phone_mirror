//! Screenshots (PNG) and recordings (WebM, appended in chunks) of the mirror.
use chrono::{DateTime, Local};
use std::collections::HashMap;
use std::fs::File;
use std::io::{self, Write};
use std::path::{Path, PathBuf};

fn stem(now: DateTime<Local>) -> String {
    format!("PhoneMirror_{}", now.format("%Y-%m-%d_%H-%M-%S"))
}

/// `dir/stem.ext`, or `dir/stem_2.ext`, `_3`, … if taken.
pub fn unique_path(dir: &Path, stem: &str, ext: &str) -> PathBuf {
    let mut p = dir.join(format!("{stem}.{ext}"));
    let mut n = 2;
    while p.exists() {
        p = dir.join(format!("{stem}_{n}.{ext}"));
        n += 1;
    }
    p
}

pub fn save_screenshot(dir: &Path, now: DateTime<Local>, png: &[u8]) -> io::Result<PathBuf> {
    std::fs::create_dir_all(dir)?;
    let p = unique_path(dir, &stem(now), "png");
    std::fs::write(&p, png)?;
    Ok(p)
}

#[derive(Default)]
pub struct Recordings {
    next_id: u32,
    open: HashMap<u32, (File, PathBuf)>,
}

impl Recordings {
    pub fn begin(&mut self, dir: &Path, now: DateTime<Local>) -> io::Result<u32> {
        std::fs::create_dir_all(dir)?;
        let p = unique_path(dir, &stem(now), "webm");
        let f = File::create(&p)?;
        self.next_id += 1;
        self.open.insert(self.next_id, (f, p));
        Ok(self.next_id)
    }

    pub fn append(&mut self, id: u32, chunk: &[u8]) -> io::Result<()> {
        let (f, _) = self.open.get_mut(&id).ok_or_else(|| io::Error::new(io::ErrorKind::NotFound, "no such recording"))?;
        f.write_all(chunk)
    }

    pub fn end(&mut self, id: u32) -> io::Result<PathBuf> {
        let (mut f, p) = self.open.remove(&id).ok_or_else(|| io::Error::new(io::ErrorKind::NotFound, "no such recording"))?;
        f.flush()?;
        Ok(p)
    }

    /// Closes every open recording (session ended or window closed before the page could finish).
    pub fn end_all(&mut self) -> Vec<PathBuf> {
        let ids: Vec<u32> = self.open.keys().copied().collect();
        ids.into_iter().filter_map(|id| self.end(id).ok()).collect()
    }
}

#[cfg(test)]
mod tests {
    use super::*;
    use chrono::TimeZone;

    fn now() -> chrono::DateTime<chrono::Local> {
        chrono::Local.with_ymd_and_hms(2026, 12, 17, 15, 4, 5).unwrap()
    }

    #[test]
    fn screenshot_name_format_and_folder_created() {
        let dir = tempfile::tempdir().unwrap();
        let base = dir.path().join("Pictures").join("PhoneMirror");
        let p = save_screenshot(&base, now(), b"png").unwrap();
        assert_eq!(p, base.join("PhoneMirror_2026-12-17_15-04-05.png"));
        assert_eq!(std::fs::read(&p).unwrap(), b"png");
    }

    #[test]
    fn two_screenshots_same_second_get_suffix() {
        let dir = tempfile::tempdir().unwrap();
        save_screenshot(dir.path(), now(), b"a").unwrap();
        let p = save_screenshot(dir.path(), now(), b"b").unwrap();
        assert_eq!(p.file_name().unwrap(), "PhoneMirror_2026-12-17_15-04-05_2.png");
    }

    #[test]
    fn recording_chunks_append_in_order() {
        let dir = tempfile::tempdir().unwrap();
        let mut r = Recordings::default();
        let id = r.begin(dir.path(), now()).unwrap();
        r.append(id, b"ab").unwrap();
        r.append(id, b"cd").unwrap();
        let p = r.end(id).unwrap();
        assert_eq!(p.file_name().unwrap(), "PhoneMirror_2026-12-17_15-04-05.webm");
        assert_eq!(std::fs::read(&p).unwrap(), b"abcd");
        assert!(r.append(id, b"x").is_err());
    }

    #[test]
    fn end_all_finalizes_open_recordings() {
        let dir = tempfile::tempdir().unwrap();
        let mut r = Recordings::default();
        let id = r.begin(dir.path(), now()).unwrap();
        r.append(id, b"ab").unwrap();
        let done = r.end_all();
        assert_eq!(done.len(), 1);
        assert_eq!(std::fs::read(&done[0]).unwrap(), b"ab");
    }
}
