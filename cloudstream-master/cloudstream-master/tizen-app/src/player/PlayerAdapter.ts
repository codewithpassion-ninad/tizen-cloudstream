export type PlayerState =
  | "NONE"
  | "IDLE"
  | "PREPARING"
  | "READY"
  | "PLAYING"
  | "PAUSED"
  | "SUSPENDED_PLAYING"
  | "SUSPENDED_PAUSED";

export interface AdapterTrackInfo {
  index: number;
  type: "VIDEO" | "AUDIO" | "TEXT" | string;
  lang: string;
  label: string;
  codec?: string;
  extraInfo?: Record<string, unknown>;
}

export interface AdapterCallbacks {
  onBufferingStart?: () => void;
  onBufferingComplete?: () => void;
  onCurrentPlayTime?: (ms: number) => void;
  onStreamCompleted?: () => void;
  onError?: (err: string) => void;
  onSubtitleChange?: (durationMs: number, text: string) => void;
}

export interface PlayerAdapter {
  readonly name: string;
  open(url: string): Promise<void> | void;
  prepareAsync(): Promise<void>;
  play(): Promise<void> | void;
  pause(): Promise<void> | void;
  stop(): Promise<void> | void;
  close(): Promise<void> | void;
  suspend(): Promise<void> | void;
  restore(): Promise<void> | void;
  jumpForward(ms: number): Promise<void> | void;
  jumpBackward(ms: number): Promise<void> | void;
  seekTo?(ms: number): Promise<void> | void;
  getDuration(): number;
  getCurrentTime(): number;
  getTracks(): AdapterTrackInfo[];
  selectAudioTrack(trackIndex: number): boolean | Promise<boolean> | void;
  setDisplayRect(x: number, y: number, w: number, h: number): void;
  setCallbacks(callbacks: AdapterCallbacks): void;
}
