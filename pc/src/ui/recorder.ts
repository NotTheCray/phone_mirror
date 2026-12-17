export interface RecorderDeps {
  createRecorder: (stream: MediaStream) => MediaRecorder;
  begin: () => Promise<number>;
  append: (id: number, chunk: Uint8Array) => Promise<void>;
  end: (id: number) => Promise<string>;
}

/** Records the mirror (canvas + audio) and streams 1-second WebM chunks to the PC disk via Rust. */
export class Recorder {
  private mr: MediaRecorder | null = null;
  private id = 0;
  private writes: Promise<void> = Promise.resolve();
  private stopping: Promise<string | null> | null = null;

  constructor(private deps: RecorderDeps) {}

  get recording(): boolean {
    return this.mr !== null;
  }

  async start(stream: MediaStream) {
    if (this.mr) return;
    this.id = await this.deps.begin();
    const mr = this.deps.createRecorder(stream);
    mr.ondataavailable = (e: { data: Blob }) => {
      if (e.data.size === 0) return;
      const id = this.id;
      const bytes = e.data.arrayBuffer().then((b) => new Uint8Array(b));
      this.writes = this.writes.then(async () => this.deps.append(id, await bytes));
    };
    this.mr = mr;
    mr.start(1000);
  }

  /** Stops, writes the last chunk and closes the file. Returns its path, or null if not recording. */
  stop(): Promise<string | null> {
    if (this.stopping) return this.stopping;
    const mr = this.mr;
    if (!mr) return Promise.resolve(null);
    this.stopping = new Promise<void>((resolve) => {
      mr.onstop = () => resolve();
      mr.stop();
    })
      .then(() => this.writes)
      .then(() => this.deps.end(this.id))
      .finally(() => {
        this.mr = null;
        this.stopping = null;
      });
    return this.stopping;
  }

  async onSessionEnd() {
    await this.stop();
  }
}
