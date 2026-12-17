//! TCP listener and session state machine, see protocol/PROTOCOL.md "Session rules".
use crate::pairing::TrustStore;
use crate::protocol::{
    encode, read_frame, Control, Frame, FrameType, Hello, HelloAck, VideoFormat, PROTOCOL_VERSION,
};
use std::future::Future;
use std::sync::{Arc, Mutex};
use std::time::Duration;
use tokio::io::AsyncWriteExt;
use tokio::net::{TcpListener, TcpStream};
use tokio::sync::mpsc;

#[derive(Debug, Clone, PartialEq)]
pub enum EndReason {
    Stopped,
    Timeout,
    Error(String),
}

/// Receives session events. Production impl drives the mirror window; tests use a fake.
pub trait SessionSink: Send + Sync + 'static {
    /// First VIDEO_FORMAT of a session (the frame itself is also passed to `on_frame`).
    fn on_start(&self, fmt: VideoFormat);
    fn on_frame(&self, f: Frame);
    fn on_end(&self, reason: EndReason);
    fn ask_pairing(&self, name: &str) -> impl Future<Output = bool> + Send;
}

#[derive(Debug, Clone, Copy)]
pub struct ServerConfig {
    pub hello_timeout: Duration,
    pub idle_timeout: Duration,
    /// The PC pings the phone so the phone notices a silently vanished PC (half-open TCP).
    pub ping_interval: Duration,
}

impl Default for ServerConfig {
    fn default() -> Self {
        ServerConfig {
            hello_timeout: Duration::from_secs(3),
            idle_timeout: Duration::from_secs(5),
            ping_interval: Duration::from_secs(1),
        }
    }
}

#[derive(Default)]
struct Shared {
    /// Some(..) while a session is being paired or is running.
    active: Option<Option<mpsc::UnboundedSender<Frame>>>,
}

/// Cloneable handle to talk to the active phone.
#[derive(Clone)]
pub struct ServerHandle {
    shared: Arc<Mutex<Shared>>,
}

impl ServerHandle {
    /// Sends a CONTROL frame to the active phone. Returns false if no session is running.
    pub fn send_control(&self, c: Control) -> bool {
        let g = self.shared.lock().unwrap();
        match &g.active {
            Some(Some(tx)) => tx.send(Frame::json(FrameType::Control, &c)).is_ok(),
            _ => false,
        }
    }
}

pub fn spawn<S: SessionSink>(listener: TcpListener, sink: Arc<S>, trust: TrustStore, cfg: ServerConfig) -> ServerHandle {
    let shared = Arc::new(Mutex::new(Shared::default()));
    let trust = Arc::new(Mutex::new(trust));
    let handle = ServerHandle { shared: shared.clone() };
    tokio::spawn(async move {
        loop {
            let Ok((stream, _)) = listener.accept().await else { continue };
            let _ = stream.set_nodelay(true);
            tokio::spawn(handle_conn(stream, sink.clone(), trust.clone(), shared.clone(), cfg));
        }
    });
    handle
}

async fn ack(stream: &mut TcpStream, accepted: bool, reason: Option<&str>) -> std::io::Result<()> {
    let a = HelloAck { accepted, reason: reason.map(str::to_string) };
    stream.write_all(&encode(&Frame::json(FrameType::HelloAck, &a))).await
}

async fn handle_conn<S: SessionSink>(
    mut stream: TcpStream,
    sink: Arc<S>,
    trust: Arc<Mutex<TrustStore>>,
    shared: Arc<Mutex<Shared>>,
    cfg: ServerConfig,
) {
    let hello: Hello = match tokio::time::timeout(cfg.hello_timeout, read_frame(&mut stream)).await {
        Ok(Ok(f)) if f.ty == FrameType::Hello => match f.parse() {
            Ok(h) => h,
            Err(_) => return,
        },
        _ => return,
    };
    if hello.v != PROTOCOL_VERSION {
        let _ = ack(&mut stream, false, Some("version")).await;
        return;
    }
    let busy = {
        let mut g = shared.lock().unwrap();
        let busy = g.active.is_some();
        if !busy {
            g.active = Some(None); // claimed while pairing
        }
        busy
    };
    if busy {
        let _ = ack(&mut stream, false, Some("busy")).await;
        return;
    }
    let release = || shared.lock().unwrap().active = None;

    let trusted = trust.lock().unwrap().is_trusted(&hello.device_id);
    if !trusted {
        if !sink.ask_pairing(&hello.device_name).await {
            let _ = ack(&mut stream, false, Some("denied")).await;
            release();
            return;
        }
        let _ = trust.lock().unwrap().trust(&hello.device_id, &hello.device_name);
    }
    if ack(&mut stream, true, None).await.is_err() {
        release();
        return;
    }

    let (tx, mut rx) = mpsc::unbounded_channel::<Frame>();
    shared.lock().unwrap().active = Some(Some(tx.clone()));
    let ping_task = tokio::spawn(async move {
        loop {
            tokio::time::sleep(cfg.ping_interval).await;
            if tx.send(Frame::json(FrameType::Control, &Control::cmd("ping"))).is_err() {
                break;
            }
        }
    });
    let (mut reader, mut writer) = stream.into_split();
    let writer_task = tokio::spawn(async move {
        while let Some(f) = rx.recv().await {
            if writer.write_all(&encode(&f)).await.is_err() {
                break;
            }
        }
    });

    let mut started = false;
    let reason = loop {
        match tokio::time::timeout(cfg.idle_timeout, read_frame(&mut reader)).await {
            Err(_) => break EndReason::Timeout,
            Ok(Err(crate::protocol::ProtocolError::Eof)) => break EndReason::Stopped,
            Ok(Err(e)) => break EndReason::Error(e.to_string()),
            Ok(Ok(f)) => {
                if f.ty == FrameType::Control {
                    if let Ok(c) = f.parse::<Control>() {
                        if c.cmd == "stop" {
                            break EndReason::Stopped;
                        }
                    }
                }
                if f.ty == FrameType::VideoFormat && !started {
                    if let Ok(fmt) = f.parse::<VideoFormat>() {
                        started = true;
                        sink.on_start(fmt);
                    }
                }
                sink.on_frame(f);
            }
        }
    };
    ping_task.abort();
    writer_task.abort();
    // report the end before a new session can be accepted, so sinks never see them interleaved
    sink.on_end(reason);
    release();
}

#[cfg(test)]
mod tests {
    use super::*;
    use crate::protocol::{encode, read_frame, Frame, FrameType, Hello, HelloAck};
    use std::sync::Mutex as StdMutex;
    use tokio::io::AsyncWriteExt;
    use tokio::net::TcpStream;

    #[derive(Debug, Clone, PartialEq)]
    enum Ev { Start(u32, u32), Frame(FrameType), End(EndReason), Asked(String) }

    struct Fake { events: StdMutex<Vec<Ev>>, allow: bool }
    impl Fake {
        fn new(allow: bool) -> Arc<Fake> { Arc::new(Fake { events: StdMutex::new(vec![]), allow }) }
        fn events(&self) -> Vec<Ev> { self.events.lock().unwrap().clone() }
    }
    impl SessionSink for Fake {
        fn on_start(&self, fmt: VideoFormat) { self.events.lock().unwrap().push(Ev::Start(fmt.width, fmt.height)); }
        fn on_frame(&self, f: Frame) { self.events.lock().unwrap().push(Ev::Frame(f.ty)); }
        fn on_end(&self, r: EndReason) { self.events.lock().unwrap().push(Ev::End(r)); }
        fn ask_pairing(&self, name: &str) -> impl std::future::Future<Output = bool> + Send {
            self.events.lock().unwrap().push(Ev::Asked(name.to_string()));
            let allow = self.allow;
            async move { allow }
        }
    }

    struct Env { addr: std::net::SocketAddr, handle: ServerHandle, _dir: tempfile::TempDir }

    async fn start(sink: Arc<Fake>, trusted: &[&str]) -> Env {
        let dir = tempfile::tempdir().unwrap();
        let mut store = TrustStore::load(&dir.path().join("t.json"));
        for id in trusted { store.trust(id, "x").unwrap(); }
        let listener = tokio::net::TcpListener::bind("127.0.0.1:0").await.unwrap();
        let addr = listener.local_addr().unwrap();
        let cfg = ServerConfig {
            hello_timeout: Duration::from_millis(500),
            idle_timeout: Duration::from_millis(400),
            ping_interval: Duration::from_millis(100),
        };
        let handle = spawn(listener, sink, store, cfg);
        Env { addr, handle, _dir: dir }
    }

    async fn hello(addr: std::net::SocketAddr, id: &str, v: u32) -> (TcpStream, HelloAck) {
        let mut s = TcpStream::connect(addr).await.unwrap();
        let h = Hello { v, device_id: id.into(), device_name: "Galaxy".into() };
        s.write_all(&encode(&Frame::json(FrameType::Hello, &h))).await.unwrap();
        let ack: HelloAck = read_frame(&mut s).await.unwrap().parse().unwrap();
        (s, ack)
    }

    async fn send(s: &mut TcpStream, f: Frame) { s.write_all(&encode(&f)).await.unwrap(); }

    fn video_format() -> Frame { Frame::json(FrameType::VideoFormat, &VideoFormat { width: 576, height: 1248 }) }

    async fn settle() { tokio::time::sleep(Duration::from_millis(80)).await; }

    #[tokio::test]
    async fn trusted_phone_gets_accepted() {
        let sink = Fake::new(false);
        let env = start(sink.clone(), &["p1"]).await;
        let (mut s, ack) = hello(env.addr, "p1", 1).await;
        assert_eq!(ack, HelloAck { accepted: true, reason: None });
        send(&mut s, video_format()).await;
        settle().await;
        assert_eq!(sink.events(), vec![Ev::Start(576, 1248), Ev::Frame(FrameType::VideoFormat)]);
    }

    #[tokio::test]
    async fn untrusted_phone_denied_when_user_says_no() {
        let sink = Fake::new(false);
        let env = start(sink.clone(), &[]).await;
        let (_s, ack) = hello(env.addr, "p1", 1).await;
        assert_eq!(ack, HelloAck { accepted: false, reason: Some("denied".into()) });
        assert_eq!(sink.events(), vec![Ev::Asked("Galaxy".into())]);
    }

    #[tokio::test]
    async fn untrusted_phone_trusted_after_yes() {
        let sink = Fake::new(true);
        let env = start(sink.clone(), &[]).await;
        let (s, ack) = hello(env.addr, "p1", 1).await;
        assert!(ack.accepted);
        drop(s);
        settle().await;
        let (_s, ack2) = hello(env.addr, "p1", 1).await;
        assert!(ack2.accepted);
        let asked = sink.events().iter().filter(|e| matches!(e, Ev::Asked(_))).count();
        assert_eq!(asked, 1);
    }

    #[tokio::test]
    async fn wrong_version_rejected() {
        let env = start(Fake::new(true), &["p1"]).await;
        let (_s, ack) = hello(env.addr, "p1", 2).await;
        assert_eq!(ack, HelloAck { accepted: false, reason: Some("version".into()) });
    }

    #[tokio::test]
    async fn second_connection_rejected_busy() {
        let sink = Fake::new(true);
        let env = start(sink.clone(), &["p1", "p2"]).await;
        let (mut s1, _) = hello(env.addr, "p1", 1).await;
        send(&mut s1, video_format()).await;
        let (_s2, ack2) = hello(env.addr, "p2", 1).await;
        assert_eq!(ack2, HelloAck { accepted: false, reason: Some("busy".into()) });
        send(&mut s1, Frame { ty: FrameType::AudioFrame, flags: 0, pts_us: 1, payload: vec![0; 1920].into() }).await;
        settle().await;
        let ev = sink.events();
        assert_eq!(ev.last(), Some(&Ev::Frame(FrameType::AudioFrame)));
        assert!(!ev.iter().any(|e| matches!(e, Ev::End(_))));
    }

    #[tokio::test]
    async fn session_times_out_without_frames() {
        let sink = Fake::new(true);
        let env = start(sink.clone(), &["p1"]).await;
        let (_s, _) = hello(env.addr, "p1", 1).await;
        tokio::time::sleep(Duration::from_millis(400 + 500)).await;
        assert_eq!(sink.events().last(), Some(&Ev::End(EndReason::Timeout)));
    }

    #[tokio::test]
    async fn stop_control_ends_session() {
        let sink = Fake::new(true);
        let env = start(sink.clone(), &["p1"]).await;
        let (mut s, _) = hello(env.addr, "p1", 1).await;
        send(&mut s, Frame::json(FrameType::Control, &Control::cmd("stop"))).await;
        settle().await;
        assert_eq!(sink.events().last(), Some(&Ev::End(EndReason::Stopped)));
        // a new session is possible afterwards
        let (_s2, ack) = hello(env.addr, "p1", 1).await;
        assert!(ack.accepted);
    }

    #[tokio::test]
    async fn send_control_reaches_phone() {
        let env = start(Fake::new(true), &["p1"]).await;
        let (mut s, _) = hello(env.addr, "p1", 1).await;
        settle().await;
        assert!(env.handle.send_control(Control::cmd("requestKeyframe")));
        let f = read_frame(&mut s).await.unwrap();
        assert_eq!(f.ty, FrameType::Control);
        assert_eq!(f.parse::<Control>().unwrap(), Control::cmd("requestKeyframe"));
    }

    #[tokio::test]
    async fn pc_pings_phone_while_session_runs() {
        let env = start(Fake::new(true), &["p1"]).await;
        let (mut s, _) = hello(env.addr, "p1", 1).await;
        let f = tokio::time::timeout(Duration::from_millis(500), read_frame(&mut s)).await.unwrap().unwrap();
        assert_eq!(f.parse::<Control>().unwrap(), Control::cmd("ping"));
    }

    #[tokio::test]
    async fn session_end_is_reported_before_next_session_starts() {
        let sink = Fake::new(true);
        let env = start(sink.clone(), &["p1"]).await;
        let (mut s, _) = hello(env.addr, "p1", 1).await;
        send(&mut s, video_format()).await;
        send(&mut s, Frame::json(FrameType::Control, &Control::cmd("stop"))).await;
        let (mut s2, ack) = hello(env.addr, "p1", 1).await;
        assert!(ack.accepted);
        send(&mut s2, video_format()).await;
        settle().await;
        let ev: Vec<Ev> = sink.events().into_iter().filter(|e| !matches!(e, Ev::Frame(_))).collect();
        assert_eq!(ev, vec![Ev::Start(576, 1248), Ev::End(EndReason::Stopped), Ev::Start(576, 1248)]);
    }
}
