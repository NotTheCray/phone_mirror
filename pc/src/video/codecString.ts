const hex = (n: number) => n.toString(16).toUpperCase().padStart(2, "0");

/** SPS NAL (without start code, first byte = NAL header) → WebCodecs codec string "avc1.PPCCLL". */
export function codecStringFromSps(sps: Uint8Array): string {
  return `avc1.${hex(sps[1])}${hex(sps[2])}${hex(sps[3])}`;
}

/** Splits an Annex-B buffer into NAL units (without start codes). */
export function splitNals(buf: Uint8Array): Uint8Array[] {
  const starts: number[] = [];
  for (let i = 0; i + 2 < buf.length; i++) {
    if (buf[i] === 0 && buf[i + 1] === 0 && buf[i + 2] === 1) {
      starts.push(i + 3);
      i += 2;
    }
  }
  return starts.map((s, k) => {
    let end = k + 1 < starts.length ? starts[k + 1] - 3 : buf.length;
    while (end > s && buf[end - 1] === 0) end--; // drop the leading zero of a 4-byte start code
    return buf.subarray(s, end);
  });
}

export function findSps(config: Uint8Array): Uint8Array | null {
  return splitNals(config).find((n) => (n[0] & 0x1f) === 7) ?? null;
}
