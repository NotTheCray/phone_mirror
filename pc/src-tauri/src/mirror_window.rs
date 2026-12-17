//! Creates the mirror window on demand and destroys it completely when the stream ends,
//! so no WebView2 process exists while idle.
use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

pub const LABEL: &str = "mirror";

/// Window size for a phone picture of `width` x `height`: 45 % of the work-area height,
/// width from the aspect ratio. Returns logical pixels.
pub fn initial_size(work_area_h: f64, width: u32, height: u32) -> (f64, f64) {
    let h = (work_area_h * 0.45).round();
    let w = (h * width as f64 / height.max(1) as f64).round();
    (w, h)
}

pub fn open(app: &AppHandle, width: u32, height: u32) -> tauri::Result<WebviewWindow> {
    if let Some(w) = app.get_webview_window(LABEL) {
        return Ok(w);
    }
    let work_h = app
        .primary_monitor()?
        .map(|m| m.work_area().size.height as f64 / m.scale_factor())
        .unwrap_or(1000.0);
    let (w, h) = initial_size(work_h, width, height);
    let win = WebviewWindowBuilder::new(app, LABEL, WebviewUrl::App("mirror.html".into()))
        .title("Phone Mirror")
        .inner_size(w, h)
        .min_inner_size(160.0, 160.0)
        .visible(false)
        .focused(false)
        .always_on_top(true)
        .additional_browser_args("--autoplay-policy=no-user-gesture-required --disable-features=msWebOOUI,msPdfOOUI,msSmartScreenProtection")
        .build()?;
    show_without_activation(&win);
    Ok(win)
}

pub fn close(app: &AppHandle) {
    if let Some(w) = app.get_webview_window(LABEL) {
        let _ = w.destroy();
    }
    trim_memory();
}

/// Hands unused pages back to Windows so idle RAM drops right after a session.
#[cfg(windows)]
fn trim_memory() {
    use windows_sys::Win32::System::{ProcessStatus::K32EmptyWorkingSet, Threading::GetCurrentProcess};
    std::thread::spawn(|| {
        std::thread::sleep(std::time::Duration::from_secs(3));
        unsafe { K32EmptyWorkingSet(GetCurrentProcess()) };
    });
}

#[cfg(not(windows))]
fn trim_memory() {}

#[cfg(windows)]
fn show_without_activation(win: &WebviewWindow) {
    use windows_sys::Win32::UI::WindowsAndMessaging::{
        SetWindowPos, HWND_TOPMOST, SWP_NOACTIVATE, SWP_NOMOVE, SWP_NOSIZE, SWP_SHOWWINDOW,
    };
    if let Ok(hwnd) = win.hwnd() {
        unsafe {
            SetWindowPos(
                hwnd.0 as _,
                HWND_TOPMOST,
                0, 0, 0, 0,
                SWP_NOACTIVATE | SWP_NOMOVE | SWP_NOSIZE | SWP_SHOWWINDOW,
            );
        }
    }
}

#[cfg(not(windows))]
fn show_without_activation(win: &WebviewWindow) {
    let _ = win.show();
}

#[cfg(test)]
mod tests {
    use super::*;
    #[test]
    fn initial_size_keeps_portrait_aspect() {
        assert_eq!(initial_size(1000.0, 1080, 2400), (203.0, 450.0));
    }
}
