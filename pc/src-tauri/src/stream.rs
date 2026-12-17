//! Forwards frames from the network to the mirror window. Frames that arrive before the window
//! has attached are buffered: the latest formats/config and the video since the last keyframe.
use crate::protocol::{encode, Frame, FrameType};

#[derive(Default)]
pub struct PreAttachBuffer {
    video_format: Option<Frame>,
    video_config: Option<Frame>,
    audio_format: Option<Frame>,
    since_key: Vec<Frame>,
}

impl PreAttachBuffer {
    pub fn push(&mut self, f: Frame) {
        match f.ty {
            FrameType::VideoFormat => {
                self.video_format = Some(f);
                self.video_config = None;
                self.since_key.clear();
            }
            FrameType::VideoConfig => self.video_config = Some(f),
            FrameType::AudioFormat => self.audio_format = Some(f),
            FrameType::VideoFrame => {
                if f.is_keyframe() {
                    self.since_key.clear();
                    self.since_key.push(f);
                } else if !self.since_key.is_empty() && self.since_key.len() < 600 {
                    self.since_key.push(f);
                }
            }
            _ => {}
        }
    }

    /// Frames to replay on attach, in order: formats, config, keyframe and following deltas.
    pub fn take(&mut self) -> Vec<Frame> {
        let mut out = Vec::new();
        out.extend(self.audio_format.take());
        out.extend(self.video_format.take());
        out.extend(self.video_config.take());
        out.append(&mut self.since_key);
        out
    }
}

/// Serialized frame bytes as sent to the window (same layout as the wire format).
pub fn to_window_bytes(f: &Frame) -> Vec<u8> {
    encode(f)
}

#[cfg(test)]
mod tests {
    use super::*;
    use bytes::Bytes;

    fn f(ty: FrameType, flags: u8, pts: i64) -> Frame {
        Frame { ty, flags, pts_us: pts, payload: Bytes::from_static(b"x") }
    }

    #[test]
    fn replays_formats_config_and_video_since_last_keyframe() {
        let mut b = PreAttachBuffer::default();
        b.push(f(FrameType::AudioFormat, 0, 0));
        b.push(f(FrameType::VideoFormat, 0, 0));
        b.push(f(FrameType::VideoConfig, 0, 0));
        b.push(f(FrameType::VideoFrame, 1, 1));
        b.push(f(FrameType::VideoFrame, 0, 2));
        b.push(f(FrameType::AudioFrame, 0, 2));
        b.push(f(FrameType::VideoFrame, 1, 3));
        b.push(f(FrameType::VideoFrame, 0, 4));
        let got: Vec<(FrameType, i64)> = b.take().iter().map(|x| (x.ty, x.pts_us)).collect();
        assert_eq!(
            got,
            vec![
                (FrameType::AudioFormat, 0),
                (FrameType::VideoFormat, 0),
                (FrameType::VideoConfig, 0),
                (FrameType::VideoFrame, 3),
                (FrameType::VideoFrame, 4),
            ]
        );
        assert!(b.take().is_empty());
    }

    #[test]
    fn deltas_without_keyframe_are_not_buffered() {
        let mut b = PreAttachBuffer::default();
        b.push(f(FrameType::VideoFrame, 0, 1));
        assert!(b.take().is_empty());
    }
}
