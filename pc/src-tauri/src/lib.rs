pub mod mirror_window;
pub mod protocol;
pub mod pairing;
pub mod discovery;
pub mod server;
pub mod app_sink;
pub mod stream;

use std::sync::atomic::{AtomicBool, Ordering};
use tauri::{
    menu::{CheckMenuItem, Menu, MenuItem, PredefinedMenuItem},
    tray::TrayIconBuilder,
    Manager, RunEvent,
};
use tauri_plugin_autostart::{MacosLauncher, ManagerExt};

static QUIT: AtomicBool = AtomicBool::new(false);

pub struct ServerState(pub std::sync::Mutex<Option<server::ServerHandle>>);

#[tauri::command]
fn pairing_info(sink: tauri::State<'_, std::sync::Arc<app_sink::AppSink>>) -> Option<String> {
    sink.pairing_name()
}

#[tauri::command]
fn pairing_answer(allow: bool, sink: tauri::State<'_, std::sync::Arc<app_sink::AppSink>>) {
    sink.answer_pairing(allow);
}

#[tauri::command]
fn attach_stream(
    channel: tauri::ipc::Channel<tauri::ipc::InvokeResponseBody>,
    sink: tauri::State<'_, std::sync::Arc<app_sink::AppSink>>,
) {
    sink.attach(channel);
}

#[tauri::command]
fn send_control(control: protocol::Control, server: tauri::State<'_, ServerState>) -> bool {
    server.0.lock().unwrap().as_ref().is_some_and(|h| h.send_control(control))
}

/// Stable id of this PC, persisted next to trusted.json.
fn pc_id(dir: &std::path::Path) -> String {
    let path = dir.join("pc.json");
    if let Some(id) = std::fs::read(&path)
        .ok()
        .and_then(|b| serde_json::from_slice::<serde_json::Value>(&b).ok())
        .and_then(|v| v["id"].as_str().map(str::to_string))
    {
        return id;
    }
    let id = uuid::Uuid::new_v4().to_string();
    let _ = std::fs::create_dir_all(dir);
    let _ = std::fs::write(&path, serde_json::json!({ "id": id }).to_string());
    id
}

fn start_network(app: &tauri::AppHandle) -> Result<(), Box<dyn std::error::Error>> {
    let dir = app.path().data_dir()?.join("PhoneMirror");
    let id = pc_id(&dir);
    let name = std::env::var("COMPUTERNAME").unwrap_or_else(|_| "PC".into());
    let sink = std::sync::Arc::new(app_sink::AppSink::new(app.clone()));
    app.manage(sink.clone());
    app.manage(ServerState(std::sync::Mutex::new(None)));
    let discovery = discovery::start(protocol::PORT, &id, &name)?;
    app.manage(std::sync::Mutex::new(Some(discovery)));
    let app2 = app.clone();
    tauri::async_runtime::spawn(async move {
        match tokio::net::TcpListener::bind(("0.0.0.0", protocol::PORT)).await {
            Ok(listener) => {
                let trust = pairing::TrustStore::load(&dir.join("trusted.json"));
                let handle = server::spawn(listener, sink, trust, server::ServerConfig::default());
                *app2.state::<ServerState>().0.lock().unwrap() = Some(handle);
            }
            Err(e) => eprintln!("phone-mirror: cannot listen on port {}: {e}", protocol::PORT),
        }
    });
    Ok(())
}

#[cfg_attr(mobile, tauri::mobile_entry_point)]
pub fn run() {
    tauri::Builder::default()
        .plugin(tauri_plugin_autostart::init(MacosLauncher::LaunchAgent, None))
        .plugin(tauri_plugin_opener::init())
        .invoke_handler(tauri::generate_handler![pairing_info, pairing_answer, attach_stream, send_control])
        .setup(|app| {
            let handle = app.handle();
            start_network(handle)?;
            let status = MenuItem::with_id(handle, "status", "Phone Mirror – bereit", false, None::<&str>)?;
            let autostart_on = handle.autolaunch().is_enabled().unwrap_or(false);
            let autostart = CheckMenuItem::with_id(handle, "autostart", "Mit Windows starten", true, autostart_on, None::<&str>)?;
            let folder = MenuItem::with_id(handle, "folder", "Ordner öffnen", true, None::<&str>)?;
            let quit = MenuItem::with_id(handle, "quit", "Beenden", true, None::<&str>)?;
            let sep = PredefinedMenuItem::separator(handle)?;
            let menu = Menu::with_items(handle, &[&status, &sep, &autostart, &folder, &sep, &quit])?;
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
