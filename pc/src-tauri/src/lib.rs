pub mod mirror_window;
pub mod protocol;

use std::sync::atomic::{AtomicBool, Ordering};
use tauri::{
    menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem},
    tray::TrayIconBuilder,
    Manager, RunEvent,
};
use tauri_plugin_autostart::{MacosLauncher, ManagerExt};

static QUIT: AtomicBool = AtomicBool::new(false);

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_autostart::init(MacosLauncher::LaunchAgent, None))
        .plugin(tauri_plugin_opener::init())
        .setup(|app| {
            let handle = app.handle();
            let status = MenuItem::with_id(handle, "status", "Phone Mirror – bereit", false, None::<&str>)?;
            let autostart_on = handle.autolaunch().is_enabled().unwrap_or(false);
            let autostart = CheckMenuItem::with_id(handle, "autostart", "Mit Windows starten", true, autostart_on, None::<&str>)?;
            let folder = MenuItem::with_id(handle, "folder", "Ordner öffnen", true, None::<&str>)?;
            let test = MenuItem::with_id(handle, "test", "Test-Fenster", true, None::<&str>)?;
            let quit = MenuItem::with_id(handle, "quit", "Beenden", true, None::<&str>)?;
            let sep = PredefinedMenuItem::separator(handle)?;
            let menu = Menu::with_items(handle, &[&status, &sep, &autostart, &folder, &test, &sep, &quit])?;
            let autostart_item = autostart.clone();
            TrayIconBuilder::with_id("main")
                .icon(app.default_window_icon().unwrap().clone())
                .tooltip("Phone Mirror")
                .menu(&menu)
                .show_menu_on_left_click(true)
                .on_menu_event(move |app, ev| match ev.id().as_ref() {
                    "autostart" => {
                        let al = app.autolaunch();
                        let on = al.is_enabled().unwrap_or(false);
                        let _ = if on { al.disable() } else { al.enable() };
                        let _ = autostart_item.set_checked(al.is_enabled().unwrap_or(false));
                    }
                    "folder" => {
                        if let Ok(dir) = app.path().picture_dir() {
                            let dir = dir.join("PhoneMirror");
                            let _ = std::fs::create_dir_all(&dir);
                            let _ = tauri_plugin_opener::open_path(dir, None::<&str>);
                        }
                    }
                    "test" => {
                        let _ = mirror_window::open(app, 1080, 2400);
                    }
                    "quit" => {
                        QUIT.store(true, Ordering::SeqCst);
                        app.exit(0);
                    }
                    _ => {}
                })
                .build(app)?;
            Ok(())
        })
        .build(tauri::generate_context!())
        .expect("error while building tauri application")
        .run(|_app, ev| {
            if let RunEvent::ExitRequested { api, code, .. } = ev {
                if code.is_none() && !QUIT.load(Ordering::SeqCst) {
                    api.prevent_exit();
                }
            }
        });
}
