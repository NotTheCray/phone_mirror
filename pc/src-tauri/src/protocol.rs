//! Wire format, see protocol/PROTOCOL.md.
use bytes::Bytes;
use serde::{Deserialize, Serialize};
use tokio::io::{AsyncRead, AsyncReadExt};

pub const HEADER_LEN: usize = 14;
pub const MAX_PAYLOAD: u32 = 8 * 1024 * 1024;
pub const PROTOCOL_VERSION: u32 = 1;
pub const PORT: u16 = 27183;
pub const FLAG_KEYFRAME: u8 = 0x01;

#[derive(Debug, Clone, Copy, PartialEq, Eq)]
#[repr(u8)]
pub enum FrameType {
    Hello = 0x01,
    HelloAck = 0x02,
    VideoFormat = 0x10,
    VideoConfig = 0x11,
    VideoFrame = 0x12,
    AudioFormat = 0x20,
    AudioFrame = 0x21,
    Control = 0x30,
}

impl TryFrom<u8> for FrameType {
    type Error = ProtocolError;
    fn try_from(v: u8) -> Result<Self, ProtocolError> {
        use FrameType::*;
        Ok(match v {
            0x01 => Hello,
            0x02 => HelloAck,
            0x10 => VideoFormat,
            0x11 => VideoConfig,
            0x12 => VideoFrame,
            0x20 => AudioFormat,
            0x21 => AudioFrame,
            0x30 => Control,
            other => return Err(ProtocolError::UnknownType(other)),
        })
    }
}

#[derive(Debug, Clone, PartialEq, Eq)]
pub struct Frame {
    pub ty: FrameType,
    pub flags: u8,
    pub pts_us: i64,
    pub payload: Bytes,
}

impl Frame {
    pub fn json<T: Serialize>(ty: FrameType, value: &T) -> Frame {
        Frame { ty, flags: 0, pts_us: 0, payload: Bytes::from(serde_json::to_vec(value).expect("serializable")) }
    }
    pub fn parse<T: for<'a> Deserialize<'a>>(&self) -> Result<T, ProtocolError> {
        serde_json::from_slice(&self.payload).map_err(|e| ProtocolError::BadJson(e.to_string()))
    }
    pub fn is_keyframe(&self) -> bool {
        self.flags & FLAG_KEYFRAME != 0
    }
}

#[derive(Debug, thiserror::Error)]
pub enum ProtocolError {
    #[error("connection closed")]
    Eof,
    #[error("payload too large: {0}")]
    TooLarge(u32),
    #[error("unknown frame type 0x{0:02x}")]
    UnknownType(u8),
    #[error("bad json: {0}")]
    BadJson(String),
    #[error("io: {0}")]
    Io(#[from] std::io::Error),
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct Hello {
    pub v: u32,
    pub device_id: String,
    pub device_name: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct HelloAck {
    pub accepted: bool,
    pub reason: Option<String>,
}

#[derive(Debug, Clone, Copy, PartialEq, Serialize, Deserialize)]
pub struct VideoFormat {
    pub width: u32,
    pub height: u32,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
#[serde(rename_all = "camelCase")]
pub struct AudioFormat {
    pub sample_rate: u32,
    pub channels: u32,
    pub encoding: String,
}

#[derive(Debug, Clone, PartialEq, Serialize, Deserialize)]
pub struct Control {
    pub cmd: String,
    #[serde(skip_serializing_if = "Option::is_none", default)]
    pub preset: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none", default)]
    pub mode: Option<String>,
    #[serde(skip_serializing_if = "Option::is_none", default)]
    pub visible: Option<bool>,
}

impl Control {
    pub fn cmd(cmd: &str) -> Control {
        Control { cmd: cmd.into(), preset: None, mode: None, visible: None }
    }
}

pub fn encode(f: &Frame) -> Vec<u8> {
    let mut out = Vec::with_capacity(HEADER_LEN + f.payload.len());
    out.push(f.ty as u8);
    out.push(f.flags);
    out.extend_from_slice(&f.pts_us.to_be_bytes());
    out.extend_from_slice(&(f.payload.len() as u32).to_be_bytes());
    out.extend_from_slice(&f.payload);
    out
}

pub async fn read_frame<R: AsyncRead + Unpin>(r: &mut R) -> Result<Frame, ProtocolError> {
    let mut h = [0u8; HEADER_LEN];
    r.read_exact(&mut h).await.map_err(eof)?;
    let ty = FrameType::try_from(h[0])?;
    let flags = h[1];
    let pts_us = i64::from_be_bytes(h[2..10].try_into().unwrap());
    let len = u32::from_be_bytes(h[10..14].try_into().unwrap());
    if len > MAX_PAYLOAD {
        return Err(ProtocolError::TooLarge(len));
    }
    let mut payload = vec![0u8; len as usize];
    r.read_exact(&mut payload).await.map_err(eof)?;
    Ok(Frame { ty, flags, pts_us, payload: Bytes::from(payload) })
}

fn eof(e: std::io::Error) -> ProtocolError {
    if e.kind() == std::io::ErrorKind::UnexpectedEof { ProtocolError::Eof } else { ProtocolError::Io(e) }
}

#[cfg(test)]
mod tests {
    use super::*;

    fn frame(ty: FrameType, flags: u8, pts: i64, payload: &[u8]) -> Frame {
        Frame { ty, flags, pts_us: pts, payload: Bytes::copy_from_slice(payload) }
    }

    fn hello_frame() -> Frame {
        let hello = Hello { v: 1, device_id: "00000000-0000-0000-0000-000000000001".into(), device_name: "Test".into() };
        frame(FrameType::Hello, 0, 0, &serde_json::to_vec(&hello).unwrap())
    }

    #[tokio::test]
    async fn roundtrip_all_types() {
        use FrameType::*;
        for ty in [Hello, HelloAck, VideoFormat, VideoConfig, VideoFrame, AudioFormat, AudioFrame, Control] {
            let f = frame(ty, 1, -42, b"payload");
            let bytes = encode(&f);
            assert_eq!(bytes.len(), HEADER_LEN + 7);
            let back = read_frame(&mut &bytes[..]).await.unwrap();
            assert_eq!(back, f);
        }
    }

    #[tokio::test]
    async fn rejects_oversize() {
        let mut h = vec![0x12u8, 0];
        h.extend_from_slice(&0i64.to_be_bytes());
        h.extend_from_slice(&(MAX_PAYLOAD + 1).to_be_bytes());
        assert!(matches!(read_frame(&mut &h[..]).await, Err(ProtocolError::TooLarge(_))));
    }

    #[tokio::test]
    async fn rejects_unknown_type() {
        let mut h = vec![0x7Fu8, 0];
        h.extend_from_slice(&0i64.to_be_bytes());
        h.extend_from_slice(&0u32.to_be_bytes());
        assert!(matches!(read_frame(&mut &h[..]).await, Err(ProtocolError::UnknownType(0x7F))));
    }

    #[tokio::test]
    async fn eof_mid_header() {
        let h = [0x01u8, 0, 0, 0, 0];
        assert!(matches!(read_frame(&mut &h[..]).await, Err(ProtocolError::Eof)));
    }

    #[test]
    fn hello_json_is_compact_camel_case() {
        let f = hello_frame();
        assert_eq!(
            std::str::from_utf8(&f.payload).unwrap(),
            r#"{"v":1,"deviceId":"00000000-0000-0000-0000-000000000001","deviceName":"Test"}"#
        );
    }

    #[test]
    fn control_omits_absent_fields() {
        let c = Control { cmd: "setAudioMode".into(), preset: None, mode: Some("both".into()), visible: None };
        assert_eq!(serde_json::to_string(&c).unwrap(), r#"{"cmd":"setAudioMode","mode":"both"}"#);
    }

    #[test]
    fn golden_hello() {
        let bytes = encode(&hello_frame());
        let path = concat!(env!("CARGO_MANIFEST_DIR"), "/../../protocol/golden/hello.bin");
        if std::env::var("UPDATE_GOLDEN").is_ok() {
            std::fs::write(path, &bytes).unwrap();
        }
        assert_eq!(std::fs::read(path).expect("golden file missing"), bytes);
    }
}
