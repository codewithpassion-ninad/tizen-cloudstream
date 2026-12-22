import { SubtitleAppearance, SubtitleCue, SubtitleTrackDto } from "../api/types";

export interface TextOverlayTarget {
  textContent: string | null;
  style?: {
    fontSize?: string;
    color?: string;
    backgroundColor?: string;
    padding?: string;
    borderRadius?: string;
  };
}

const DEFAULT_APPEARANCE: SubtitleAppearance = {
  fontSize: "medium",
  color: "#FFFFFF",
  background: "translucent",
  defaultDelayMs: 0
};

export class SubtitleManager {
  private tracks: SubtitleTrackDto[] = [];
  private activeTrackId: string | null = null;
  private cues: SubtitleCue[] = [];
  private offsetMs = 0;
  private defaultOffsetMs = 0;
  private appearance: SubtitleAppearance = { ...DEFAULT_APPEARANCE };
  private enabled = true;
  private overlayTarget: TextOverlayTarget | null = null;
  private embeddedClearTimer: ReturnType<typeof setTimeout> | null = null;
  private lastRenderedText = "";

  public setOverlayTarget(target: TextOverlayTarget | null): void {
    this.overlayTarget = target;
    if (target) {
      target.textContent = this.lastRenderedText;
      this.applyAppearanceToTarget();
    }
  }

  public setAppearance(appearance: SubtitleAppearance): void {
    this.appearance = {
      fontSize: appearance.fontSize || "medium",
      color: appearance.color || "#FFFFFF",
      background: appearance.background || "translucent",
      defaultDelayMs: typeof appearance.defaultDelayMs === "number" ? appearance.defaultDelayMs : 0
    };
    this.defaultOffsetMs = this.appearance.defaultDelayMs;
    this.applyAppearanceToTarget();
  }

  public getAppearance(): SubtitleAppearance {
    return { ...this.appearance };
  }

  public resetOffset(): void {
    this.offsetMs = this.defaultOffsetMs;
  }

  private applyAppearanceToTarget(): void {
    if (!this.overlayTarget || !this.overlayTarget.style) return;
    const sizeMap: Record<string, string> = {
      small: "24px",
      medium: "32px",
      large: "42px"
    };
    this.overlayTarget.style.fontSize = sizeMap[this.appearance.fontSize] || "32px";
    this.overlayTarget.style.color = this.appearance.color || "#FFFFFF";
    if (!this.lastRenderedText) {
      this.overlayTarget.style.backgroundColor = "transparent";
      this.overlayTarget.style.padding = "0";
      return;
    }
    if (this.appearance.background === "none") {
      this.overlayTarget.style.backgroundColor = "transparent";
      this.overlayTarget.style.padding = "0";
    } else if (this.appearance.background === "solid") {
      this.overlayTarget.style.backgroundColor = "rgba(8, 9, 13, 0.92)";
      this.overlayTarget.style.padding = "6px 16px";
      this.overlayTarget.style.borderRadius = "8px";
    } else {
      this.overlayTarget.style.backgroundColor = "rgba(8, 9, 13, 0.62)";
      this.overlayTarget.style.padding = "6px 16px";
      this.overlayTarget.style.borderRadius = "8px";
    }
  }

  public setTracks(tracks: SubtitleTrackDto[]): void {
    this.tracks = (tracks || []).slice();
  }

  public getTracks(): SubtitleTrackDto[] {
    return this.tracks.slice();
  }

  public getActiveTrackId(): string | null {
    return this.activeTrackId;
  }

  public setActiveTrackId(trackId: string | null): void {
    this.cancelEmbeddedClearTimer();
    this.activeTrackId = trackId;
    if (!trackId) {
      this.cues = [];
      this.renderText("");
    }
  }

  public setCues(cues: SubtitleCue[]): void {
    this.cancelEmbeddedClearTimer();
    this.cues = (cues || [])
      .slice()
      .sort((a, b) => a.startMs - b.startMs);
    this.renderText("");
  }

  public getCues(): SubtitleCue[] {
    return this.cues.slice();
  }

  public async loadTrack(
    track: SubtitleTrackDto | null,
    fetcher: (cueUrl: string) => Promise<SubtitleCue[]>
  ): Promise<SubtitleCue[]> {
    this.cancelEmbeddedClearTimer();
    if (!track) {
      this.setActiveTrackId(null);
      return [];
    }
    this.activeTrackId = track.trackId;
    const cues = await fetcher(track.cueUrl);
    if (this.activeTrackId === track.trackId) {
      this.setCues(cues);
    }
    return cues;
  }

  public getOffsetMs(): number {
    return this.offsetMs;
  }

  public setOffsetMs(offsetMs: number): void {
    this.offsetMs = offsetMs;
  }

  public isEnabled(): boolean {
    return this.enabled;
  }

  public setEnabled(enabled: boolean): void {
    this.enabled = enabled;
    if (!enabled) {
      this.renderText("");
    }
  }

  public onCurrentPlayTime(currentMs: number): string {
    if (!this.enabled || this.cues.length === 0) {
      return "";
    }
    const effectiveMs = currentMs - this.offsetMs;
    const activeLines: string[] = [];
    for (let i = 0; i < this.cues.length; i++) {
      const cue = this.cues[i];
      if (cue.startMs <= effectiveMs && effectiveMs <= cue.endMs) {
        if (cue.text) {
          activeLines.push(cue.text);
        }
      }
    }
    const nextText = activeLines.join("\n");
    this.renderText(nextText);
    return nextText;
  }

  public onEmbeddedSubtitleChange(durationMs: number, text: string): void {
    if (!this.enabled) return;
    this.cancelEmbeddedClearTimer();
    const cleanText = text || "";
    this.renderText(cleanText);
    if (cleanText && durationMs > 0) {
      this.embeddedClearTimer = setTimeout(() => {
        this.embeddedClearTimer = null;
        this.renderText("");
      }, durationMs);
    }
  }

  public getCurrentText(): string {
    return this.lastRenderedText;
  }

  public clear(): void {
    this.cancelEmbeddedClearTimer();
    this.tracks = [];
    this.activeTrackId = null;
    this.cues = [];
    this.offsetMs = this.defaultOffsetMs;
    this.renderText("");
  }

  private cancelEmbeddedClearTimer(): void {
    if (this.embeddedClearTimer !== null) {
      clearTimeout(this.embeddedClearTimer);
      this.embeddedClearTimer = null;
    }
  }

  private renderText(text: string): void {
    if (text === this.lastRenderedText && this.overlayTarget && this.overlayTarget.textContent === text) {
      return;
    }
    this.lastRenderedText = text;
    if (this.overlayTarget) {
      // Strictly use textContent to prevent XSS from untrusted subtitle payloads
      this.overlayTarget.textContent = text;
      this.applyAppearanceToTarget();
    }
  }
}
