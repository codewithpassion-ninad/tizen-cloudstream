import assert from "node:assert/strict";
import test from "node:test";
import { ApiClient } from "../src/api/client";
import { AdapterCallbacks, AdapterTrackInfo, PlayerAdapter } from "../src/player/PlayerAdapter";
import { PlayerController } from "../src/player/PlayerController";

class MockPlayerAdapter implements PlayerAdapter {
  public readonly name = "MockAdapter";
  public callbacks: AdapterCallbacks = {};
  public calls: string[] = [];
  public currentTimeMs = 0;
  public durationMs = 120000;
  public tracks: AdapterTrackInfo[] = [];
  public failOnPrepare: Error | null = null;
  public audioSelectResults: Array<boolean> = [];

  setCallbacks(callbacks: AdapterCallbacks): void {
    this.callbacks = callbacks;
  }
  setDisplayRect(): void {}
  open(url: string): void {
    this.calls.push("open:" + url);
  }
  async prepareAsync(): Promise<void> {
    this.calls.push("prepareAsync");
    if (this.failOnPrepare) {
      throw this.failOnPrepare;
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
    this.currentTimeMs += ms;
    this.calls.push("jumpForward:" + ms);
  }
  jumpBackward(ms: number): void {
    this.currentTimeMs = Math.max(0, this.currentTimeMs - ms);
    this.calls.push("jumpBackward:" + ms);
  }
  seekTo(ms: number): void {
    this.currentTimeMs = ms;
    this.calls.push("seekTo:" + ms);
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
    if (this.audioSelectResults.length > 0) {
      return this.audioSelectResults.shift() !== false;
    }
    return true;
  }
}

test("PlayerController resolves playback, syncs subtitles, reports progress, and closes session", async () => {
  const requests: Array<{ url: string; method: string; body?: string }> = [];

  const mockFetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const method = (init && init.method) || "GET";
    requests.push({ url, method, body: init && init.body ? String(init.body) : undefined });

    if (url.endsWith("/api/v2/playback/resolve")) {
      return new Response(
        JSON.stringify({
          status: "OK",
          sessionToken: "tok_abc123",
          expiresAtEpochMs: Date.now() + 60000,
          streamUrl: "/gateway/tok_abc123/master",
          container: "MP4",
          mimeType: "video/mp4",
          selectedSource: {
            sourceId: "src1",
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
          audioTracks: [
            { trackId: "a0", lang: "en", label: "English DTS", codec: "dts", supported: false },
            { trackId: "a1", lang: "en", label: "English AAC", codec: "aac", supported: true }
          ],
          subtitles: [
            {
              trackId: "sub-en",
              lang: "en",
              label: "English",
              format: "vtt",
              cueUrl: "/api/v2/subtitles/tok_abc123/sub-en"
            }
          ],
          resumePositionMs: 5000
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }

    if (url.endsWith("/api/v2/subtitles/tok_abc123/sub-en")) {
      return new Response(
        JSON.stringify([{ startMs: 4000, endMs: 8000, text: "Hello Sintel!" }]),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }

    if (url.endsWith("/api/v2/history/progress")) {
      return new Response(JSON.stringify({ saved: true, itemKey: "MOVIE" }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }

    if (url.endsWith("/api/v2/playback/close")) {
      return new Response(JSON.stringify({ closed: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }

    return new Response("{}", { status: 200 });
  }) as typeof fetch;

  const client = new ApiClient("http://localhost:8095", mockFetch);
  const adapter = new MockPlayerAdapter();
  const overlay = { textContent: "" as string | null };

  const controller = new PlayerController({
    apiClient: client,
    adapter,
    usingAvPlay: false,
    getVideoElement: () => {
      throw new Error("not used");
    }
  });
  controller.setSubtitleOverlayTarget(overlay);

  await controller.playTitle(
    {
      id: "opensources:sintel",
      canonicalId: "opensources:sintel",
      providerId: "opensources",
      mediaId: "sintel",
      title: "Sintel",
      mediaType: "MOVIE",
      tags: ["Blender"],
      inWatchlist: false,
      resumePositionMs: 5000,
      episodes: [],
      providers: []
    },
    "default",
    "en"
  );

  // Wait briefly for subtitle fetch microtask
  await new Promise((r) => setTimeout(r, 20));

  assert.equal(controller.stateManager.getState(), "PLAYING");
  assert.deepEqual(adapter.calls, [
    "open:http://localhost:8095/gateway/tok_abc123/master",
    "prepareAsync",
    "seekTo:5000",
    "play"
  ]);
  assert.equal(controller.audioTrackManager.getSupportedTracks().length, 1);

  // Simulate playback progress callback -> updates subtitle textContent
  adapter.callbacks.onCurrentPlayTime?.(5500);
  assert.equal(overlay.textContent, "Hello Sintel!");

  await controller.stopAndClose(false);
  assert.equal(controller.stateManager.getState(), "NONE");
  assert.equal(overlay.textContent, "");

  const progressReq = requests.find((r) => r.url.endsWith("/api/v2/history/progress"));
  const closeReq = requests.find((r) => r.url.endsWith("/api/v2/playback/close"));
  assert.ok(progressReq, "Expected progress request on close");
  assert.ok(closeReq, "Expected playback close request");
  assert.equal(JSON.parse(closeReq!.body!).sessionToken, "tok_abc123");

  controller.dispose();
});

test("ApiClient builds artwork and resolved URLs cleanly", () => {
  const client = new ApiClient("http://192.168.1.50:8095/");
  assert.equal(client.getServerUrl(), "http://192.168.1.50:8095");
  assert.equal(
    client.artworkUrl("/api/v2/artwork/abc123?w=300", null),
    "http://192.168.1.50:8095/api/v2/artwork/abc123?w=300"
  );
  assert.equal(
    client.artworkUrl(null, "tok99", 400),
    "http://192.168.1.50:8095/api/v2/artwork/tok99?w=400"
  );
});

test("PlayerController merges AVPlay container audio track indices with backend audio tracks", async () => {
  const mockFetch = (async (input: RequestInfo | URL) => {
    const url = String(input);
    if (url.endsWith("/api/v2/playback/resolve")) {
      return new Response(
        JSON.stringify({
          status: "OK",
          sessionToken: "tok_tracks",
          expiresAtEpochMs: Date.now() + 60000,
          streamUrl: "/gateway/tok_tracks/master",
          container: "MKV",
          mimeType: "video/x-matroska",
          selectedSource: {
            sourceId: "src_mkv",
            providerId: "jellyfin",
            label: "1080p MKV",
            container: "MKV"
          },
          alternativeSources: [],
          audioTracks: [
            { trackId: "0", lang: "en", label: "English AAC", codec: "aac", supported: true },
            { trackId: "1", lang: "es", label: "Spanish AC3", codec: "ac3", supported: true }
          ],
          subtitles: [],
          resumePositionMs: 0
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }
    return new Response("{}", { status: 200 });
  }) as typeof fetch;

  const client = new ApiClient("http://localhost:8095", mockFetch);
  const adapter = new MockPlayerAdapter();
  adapter.tracks = [
    { index: 0, type: "VIDEO", lang: "und", label: "Video 0" },
    { index: 2, type: "AUDIO", lang: "en", label: "Audio 2", codec: "aac" },
    { index: 5, type: "AUDIO", lang: "es", label: "Audio 5", codec: "ac3" }
  ];

  const controller = new PlayerController({
    apiClient: client,
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("not used");
    }
  });

  await controller.playTitle(
    {
      id: "jellyfin:movie1",
      canonicalId: "jellyfin:movie1",
      providerId: "jellyfin",
      mediaId: "movie1",
      title: "Dual Audio Movie",
      mediaType: "MOVIE",
      tags: [],
      inWatchlist: false,
      resumePositionMs: 0,
      episodes: [],
      providers: []
    },
    "default",
    "en"
  );

  const tracks = controller.audioTrackManager.getSupportedTracks();
  assert.equal(tracks.length, 2);
  assert.deepEqual(
    tracks.map((t) => ({ index: t.index, label: t.label })),
    [
      { index: 2, label: "English AAC" },
      { index: 5, label: "Spanish AC3" }
    ]
  );
  assert.equal(controller.audioTrackManager.getActiveTrackIndex(), 2);
  assert.equal(await controller.selectAudioTrack(5), true);
  assert.equal(adapter.calls.includes("selectAudioTrack:5"), true);

  await controller.stopAndClose(false);
  controller.dispose();
});

test("PlayerController reopens AVPlay session when native audio switch fails and preserves playback context", async () => {
  const requests: Array<{ url: string; method: string; body?: string }> = [];
  const mockFetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const method = (init && init.method) || "GET";
    requests.push({ url, method, body: init && init.body ? String(init.body) : undefined });

    if (url.endsWith("/api/v2/playback/resolve")) {
      return new Response(
        JSON.stringify({
          status: "OK",
          sessionToken: "tok_audio",
          expiresAtEpochMs: Date.now() + 60000,
          streamUrl: "/gateway/tok_audio/master",
          container: "MKV",
          mimeType: "video/x-matroska",
          selectedSource: {
            sourceId: "src_audio",
            providerId: "jellyfin",
            label: "1080p MKV",
            container: "MKV"
          },
          alternativeSources: [],
          audioTracks: [
            { trackId: "0", lang: "en", label: "English AAC", codec: "aac", supported: true },
            { trackId: "1", lang: "es", label: "Spanish AC3", codec: "ac3", supported: true }
          ],
          subtitles: [
            {
              trackId: "sub-en",
              lang: "en",
              label: "English",
              format: "vtt",
              cueUrl: "/api/v2/subtitles/tok_audio/sub-en"
            }
          ],
          resumePositionMs: 12000
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }

    if (url.endsWith("/api/v2/subtitles/tok_audio/sub-en")) {
      return new Response(
        JSON.stringify([{ startMs: 10000, endMs: 16000, text: "Fallback subtitle" }]),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }

    if (url.endsWith("/api/v2/history/progress")) {
      return new Response(JSON.stringify({ saved: true, itemKey: "MOVIE" }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }

    if (url.endsWith("/api/v2/playback/close")) {
      return new Response(JSON.stringify({ closed: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }

    return new Response("{}", { status: 200 });
  }) as typeof fetch;

  const client = new ApiClient("http://localhost:8095", mockFetch);
  const adapter = new MockPlayerAdapter();
  adapter.tracks = [
    { index: 0, type: "VIDEO", lang: "und", label: "Video 0" },
    { index: 2, type: "AUDIO", lang: "en", label: "Audio 2", codec: "aac" },
    { index: 5, type: "AUDIO", lang: "es", label: "Audio 5", codec: "ac3" }
  ];
  adapter.audioSelectResults = [false, true];

  const overlay = { textContent: "" as string | null };
  const controller = new PlayerController({
    apiClient: client,
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("not used");
    }
  });
  controller.setSubtitleOverlayTarget(overlay);

  await controller.playTitle(
    {
      id: "jellyfin:movie2",
      canonicalId: "jellyfin:movie2",
      providerId: "jellyfin",
      mediaId: "movie2",
      title: "Fallback Audio Movie",
      mediaType: "MOVIE",
      tags: [],
      inWatchlist: false,
      resumePositionMs: 0,
      episodes: [],
      providers: []
    },
    "default",
    "en"
  );

  await new Promise((r) => setTimeout(r, 20));
  await controller.selectSubtitleTrack("sub-en");
  controller.setSubtitleOffsetMs(750);
  adapter.currentTimeMs = 34567;

  const switched = await controller.selectAudioTrack(5);
  assert.equal(switched, true);
  assert.equal(controller.audioTrackManager.getActiveTrackIndex(), 5);
  assert.equal(controller.subtitleManager.getActiveTrackId(), "sub-en");
  assert.equal(controller.subtitleManager.getOffsetMs(), 750);
  assert.equal(controller.stateManager.getState(), "PLAYING");
  assert.equal(adapter.calls.includes("stop"), true);
  assert.equal(adapter.calls.includes("close"), true);
  assert.equal(adapter.calls.includes("seekTo:34567"), true);
  assert.equal(adapter.calls.filter((c) => c === "selectAudioTrack:5").length >= 2, true);

  await controller.stopAndClose(false);
  controller.dispose();
});

test("PlayerController reports completed=true once on onStreamCompleted auto-advance", async () => {
  const progressReports: Array<{ episodeId: string | null; completed: boolean; positionMs: number }> = [];
  const closedTokens: string[] = [];
  let resolveCount = 0;

  const mockFetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    const bodyText = init && init.body ? String(init.body) : "{}";

    if (url.endsWith("/api/v2/playback/resolve")) {
      resolveCount += 1;
      const tok = resolveCount === 1 ? "tok_ep1" : "tok_ep2";
      return new Response(
        JSON.stringify({
          status: "OK",
          sessionToken: tok,
          expiresAtEpochMs: Date.now() + 60000,
          streamUrl: "/gateway/" + tok + "/master",
          container: "MP4",
          mimeType: "video/mp4",
          selectedSource: {
            sourceId: "src_" + resolveCount,
            providerId: "opensources",
            label: "1080p MP4",
            container: "MP4"
          },
          alternativeSources: [],
          audioTracks: [],
          subtitles: [],
          resumePositionMs: 0
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }

    if (url.endsWith("/api/v2/history/progress")) {
      const parsed = JSON.parse(bodyText);
      progressReports.push({
        episodeId: parsed.episodeId,
        completed: parsed.completed,
        positionMs: parsed.positionMs
      });
      return new Response(JSON.stringify({ saved: true, itemKey: parsed.episodeId || "MOVIE" }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }

    if (url.endsWith("/api/v2/playback/close")) {
      closedTokens.push(JSON.parse(bodyText).sessionToken);
      return new Response(JSON.stringify({ closed: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }

    return new Response("{}", { status: 200 });
  }) as typeof fetch;

  const client = new ApiClient("http://localhost:8095", mockFetch);
  const adapter = new MockPlayerAdapter();
  const controller = new PlayerController({
    apiClient: client,
    adapter,
    usingAvPlay: false,
    getVideoElement: () => {
      throw new Error("not used");
    }
  });

  const details = {
    id: "opensources:series1",
    canonicalId: "opensources:series1",
    providerId: "opensources",
    mediaId: "series1",
    title: "Test Series",
    mediaType: "SERIES",
    tags: [],
    inWatchlist: false,
    resumePositionMs: 0,
    episodes: [
      { id: "ep1", mediaId: "m1", title: "Episode 1", durationMs: 120000, resumePositionMs: 0 },
      { id: "ep2", mediaId: "m2", title: "Episode 2", durationMs: 120000, resumePositionMs: 0 },
      { id: "ep3", mediaId: "m3", title: "Episode 3", durationMs: 120000, resumePositionMs: 0 }
    ],
    providers: []
  };

  await controller.playTitle(details, "default", "en");
  // Simulate currentTime below 90% threshold before onStreamCompleted fires
  adapter.callbacks.onCurrentPlayTime?.(30000);
  adapter.callbacks.onStreamCompleted?.();

  await new Promise((r) => setTimeout(r, 40));

  assert.equal(progressReports.length, 1);
  assert.deepEqual(progressReports[0], {
    episodeId: "ep1",
    completed: true,
    positionMs: 30000
  });
  assert.deepEqual(closedTokens, ["tok_ep1"]);
  assert.equal(controller.stateManager.getState(), "PLAYING");
  assert.equal(controller.getSnapshot().title, "Test Series - Episode 2");

  // Manual Next Episode mid-playback should still report current progress (completed=false)
  adapter.callbacks.onCurrentPlayTime?.(45000);
  await controller.playEpisode(details, details.episodes[2], "default", "en");
  await new Promise((r) => setTimeout(r, 20));

  assert.equal(progressReports.length, 2);
  assert.deepEqual(progressReports[1], {
    episodeId: "ep2",
    completed: false,
    positionMs: 45000
  });

  await controller.stopAndClose(false);
  controller.dispose();
});

test("PlayerController cleans up sessionToken and preserves errorMessage when prepareAsync fails", async () => {
  const closedTokens: string[] = [];

  const mockFetch = (async (input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (url.endsWith("/api/v2/playback/resolve")) {
      return new Response(
        JSON.stringify({
          status: "OK",
          sessionToken: "tok_err",
          expiresAtEpochMs: Date.now() + 60000,
          streamUrl: "/gateway/tok_err/master",
          container: "MP4",
          mimeType: "video/mp4",
          selectedSource: {
            sourceId: "src_err",
            providerId: "opensources",
            label: "1080p MP4",
            container: "MP4"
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
      const body = init && init.body ? JSON.parse(String(init.body)) : {};
      closedTokens.push(body.sessionToken);
      return new Response(JSON.stringify({ closed: true }), {
        status: 200,
        headers: { "Content-Type": "application/json" }
      });
    }
    return new Response("{}", { status: 200 });
  }) as typeof fetch;

  const client = new ApiClient("http://localhost:8095", mockFetch);
  const adapter = new MockPlayerAdapter();
  adapter.failOnPrepare = new Error("AVPlay prepare failed");

  const controller = new PlayerController({
    apiClient: client,
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("not used");
    }
  });

  await assert.rejects(
    controller.playTitle(
      {
        id: "opensources:broken",
        canonicalId: "opensources:broken",
        providerId: "opensources",
        mediaId: "broken",
        title: "Broken Stream",
        mediaType: "MOVIE",
        tags: [],
        inWatchlist: false,
        resumePositionMs: 0,
        episodes: [],
        providers: []
      },
      "default",
      "en"
    ),
    /AVPlay prepare failed/
  );

  await new Promise((r) => setTimeout(r, 20));

  assert.deepEqual(closedTokens, ["tok_err"]);
  assert.equal(controller.stateManager.getState(), "NONE");
  assert.equal(adapter.calls.includes("stop"), true);
  assert.equal(adapter.calls.includes("close"), true);

  const errSnap = controller.getSnapshot();
  assert.equal(errSnap.open, true);
  assert.equal(errSnap.buffering, false);
  assert.equal(errSnap.errorMessage, "AVPlay prepare failed");

  // Pressing Back / closing overlay afterwards does not double-close tok_err
  await controller.stopAndClose(false);
  assert.deepEqual(closedTokens, ["tok_err"]);
  assert.equal(controller.getSnapshot().open, false);
  assert.equal(controller.getSnapshot().errorMessage, null);

  controller.dispose();
});
