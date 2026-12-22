import { AdapterCallbacks, AdapterTrackInfo, PlayerAdapter } from "./PlayerAdapter";

export class HTML5Adapter implements PlayerAdapter {
  public readonly name = "HTML5Adapter";
  private readonly getVideoElement: () => HTMLVideoElement;
  private callbacks: AdapterCallbacks = {};
  private wasPlayingBeforeSuspend = false;
  private preparedUrl = "";

  constructor(getVideoElement: () => HTMLVideoElement) {
    this.getVideoElement = getVideoElement;
  }

  public setCallbacks(callbacks: AdapterCallbacks): void {
    this.callbacks = callbacks || {};
  }

  public setDisplayRect(_x: number, _y: number, _w: number, _h: number): void {
    // CSS handles responsive sizing for the <video> surface
  }

  public open(url: string): void {
    const video = this.getVideoElement();
    this.preparedUrl = url;
    this.wasPlayingBeforeSuspend = false;

    video.ontimeupdate = () => {
      if (this.callbacks.onCurrentPlayTime) {
        this.callbacks.onCurrentPlayTime(Math.floor((video.currentTime || 0) * 1000));
      }
    };
    video.onwaiting = () => {
      if (this.callbacks.onBufferingStart) this.callbacks.onBufferingStart();
    };
    video.onplaying = () => {
      if (this.callbacks.onBufferingComplete) this.callbacks.onBufferingComplete();
    };
    video.onended = () => {
      if (this.callbacks.onStreamCompleted) this.callbacks.onStreamCompleted();
    };
    video.onerror = () => {
      if (this.callbacks.onError) {
        const mediaErr = video.error;
        const msg = mediaErr && mediaErr.message ? mediaErr.message : "HTML5 video error";
        this.callbacks.onError(msg);
      }
    };

    video.src = url;
    video.load();
  }

  public prepareAsync(): Promise<void> {
    const video = this.getVideoElement();
    if (video.readyState >= 1) {
      return Promise.resolve();
    }
    return new Promise<void>((resolve, reject) => {
      let settled = false;
      const cleanup = () => {
        video.removeEventListener("loadedmetadata", onReady);
        video.removeEventListener("canplay", onReady);
        video.removeEventListener("error", onErr);
      };
      const onReady = () => {
        if (settled) return;
        settled = true;
        cleanup();
        resolve();
      };
      const onErr = () => {
        if (settled) return;
        settled = true;
        cleanup();
        reject(new Error("Failed to load media metadata for " + this.preparedUrl));
      };
      video.addEventListener("loadedmetadata", onReady);
      video.addEventListener("canplay", onReady);
      video.addEventListener("error", onErr);
    });
  }

  public async play(): Promise<void> {
    const video = this.getVideoElement();
    await video.play();
  }

  public pause(): void {
    const video = this.getVideoElement();
    video.pause();
  }

  public stop(): void {
    const video = this.getVideoElement();
    video.pause();
  }

  public close(): void {
    const video = this.getVideoElement();
    video.ontimeupdate = null;
    video.onwaiting = null;
    video.onplaying = null;
    video.onended = null;
    video.onerror = null;
    video.pause();
    video.removeAttribute("src");
    video.load();
    this.preparedUrl = "";
    this.wasPlayingBeforeSuspend = false;
  }

  public suspend(): void {
    const video = this.getVideoElement();
    this.wasPlayingBeforeSuspend = !video.paused;
    video.pause();
  }

  public async restore(): Promise<void> {
    if (this.wasPlayingBeforeSuspend) {
      this.wasPlayingBeforeSuspend = false;
      await this.getVideoElement().play();
    }
  }

  public jumpForward(ms: number): void {
    const video = this.getVideoElement();
    const dur = isFinite(video.duration) ? video.duration : Infinity;
    video.currentTime = Math.min(dur, (video.currentTime || 0) + ms / 1000);
  }

  public jumpBackward(ms: number): void {
    const video = this.getVideoElement();
    video.currentTime = Math.max(0, (video.currentTime || 0) - ms / 1000);
  }

  public seekTo(ms: number): void {
    const video = this.getVideoElement();
    video.currentTime = Math.max(0, ms / 1000);
  }

  public getDuration(): number {
    const video = this.getVideoElement();
    return isFinite(video.duration) ? Math.floor(video.duration * 1000) : 0;
  }

  public getCurrentTime(): number {
    const video = this.getVideoElement();
    return Math.floor((video.currentTime || 0) * 1000);
  }

  public getTracks(): AdapterTrackInfo[] {
    return [];
  }

  public selectAudioTrack(_trackIndex: number): boolean {
    // Native HTML5 <video> track switching is handled via server source selection
    return false;
  }
}
