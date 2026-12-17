//! Creates the mirror window on demand and destroys it completely when the stream ends,
//! so no WebView2 process exists while idle.
use tauri::{AppHandle, Manager, WebviewUrl, WebviewWindow, WebviewWindowBuilder};

pub const LABEL: &str = "mirror";

/// Height of the window's title bar in logical pixels.
const TITLE_BAR: f64 = 32.0;

/// Window size for a phone picture of `width` x `height`: as tall as the work area (taskbar to
/// top edge, minus the title bar), width from the aspect ratio, never wider than 90 % of the
/// work area. Returns logical pixels.
pub fn initial_size(work_w: f64, work_h: f64, width: u32, height: u32) -> (f64, f64) {
    let aspect = width as f64 / height.max(1) as f64;
    let mut h = work_h - TITLE_BAR;
    let mut w = h * aspect;
    if w > work_w * 0.9 {
        w = work_w * 0.9;
        h = w / aspect;
    }
    (w.round(), h.round())
}

pub fn open(app: &AppHandle, width: u32, height: u32) -> tauri::Result<WebviewWindow> {
    if let Some(w) = app.get_webview_window(LABEL) {
        return Ok(w);
    }
    // work area in logical pixels: (x, y, w, h)
    let (wx, wy, ww, wh) = app
        .primary_monitor()?
        .map(|m| {
            let s = m.scale_factor();
            let a = m.work_area();
            (a.position.x as f64 / s, a.position.y as f64 / s, a.size.width as f64 / s, a.size.height as f64 / s)
        })
        .unwrap_or((0.0, 0.0, 1920.0, 1040.0));
    let (w, h) = initial_size(ww, wh, width, height);
    // right edge of the screen, top of the work area
    let x = (wx + ww - w - 16.0).max(wx);
    let win = WebviewWindowBuilder::new(app, LABEL, WebviewUrl::App("mirror.html".into()))
        .title("Phone Mirror")
        .inner_size(w, h)
        .position(x, wy)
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
    fn portrait_fills_work_area_height() {
        // 1920x1040 work area, 32 px title bar → picture is 1008 tall
        assert_eq!(initial_size(1920.0, 1040.0, 1080, 2340), (465.0, 1008.0));
    }

    #[test]
    fn landscape_is_capped_by_work_area_width() {
        // full height would be 2328 wide; capped at 90 % of 1920
        assert_eq!(initial_size(1920.0, 1040.0, 2340, 1080), (1728.0, 798.0));
    }
}
