import { ApiClient, ApiError, DEFAULT_SUBTITLE_APPEARANCE } from "../api/client";
import {
  EpisodeDto,
  PlaybackResolveExternalResponse,
  PlaybackResolveOkResponse,
  SourceSummaryDto,
  SubtitleAppearance,
  SubtitleTrackDto,
  TitleDetailsResponse
} from "../api/types";
import { AudioTrackManager, ManagedAudioTrack } from "./AudioTrackManager";
import { AVPlayAdapter, getGlobalAvPlay } from "./AVPlayAdapter";
import { HTML5Adapter } from "./HTML5Adapter";
import { LifecycleManager } from "./LifecycleManager";
import { PlaybackQueue } from "./PlaybackQueue";
import { PlayerAdapter, PlayerState } from "./PlayerAdapter";
import { PlayerStateManager } from "./PlayerStateManager";
import { QualityManager } from "./QualityManager";
import { SeekController } from "./SeekController";
import { SubtitleManager, TextOverlayTarget } from "./SubtitleManager";

export interface SourceOverride {
  providerId: string;
  mediaId: string;
  sourceId?: string | null;
}

export interface PlayerSnapshot {
  open: boolean;
  state: PlayerState;
  usingAvPlay: boolean;
  title: string;
  sourceLabel: string;
  currentMs: number;
  durationMs: number;
  buffering: boolean;
  audioTracks: ManagedAudioTrack[];
  allAudioTracks?: ManagedAudioTrack[];
  activeAudioIndex: number | null;
  subtitles: SubtitleTrackDto[];
  activeSubtitleId: string | null;
  subtitleOffsetMs: number;
  subtitleAppearance?: SubtitleAppearance;
  selectedSource?: SourceSummaryDto | null;
  alternativeSources?: SourceSummaryDto[];
  autoplayNext?: boolean;
  nextEpisode: EpisodeDto | null;
  errorMessage: string | null;
  errorDetails?: string[];
}

export interface PlayerControllerCallbacks {
  onSnapshot?: (snapshot: PlayerSnapshot) => void;
  onExternalAction?: (action: PlaybackResolveExternalResponse) => void;
  onToast?: (msg: string) => void;
}

function formatFriendlyPlaybackError(err: unknown): string {
  if (err instanceof ApiError) {
    if (err.status === 422 || err.code === "INCOMPATIBLE_SOURCE" || err.code === "UNSUPPORTED_ON_DEVICE") {
      return err.message || "This video source is not compatible with your TV (supports up to 1080p H.264/HEVC, no DTS/AV1).";
    }
    if (err.status === 404 || err.code === "NOT_FOUND" || err.code === "NO_IN_APP_SOURCE") {
      return err.message || "No playable stream was found for this title.";
    }
    return err.message || "Unable to start playback.";
  }
  return err instanceof Error ? err.message : String(err);
}

export class PlayerController {
  public readonly stateManager: PlayerStateManager;
  public readonly lifecycleManager: LifecycleManager;
  public readonly audioTrackManager: AudioTrackManager;
  public readonly subtitleManager: SubtitleManager;
  public readonly seekController: SeekController;
  public readonly qualityManager: QualityManager;
  public readonly playbackQueue: PlaybackQueue;

  private readonly apiClient: ApiClient;
  private readonly callbacks: PlayerControllerCallbacks;
  private readonly adapter: PlayerAdapter;
  private readonly usingAvPlay: boolean;

  private sessionToken: string | null = null;
  private activeDetails: TitleDetailsResponse | null = null;
  private activeEpisode: EpisodeDto | null = null;
  private activeSourceOverride: SourceOverride | null = null;
  private activeProfileId = "default";
  private activePreferredSubtitleLang = "en";
  private autoplayNext = true;
  private isOpen = false;
  private sourceLabel = "";
  private displayTitle = "";
  private currentMs = 0;
  private durationMs = 0;
  private buffering = false;
  private selectedSource: SourceSummaryDto | null = null;
  private alternativeSources: SourceSummaryDto[] = [];
  private errorMessage: string | null = null;
  private errorDetails: string[] = [];
  private progressTimer: ReturnType<typeof setInterval> | null = null;
  private playRequestSeq = 0;

  constructor(options: {
    apiClient: ApiClient;
    getVideoElement: () => HTMLVideoElement;
    adapter?: PlayerAdapter;
    usingAvPlay?: boolean;
    callbacks?: PlayerControllerCallbacks;
  }) {
    this.apiClient = options.apiClient;
    this.callbacks = options.callbacks || {};
    this.stateManager = new PlayerStateManager();
    this.audioTrackManager = new AudioTrackManager();
    this.subtitleManager = new SubtitleManager();
    this.qualityManager = new QualityManager();
    this.playbackQueue = new PlaybackQueue();

    if (options.adapter) {
      this.adapter = options.adapter;
      this.usingAvPlay = Boolean(options.usingAvPlay);
    } else if (getGlobalAvPlay()) {
      this.adapter = new AVPlayAdapter();
      this.usingAvPlay = true;
    } else {
      this.adapter = new HTML5Adapter(options.getVideoElement);
      this.usingAvPlay = false;
    }

    this.seekController = new SeekController((deltaMs) => this.executeSeek(deltaMs), 250);

    this.lifecycleManager = new LifecycleManager({
      stateManager: this.stateManager,
      suspend: () => this.suspend(),
      restore: () => this.restore(),
      onResumeReady: () => this.play()
    });

    this.stateManager.onStateChange(() => {
      this.emitSnapshot();
    });

    this.adapter.setCallbacks({
      onBufferingStart: () => {
        this.buffering = true;
        this.emitSnapshot();
      },
      onBufferingComplete: () => {
        this.buffering = false;
        this.emitSnapshot();
      },
      onCurrentPlayTime: (ms: number) => {
        this.currentMs = ms;
        const d = this.adapter.getDuration();
        if (d > 0) this.durationMs = d;
        this.subtitleManager.onCurrentPlayTime(ms);
        this.emitSnapshot();
      },
      onStreamCompleted: () => {
        const nextEp = this.autoplayNext ? this.playbackQueue.advanceToNextEpisode() : null;
        if (nextEp && this.activeDetails) {
          this.reportProgress(true);
          this.playEpisode(
            this.activeDetails,
            nextEp,
            this.activeProfileId,
            this.activePreferredSubtitleLang,
            { skipCloseProgressReport: true }
          ).catch((err) => {
            const msg = formatFriendlyPlaybackError(err);
            this.errorMessage = msg;
            if (this.callbacks.onToast) {
              this.callbacks.onToast("Playback failed: " + msg);
            }
            this.emitSnapshot();
          });
        } else {
          this.stopAndClose(true);
        }
      },
      onError: (err: string) => {
        this.errorMessage = err;
        this.apiClient.sendTelemetry({
          level: "ERROR",
          component: "PlayerController",
          message: "Playback adapter error: " + err
        });
        if (this.callbacks.onToast) {
          this.callbacks.onToast("Playback error: " + err);
        }
        this.emitSnapshot();
      },
      onSubtitleChange: (durationMs: number, text: string) => {
        this.subtitleManager.onEmbeddedSubtitleChange(durationMs, text);
      }
    });
  }

  public isUsingAvPlay(): boolean {
    return this.usingAvPlay;
  }

  public setSubtitleOverlayTarget(target: TextOverlayTarget | null): void {
    this.subtitleManager.setOverlayTarget(target);
  }

  public setSubtitleAppearance(appearance: SubtitleAppearance): void {
    this.subtitleManager.setAppearance(appearance);
    this.subtitleManager.setOffsetMs(appearance.defaultDelayMs || 0);
    this.subtitleManager.onCurrentPlayTime(this.currentMs);
    this.emitSnapshot();
  }

  public setAutoplayNext(enabled: boolean): void {
    this.autoplayNext = Boolean(enabled);
    this.emitSnapshot();
  }

  public getActiveDetails(): TitleDetailsResponse | null {
    return this.activeDetails;
  }

  public getSnapshot(): PlayerSnapshot {
    return {
      open: this.isOpen,
      state: this.stateManager.getState(),
      usingAvPlay: this.usingAvPlay,
      title: this.displayTitle,
      sourceLabel: this.sourceLabel,
      currentMs: this.currentMs,
      durationMs: this.durationMs,
      buffering: this.buffering,
      audioTracks: this.audioTrackManager.getSupportedTracks(),
      allAudioTracks: this.audioTrackManager.getAllTracks(),
      activeAudioIndex: this.audioTrackManager.getActiveTrackIndex(),
      subtitles: this.subtitleManager.getTracks(),
      activeSubtitleId: this.subtitleManager.getActiveTrackId(),
      subtitleOffsetMs: this.subtitleManager.getOffsetMs(),
      subtitleAppearance: this.subtitleManager.getAppearance(),
      selectedSource: this.selectedSource,
      alternativeSources: this.alternativeSources.slice(),
      autoplayNext: this.autoplayNext,
      nextEpisode: this.playbackQueue.getNextEpisode(),
      errorMessage: this.errorMessage,
      errorDetails: this.errorDetails.slice()
    };
  }

  public async playTitle(
    details: TitleDetailsResponse,
    profileId = "default",
    preferredSubtitleLang = "en",
    sourceOverride?: SourceOverride | null
  ): Promise<void> {
    if (details.episodes && details.episodes.length > 0) {
      let targetEp = details.episodes[0];
      if (details.resumeEpisodeId) {
        const found = details.episodes.find(
          (e) => e.id === details.resumeEpisodeId || e.mediaId === details.resumeEpisodeId
        );
        if (found) targetEp = found;
      }
      this.playbackQueue.setEpisodes(details.episodes, targetEp.id);
      await this.playEpisode(details, targetEp, profileId, preferredSubtitleLang, {
        sourceOverride: sourceOverride || null
      });
      return;
    }
    this.playbackQueue.setEpisodes([], null);
    await this.playEpisode(details, null, profileId, preferredSubtitleLang, {
      sourceOverride: sourceOverride || null
    });
  }

  public async playEpisode(
    details: TitleDetailsResponse,
    episode: EpisodeDto | null,
    profileId = "default",
    preferredSubtitleLang = "en",
    options?: {
      skipCloseProgressReport?: boolean;
      sourceOverride?: SourceOverride | null;
      resumePositionMsOverride?: number;
    }
  ): Promise<void> {
    const reqSeq = ++this.playRequestSeq;
    await this.stopAndClose(false, options && options.skipCloseProgressReport === true, false);
    if (reqSeq !== this.playRequestSeq) {
      return;
    }

    this.activeDetails = details;
    this.activeEpisode = episode;
    this.activeSourceOverride = options && options.sourceOverride ? options.sourceOverride : null;
    this.activeProfileId = profileId;
    this.activePreferredSubtitleLang = preferredSubtitleLang;
    this.errorMessage = null;
    this.errorDetails = [];
    this.selectedSource = null;
    this.alternativeSources = [];

    if (details.episodes && details.episodes.length > 0 && episode) {
      this.playbackQueue.setEpisodes(details.episodes, episode.id);
    }

    const constraints = this.qualityManager.getConstraints();
    const override = this.activeSourceOverride;
    let resolved: PlaybackResolveOkResponse | PlaybackResolveExternalResponse;
    try {
      resolved = await this.apiClient.resolvePlayback({
        providerId: override ? override.providerId : details.providerId,
        mediaId: episode ? episode.mediaId : override ? override.mediaId : details.mediaId,
        canonicalId: details.canonicalId,
        episodeId: episode ? episode.id : null,
        profileId: profileId,
        lang: preferredSubtitleLang === "off" ? "en" : preferredSubtitleLang,
        sourceId: override && override.sourceId ? override.sourceId : null,
        maxWidth: constraints.maxWidth,
        maxHeight: constraints.maxHeight,
        maxBitrateBps: constraints.maxBitrateBps,
        supportedCodecs: constraints.supportedCodecs
      });
    } catch (err) {
      if (reqSeq !== this.playRequestSeq) {
        return;
      }
      this.isOpen = true;
      this.buffering = false;
      this.displayTitle = episode
        ? details.title + " - " + (episode.title || "Episode")
        : details.title;
      this.sourceLabel = override ? override.providerId : details.providerId;
      this.errorMessage = formatFriendlyPlaybackError(err);
      this.errorDetails = err instanceof ApiError && err.details ? err.details : [];
      this.emitSnapshot();
      throw err;
    }

    if (reqSeq !== this.playRequestSeq) {
      if (resolved.status === "OK" && resolved.sessionToken) {
        this.apiClient.closePlayback(resolved.sessionToken).catch(() => undefined);
      }
      return;
    }

    if (resolved.status === "EXTERNAL_APP_ONLY") {
      if (this.callbacks.onExternalAction) {
        this.callbacks.onExternalAction(resolved);
      }
      return;
    }

    const effectiveResolved =
      options && typeof options.resumePositionMsOverride === "number" && options.resumePositionMsOverride > 0
        ? { ...resolved, resumePositionMs: options.resumePositionMsOverride }
        : resolved;

    await this.startResolvedSession(details, episode, effectiveResolved, preferredSubtitleLang, reqSeq);
  }

  public async switchSource(source: SourceSummaryDto): Promise<void> {
    if (!this.activeDetails) return;
    const resumeAt = this.currentMs > 0 ? this.currentMs : 0;
    await this.playEpisode(
      this.activeDetails,
      this.activeEpisode,
      this.activeProfileId,
      this.activePreferredSubtitleLang,
      {
        sourceOverride: {
          providerId: source.providerId,
          mediaId: this.activeEpisode ? this.activeEpisode.mediaId : this.activeDetails.mediaId,
          sourceId: source.sourceId
        },
        resumePositionMsOverride: resumeAt
      }
    );
  }

  public async retryPlayback(): Promise<void> {
    if (!this.activeDetails) return;
    await this.playEpisode(
      this.activeDetails,
      this.activeEpisode,
      this.activeProfileId,
      this.activePreferredSubtitleLang,
      {
        sourceOverride: this.activeSourceOverride,
        resumePositionMsOverride: this.currentMs > 0 ? this.currentMs : undefined
      }
    );
  }

  private async startResolvedSession(
    details: TitleDetailsResponse,
    episode: EpisodeDto | null,
    resolved: PlaybackResolveOkResponse,
    preferredSubtitleLang: string,
    reqSeq: number
  ): Promise<void> {
    if (reqSeq !== this.playRequestSeq) {
      this.apiClient.closePlayback(resolved.sessionToken).catch(() => undefined);
      return;
    }
    this.sessionToken = resolved.sessionToken;
    this.isOpen = true;
    this.buffering = true;
    this.currentMs = resolved.resumePositionMs || 0;
    this.durationMs = (episode && episode.durationMs) || details.durationMs || 0;
    this.displayTitle = episode
      ? details.title + " - " + (episode.title || "Episode")
      : details.title;
    this.selectedSource = resolved.selectedSource;
    this.alternativeSources = resolved.alternativeSources || [];
    this.sourceLabel =
      resolved.selectedSource.label +
      " (" +
      resolved.container +
      (resolved.selectedSource.height ? " " + resolved.selectedSource.height + "p" : "") +
      ")";

    this.playbackQueue.setSources(resolved.selectedSource, resolved.alternativeSources);
    this.audioTrackManager.loadFromBackend(resolved.audioTracks);
    this.subtitleManager.setTracks(resolved.subtitles);

    if (
      resolved.subtitles &&
      resolved.subtitles.length > 0 &&
      preferredSubtitleLang.toLowerCase() !== "off"
    ) {
      const preferred =
        resolved.subtitles.find(
          (s) => s.lang && s.lang.toLowerCase() === preferredSubtitleLang.toLowerCase()
        ) || resolved.subtitles[0];
      this.subtitleManager
        .loadTrack(preferred, (url) => this.apiClient.fetchSubtitles(url))
        .catch(() => undefined);
    }

    this.emitSnapshot();

    const gatewayUrl = this.apiClient.resolveUrl(resolved.streamUrl);
    const targetToken = resolved.sessionToken;
    const isAborted = (): boolean =>
      !this.isOpen || this.sessionToken !== targetToken || reqSeq !== this.playRequestSeq;

    await this.stateManager.enqueue(async () => {
      if (isAborted()) {
        return;
      }
      try {
        await this.adapter.open(gatewayUrl);
        if (isAborted()) {
          try {
            await this.adapter.close();
          } catch (closeErr) {
            // Ignore close errors during abort
          }
          this.stateManager.reset();
          this.buffering = false;
          this.emitSnapshot();
          return;
        }
        this.stateManager.transition("IDLE");

        this.stateManager.transition("PREPARING");
        await this.adapter.prepareAsync();
        if (isAborted()) {
          try {
            await this.adapter.stop();
          } catch (stopErr) {
            // Ignore stop errors during abort
          }
          try {
            await this.adapter.close();
          } catch (closeErr) {
            // Ignore close errors during abort
          }
          this.stateManager.reset();
          this.buffering = false;
          this.emitSnapshot();
          return;
        }
        this.stateManager.transition("READY");

        const adapterTracks = this.adapter.getTracks();
        if (adapterTracks.length > 0) {
          this.audioTrackManager.mergeAdapterTracks(adapterTracks);
        }

        const dur = this.adapter.getDuration();
        if (dur > 0) this.durationMs = dur;

        if (resolved.resumePositionMs > 0 && typeof this.adapter.seekTo === "function") {
          await this.adapter.seekTo(resolved.resumePositionMs);
          if (isAborted()) {
            try {
              await this.adapter.stop();
            } catch (stopErr) {
              // Ignore stop errors during abort
            }
            try {
              await this.adapter.close();
            } catch (closeErr) {
              // Ignore close errors during abort
            }
            this.stateManager.reset();
            this.buffering = false;
            this.emitSnapshot();
            return;
          }
        }

        if (this.lifecycleManager.isHidden() || this.lifecycleManager.hasPendingSuspend()) {
          this.buffering = false;
          this.emitSnapshot();
          return;
        }

        await this.adapter.play();
        this.stateManager.transition("PLAYING");
        this.buffering = false;
        this.startProgressTimer();
        this.emitSnapshot();
      } catch (err) {
        this.stopProgressTimer();
        this.buffering = false;
        const msg = err instanceof Error ? err.message : String(err);
        this.errorMessage = msg;
        const tokenToClose = this.sessionToken;
        this.sessionToken = null;
        if (tokenToClose) {
          this.apiClient.closePlayback(tokenToClose).catch(() => undefined);
        }
        try {
          await this.adapter.stop();
        } catch (stopErr) {
          // Ignore stop errors during cleanup
        }
        try {
          await this.adapter.close();
        } catch (closeErr) {
          // Ignore close errors during cleanup
        }
        this.stateManager.reset();
        this.emitSnapshot();
        throw err;
      }
    });
  }

  public togglePlayPause(): Promise<void> {
    const state = this.stateManager.getState();
    if (state === "PLAYING") {
      return this.pause();
    }
    if (state === "PAUSED") {
      return this.play();
    }
    return Promise.resolve();
  }

  public play(): Promise<void> {
    return this.stateManager.enqueue(async () => {
      const state = this.stateManager.getState();
      if (state === "PAUSED" || state === "READY") {
        await this.adapter.play();
        this.stateManager.transition("PLAYING");
        this.buffering = false;
        this.startProgressTimer();
        this.emitSnapshot();
      }
    });
  }

  public pause(): Promise<void> {
    return this.stateManager.enqueue(async () => {
      if (this.stateManager.getState() === "PLAYING") {
        await this.adapter.pause();
        this.stateManager.transition("PAUSED");
        this.reportProgress(false);
      }
    });
  }

  public suspend(): Promise<void> {
    return this.stateManager.enqueue(async () => {
      const state = this.stateManager.getState();
      if (state === "PLAYING") {
        await this.adapter.suspend();
        this.stateManager.transition("SUSPENDED_PLAYING");
      } else if (state === "PAUSED") {
        await this.adapter.suspend();
        this.stateManager.transition("SUSPENDED_PAUSED");
      }
    });
  }

  public restore(): Promise<void> {
    return this.stateManager.enqueue(async () => {
      const state = this.stateManager.getState();
      if (state === "SUSPENDED_PLAYING") {
        await this.adapter.restore();
        this.stateManager.transition("PLAYING");
      } else if (state === "SUSPENDED_PAUSED") {
        await this.adapter.restore();
        this.stateManager.transition("PAUSED");
      }
    });
  }

  public seekRelative(deltaMs: number): void {
    this.seekController.requestSeek(deltaMs);
  }

  private executeSeek(deltaMs: number): Promise<void> {
    return this.stateManager.enqueue(async () => {
      const state = this.stateManager.getState();
      if (state !== "PLAYING" && state !== "PAUSED") {
        return;
      }
      if (deltaMs > 0) {
        await this.adapter.jumpForward(deltaMs);
      } else if (deltaMs < 0) {
        await this.adapter.jumpBackward(Math.abs(deltaMs));
      }
      this.currentMs = this.adapter.getCurrentTime();
      this.subtitleManager.onCurrentPlayTime(this.currentMs);
      this.emitSnapshot();
    });
  }

  public async selectAudioTrack(trackIndex: number): Promise<boolean> {
    const target = this.audioTrackManager.getAllTracks().find((t) => t.index === trackIndex);
    const originalTrackIndex = this.audioTrackManager.getActiveTrackIndex();
    const ok = await this.audioTrackManager.selectAudioTrack(trackIndex, this.adapter);
    if (ok) {
      this.emitSnapshot();
      return true;
    }

    if (target && !target.supported) {
      if (this.callbacks.onToast) {
        this.callbacks.onToast("Audio format " + (target.codec || "unsupported") + " is not supported by this TV.");
      }
      this.emitSnapshot();
      return false;
    }

    if (this.usingAvPlay && target) {
      const recovered = await this.reopenForAudioTrackSwitch(trackIndex, originalTrackIndex);
      if (recovered) {
        this.emitSnapshot();
        return true;
      }
    }

    if (target && this.callbacks.onToast) {
      this.callbacks.onToast("Audio track switch unavailable mid-stream; active track unchanged.");
    }
    this.emitSnapshot();
    return false;
  }

  public async selectSubtitleTrack(trackId: string | null): Promise<void> {
    if (!trackId) {
      this.subtitleManager.setActiveTrackId(null);
      this.emitSnapshot();
      return;
    }
    const track = this.subtitleManager.getTracks().find((t) => t.trackId === trackId) || null;
    await this.subtitleManager.loadTrack(track, (url) => this.apiClient.fetchSubtitles(url));
    this.subtitleManager.onCurrentPlayTime(this.currentMs);
    this.emitSnapshot();
  }

  public setSubtitleOffsetMs(offsetMs: number): void {
    this.subtitleManager.setOffsetMs(offsetMs);
    this.subtitleManager.onCurrentPlayTime(this.currentMs);
    this.emitSnapshot();
  }

  public resetSubtitleOffset(): void {
    this.subtitleManager.resetOffset();
    this.subtitleManager.onCurrentPlayTime(this.currentMs);
    this.emitSnapshot();
  }

  public async stopAndClose(
    completed = false,
    skipProgressReport = false,
    bumpPlaySeq = true
  ): Promise<void> {
    if (bumpPlaySeq) {
      this.playRequestSeq += 1;
    }
    this.seekController.cancel();
    this.stopProgressTimer();

    const tokenToClose = this.sessionToken;
    const hadOpen = this.isOpen;

    if (!skipProgressReport && hadOpen && this.activeDetails) {
      const dur = this.durationMs || this.adapter.getDuration();
      const pos = this.currentMs || this.adapter.getCurrentTime();
      const isCompleted = completed || (dur > 0 && pos >= dur * 0.9);
      this.reportProgress(isCompleted);
    }

    this.sessionToken = null;
    this.isOpen = false;
    this.buffering = false;
    this.errorMessage = null;
    this.errorDetails = [];
    this.selectedSource = null;
    this.alternativeSources = [];
    this.subtitleManager.clear();
    this.audioTrackManager.clear();

    await this.stateManager.enqueue(async () => {
      if (this.stateManager.getState() !== "NONE") {
        try {
          await this.adapter.stop();
        } catch (e) {
          // Ignore stop errors during teardown
        }
        try {
          await this.adapter.close();
        } catch (e) {
          // Ignore close errors during teardown
        }
        this.stateManager.reset();
      }
    });

    if (tokenToClose) {
      this.apiClient.closePlayback(tokenToClose).catch(() => undefined);
    }

    this.emitSnapshot();
  }

  public dispose(): void {
    this.stopProgressTimer();
    this.seekController.cancel();
    this.lifecycleManager.dispose();
  }

  private startProgressTimer(): void {
    this.stopProgressTimer();
    this.progressTimer = setInterval(() => {
      if (this.isOpen && this.stateManager.getState() === "PLAYING") {
        this.reportProgress(false);
      }
    }, 10000);
  }

  private stopProgressTimer(): void {
    if (this.progressTimer !== null) {
      clearInterval(this.progressTimer);
      this.progressTimer = null;
    }
  }

  private reportProgress(completed: boolean): void {
    if (!this.activeDetails) return;
    const pos = Math.max(0, Math.floor(this.currentMs));
    const dur = Math.max(0, Math.floor(this.durationMs));
    const override = this.activeSourceOverride;
    this.apiClient
      .reportProgress({
        profileId: this.activeProfileId,
        canonicalId: this.activeDetails.canonicalId,
        providerId: override ? override.providerId : this.activeDetails.providerId,
        mediaId: this.activeEpisode
          ? this.activeEpisode.mediaId
          : override
          ? override.mediaId
          : this.activeDetails.mediaId,
        episodeId: this.activeEpisode ? this.activeEpisode.id : null,
        title: this.activeDetails.title,
        posterArtworkToken: this.activeDetails.posterArtworkToken || null,
        positionMs: pos,
        durationMs: dur,
        completed: completed
      })
      .catch(() => undefined);
  }

  private async reopenForAudioTrackSwitch(
    trackIndex: number,
    fallbackTrackIndex: number | null
  ): Promise<boolean> {
    const token = this.sessionToken;
    const selectedSource = this.selectedSource;
    if (!token || !selectedSource) {
      return false;
    }

    const resumeMs = Math.max(this.currentMs, this.adapter.getCurrentTime());
    const subtitleTrackId = this.subtitleManager.getActiveTrackId();
    const subtitleOffsetMs = this.subtitleManager.getOffsetMs();
    const shouldResumePlayback = this.stateManager.getState() === "PLAYING";
    const gatewayUrl = this.apiClient.resolveUrl("/gateway/" + token + "/master");

    const reopen = async (nextTrackIndex: number | null): Promise<boolean> => {
      try {
        this.stopProgressTimer();
        this.buffering = true;
        this.emitSnapshot();

        try {
          await this.adapter.stop();
        } catch (_err) {
          // Ignore stop errors during audio-track reopen.
        }
        try {
          await this.adapter.close();
        } catch (_err) {
          // Ignore close errors during audio-track reopen.
        }

        this.stateManager.reset();
        await this.adapter.open(gatewayUrl);
        this.stateManager.transition("IDLE");
        this.stateManager.transition("PREPARING");
        await this.adapter.prepareAsync();
        this.stateManager.transition("READY");

        const adapterTracks = this.adapter.getTracks();
        if (adapterTracks.length > 0) {
          this.audioTrackManager.mergeAdapterTracks(adapterTracks);
        }

        if (nextTrackIndex !== null) {
          const selected = await this.audioTrackManager.selectAudioTrack(nextTrackIndex, this.adapter);
          if (!selected) {
            return false;
          }
        }

        const dur = this.adapter.getDuration();
        if (dur > 0) {
          this.durationMs = dur;
        }

        if (resumeMs > 0 && typeof this.adapter.seekTo === "function") {
          await this.adapter.seekTo(resumeMs);
        }

        if (subtitleTrackId) {
          this.subtitleManager.setActiveTrackId(subtitleTrackId);
        }
        this.subtitleManager.setOffsetMs(subtitleOffsetMs);
        this.subtitleManager.onCurrentPlayTime(resumeMs);

        if (this.lifecycleManager.isHidden() || this.lifecycleManager.hasPendingSuspend()) {
          this.buffering = false;
          this.emitSnapshot();
          return true;
        }

        await this.adapter.play();
        this.stateManager.transition("PLAYING");
        if (!shouldResumePlayback) {
          await this.adapter.pause();
          this.stateManager.transition("PAUSED");
        } else {
          this.startProgressTimer();
        }

        this.currentMs = resumeMs;
        this.buffering = false;
        return true;
      } catch (_err) {
        try {
          await this.adapter.stop();
        } catch (_stopErr) {
          // Ignore stop errors during audio-track reopen cleanup.
        }
        try {
          await this.adapter.close();
        } catch (_closeErr) {
          // Ignore close errors during audio-track reopen cleanup.
        }
        this.stateManager.reset();
        this.buffering = false;
        return false;
      }
    };

    const switched = await this.stateManager.enqueue(() => reopen(trackIndex));
    if (switched) {
      return true;
    }

    if (fallbackTrackIndex === null || fallbackTrackIndex === trackIndex) {
      return false;
    }

    await this.stateManager.enqueue(() => reopen(fallbackTrackIndex));
    return false;
  }

  private emitSnapshot(): void {
    if (this.callbacks.onSnapshot) {
      this.callbacks.onSnapshot(this.getSnapshot());
    }
  }
}
