// Wire format, see protocol/PROTOCOL.md. The Rust side forwards frames to the window unchanged.
export const T = {
  HELLO: 0x01,
  HELLO_ACK: 0x02,
  VIDEO_FORMAT: 0x10,
  VIDEO_CONFIG: 0x11,
  VIDEO_FRAME: 0x12,
  AUDIO_FORMAT: 0x20,
  AUDIO_FRAME: 0x21,
  CONTROL: 0x30,
} as const;

export const FLAG_KEYFRAME = 0x01;
export const HEADER_LEN = 14;

export interface WireFrame {
  type: number;
  flags: number;
  ptsUs: number;
  payload: Uint8Array;
}

export function parseFrame(buf: ArrayBuffer): WireFrame {
  const v = new DataView(buf);
  const len = v.getUint32(10);
  return {
    type: v.getUint8(0),
    flags: v.getUint8(1),
    ptsUs: Number(v.getBigInt64(2)),
    payload: new Uint8Array(buf, HEADER_LEN, len),
  };
}

export function parseJson<T>(payload: Uint8Array): T {
  return JSON.parse(new TextDecoder().decode(payload)) as T;
}
