import { AdapterCallbacks, AdapterTrackInfo, PlayerAdapter } from "./PlayerAdapter";

export interface WebApisAvPlay {
  open(url: string): void;
  close(): void;
  prepareAsync(onSuccess: () => void, onError?: (err: unknown) => void): void;
  play(): void;
  pause(): void;
  stop(): void;
  suspend(): void;
  restore(): void;
  jumpForward(ms: number, onSuccess?: () => void, onError?: (err: unknown) => void): void;
  jumpBackward(ms: number, onSuccess?: () => void, onError?: (err: unknown) => void): void;
  seekTo?(ms: number, onSuccess?: () => void, onError?: (err: unknown) => void): void;
  getDuration(): number;
  getCurrentTime(): number;
  setDisplayRect(x: number, y: number, w: number, h: number): void;
  setDisplayMethod(method: string): void;
  setListener(listener: Record<string, unknown>): void;
  getTotalTrackInfo?(): Array<{
    index: number;
    type: string;
    extra_info?: string;
  }>;
  setSelectTrack?(type: string, index: number): void;
}

export function getGlobalAvPlay(): WebApisAvPlay | null {
  if (typeof window === "undefined") return null;
  const w = window as unknown as { webapis?: { avplay?: WebApisAvPlay } };
  return w.webapis && w.webapis.avplay ? w.webapis.avplay : null;
}

export class AVPlayAdapter implements PlayerAdapter {
  public readonly name = "AVPlayAdapter";
  private callbacks: AdapterCallbacks = {};
  private currentTimeMs = 0;
  private durationMs = 0;
  private displayRect = { x: 0, y: 0, w: 1920, h: 1080 };
  private readonly getAvPlay: () => WebApisAvPlay;

  constructor(getAvPlay?: () => WebApisAvPlay) {
    this.getAvPlay =
      getAvPlay ||
      (() => {
        const av = getGlobalAvPlay();
        if (!av) {
          throw new Error("window.webapis.avplay is not available");
        }
        return av;
      });
  }

  public setCallbacks(callbacks: AdapterCallbacks): void {
    this.callbacks = callbacks || {};
  }

  public setDisplayRect(x: number, y: number, w: number, h: number): void {
    this.displayRect = { x: x, y: y, w: w, h: h };
    try {
      this.getAvPlay().setDisplayRect(x, y, w, h);
    } catch (e) {
      // Ignore if called before open
    }
  }

  public open(url: string): void {
    const avplay = this.getAvPlay();
    this.currentTimeMs = 0;
    this.durationMs = 0;
    avplay.open(url);
    const w = typeof window !== "undefined" ? window.innerWidth || this.displayRect.w : this.displayRect.w;
    const h = typeof window !== "undefined" ? window.innerHeight || this.displayRect.h : this.displayRect.h;
    avplay.setDisplayRect(0, 0, w, h);
    avplay.setDisplayMethod("PLAYER_DISPLAY_MODE_LETTER_BOX");
    avplay.setListener({
      onbufferingstart: () => {
        if (this.callbacks.onBufferingStart) this.callbacks.onBufferingStart();
      },
      onbufferingcomplete: () => {
        if (this.callbacks.onBufferingComplete) this.callbacks.onBufferingComplete();
      },
      oncurrentplaytime: (ms: number) => {
        this.currentTimeMs = ms || 0;
        try {
          this.durationMs = avplay.getDuration() || this.durationMs;
        } catch (e) {
          // Ignore transient duration read failure
        }
        if (this.callbacks.onCurrentPlayTime) {
          this.callbacks.onCurrentPlayTime(this.currentTimeMs);
        }
      },
      onstreamcompleted: () => {
        if (this.callbacks.onStreamCompleted) this.callbacks.onStreamCompleted();
      },
      onerror: (err: unknown) => {
        if (this.callbacks.onError) {
          this.callbacks.onError(typeof err === "string" ? err : String(err || "AVPlay error"));
        }
      },
      onsubtitlechange: (duration: number, text: string) => {
        if (this.callbacks.onSubtitleChange) {
          this.callbacks.onSubtitleChange(Number(duration) || 0, String(text || ""));
        }
      }
    });
  }

  public prepareAsync(): Promise<void> {
    const avplay = this.getAvPlay();
    return new Promise<void>((resolve, reject) => {
      try {
        avplay.prepareAsync(
          () => {
            try {
              this.durationMs = avplay.getDuration() || 0;
            } catch (e) {
              this.durationMs = 0;
            }
            resolve();
          },
          (err: unknown) => {
            reject(new Error(typeof err === "string" ? err : "AVPlay prepareAsync failed"));
          }
        );
      } catch (e) {
        reject(e);
      }
    });
  }

  public play(): void {
    this.getAvPlay().play();
  }

  public pause(): void {
    this.getAvPlay().pause();
  }

  public stop(): void {
    try {
      this.getAvPlay().stop();
    } catch (e) {
      // Safe stop when already stopped
    }
  }

  public close(): void {
    try {
      this.getAvPlay().close();
    } catch (e) {
      // Safe close when already closed
    }
    this.currentTimeMs = 0;
    this.durationMs = 0;
  }

  public suspend(): void {
    this.getAvPlay().suspend();
  }

  public restore(): void {
    this.getAvPlay().restore();
  }

  public jumpForward(ms: number): void {
    this.getAvPlay().jumpForward(Math.max(0, Math.round(ms)));
  }

  public jumpBackward(ms: number): void {
    this.getAvPlay().jumpBackward(Math.max(0, Math.round(ms)));
  }

  public seekTo(ms: number): void {
    const avplay = this.getAvPlay();
    const target = Math.max(0, Math.round(ms));
    if (typeof avplay.seekTo === "function") {
      avplay.seekTo(target);
      return;
    }
    const delta = target - this.getCurrentTime();
    if (delta > 0) {
      avplay.jumpForward(delta);
    } else if (delta < 0) {
      avplay.jumpBackward(Math.abs(delta));
    }
  }

  public getDuration(): number {
    try {
      const d = this.getAvPlay().getDuration();
      if (d > 0) this.durationMs = d;
    } catch (e) {
      // Fallback to cached duration
    }
    return this.durationMs;
  }

  public getCurrentTime(): number {
    try {
      const t = this.getAvPlay().getCurrentTime();
      if (typeof t === "number" && !isNaN(t)) {
        this.currentTimeMs = t;
      }
    } catch (e) {
      // Fallback to cached time
    }
    return this.currentTimeMs;
  }

  public getTracks(): AdapterTrackInfo[] {
    try {
      const avplay = this.getAvPlay();
      if (typeof avplay.getTotalTrackInfo !== "function") {
        return [];
      }
      const raw = avplay.getTotalTrackInfo() || [];
      return raw.map((item) => {
        let parsed: Record<string, unknown> = {};
        if (item.extra_info) {
          try {
            parsed = JSON.parse(item.extra_info) as Record<string, unknown>;
          } catch (e) {
            parsed = {};
          }
        }
        const lang = typeof parsed.language === "string" ? parsed.language : "und";
        const codec = typeof parsed.codec === "string" ? parsed.codec : undefined;
        return {
          index: item.index,
          type: item.type,
          lang: lang,
          label: lang + (codec ? " (" + codec + ")" : ""),
          codec: codec,
          extraInfo: parsed
        };
      });
    } catch (e) {
      return [];
    }
  }

  public selectAudioTrack(trackIndex: number): boolean {
    try {
      const avplay = this.getAvPlay();
      if (typeof avplay.setSelectTrack !== "function") {
        return false;
      }
      avplay.setSelectTrack("AUDIO", trackIndex);
      return true;
    } catch (e) {
      return false;
    }
  }
}
