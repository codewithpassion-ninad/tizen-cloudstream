import assert from "node:assert/strict";
import test from "node:test";
import { AudioTrackManager, isAudioCodecSupported } from "../src/player/AudioTrackManager";
import { LifecycleManager } from "../src/player/LifecycleManager";
import { PlaybackQueue } from "../src/player/PlaybackQueue";
import { PlayerStateManager } from "../src/player/PlayerStateManager";
import { QualityManager } from "../src/player/QualityManager";
import { SeekController } from "../src/player/SeekController";
import { SubtitleManager } from "../src/player/SubtitleManager";

test("PlayerStateManager enforces 8-state FSM transitions", () => {
  const fsm = new PlayerStateManager();
  assert.equal(fsm.getState(), "NONE");

  // Valid movie lifecycle: NONE -> IDLE -> PREPARING -> READY -> PLAYING -> PAUSED -> PLAYING -> NONE
  assert.equal(fsm.transition("IDLE"), "IDLE");
  assert.equal(fsm.transition("PREPARING"), "PREPARING");
  assert.equal(fsm.transition("READY"), "READY");
  assert.equal(fsm.transition("PLAYING"), "PLAYING");
  assert.equal(fsm.transition("PAUSED"), "PAUSED");
  assert.equal(fsm.transition("SUSPENDED_PAUSED"), "SUSPENDED_PAUSED");
  assert.equal(fsm.transition("PAUSED"), "PAUSED");
  assert.equal(fsm.transition("PLAYING"), "PLAYING");
  assert.equal(fsm.transition("SUSPENDED_PLAYING"), "SUSPENDED_PLAYING");
  assert.equal(fsm.transition("PLAYING"), "PLAYING");
  assert.equal(fsm.transition("NONE"), "NONE");

  // Invalid transitions throw
  assert.throws(() => fsm.transition("PLAYING"), /Invalid player state transition/);
  fsm.transition("IDLE");
  assert.throws(() => fsm.transition("READY"), /Invalid player state transition/);
  assert.throws(() => fsm.transition("PLAYING"), /Invalid player state transition/);
  fsm.transition("PREPARING");
  fsm.transition("READY");
  assert.throws(() => fsm.transition("PAUSED"), /Invalid player state transition/);
  fsm.transition("PLAYING");
  assert.throws(() => fsm.transition("SUSPENDED_PAUSED"), /Invalid player state transition/);
  fsm.reset();
  assert.equal(fsm.getState(), "NONE");
});

test("PlayerStateManager serializes commands in strict FIFO order and survives errors", async () => {
  const fsm = new PlayerStateManager();
  const events: string[] = [];

  const p1 = fsm.enqueue(async () => {
    events.push("start-1");
    await new Promise((r) => setTimeout(r, 30));
    events.push("end-1");
    return 1;
  });

  const p2 = fsm.enqueue(async () => {
    events.push("start-2");
    throw new Error("boom-2");
  });

  const p3 = fsm.enqueue(async () => {
    events.push("start-3");
    await new Promise((r) => setTimeout(r, 5));
    events.push("end-3");
    return 3;
  });

  assert.equal(await p1, 1);
  await assert.rejects(p2, /boom-2/);
  assert.equal(await p3, 3);

  assert.deepEqual(events, ["start-1", "end-1", "start-2", "start-3", "end-3"]);
});

test("LifecycleManager handles visibilitychange suspend/restore and setScreenSaver", async () => {
  const fsm = new PlayerStateManager();
  const screenSaverCalls: number[] = [];
  const listeners: Record<string, Array<() => void>> = {};

  const mockDoc = {
    hidden: false,
    visibilityState: "visible" as DocumentVisibilityState,
    addEventListener(type: string, fn: () => void) {
      if (!listeners[type]) listeners[type] = [];
      listeners[type].push(fn);
    },
    removeEventListener(type: string, fn: () => void) {
      listeners[type] = (listeners[type] || []).filter((f) => f !== fn);
    }
  };

  const mockAppCommon = {
    AppCommonScreenSaverState: { SCREEN_SAVER_OFF: 0, SCREEN_SAVER_ON: 1 },
    setScreenSaver(state: number) {
      screenSaverCalls.push(state);
    }
  };

  const lifecycle = new LifecycleManager({
    stateManager: fsm,
    doc: mockDoc as unknown as Document,
    getAppCommon: () => mockAppCommon,
    suspend: async () => {
      const s = fsm.getState();
      if (s === "PLAYING") fsm.transition("SUSPENDED_PLAYING");
      else if (s === "PAUSED") fsm.transition("SUSPENDED_PAUSED");
    },
    restore: async () => {
      const s = fsm.getState();
      if (s === "SUSPENDED_PLAYING") fsm.transition("PLAYING");
      else if (s === "SUSPENDED_PAUSED") fsm.transition("PAUSED");
    }
  });

  // Transition to PLAYING -> disables screensaver (0)
  fsm.transition("IDLE");
  fsm.transition("PREPARING");
  fsm.transition("READY");
  fsm.transition("PLAYING");
  assert.equal(lifecycle.isScreenSaverEnabled(), false);
  assert.equal(screenSaverCalls[screenSaverCalls.length - 1], 0);

  // Hide document -> SUSPENDED_PLAYING + SCREEN_SAVER_ON (1)
  mockDoc.hidden = true;
  mockDoc.visibilityState = "hidden";
  await lifecycle.handleVisibilityChange();
  assert.equal(fsm.getState(), "SUSPENDED_PLAYING");
  assert.equal(lifecycle.isScreenSaverEnabled(), true);
  assert.equal(screenSaverCalls[screenSaverCalls.length - 1], 1);

  // Show document -> PLAYING + SCREEN_SAVER_OFF (0)
  mockDoc.hidden = false;
  mockDoc.visibilityState = "visible";
  await lifecycle.handleVisibilityChange();
  assert.equal(fsm.getState(), "PLAYING");
  assert.equal(lifecycle.isScreenSaverEnabled(), false);
  assert.equal(screenSaverCalls[screenSaverCalls.length - 1], 0);

  // Pause -> SCREEN_SAVER_ON (1), hide -> SUSPENDED_PAUSED, show -> PAUSED (screensaver stays ON)
  fsm.transition("PAUSED");
  assert.equal(lifecycle.isScreenSaverEnabled(), true);
  mockDoc.hidden = true;
  mockDoc.visibilityState = "hidden";
  await lifecycle.handleVisibilityChange();
  assert.equal(fsm.getState(), "SUSPENDED_PAUSED");
  mockDoc.hidden = false;
  mockDoc.visibilityState = "visible";
  await lifecycle.handleVisibilityChange();
  assert.equal(fsm.getState(), "PAUSED");
  assert.equal(lifecycle.isScreenSaverEnabled(), true);

  lifecycle.dispose();
});

test("AudioTrackManager filters out DTS/TrueHD tracks and blocks selecting unsupported tracks", async () => {
  assert.equal(isAudioCodecSupported("aac"), true);
  assert.equal(isAudioCodecSupported("eac3"), true);
  assert.equal(isAudioCodecSupported("DTS-HD MA"), false);
  assert.equal(isAudioCodecSupported("dca"), false);

  const mgr = new AudioTrackManager();
  const supported = mgr.loadFromBackend([
    { trackId: "a0", lang: "en", label: "English DTS", codec: "dts", supported: false },
    { trackId: "a1", lang: "en", label: "English AAC", codec: "aac", supported: true },
    { trackId: "a2", lang: "es", label: "Spanish AC3", codec: "ac3", supported: true },
    { trackId: "a3", lang: "fr", label: "French DCA", codec: "dca", supported: true }
  ]);

  assert.equal(supported.length, 2);
  assert.deepEqual(
    supported.map((t) => t.trackId),
    ["a1", "a2"]
  );
  assert.equal(mgr.getActiveTrackIndex(), 1);

  const selectedCalls: number[] = [];
  const mockAdapter = {
    selectAudioTrack(idx: number) {
      selectedCalls.push(idx);
    }
  };

  assert.equal(await mgr.selectAudioTrack(0, mockAdapter), false);
  assert.equal(await mgr.selectAudioTrack(3, mockAdapter), false);
  assert.equal(await mgr.selectAudioTrack(2, mockAdapter), true);
  assert.deepEqual(selectedCalls, [2]);
  assert.equal(mgr.getActiveTrackIndex(), 2);
});

test("SubtitleManager syncs cues, applies offsetMs, and writes strictly to textContent", () => {
  const mgr = new SubtitleManager();
  let innerHtmlSetterCalled = false;
  const overlay = {
    _text: "" as string | null,
    get textContent() {
      return this._text;
    },
    set textContent(v: string | null) {
      this._text = v;
    },
    set innerHTML(_v: string) {
      innerHtmlSetterCalled = true;
    }
  };

  mgr.setOverlayTarget(overlay);
  mgr.setCues([
    { startMs: 1000, endMs: 3000, text: "<script>alert(1)</script>Hello" },
    { startMs: 4000, endMs: 6000, text: "Second line" }
  ]);

  assert.equal(mgr.onCurrentPlayTime(500), "");
  assert.equal(overlay.textContent, "");

  assert.equal(mgr.onCurrentPlayTime(1500), "<script>alert(1)</script>Hello");
  assert.equal(overlay.textContent, "<script>alert(1)</script>Hello");
  assert.equal(innerHtmlSetterCalled, false);

  // Offset +1000ms delays cue [1000..3000] to appear at playback time [2000..4000]
  mgr.setOffsetMs(1000);
  assert.equal(mgr.onCurrentPlayTime(1500), "");
  assert.equal(mgr.onCurrentPlayTime(2500), "<script>alert(1)</script>Hello");

  mgr.onEmbeddedSubtitleChange(0, "Embedded line");
  assert.equal(overlay.textContent, "Embedded line");
  assert.equal(innerHtmlSetterCalled, false);

  mgr.clear();
  assert.equal(overlay.textContent, "");
});

test("SeekController debounces and accumulates rapid RW/FF inputs", async () => {
  const committed: number[] = [];
  const seeker = new SeekController((deltaMs) => {
    committed.push(deltaMs);
  }, 60);

  seeker.requestSeek(15000);
  seeker.requestSeek(15000);
  seeker.requestSeek(-5000);
  assert.equal(seeker.getPendingDeltaMs(), 25000);
  assert.deepEqual(committed, []);

  await new Promise((r) => setTimeout(r, 110));
  assert.deepEqual(committed, [25000]);
  assert.equal(seeker.getPendingDeltaMs(), 0);

  seeker.requestSeek(-15000);
  seeker.cancel();
  await new Promise((r) => setTimeout(r, 90));
  assert.deepEqual(committed, [25000]);
});

test("QualityManager enforces 20TV_BASIC2 1080p / 20 Mbps / codec constraints", () => {
  const qm = new QualityManager();
  const c = qm.getConstraints();
  assert.equal(c.maxWidth, 1920);
  assert.equal(c.maxHeight, 1080);
  assert.equal(c.maxBitrateBps, 20_000_000);
  assert.equal(c.supportedCodecs.includes("h264"), true);
  assert.equal(c.supportedCodecs.includes("hevc"), true);

  assert.equal(
    qm.isSourceCompatible({
      sourceId: "ok",
      providerId: "opensources",
      label: "1080p H264",
      container: "MP4",
      videoCodec: "h264",
      audioCodec: "aac",
      width: 1920,
      height: 1080,
      bitrateBps: 12_000_000
    }),
    true
  );

  assert.equal(
    qm.isSourceCompatible({
      sourceId: "too-big",
      providerId: "jellyfin",
      label: "4K",
      container: "MKV",
      videoCodec: "hevc",
      audioCodec: "aac",
      width: 3840,
      height: 2160,
      bitrateBps: 15_000_000
    }),
    false
  );

  assert.equal(
    qm.isSourceCompatible({
      sourceId: "too-fast",
      providerId: "jellyfin",
      label: "High Bitrate",
      container: "MP4",
      videoCodec: "h264",
      audioCodec: "aac",
      width: 1920,
      height: 1080,
      bitrateBps: 25_000_000
    }),
    false
  );

  assert.equal(
    qm.isSourceCompatible({
      sourceId: "av1",
      providerId: "opensources",
      label: "AV1",
      container: "MP4",
      videoCodec: "av01",
      audioCodec: "aac",
      width: 1920,
      height: 1080,
      bitrateBps: 5_000_000
    }),
    false
  );

  assert.equal(
    qm.isSourceCompatible({
      sourceId: "dts",
      providerId: "jellyfin",
      label: "DTS",
      container: "MKV",
      videoCodec: "h264",
      audioCodec: "dts",
      width: 1920,
      height: 1080,
      bitrateBps: 8_000_000
    }),
    false
  );
});

test("PlaybackQueue tracks episode progression and source fallbacks", () => {
  const queue = new PlaybackQueue();
  queue.setEpisodes(
    [
      { id: "ep1", mediaId: "m1", title: "Ep 1", resumePositionMs: 0 },
      { id: "ep2", mediaId: "m2", title: "Ep 2", resumePositionMs: 0 }
    ],
    "ep1"
  );
  assert.equal(queue.getCurrentEpisode()?.id, "ep1");
  assert.equal(queue.getNextEpisode()?.id, "ep2");
  assert.equal(queue.advanceToNextEpisode()?.id, "ep2");
  assert.equal(queue.getNextEpisode(), null);

  queue.setSources(
    { sourceId: "s1", providerId: "p", label: "Primary", container: "MP4" },
    [{ sourceId: "s2", providerId: "p", label: "Backup", container: "HLS" }]
  );
  assert.equal(queue.getNextAvailableSource()?.sourceId, "s1");
  queue.markSourceFailed("s1");
  assert.equal(queue.getNextAvailableSource()?.sourceId, "s2");
  queue.markSourceFailed("s2");
  assert.equal(queue.getNextAvailableSource(), null);
});
