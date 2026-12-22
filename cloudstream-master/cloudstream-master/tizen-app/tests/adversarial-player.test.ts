import assert from "node:assert/strict";
import test from "node:test";
import { ApiClient } from "../src/api/client";
import { AdapterCallbacks, AdapterTrackInfo, PlayerAdapter } from "../src/player/PlayerAdapter";
import { PlayerController } from "../src/player/PlayerController";
import { SubtitleManager } from "../src/player/SubtitleManager";

class DeferredPrepareAdapter implements PlayerAdapter {
  public readonly name = "DeferredPrepareAdapter";
  public callbacks: AdapterCallbacks = {};
  public calls: string[] = [];
  private resolvePrepare: (() => void) | null = null;

  setCallbacks(callbacks: AdapterCallbacks): void {
    this.callbacks = callbacks;
  }
  setDisplayRect(): void {}
  open(url: string): void {
    this.calls.push("open:" + url);
  }
  prepareAsync(): Promise<void> {
    this.calls.push("prepareAsync:start");
    return new Promise<void>((resolve) => {
      this.resolvePrepare = () => {
        this.calls.push("prepareAsync:done");
        resolve();
      };
    });
  }
  finishPrepare(): void {
    if (this.resolvePrepare) {
      const fn = this.resolvePrepare;
      this.resolvePrepare = null;
      fn();
    }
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
  suspend(): void {
    this.calls.push("suspend");
  }
  restore(): void {
    this.calls.push("restore");
  }
  jumpForward(ms: number): void {
    this.calls.push("jumpForward:" + ms);
  }
  jumpBackward(ms: number): void {
    this.calls.push("jumpBackward:" + ms);
  }
  getDuration(): number {
    return 120000;
  }
  getCurrentTime(): number {
    return 0;
  }
  getTracks(): AdapterTrackInfo[] {
    return [];
  }
  selectAudioTrack(): void {}
}

function makeMockApiClient(closedTokens: string[]): ApiClient {
  let seq = 0;
  const mockFetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (url.endsWith("/api/v2/playback/resolve")) {
      seq += 1;
      const tok = "tok_" + seq;
      return new Response(
        JSON.stringify({
          status: "OK",
          sessionToken: tok,
          expiresAtEpochMs: Date.now() + 60000,
          streamUrl: "/gateway/" + tok + "/master",
          container: "MP4",
          mimeType: "video/mp4",
          selectedSource: {
            sourceId: "s1",
            providerId: "opensources",
            label: "1080p MP4",
            container: "MP4",
            videoCodec: "h264",
            audioCodec: "aac",
            width: 1920,
            height: 1080,
            bitrateBps: 5000000
          },
          alternativeSources: [],
          audioTracks: [],
          subtitles: [],
          resumePositionMs: 0
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }
    if (url.endsWith("/api/v2/playback/close")) {
      if (init && init.body) {
        closedTokens.push(JSON.parse(String(init.body)).sessionToken);
      }
      return new Response(JSON.stringify({ closed: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }
    return new Response("{}", { status: 200 });
  }) as typeof fetch;

  return new ApiClient("http://localhost:8095", mockFetch);
}

const sampleDetails = {
  id: "opensources:bbb",
  canonicalId: "opensources:bbb",
  providerId: "opensources",
  mediaId: "bbb",
  title: "Big Buck Bunny",
  mediaType: "MOVIE",
  tags: [],
  inWatchlist: false,
  resumePositionMs: 0,
  episodes: [],
  providers: []
};

test("PREPARING interrupted by stopAndClose must not call adapter.play()", async () => {
  const closedTokens: string[] = [];
  const adapter = new DeferredPrepareAdapter();
  const controller = new PlayerController({
    apiClient: makeMockApiClient(closedTokens),
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("unused");
    }
  });

  const playPromise = controller.playTitle(sampleDetails, "default", "en");

  // Wait until adapter enters PREPARING
  await new Promise((r) => setTimeout(r, 20));
  assert.equal(controller.stateManager.getState(), "PREPARING");

  // User presses Back while still PREPARING
  const closePromise = controller.stopAndClose(false);
  adapter.finishPrepare();

  await Promise.all([playPromise.catch(() => undefined), closePromise]);

  assert.equal(controller.stateManager.getState(), "NONE");
  assert.equal(
    adapter.calls.includes("play"),
    false,
    "adapter.play() must not run after stopAndClose() was requested during PREPARING"
  );
  assert.deepEqual(closedTokens, ["tok_1"]);

  controller.dispose();
});

test("visibilitychange(hidden) during PREPARING must prevent playback from starting while backgrounded", async () => {
  const closedTokens: string[] = [];
  const adapter = new DeferredPrepareAdapter();
  const controller = new PlayerController({
    apiClient: makeMockApiClient(closedTokens),
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("unused");
    }
  });

  // Simulate hidden document via mock doc attached to lifecycleManager
  const prevDoc = (globalThis as Record<string, unknown>).document;
  const mockDoc = {
    hidden: false,
    visibilityState: "visible" as DocumentVisibilityState,
    addEventListener() {},
    removeEventListener() {}
  };
  // Attach mock visibility state to controller's lifecycleManager via private field probe
  (controller.lifecycleManager as unknown as { doc: typeof mockDoc }).doc = mockDoc;

  const playPromise = controller.playTitle(sampleDetails, "default", "en");
  await new Promise((r) => setTimeout(r, 20));
  assert.equal(controller.stateManager.getState(), "PREPARING");

  // App is hidden while PREPARING
  mockDoc.hidden = true;
  mockDoc.visibilityState = "hidden";
  await controller.lifecycleManager.handleVisibilityChange();

  adapter.finishPrepare();
  await playPromise.catch(() => undefined);

  assert.notEqual(
    controller.stateManager.getState(),
    "PLAYING",
    "Player must not enter PLAYING while document is hidden"
  );

  await controller.stopAndClose(false);
  controller.dispose();
  if (prevDoc !== undefined) {
    (globalThis as Record<string, unknown>).document = prevDoc;
  }
});

test("Concurrent play/pause/suspend/restore calls stay consistent and do not throw", async () => {
  const closedTokens: string[] = [];
  const adapter = new DeferredPrepareAdapter();
  const controller = new PlayerController({
    apiClient: makeMockApiClient(closedTokens),
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("unused");
    }
  });

  const startPromise = controller.playTitle(sampleDetails, "default", "en");
  await new Promise((r) => setTimeout(r, 15));
  adapter.finishPrepare();
  await startPromise;
  assert.equal(controller.stateManager.getState(), "PLAYING");

  // Fire concurrent state transitions without awaiting each individually
  await Promise.all([
    controller.pause(),
    controller.suspend(),
    controller.restore(),
    controller.play()
  ]);

  assert.equal(controller.stateManager.getState(), "PLAYING");
  await controller.stopAndClose(false);
  assert.equal(controller.stateManager.getState(), "NONE");
  controller.dispose();
});

test("SubtitleManager isolates XSS img/onerror payloads strictly to textContent", () => {
  const mgr = new SubtitleManager();
  let innerHtmlWrites = 0;
  const overlay = {
    _text: "" as string | null,
    get textContent() {
      return this._text;
    },
    set textContent(v: string | null) {
      this._text = v;
    },
    set innerHTML(_v: string) {
      innerHtmlWrites += 1;
    }
  };
  mgr.setOverlayTarget(overlay);

  const payload = "<img src=x onerror=alert(1)>";
  mgr.setCues([{ startMs: 0, endMs: 2000, text: payload }]);
  assert.equal(mgr.onCurrentPlayTime(1000), payload);
  assert.equal(overlay.textContent, payload);
  assert.equal(innerHtmlWrites, 0);

  mgr.onEmbeddedSubtitleChange(0, payload);
  assert.equal(overlay.textContent, payload);
  assert.equal(innerHtmlWrites, 0);
});
