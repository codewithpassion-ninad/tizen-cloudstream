import { h } from "preact";
import { useEffect, useRef } from "preact/hooks";
import {
  SourceSummaryDto,
  SubtitleAppearance,
  SubtitleBackgroundMode,
  SubtitleFontSize
} from "../api/types";
import { PlayerSnapshot } from "../player/PlayerController";
import { Icon } from "./Icons";

export type PlayerDrawerKind = "audio" | "subtitles" | "sources" | null;

interface PlayerOverlayProps {
  snapshot: PlayerSnapshot;
  hudVisible: boolean;
  activeDrawer: PlayerDrawerKind;
  onSetDrawer: (drawer: PlayerDrawerKind) => void;
  onTogglePlayPause: () => void;
  onSeekRelative: (deltaMs: number) => void;
  onSelectAudioTrack: (trackIndex: number) => void;
  onSelectSubtitleTrack: (trackId: string | null) => void;
  onAdjustSubtitleOffset: (deltaMs: number) => void;
  onResetSubtitleOffset: () => void;
  onUpdateSubtitleAppearance: (appearance: SubtitleAppearance) => void;
  onSwitchSource: (source: SourceSummaryDto) => void;
  onRetryPlayback: () => void;
  onChooseSourceFromError: () => void;
  onPlayNextEpisode: () => void;
  onZapChannel?: (delta: -1 | 1) => void;
  onClose: () => void;
  onUserActivity: () => void;
  onBindVideoRef: (el: HTMLVideoElement | null) => void;
  onBindSubtitleRef: (el: HTMLDivElement | null) => void;
}

function formatMs(ms: number): string {
  if (!ms || isNaN(ms) || ms < 0) return "00:00";
  const totalSec = Math.floor(ms / 1000);
  const hrs = Math.floor(totalSec / 3600);
  const min = Math.floor((totalSec % 3600) / 60);
  const sec = totalSec % 60;
  const mm = (min < 10 ? "0" : "") + min;
  const ss = (sec < 10 ? "0" : "") + sec;
  return hrs > 0 ? hrs + ":" + mm + ":" + ss : mm + ":" + ss;
}

function formatSourceSummary(s: SourceSummaryDto): string {
  const parts: string[] = [s.label];
  if (s.height) parts.push(s.height + "p");
  if (s.container) parts.push(s.container);
  if (s.videoCodec) parts.push(s.videoCodec.toUpperCase());
  if (s.audioCodec) parts.push(s.audioCodec.toUpperCase());
  return parts.join(" • ");
}

export function PlayerOverlay(props: PlayerOverlayProps) {
  const {
    snapshot,
    hudVisible,
    activeDrawer,
    onSetDrawer,
    onTogglePlayPause,
    onSeekRelative,
    onSelectAudioTrack,
    onSelectSubtitleTrack,
    onAdjustSubtitleOffset,
    onResetSubtitleOffset,
    onUpdateSubtitleAppearance,
    onSwitchSource,
    onRetryPlayback,
    onChooseSourceFromError,
    onPlayNextEpisode,
    onZapChannel,
    onClose,
    onUserActivity,
    onBindVideoRef,
    onBindSubtitleRef
  } = props;

  const videoRef = useRef<HTMLVideoElement | null>(null);
  const subtitleRef = useRef<HTMLDivElement | null>(null);

  useEffect(() => {
    onBindVideoRef(videoRef.current);
  }, [onBindVideoRef]);

  useEffect(() => {
    onBindSubtitleRef(subtitleRef.current);
  }, [onBindSubtitleRef]);

  const pct =
    snapshot.durationMs > 0
      ? Math.min(100, Math.max(0, (snapshot.currentMs / snapshot.durationMs) * 100))
      : 0;

  const activeSub = snapshot.subtitles.find((s) => s.trackId === snapshot.activeSubtitleId);
  const allAudio = snapshot.allAudioTracks || snapshot.audioTracks;
  const activeAudio = allAudio.find((a) => a.index === snapshot.activeAudioIndex);
  const isPlaying = snapshot.state === "PLAYING";
  const allSources: SourceSummaryDto[] = [];
  if (snapshot.selectedSource) allSources.push(snapshot.selectedSource);
  if (snapshot.alternativeSources && snapshot.alternativeSources.length > 0) {
    for (let i = 0; i < snapshot.alternativeSources.length; i++) {
      allSources.push(snapshot.alternativeSources[i]);
    }
  }
  const appearance: SubtitleAppearance = snapshot.subtitleAppearance || {
    fontSize: "medium",
    color: "#FFFFFF",
    background: "translucent",
    defaultDelayMs: 0
  };

  const showHud = hudVisible || Boolean(snapshot.errorMessage) || activeDrawer !== null;

  return (
    <div
      id="player-overlay"
      class={"player-overlay" + (snapshot.open ? "" : " hidden")}
      onMouseMove={onUserActivity}
      onClick={onUserActivity}
    >
      <object
        id="av-player"
        type="application/avplayer"
        class={"video-surface" + (snapshot.open && snapshot.usingAvPlay ? "" : " hidden")}
      />
      <video
        id="html-player"
        ref={videoRef}
        class={"video-surface" + (snapshot.open && !snapshot.usingAvPlay ? "" : " hidden")}
        playsInline
      />

      <div
        id="subtitle-overlay"
        ref={subtitleRef}
        class={"subtitle-overlay" + (snapshot.open ? "" : " hidden")}
      />

      {snapshot.errorMessage ? (
        <div id="player-error-recovery" class="player-error-modal" role="alert">
          <div class="player-error-box">
            <div class="player-error-header">
              <div class="player-error-icon" aria-hidden="true">
                <Icon name="alert" size={28} />
              </div>
              <div>
                <div class="browse-eyebrow player-error-eyebrow">PLAYBACK INTERRUPTED</div>
                <h2>Playback Could Not Start</h2>
              </div>
            </div>
            <p class="player-error-message">{snapshot.errorMessage}</p>
            {snapshot.errorDetails && snapshot.errorDetails.length > 0 ? (
              <ul class="player-error-details">
                {snapshot.errorDetails.slice(0, 4).map((d, idx) => (
                  <li key={idx}>{d}</li>
                ))}
              </ul>
            ) : null}
            <div class="player-error-actions">
              <button
                id="btn-error-retry"
                type="button"
                class="focusable primary-btn btn-with-icon"
                onClick={onRetryPlayback}
              >
                <Icon name="refresh" size={18} />
                <span>Retry</span>
              </button>
              <button
                id="btn-error-choose-source"
                type="button"
                class="focusable secondary-btn btn-with-icon"
                onClick={onChooseSourceFromError}
              >
                <Icon name="layers" size={18} />
                <span>Choose Another Source</span>
              </button>
              <button
                id="btn-error-back"
                type="button"
                class="focusable secondary-btn btn-with-icon"
                onClick={onClose}
              >
                <Icon name="back" size={18} />
                <span>Back to Details</span>
              </button>
            </div>
          </div>
        </div>
      ) : null}

      <div id="player-hud" class={"player-hud" + (showHud ? "" : " hidden")}>
        <div class="hud-top">
          <div class="hud-top-bar">
            <div class="hud-title-block">
              <div id="player-title" class="player-title">
                {snapshot.title || "Playing"}
              </div>
              <div class="hud-source-row">
                <div id="player-source" class="player-source">
                  {snapshot.sourceLabel}
                </div>
                {snapshot.buffering ? (
                  <span class="hud-buffering-pill">Buffering</span>
                ) : null}
              </div>
            </div>
            <button
              id="btn-back-player-top"
              type="button"
              class="focusable hud-btn btn-with-icon"
              onClick={onClose}
            >
              <Icon name="back" size={16} />
              <span>Back</span>
            </button>
          </div>
        </div>

        {activeDrawer ? (
          <div id="player-drawer" class="player-drawer" role="dialog" aria-label="Player Settings">
            <div class="header-row player-drawer-header">
              <div class="player-drawer-title">
                <Icon
                  name={
                    activeDrawer === "audio"
                      ? "audio"
                      : activeDrawer === "subtitles"
                      ? "subtitles"
                      : "layers"
                  }
                  size={20}
                />
                <h3>
                  {activeDrawer === "audio"
                    ? "Audio Track"
                    : activeDrawer === "subtitles"
                    ? "Subtitles & Appearance"
                    : "Switch Stream Source"}
                </h3>
              </div>
              <button
                id="btn-close-drawer"
                type="button"
                class="focusable secondary-btn btn-with-icon"
                onClick={() => onSetDrawer(null)}
              >
                <Icon name="check" size={16} />
                <span>Done</span>
              </button>
            </div>

            {activeDrawer === "audio" ? (
              <div class="drawer-list">
                {allAudio.length === 0 ? (
                  <p class="muted">No alternate audio tracks reported for this stream.</p>
                ) : (
                  allAudio.map((track) => {
                    const isSelected = track.index === snapshot.activeAudioIndex;
                    return (
                      <button
                        key={track.trackId + ":" + track.index}
                        type="button"
                        class={
                          "focusable drawer-item-btn" +
                          (isSelected ? " selected" : "") +
                          (!track.supported ? " is-unavailable" : "")
                        }
                        disabled={!track.supported}
                        onClick={() => onSelectAudioTrack(track.index)}
                      >
                        <span>
                          {track.label}
                          {track.codec ? " (" + track.codec.toUpperCase() + ")" : ""}
                        </span>
                        <span class={!track.supported ? "badge-warn" : isSelected ? "badge-ok" : "muted"}>
                          {!track.supported ? "Unsupported" : isSelected ? "Active" : "Select"}
                        </span>
                      </button>
                    );
                  })
                )}
              </div>
            ) : null}

            {activeDrawer === "subtitles" ? (
              <div class="drawer-subs-panel">
                <div class="drawer-list drawer-subs-list">
                  <button
                    type="button"
                    class={"focusable drawer-item-btn" + (!snapshot.activeSubtitleId ? " selected" : "")}
                    onClick={() => onSelectSubtitleTrack(null)}
                  >
                    <span>Off</span>
                    <span class={!snapshot.activeSubtitleId ? "badge-ok" : "muted"}>
                      {!snapshot.activeSubtitleId ? "Active" : "Select"}
                    </span>
                  </button>
                  {snapshot.subtitles.map((sub) => {
                    const isSelected = sub.trackId === snapshot.activeSubtitleId;
                    return (
                      <button
                        key={sub.trackId}
                        type="button"
                        class={"focusable drawer-item-btn" + (isSelected ? " selected" : "")}
                        onClick={() => onSelectSubtitleTrack(sub.trackId)}
                      >
                        <span>
                          {sub.label} ({sub.lang.toUpperCase()} • {sub.format.toUpperCase()})
                        </span>
                        <span class={isSelected ? "badge-ok" : "muted"}>
                          {isSelected ? "Active" : "Select"}
                        </span>
                      </button>
                    );
                  })}
                </div>

                <div class="settings-label">
                  Subtitle Sync Offset:{" "}
                  <strong>
                    {snapshot.subtitleOffsetMs >= 0 ? "+" : ""}
                    {snapshot.subtitleOffsetMs}ms
                  </strong>
                </div>
                <div class="chip-row drawer-chip-group">
                  <button
                    id="btn-sub-delay-minus"
                    type="button"
                    class="focusable chip-btn"
                    onClick={() => onAdjustSubtitleOffset(-250)}
                  >
                    -250ms
                  </button>
                  <button
                    id="btn-sub-delay-reset"
                    type="button"
                    class="focusable chip-btn"
                    onClick={onResetSubtitleOffset}
                  >
                    Reset
                  </button>
                  <button
                    id="btn-sub-delay-plus"
                    type="button"
                    class="focusable chip-btn"
                    onClick={() => onAdjustSubtitleOffset(250)}
                  >
                    +250ms
                  </button>
                </div>

                <div class="settings-label">Size &amp; Background</div>
                <div class="chip-row">
                  {(["small", "medium", "large"] as SubtitleFontSize[]).map((sz) => (
                    <button
                      key={sz}
                      type="button"
                      class={"focusable chip-btn" + (appearance.fontSize === sz ? " selected" : "")}
                      onClick={() =>
                        onUpdateSubtitleAppearance({ ...appearance, fontSize: sz })
                      }
                    >
                      {sz.charAt(0).toUpperCase() + sz.slice(1)}
                    </button>
                  ))}
                  {(["none", "translucent", "solid"] as SubtitleBackgroundMode[]).map((bg) => (
                    <button
                      key={bg}
                      type="button"
                      class={"focusable chip-btn" + (appearance.background === bg ? " selected" : "")}
                      onClick={() =>
                        onUpdateSubtitleAppearance({ ...appearance, background: bg })
                      }
                    >
                      Bg: {bg}
                    </button>
                  ))}
                </div>
              </div>
            ) : null}

            {activeDrawer === "sources" ? (
              <div class="drawer-list">
                {allSources.length === 0 ? (
                  <p class="muted">No alternative sources reported for this playback session.</p>
                ) : (
                  allSources.map((src) => {
                    const isCurrent =
                      snapshot.selectedSource && snapshot.selectedSource.sourceId === src.sourceId;
                    return (
                      <button
                        key={src.sourceId}
                        type="button"
                        class={"focusable drawer-item-btn" + (isCurrent ? " selected" : "")}
                        onClick={() => {
                          onSetDrawer(null);
                          onSwitchSource(src);
                        }}
                      >
                        <span>{formatSourceSummary(src)}</span>
                        <span class={isCurrent ? "badge-ok" : "muted"}>
                          {isCurrent ? "Active" : "Switch"}
                        </span>
                      </button>
                    );
                  })
                )}
              </div>
            ) : null}
          </div>
        ) : null}

        <div class="hud-bottom">
          <div class="hud-bottom-dock">
            <div class="progress-track">
              <div id="progress-fill" class="progress-fill" style={{ width: pct + "%" }} />
            </div>
            <div class="hud-controls">
              <button
                id="btn-rw"
                type="button"
                class="focusable hud-btn btn-with-icon"
                onClick={() => onSeekRelative(-15000)}
              >
                <Icon name="rewind" size={16} />
                <span>-15s</span>
              </button>
              <button
                id="btn-playpause"
                type="button"
                class="focusable hud-btn primary-hud-btn btn-with-icon"
                onClick={onTogglePlayPause}
              >
                <Icon name={isPlaying ? "pause" : "play"} size={16} />
                <span>{isPlaying ? "Pause" : "Play"}</span>
              </button>
              <button
                id="btn-ff"
                type="button"
                class="focusable hud-btn btn-with-icon"
                onClick={() => onSeekRelative(15000)}
              >
                <Icon name="forward" size={16} />
                <span>+15s</span>
              </button>
              <button
                id="btn-audio"
                type="button"
                class={"focusable hud-btn btn-with-icon" + (activeDrawer === "audio" ? " selected" : "")}
                onClick={() => onSetDrawer(activeDrawer === "audio" ? null : "audio")}
              >
                <Icon name="audio" size={16} />
                <span>Audio: {activeAudio ? activeAudio.label : "Default"}</span>
              </button>
              <button
                id="btn-subs"
                type="button"
                class={"focusable hud-btn btn-with-icon" + (activeDrawer === "subtitles" ? " selected" : "")}
                onClick={() => onSetDrawer(activeDrawer === "subtitles" ? null : "subtitles")}
              >
                <Icon name="subtitles" size={16} />
                <span>Subs: {activeSub ? activeSub.label : "Off"}</span>
              </button>
              <button
                id="btn-sources"
                type="button"
                class={"focusable hud-btn btn-with-icon" + (activeDrawer === "sources" ? " selected" : "")}
                onClick={() => onSetDrawer(activeDrawer === "sources" ? null : "sources")}
              >
                <Icon name="layers" size={16} />
                <span>Source ({allSources.length || 1})</span>
              </button>
              {onZapChannel ? (
                <button
                  id="btn-prev-ch"
                  type="button"
                  class="focusable hud-btn btn-with-icon"
                  onClick={() => onZapChannel(-1)}
                >
                  <Icon name="rewind" size={16} />
                  <span>Prev CH</span>
                </button>
              ) : null}
              {onZapChannel ? (
                <button
                  id="btn-next-ch"
                  type="button"
                  class="focusable hud-btn btn-with-icon"
                  onClick={() => onZapChannel(1)}
                >
                  <Icon name="forward" size={16} />
                  <span>Next CH</span>
                </button>
              ) : null}
              {snapshot.nextEpisode ? (
                <button
                  id="btn-next-ep"
                  type="button"
                  class="focusable hud-btn btn-with-icon"
                  onClick={onPlayNextEpisode}
                >
                  <Icon name="forward" size={16} />
                  <span>Next Ep</span>
                </button>
              ) : null}
              <button
                id="btn-back-player"
                type="button"
                class="focusable hud-btn btn-with-icon"
                onClick={onClose}
              >
                <Icon name="back" size={16} />
                <span>Back</span>
              </button>
              <span id="player-time" class="player-time">
                {formatMs(snapshot.currentMs)} / {formatMs(snapshot.durationMs)}
              </span>
            </div>
          </div>
        </div>
      </div>
    </div>
  );
}
