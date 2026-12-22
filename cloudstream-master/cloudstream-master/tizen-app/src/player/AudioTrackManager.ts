import { AudioTrackDto } from "../api/types";
import { AdapterTrackInfo, PlayerAdapter } from "./PlayerAdapter";

export interface ManagedAudioTrack {
  index: number;
  trackId: string;
  lang: string;
  label: string;
  codec?: string | null;
  supported: boolean;
}

const UNSUPPORTED_AUDIO_PATTERNS = ["dts", "dca", "dtshd", "dts-hd", "truehd"];

export function isAudioCodecSupported(codec?: string | null): boolean {
  if (!codec) return true;
  const normalized = codec.trim().toLowerCase();
  for (let i = 0; i < UNSUPPORTED_AUDIO_PATTERNS.length; i++) {
    if (normalized.indexOf(UNSUPPORTED_AUDIO_PATTERNS[i]) !== -1) {
      return false;
    }
  }
  return true;
}

export class AudioTrackManager {
  private tracks: ManagedAudioTrack[] = [];
  private activeTrackIndex: number | null = null;

  public loadFromBackend(backendTracks: AudioTrackDto[]): ManagedAudioTrack[] {
    this.tracks = (backendTracks || []).map((t, idx) => {
      const parsedIndex = /^\d+$/.test(String(t.trackId || ""))
        ? parseInt(String(t.trackId), 10)
        : idx;
      return {
        index: parsedIndex,
        trackId: t.trackId,
        lang: t.lang || "und",
        label: t.label || t.lang || "Track " + (idx + 1),
        codec: t.codec || null,
        supported: t.supported !== false && isAudioCodecSupported(t.codec)
      };
    });
    const firstSupported = this.getSupportedTracks()[0];
    this.activeTrackIndex = firstSupported ? firstSupported.index : null;
    return this.getSupportedTracks();
  }

  public loadFromAdapter(adapterTracks: AdapterTrackInfo[]): ManagedAudioTrack[] {
    const audioOnly = (adapterTracks || []).filter(
      (t) => String(t.type || "").toUpperCase() === "AUDIO"
    );
    this.tracks = audioOnly.map((t) => {
      const codec =
        t.codec ||
        (t.extraInfo && typeof t.extraInfo.codec === "string" ? t.extraInfo.codec : null);
      return {
        index: t.index,
        trackId: String(t.index),
        lang: t.lang || "und",
        label: t.label || t.lang || "Audio " + t.index,
        codec: codec,
        supported: isAudioCodecSupported(codec)
      };
    });
    const firstSupported = this.getSupportedTracks()[0];
    this.activeTrackIndex = firstSupported ? firstSupported.index : null;
    return this.getSupportedTracks();
  }

  public mergeAdapterTracks(adapterTracks: AdapterTrackInfo[]): ManagedAudioTrack[] {
    const audioOnly = (adapterTracks || []).filter(
      (t) => String(t.type || "").toUpperCase() === "AUDIO"
    );
    if (audioOnly.length === 0) {
      return this.getSupportedTracks();
    }
    if (this.tracks.length === 0) {
      return this.loadFromAdapter(audioOnly);
    }

    const usedAdapterIndices: Record<number, boolean> = {};
    this.tracks = this.tracks.map((track, idx) => {
      let matched = audioOnly.find((a) => !usedAdapterIndices[a.index] && a.index === track.index);
      if (!matched && track.lang && track.lang !== "und") {
        const trackLang = track.lang.toLowerCase();
        matched = audioOnly.find(
          (a) => !usedAdapterIndices[a.index] && (a.lang || "").toLowerCase() === trackLang
        );
      }
      if (!matched && idx < audioOnly.length && !usedAdapterIndices[audioOnly[idx].index]) {
        matched = audioOnly[idx];
      }
      if (!matched) {
        return track;
      }
      usedAdapterIndices[matched.index] = true;
      const nativeCodec =
        matched.codec ||
        (matched.extraInfo && typeof matched.extraInfo.codec === "string"
          ? matched.extraInfo.codec
          : track.codec);
      const isSupported = track.supported && isAudioCodecSupported(nativeCodec);
      return {
        ...track,
        index: matched.index,
        codec: nativeCodec || null,
        supported: isSupported
      };
    });

    const activeStillSupported = this.tracks.find(
      (t) => t.index === this.activeTrackIndex && t.supported
    );
    if (!activeStillSupported) {
      const firstSupported = this.getSupportedTracks()[0];
      this.activeTrackIndex = firstSupported ? firstSupported.index : null;
    }
    return this.getSupportedTracks();
  }

  public getAllTracks(): ManagedAudioTrack[] {
    return this.tracks.slice();
  }

  public getSupportedTracks(): ManagedAudioTrack[] {
    return this.tracks.filter((t) => t.supported);
  }

  public getActiveTrackIndex(): number | null {
    return this.activeTrackIndex;
  }

  public async selectAudioTrack(
    trackIndex: number,
    adapter: Pick<PlayerAdapter, "selectAudioTrack">
  ): Promise<boolean> {
    const match = this.tracks.find((t) => t.index === trackIndex);
    if (!match || !match.supported) {
      return false;
    }
    const result = await adapter.selectAudioTrack(match.index);
    if (result === false) {
      return false;
    }
    this.activeTrackIndex = match.index;
    return true;
  }

  public clear(): void {
    this.tracks = [];
    this.activeTrackIndex = null;
  }
}
