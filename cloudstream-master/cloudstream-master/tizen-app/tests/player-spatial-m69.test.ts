import assert from "node:assert/strict";
import fs from "node:fs";
import http from "node:http";
import path from "node:path";
import test from "node:test";
import { h, render } from "preact";
import { act } from "preact/test-utils";
import { ApiClient, DEFAULT_SUBTITLE_APPEARANCE } from "../src/api/client";
import { SubtitleAppearance } from "../src/api/types";
import { App } from "../src/components/App";
import { PlayerDrawerKind, PlayerOverlay } from "../src/components/PlayerOverlay";
import { getActiveFocusScope, getVisibleFocusables, moveSpatialFocus } from "../src/navigation/spatialNav";
import { AVPlayAdapter } from "../src/player/AVPlayAdapter";
import { AdapterCallbacks, AdapterTrackInfo, PlayerAdapter } from "../src/player/PlayerAdapter";
import { PlayerController, PlayerSnapshot } from "../src/player/PlayerController";
import { flushPromises, installMockDom, MockElement } from "./dom-harness";

class InteractiveMockAdapter implements PlayerAdapter {
  public readonly name = "InteractiveMockAdapter";
  public callbacks: AdapterCallbacks = {};
  public calls: string[] = [];
  public currentTimeMs = 0;
  public durationMs = 180_000;
  public tracks: AdapterTrackInfo[] = [
    { index: 1, type: "AUDIO", lang: "en", label: "English (AAC)", codec: "aac" },
    { index: 2, type: "AUDIO", lang: "ja", label: "Japanese (EAC3)", codec: "eac3" }
  ];
  public allowAudioSwitch = true;

  setCallbacks(callbacks: AdapterCallbacks): void {
    this.callbacks = callbacks;
  }
  setDisplayRect(): void {}
  open(url: string): void {
    this.calls.push("open:" + url);
  }
  async prepareAsync(): Promise<void> {
    this.calls.push("prepareAsync");
  }
  play(): void {
    this.calls.push("play");
  }
  pause(): void {
    this.calls.push("pause");
  }
  stop(): void {
    this.calls.push("stop");
  }
  close(): void {
    this.calls.push("close");
  }
  suspend(): void {}
  restore(): void {}
  jumpForward(ms: number): void {
    this.currentTimeMs += ms;
    this.calls.push("jumpForward:" + ms);
  }
  jumpBackward(ms: number): void {
    this.currentTimeMs = Math.max(0, this.currentTimeMs - ms);
    this.calls.push("jumpBackward:" + ms);
  }
  seekTo(ms: number): void {
    this.currentTimeMs = ms;
  }
  getDuration(): number {
    return this.durationMs;
  }
  getCurrentTime(): number {
    return this.currentTimeMs;
  }
  getTracks(): AdapterTrackInfo[] {
    return this.tracks;
  }
  selectAudioTrack(idx: number): boolean {
    this.calls.push("selectAudioTrack:" + idx);
    return this.allowAudioSwitch;
  }
}

test("PlayerOverlay + PlayerController: HUD controls, AVPlay audio fallback toast, subtitles, delay, source switch & error recovery", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    let resolveCount = 0;
    let failResolveWith422 = false;

    const mockFetch = (async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.endsWith("/api/v2/playback/resolve")) {
        resolveCount += 1;
        if (failResolveWith422) {
          return new Response(
            JSON.stringify({
              error: "Source uses AV1/DTS unsupported on 20TV_BASIC2",
              code: "UNSUPPORTED_VIDEO_CODEC",
              details: ["AV1 unsupported", "DTS unsupported"]
            }),
            { status: 422, headers: { "Content-Type": "application/json" } }
          );
        }
        return new Response(
          JSON.stringify({
            status: "OK",
            sessionToken: "tok_" + resolveCount,
            expiresAtEpochMs: Date.now() + 60000,
            streamUrl: "/gateway/tok_" + resolveCount + "/master",
            container: "MP4",
            mimeType: "video/mp4",
            selectedSource: {
              sourceId: "src-primary",
              providerId: "opensources",
              label: "Direct MP4 1080p",
              container: "MP4",
              videoCodec: "h264",
              audioCodec: "aac",
              height: 1080
            },
            alternativeSources: [
              {
                sourceId: "src-backup",
                providerId: "jellyfin",
                label: "Jellyfin Backup",
                container: "MP4",
                videoCodec: "h264",
                audioCodec: "aac",
                height: 720
              }
            ],
            audioTracks: [
              { trackId: "1", lang: "en", label: "English AAC", codec: "aac", supported: true },
              { trackId: "2", lang: "ja", label: "Japanese EAC3", codec: "eac3", supported: true },
              { trackId: "3", lang: "en", label: "English DTS", codec: "dts", supported: false }
            ],
            subtitles: [
              { trackId: "sub-en", lang: "en", label: "English", format: "vtt", cueUrl: "/api/v2/subtitles/tok/sub-en" }
            ],
            resumePositionMs: 10000
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (url.includes("/api/v2/subtitles/")) {
        return new Response(
          JSON.stringify([{ startMs: 9500, endMs: 14000, text: "Test Subtitle Line" }]),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response("{}", { status: 200, headers: { "Content-Type": "application/json" } });
    }) as typeof fetch;

    const toasts: string[] = [];
    const adapter = new InteractiveMockAdapter();
    let latestSnap: PlayerSnapshot | null = null;
    const controller = new PlayerController({
      apiClient: new ApiClient("http://localhost:8095", mockFetch),
      adapter,
      usingAvPlay: true,
      callbacks: {
        onSnapshot: (s) => { latestSnap = s; },
        onToast: (m) => { toasts.push(m); }
      },
      getVideoElement: () => { throw new Error("unused"); }
    });

    let activeDrawer: PlayerDrawerKind = null;
    let hudVisible = true;
    let appearance: SubtitleAppearance = { ...DEFAULT_SUBTITLE_APPEARANCE };
    let chooseSourceClicked = 0;

    function rerenderOverlay() {
      render(
        h(PlayerOverlay, {
          snapshot: latestSnap || controller.getSnapshot(),
          hudVisible,
          activeDrawer,
          onSetDrawer: (d) => { activeDrawer = d; rerenderOverlay(); },
          onTogglePlayPause: () => { controller.togglePlayPause(); },
          onSeekRelative: (ms) => { controller.seekRelative(ms); },
          onSelectAudioTrack: (idx) => { controller.selectAudioTrack(idx); },
          onSelectSubtitleTrack: (id) => { controller.selectSubtitleTrack(id); },
          onAdjustSubtitleOffset: (d) => { controller.setSubtitleOffsetMs(controller.getSnapshot().subtitleOffsetMs + d); },
          onResetSubtitleOffset: () => { controller.resetSubtitleOffset(); },
          onUpdateSubtitleAppearance: (a) => { appearance = a; controller.setSubtitleAppearance(a); },
          onSwitchSource: (s) => { controller.switchSource(s); },
          onRetryPlayback: () => { controller.retryPlayback(); },
          onChooseSourceFromError: () => { chooseSourceClicked++; },
          onPlayNextEpisode: () => {},
          onClose: () => { controller.stopAndClose(false); },
          onUserActivity: () => { hudVisible = true; rerenderOverlay(); },
          onBindVideoRef: () => {},
          onBindSubtitleRef: (el) => { controller.setSubtitleOverlayTarget(el as unknown as HTMLDivElement | null); }
        }),
        dom.root as unknown as Element
      );
    }

    await act(async () => {
      rerenderOverlay();
    });

    await act(async () => {
      await controller.playTitle(
        {
          id: "opensources:sintel",
          canonicalId: "opensources:sintel",
          providerId: "opensources",
          mediaId: "sintel",
          title: "Sintel",
          mediaType: "MOVIE",
          tags: [],
          durationMs: 180000,
          inWatchlist: false,
          resumePositionMs: 10000,
          episodes: [
            { id: "ep1", mediaId: "ep1", title: "Ep 1", season: 1, episode: 1, durationMs: 180000, resumePositionMs: 0 },
            { id: "ep2", mediaId: "ep2", title: "Ep 2", season: 1, episode: 2, durationMs: 180000, resumePositionMs: 0 }
          ],
          providers: []
        },
        "default",
        "en"
      );
      rerenderOverlay();
    });
    await flushPromises(30);
    await act(async () => {
      adapter.callbacks.onCurrentPlayTime?.(10500);
      rerenderOverlay();
    });

    // 1. Subtitle cue rendered & HUD shows Play/Pause, -15s, +15s, Next Ep
    assert.equal(dom.document.getElementById("subtitle-overlay")!.textContent, "Test Subtitle Line");
    assert.ok(dom.document.getElementById("btn-next-ep"));
    assert.equal(dom.document.getElementById("btn-playpause")!.textContent, "Pause");

    // HUD auto-hide hides #player-hud when hudVisible=false and no drawer/error
    hudVisible = false;
    await act(async () => { rerenderOverlay(); });
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("player-hud")!.className), true);
    hudVisible = true;
    await act(async () => { rerenderOverlay(); });
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("player-hud")!.className), false);

    // 2. -15s / +15s seek buttons & Play/Pause
    await act(async () => {
      dom.document.getElementById("btn-ff")!.click();
      await flushPromises(300);
      rerenderOverlay();
    });
    assert.equal(adapter.calls.includes("jumpForward:15000"), true);

    await act(async () => {
      dom.document.getElementById("btn-playpause")!.click();
      await flushPromises(20);
      rerenderOverlay();
    });
    assert.equal(controller.stateManager.getState(), "PAUSED");

    // 3. Audio drawer: AVPlayAdapter failure keeps active track & emits toast; real AVPlayAdapter also tested
    adapter.allowAudioSwitch = false;
    await act(async () => { dom.document.getElementById("btn-audio")!.click(); });
    const audioBtns = dom.root.querySelectorAll("#player-drawer .drawer-item-btn");
    assert.equal(audioBtns.length, 3);
    assert.equal(audioBtns[2].disabled, true); // DTS unsupported disabled
    await act(async () => {
      audioBtns[1].click();
      await flushPromises(30);
    });
    await waitFor(
      () => toasts.some((t) => t.includes("Audio track switch unavailable mid-stream")) ? true : null,
      2000,
      "audio fallback toast"
    );
    assert.equal(toasts.some((t) => t.includes("Audio track switch unavailable mid-stream")), true);
    assert.equal(controller.audioTrackManager.getActiveTrackIndex(), 1);

    // Verify AVPlayAdapter.selectAudioTrack returns false when webapis.avplay.setSelectTrack throws
    const throwingAvPlay = new AVPlayAdapter(() => ({
      open() {}, close() {}, prepareAsync() {}, play() {}, pause() {}, stop() {},
      suspend() {}, restore() {}, jumpForward() {}, jumpBackward() {},
      getDuration: () => 0, getCurrentTime: () => 0, setDisplayRect() {},
      setDisplayMethod() {}, setListener() {},
      setSelectTrack() { throw new Error("Not supported"); }
    }));
    assert.equal(throwingAvPlay.selectAudioTrack(2), false);

    // 4. Subtitle drawer: +250ms, Reset, size Large & style update
    await act(async () => { dom.document.getElementById("btn-subs")!.click(); });
    await act(async () => {
      dom.document.getElementById("btn-sub-delay-plus")!.click();
      rerenderOverlay();
    });
    assert.equal(controller.getSnapshot().subtitleOffsetMs, 250);
    await act(async () => {
      dom.document.getElementById("btn-sub-delay-reset")!.click();
      rerenderOverlay();
    });
    assert.equal(controller.getSnapshot().subtitleOffsetMs, 0);
    const largeBtn = dom.root.querySelectorAll("#player-drawer .chip-btn").find((b) => b.textContent === "Large")!;
    await act(async () => {
      largeBtn.click();
      rerenderOverlay();
    });
    assert.equal(appearance.fontSize, "large");

    // 5. Source switcher drawer switches to Jellyfin Backup
    await act(async () => { dom.document.getElementById("btn-sources")!.click(); });
    const srcBtns = dom.root.querySelectorAll("#player-drawer .drawer-item-btn");
    assert.equal(srcBtns.length, 2);
    await act(async () => {
      srcBtns[1].click();
      await flushPromises(30);
      rerenderOverlay();
    });
    assert.equal(resolveCount, 2);

    // 6. Error recovery overlay on 422 incompatible source
    failResolveWith422 = true;
    await act(async () => {
      await controller.retryPlayback().catch(() => undefined);
      rerenderOverlay();
    });
    assert.ok(dom.document.getElementById("player-error-recovery"));
    assert.ok(dom.document.getElementById("btn-error-retry"));
    dom.document.getElementById("btn-error-choose-source")!.click();
    assert.equal(chooseSourceClicked, 1);
    assert.ok(dom.document.getElementById("btn-error-back"));

    await controller.stopAndClose(false);
    controller.dispose();
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});

test("Deterministic spatial D-pad navigation at 1920x1080 and 1366x768 + focus scoping", () => {
  for (const viewport of [
    { w: 1920, h: 1080, cardW: 220, cardH: 330 },
    { w: 1366, h: 768, cardW: 160, cardH: 240 }
  ]) {
    const dom = installMockDom({ innerWidth: viewport.w, innerHeight: viewport.h });
    try {
      const app = dom.document.createElement("div");
      app.id = "app";
      dom.root.appendChild(app);

      const navBtn = dom.document.createElement("button") as MockElement;
      navBtn.id = "nav-home";
      navBtn.className = "nav-btn focusable";
      navBtn.__rect = { left: 14, top: 120, width: 64, height: 48 };
      app.appendChild(navBtn);

      const c1 = dom.document.createElement("button") as MockElement;
      c1.id = "card-1";
      c1.className = "media-card focusable";
      c1.__rect = { left: 164, top: 120, width: viewport.cardW, height: viewport.cardH };
      app.appendChild(c1);

      const c2 = dom.document.createElement("button") as MockElement;
      c2.id = "card-2";
      c2.className = "media-card focusable";
      c2.__rect = { left: 164 + viewport.cardW + 24, top: 120, width: viewport.cardW, height: viewport.cardH };
      app.appendChild(c2);

      const c3 = dom.document.createElement("button") as MockElement;
      c3.id = "card-3";
      c3.className = "media-card focusable";
      c3.__rect = { left: 164, top: 120 + viewport.cardH + 40, width: viewport.cardW, height: viewport.cardH };
      app.appendChild(c3);

      navBtn.focus();
      assert.equal(dom.document.activeElement, navBtn);

      const scope = getActiveFocusScope({ playerOpen: false });
      assert.equal(moveSpatialFocus("right", scope), c1);
      assert.equal(moveSpatialFocus("right", scope), c2);
      assert.equal(moveSpatialFocus("left", scope), c1);
      assert.equal(moveSpatialFocus("down", scope), c3);
      assert.equal(moveSpatialFocus("up", scope), c1);
      assert.equal(moveSpatialFocus("left", scope), navBtn);
    } finally {
      dom.cleanup();
    }
  }
});

async function waitFor<T>(
  predicate: () => T | null | undefined | false,
  timeoutMs = 2000,
  description = "condition"
): Promise<T> {
  const deadline = Date.now() + timeoutMs;
  while (Date.now() < deadline) {
    let value: T | null | undefined | false = null;
    await act(async () => {
      value = predicate();
      if (!value) {
        await flushPromises(10);
      }
    });
    if (value) return value;
  }
  const finalValue = predicate();
  if (finalValue) return finalValue;
  throw new Error(`Timed out after ${timeoutMs}ms waiting for ${description}`);
}

test("getVisibleFocusables ignores .focusable elements inside an ancestor .hidden container even when __testVisible is true", () => {
  const dom = installMockDom({ innerWidth: 1920, innerHeight: 1080 });
  try {
    const overlay = dom.document.createElement("div") as MockElement;
    overlay.id = "player-overlay";
    overlay.className = "player-overlay hidden";
    dom.root.appendChild(overlay);

    const hud = dom.document.createElement("div") as MockElement;
    hud.id = "player-hud";
    hud.className = "player-hud";
    overlay.appendChild(hud);

    const playBtn = dom.document.createElement("button") as MockElement;
    playBtn.id = "btn-playpause";
    playBtn.className = "focusable";
    playBtn.__testVisible = true;
    playBtn.__rect = { left: 100, top: 900, width: 120, height: 48 };
    hud.appendChild(playBtn);

    // Ancestor #player-overlay has .hidden -> child must be ignored despite __testVisible = true
    assert.deepEqual(getVisibleFocusables(overlay as unknown as Element) as unknown[], []);

    // Make #player-overlay visible, but add .hidden to #player-hud and add a visible sibling outside #player-hud
    overlay.className = "player-overlay";
    hud.className = "player-hud hidden";

    const visibleClose = dom.document.createElement("button") as MockElement;
    visibleClose.id = "btn-error-back";
    visibleClose.className = "focusable";
    visibleClose.__testVisible = true;
    visibleClose.__rect = { left: 260, top: 900, width: 120, height: 48 };
    overlay.appendChild(visibleClose);

    assert.deepEqual(getVisibleFocusables(overlay as unknown as Element) as unknown[], [visibleClose]);

    // Reveal #player-hud -> both focusables are now returned
    hud.className = "player-hud";
    assert.deepEqual(getVisibleFocusables(overlay as unknown as Element) as unknown[], [playBtn, visibleClose]);
  } finally {
    dom.cleanup();
  }
});

test("TV Back key (10009 / Escape) pops strictly: Player Drawer -> Player -> SourcePicker -> Details Stack -> Previous Tab -> Home -> Exit", async () => {
  let exitCalled = 0;
  const server = http.createServer((req, res) => {
    const url = req.url || "/";
    res.setHeader("Content-Type", "application/json");
    if (url.startsWith("/api/v2/health")) {
      res.end(JSON.stringify({
        status: "ok", version: "4.1.0", dbMigrationVersion: 2, defaultProfileId: "default",
        providers: [{ id: "opensources", name: "OpenSources", kind: "OPEN_SOURCE", enabled: true, healthStatus: "HEALTHY", failureCount: 0 }],
        featureFlags: { enableCommercialOffers: false }
      }));
      return;
    }
    if (url.startsWith("/api/v2/profiles")) {
      res.end(JSON.stringify({ activeProfileId: "default", profiles: [{ id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" }] }));
      return;
    }
    if (url.startsWith("/api/v4/home")) {
      res.end(JSON.stringify({
        data: {
          profileId: "default",
          region: "IN",
          hero: { canonicalId: "opensources:bbb", mediaType: "MOVIE", title: "Big Buck Bunny", providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }] },
          sections: [{
            id: "s1", title: "Featured", kind: "open_sources",
            items: [{ canonicalId: "opensources:bbb", mediaType: "MOVIE", title: "Big Buck Bunny", providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }] }]
          }]
        },
        meta: { requestId: "r1", page: 1, pageSize: 1, hasMore: false }
      }));
      return;
    }
    if (url.startsWith("/api/v4/browse")) {
      res.end(JSON.stringify({
        data: [{ canonicalId: "opensources:bbb", mediaType: "MOVIE", title: "Big Buck Bunny", providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }] }],
        meta: { requestId: "r2", page: 1, pageSize: 1, hasMore: false }
      }));
      return;
    }
    if (url.includes("/sources")) {
      res.end(JSON.stringify({
        data: [{ providerId: "opensources", providerName: "OpenSources", providerItemId: "bbb", assetType: "FEATURE_FILM", authorizationMode: "IN_APP_AUTHORIZED", label: "MP4 1080p", compatible: true }],
        meta: { requestId: "r3", page: 1, pageSize: 1, hasMore: false }
      }));
      return;
    }
    if (url.startsWith("/api/v4/titles/opensources%3Asintel") || url.startsWith("/api/v4/titles/opensources:sintel")) {
      res.end(JSON.stringify({
        data: {
          canonicalId: "opensources:sintel", mediaType: "MOVIE", title: "Sintel", inWatchlist: false, resumePositionMs: 0,
          primaryAction: "PLAY", availabilityState: "PLAYABLE_IN_APP", similar: [], offers: [],
          sources: [{ providerId: "opensources", providerName: "OpenSources", providerItemId: "sintel", assetType: "FEATURE_FILM", authorizationMode: "IN_APP_AUTHORIZED", label: "MP4", compatible: true }]
        },
        meta: { requestId: "r4", page: 1, pageSize: 1, hasMore: false }
      }));
      return;
    }
    if (url.startsWith("/api/v4/titles/")) {
      res.end(JSON.stringify({
        data: {
          canonicalId: "opensources:bbb", mediaType: "MOVIE", title: "Big Buck Bunny", inWatchlist: false, resumePositionMs: 0,
          primaryAction: "PLAY", availabilityState: "PLAYABLE_IN_APP",
          similar: [{ canonicalId: "opensources:sintel", mediaType: "MOVIE", title: "Sintel", providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }] }],
          offers: [],
          sources: [{ providerId: "opensources", providerName: "OpenSources", providerItemId: "bbb", assetType: "FEATURE_FILM", authorizationMode: "IN_APP_AUTHORIZED", label: "MP4", compatible: true }]
        },
        meta: { requestId: "r5", page: 1, pageSize: 1, hasMore: false }
      }));
      return;
    }
    if (url.endsWith("/api/v2/playback/resolve")) {
      res.statusCode = 422;
      res.end(JSON.stringify({ error: "Mock error for overlay test", code: "TEST_ERR", details: [] }));
      return;
    }
    res.end("{}");
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = (server.address() as { port: number }).port;
  const dom = installMockDom({
    serverUrl: `http://127.0.0.1:${port}`,
    onAppExit: () => { exitCalled += 1; }
  });

  function sendBackKey() {
    dom.document.dispatchEvent({ type: "keydown", keyCode: 10009, key: "Back" });
  }

  try {
    await act(async () => { render(h(App, {}), dom.root as unknown as Element); });
    const moviesNav = await waitFor(
      () => dom.document.getElementById("view-home") && dom.root.querySelector('[data-nav="movies"]'),
      2000,
      "home view and movies nav"
    );

    // Home -> Movies tab
    await act(async () => { moviesNav.click(); });
    const firstMovieCard = await waitFor(
      () => dom.document.getElementById("view-browse-movie") && dom.root.querySelector(".media-card"),
      2000,
      "browse movie view and first media card"
    );

    // Movies -> Details (bbb)
    await act(async () => { firstMovieCard.click(); });
    const similarCard = await waitFor(() => {
      const h1 = dom.root.querySelector("#view-details h1");
      return h1 && h1.textContent === "Big Buck Bunny" && dom.root.querySelector("#view-details .media-card");
    }, 2000, "details view for Big Buck Bunny");

    // Details (bbb) -> Similar -> Details (sintel)
    await act(async () => { similarCard.click(); });
    const chooseSourceBtn = await waitFor(() => {
      const h1 = dom.root.querySelector("#view-details h1");
      return h1 && h1.textContent === "Sintel" && dom.document.getElementById("btn-choose-source");
    }, 2000, "details view for Sintel");

    // Open SourcePickerModal
    await act(async () => { chooseSourceBtn.click(); });
    const sourceOptionBtn = await waitFor(
      () => dom.document.getElementById("source-picker-modal") && dom.root.querySelector(".source-option-btn"),
      2000,
      "source picker modal"
    );

    // Trigger playback -> opens PlayerOverlay (error recovery state since resolve returned 422), open Audio drawer
    await act(async () => { sourceOptionBtn.click(); });
    const audioBtn = await waitFor(() => {
      const ov = dom.document.getElementById("player-overlay");
      return ov && !/\bhidden\b/.test(ov.className) && dom.document.getElementById("btn-audio");
    }, 2000, "visible player overlay");
    await act(async () => { audioBtn.click(); });
    await waitFor(() => dom.document.getElementById("player-drawer"), 2000, "player drawer");

    // Back 1: closes Player Drawer, Player stays open
    await act(async () => { sendBackKey(); });
    await waitFor(() => dom.document.getElementById("player-drawer") === null, 2000, "player drawer closed");
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("player-overlay")!.className), false);

    // Back 2: closes PlayerOverlay -> back on Details (sintel)
    await act(async () => { sendBackKey(); });
    await waitFor(() => {
      const ov = dom.document.getElementById("player-overlay");
      const h1 = dom.root.querySelector("#view-details h1");
      return ov && /\bhidden\b/.test(ov.className) && h1 && h1.textContent === "Sintel";
    }, 2000, "player closed and details Sintel restored");

    // Back 3: Details (sintel) -> Details (bbb)
    await act(async () => { sendBackKey(); });
    await waitFor(() => {
      const h1 = dom.root.querySelector("#view-details h1");
      return h1 && h1.textContent === "Big Buck Bunny";
    }, 2000, "details Big Buck Bunny restored");

    // Back 4: Details (bbb) -> Movies tab
    await act(async () => { sendBackKey(); });
    await waitFor(() => dom.document.getElementById("view-browse-movie"), 2000, "browse movie view restored");

    // Back 5: Movies tab -> Home
    await act(async () => { sendBackKey(); });
    await waitFor(() => dom.document.getElementById("view-home"), 2000, "home view restored");

    // Back 6: Home -> Exit Tizen App
    assert.equal(exitCalled, 0);
    await act(async () => { sendBackKey(); });
    assert.equal(exitCalled, 1);
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
    if (typeof (server as unknown as { closeAllConnections?: () => void }).closeAllConnections === "function") {
      (server as unknown as { closeAllConnections: () => void }).closeAllConnections();
    }
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

test("Chromium M69 CSS & JS assertions: design tokens, 2:3 cards, safe areas, zero inset/aspect-ratio/flex-gap/?.??", () => {
  const appRoot = fs.existsSync(path.join(process.cwd(), "styles.css"))
    ? process.cwd()
    : path.join(process.cwd(), "tizen-app");
  const cssPath = path.join(appRoot, "styles.css");
  const css = fs.readFileSync(cssPath, "utf8");

  // Required Milestone 3 design tokens
  for (const token of ["#08090D", "#12151C", "#1B202A", "#F5F6F8", "#A2A8B3", "#3D7EFF"]) {
    assert.equal(css.toUpperCase().includes(token.toUpperCase()), true, "Missing CSS token " + token);
  }

  // 2:3 poster cards (220x330 at 1080p, 160x240 at 1366x768)
  assert.equal(/width:\s*220px[\s\S]*height:\s*330px/.test(css), true, "Expected 220x330 (2:3) poster card size");
  assert.equal(/width:\s*160px[\s\S]*height:\s*240px/.test(css), true, "Expected 160x240 (2:3) responsive poster card size");

  // Safe area padding & 1366x768 responsive breakpoint
  assert.equal(/\.view\s*\{[\s\S]*padding:\s*54px\s+72px/.test(css), true, "Expected TV safe-area padding on .view");
  assert.equal(css.includes("@media (max-width: 1440px)"), true, "Expected 1366x768 / <=1440px breakpoint");

  // Chromium M69 CSS restrictions
  assert.equal(/\binset\s*:/.test(css), false, "Forbidden 'inset:' in styles.css");
  assert.equal(/\baspect-ratio\s*:/.test(css), false, "Forbidden 'aspect-ratio:' in styles.css");
  const blocks = css.split("}");
  for (const block of blocks) {
    if (/display\s*:\s*(?:inline-)?flex\b/.test(block)) {
      assert.equal(/\bgap\s*:/.test(block), false, "Forbidden flex + gap in styles.css");
      assert.equal(/\brow-gap\s*:/.test(block), false, "Forbidden flex + row-gap in styles.css");
      assert.equal(/\bcolumn-gap\s*:/.test(block), false, "Forbidden flex + column-gap in styles.css");
    }
  }

  // Verify M69 JS/TS syntax restrictions across tizen-app/src/** (no ?. or ??)
  const srcRoot = path.join(appRoot, "src");
  const walkSrc = (dir: string): string[] => {
    const out: string[] = [];
    for (const entry of fs.readdirSync(dir, { withFileTypes: true })) {
      const full = path.join(dir, entry.name);
      if (entry.isDirectory()) out.push(...walkSrc(full));
      else if (entry.name.endsWith(".ts") || entry.name.endsWith(".tsx")) out.push(full);
    }
    return out;
  };
  for (const file of walkSrc(srcRoot)) {
    const srcCode = fs.readFileSync(file, "utf8");
    const strippedSrc = srcCode
      .replace(/\/\*[\s\S]*?\*\//g, "")
      .replace(/\/\/[^\n]*/g, "")
      .replace(/"(?:\\.|[^"\\])*"/g, '""')
      .replace(/'(?:\\.|[^'\\])*'/g, "''")
      .replace(/`(?:\\.|[^`\\])*`/g, "``");
    assert.equal(/\?\./.test(strippedSrc), false, "Forbidden '?.' in " + file);
    assert.equal(/\?\?/.test(strippedSrc), false, "Forbidden '??' in " + file);
  }

  // If dist/app.js exists, verify M69 JS syntax restrictions (no ?. or ??)
  const distJsPath = path.join(appRoot, "dist", "app.js");
  if (fs.existsSync(distJsPath)) {
    const code = fs.readFileSync(distJsPath, "utf8");
    const stripped = code
      .replace(/\/\*[\s\S]*?\*\//g, "")
      .replace(/\/\/[^\n]*/g, "")
      .replace(/"(?:\\.|[^"\\])*"/g, '""')
      .replace(/'(?:\\.|[^'\\])*'/g, "''")
      .replace(/`(?:\\.|[^`\\])*`/g, "``");
    assert.equal(/\?\./.test(stripped), false, "Forbidden '?.' in dist/app.js");
    assert.equal(/\?\?/.test(stripped), false, "Forbidden '??' in dist/app.js");
  }
});
