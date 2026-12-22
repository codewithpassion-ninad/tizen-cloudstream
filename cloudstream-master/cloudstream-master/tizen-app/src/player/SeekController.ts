export class SeekController {
  private readonly debounceMs: number;
  private readonly onCommitSeek: (deltaMs: number) => Promise<void> | void;
  private pendingDeltaMs = 0;
  private timer: ReturnType<typeof setTimeout> | null = null;

  constructor(onCommitSeek: (deltaMs: number) => Promise<void> | void, debounceMs = 250) {
    this.onCommitSeek = onCommitSeek;
    this.debounceMs = debounceMs;
  }

  public requestSeek(deltaMs: number): void {
    this.pendingDeltaMs += deltaMs;
    if (this.timer !== null) {
      clearTimeout(this.timer);
    }
    this.timer = setTimeout(() => {
      this.flush();
    }, this.debounceMs);
  }

  public getPendingDeltaMs(): number {
    return this.pendingDeltaMs;
  }

  public flush(): Promise<void> {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
    const delta = this.pendingDeltaMs;
    this.pendingDeltaMs = 0;
    if (delta === 0) {
      return Promise.resolve();
    }
    return Promise.resolve(this.onCommitSeek(delta));
  }

  public cancel(): void {
    if (this.timer !== null) {
      clearTimeout(this.timer);
      this.timer = null;
    }
    this.pendingDeltaMs = 0;
  }
}
