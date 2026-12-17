//! Production SessionSink: opens/closes the mirror window and asks the user about new phones.
use crate::mirror_window;
use crate::protocol::{Frame, VideoFormat};
use crate::server::{EndReason, SessionSink};
use crate::stream::{to_window_bytes, PreAttachBuffer};
use tauri::ipc::{Channel, InvokeResponseBody};
use std::future::Future;
use std::sync::Mutex;
use std::time::Duration;
use tauri::{AppHandle, Emitter, Manager, WebviewUrl, WebviewWindowBuilder};
use tokio::sync::oneshot;

pub const PAIRING_LABEL: &str = "pairing";

#[derive(Default)]
struct Forward {
    channel: Option<Channel<InvokeResponseBody>>,
    buffer: PreAttachBuffer,
}

pub struct AppSink {
    app: AppHandle,
    pairing: Mutex<Option<(String, oneshot::Sender<bool>)>>,
    forward: Mutex<Forward>,
}

impl AppSink {
    pub fn new(app: AppHandle) -> AppSink {
        AppSink { app, pairing: Mutex::new(None), forward: Mutex::new(Forward::default()) }
    }

    /// Name of the phone currently asking to pair (for the pairing window).
    pub fn pairing_name(&self) -> Option<String> {
        self.pairing.lock().unwrap().as_ref().map(|(n, _)| n.clone())
    }

    /// Called by the mirror window once it is ready; replays buffered frames.
    pub fn attach(&self, channel: Channel<InvokeResponseBody>) {
        let mut fw = self.forward.lock().unwrap();
        for f in fw.buffer.take() {
            let _ = channel.send(InvokeResponseBody::Raw(to_window_bytes(&f)));
        }
        fw.channel = Some(channel);
    }

    pub fn answer_pairing(&self, allow: bool) {
        if let Some((_, tx)) = self.pairing.lock().unwrap().take() {
            let _ = tx.send(allow);
        }
        if let Some(w) = self.app.get_webview_window(PAIRING_LABEL) {
            let _ = w.destroy();
        }
    }
}

impl SessionSink for AppSink {
    fn on_start(&self, fmt: VideoFormat) {
        let _ = mirror_window::open(&self.app, fmt.width, fmt.height);
    }

    fn on_frame(&self, f: Frame) {
        let mut fw = self.forward.lock().unwrap();
        match &fw.channel {
            Some(ch) => {
                if ch.send(InvokeResponseBody::Raw(to_window_bytes(&f))).is_err() {
                    fw.channel = None;
                }
            }
            None => fw.buffer.push(f),
        }
    }

    fn on_end(&self, _reason: EndReason) {
        *self.forward.lock().unwrap() = Forward::default();
        // let the window finish a running recording, then close it and any file left open
        let _ = self.app.emit_to(mirror_window::LABEL, "session-end", ());
        let app = self.app.clone();
        tauri::async_runtime::spawn(async move {
            tokio::time::sleep(Duration::from_millis(1500)).await;
            mirror_window::close(&app);
            if let Some(recs) = app.try_state::<Mutex<crate::files::Recordings>>() {
                recs.lock().unwrap().end_all();
            }
        });
    }

    fn ask_pairing(&self, name: &str) -> impl Future<Output = bool> + Send {
        let (tx, rx) = oneshot::channel();
        *self.pairing.lock().unwrap() = Some((name.to_string(), tx));
        let built = WebviewWindowBuilder::new(&self.app, PAIRING_LABEL, WebviewUrl::App("pairing.html".into()))
            .title("Phone Mirror – Neues Handy")
            .inner_size(380.0, 170.0)
            .resizable(false)
            .always_on_top(true)
            .focused(false)
            .center()
            .build();
        let app = self.app.clone();
        async move {
            if built.is_err() {
                return false;
            }
            let allow = matches!(tokio::time::timeout(Duration::from_secs(30), rx).await, Ok(Ok(true)));
            if let Some(w) = app.get_webview_window(PAIRING_LABEL) {
                let _ = w.destroy();
            }
            allow
        }
    }
}
