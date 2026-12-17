import net from "node:net";
const ID = "00000000-0000-0000-0000-00000000fake";
const frame = (type, flags, pts, payload) => {
  const h = Buffer.alloc(14);
  h.writeUInt8(type, 0); h.writeUInt8(flags, 1); h.writeBigInt64BE(BigInt(pts), 2); h.writeUInt32BE(payload.length, 10);
  return Buffer.concat([h, payload]);
};
const json = (o) => Buffer.from(JSON.stringify(o));
const s = net.connect(27183, "127.0.0.1");
let buf = Buffer.alloc(0);
s.on("data", (d) => {
  buf = Buffer.concat([buf, d]);
  if (buf.length >= 14) {
    const len = buf.readUInt32BE(10);
    if (buf.length >= 14 + len && buf[0] === 0x02) {
      console.log("ACK", buf.subarray(14, 14 + len).toString());
      buf = buf.subarray(14 + len);
      run();
    }
  }
});
s.write(frame(0x01, 0, 0, json({ v: 1, deviceId: ID, deviceName: "Fake Phone" })));
function run() {
  s.write(frame(0x20, 0, 0, json({ sampleRate: 48000, channels: 2, encoding: "s16le" })));
  s.write(frame(0x10, 0, 0, json({ width: 576, height: 1248 })));
  let t = 0; const start = Date.now();
  const iv = setInterval(() => {
    const pcm = Buffer.alloc(1920);
    for (let i = 0; i < 480; i++) { const v = Math.round(3000 * Math.sin(2 * Math.PI * 440 * (t + i) / 48000)); pcm.writeInt16LE(v, 4 * i); pcm.writeInt16LE(v, 4 * i + 2); }
    s.write(frame(0x21, 0, t * 1e6 / 48000 | 0, pcm)); t += 480;
    if (Date.now() - start > Number(process.argv[2] ?? 6000)) {
      clearInterval(iv);
      s.write(frame(0x30, 0, 0, json({ cmd: "stop" })));
      setTimeout(() => { s.end(); console.log("stopped"); }, 200);
    }
  }, 10);
}
