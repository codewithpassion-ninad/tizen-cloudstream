import { SourceSummaryDto } from "../api/types";

export interface PlaybackConstraints {
  maxWidth: number;
  maxHeight: number;
  maxBitrateBps: number;
  supportedCodecs: string[];
}

const TV_BASIC2_CONSTRAINTS: PlaybackConstraints = {
  maxWidth: 1920,
  maxHeight: 1080,
  maxBitrateBps: 20_000_000,
  supportedCodecs: [
    "h264",
    "avc1",
    "hevc",
    "hvc1",
    "hev1",
    "vp9",
    "mp4v",
    "aac",
    "mp4a",
    "he-aac",
    "ac3",
    "ac-3",
    "eac3",
    "ec-3",
    "ac4",
    "mp3",
    "opus",
    "lpcm",
    "pcm"
  ]
};

const BLOCKED_VIDEO_PATTERNS = ["av1", "av01", "dvh1", "dvhe", "dolbyvision"];
const BLOCKED_AUDIO_PATTERNS = ["dts", "dca", "dtshd", "dts-hd"];

export class QualityManager {
  public getConstraints(): PlaybackConstraints {
    return {
      maxWidth: TV_BASIC2_CONSTRAINTS.maxWidth,
      maxHeight: TV_BASIC2_CONSTRAINTS.maxHeight,
      maxBitrateBps: TV_BASIC2_CONSTRAINTS.maxBitrateBps,
      supportedCodecs: TV_BASIC2_CONSTRAINTS.supportedCodecs.slice()
    };
  }

  public isSourceCompatible(source: SourceSummaryDto): boolean {
    if (source.width != null && source.width > TV_BASIC2_CONSTRAINTS.maxWidth) {
      return false;
    }
    if (source.height != null && source.height > TV_BASIC2_CONSTRAINTS.maxHeight) {
      return false;
    }
    if (source.bitrateBps != null && source.bitrateBps > TV_BASIC2_CONSTRAINTS.maxBitrateBps) {
      return false;
    }
    if (source.videoCodec) {
      const vc = source.videoCodec.toLowerCase();
      for (let i = 0; i < BLOCKED_VIDEO_PATTERNS.length; i++) {
        if (vc.indexOf(BLOCKED_VIDEO_PATTERNS[i]) !== -1) {
          return false;
        }
      }
    }
    if (source.audioCodec) {
      const ac = source.audioCodec.toLowerCase();
      for (let i = 0; i < BLOCKED_AUDIO_PATTERNS.length; i++) {
        if (ac.indexOf(BLOCKED_AUDIO_PATTERNS[i]) !== -1) {
          return false;
        }
      }
    }
    return true;
  }
}
