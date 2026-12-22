import assert from "node:assert/strict";
import test from "node:test";
import { h, render } from "preact";
import { act } from "preact/test-utils";
import { ApiClient } from "../src/api/client";
import { SearchView } from "../src/components/SearchView";
import { AdapterCallbacks, AdapterTrackInfo, PlayerAdapter } from "../src/player/PlayerAdapter";
import { PlayerController } from "../src/player/PlayerController";
import { SubtitleManager } from "../src/player/SubtitleManager";
import { flushPromises, installMockDom } from "./dom-harness";

class DeferredAdapter implements PlayerAdapter {
  public readonly name = "DeferredAdapter";
  public callbacks: AdapterCallbacks = {};
  public calls: string[] = [];
  private prepareResolvers: Array<() => void> = [];

  setCallbacks(callbacks: AdapterCallbacks): void {
    this.callbacks = callbacks;
  }
  setDisplayRect(): void {}
  open(url: string): void {
    this.calls.push("open:" + url);
  }
  prepareAsync(): Promise<void> {
    this.calls.push("prepareAsync");
    return new Promise<void>((resolve) => {
      this.prepareResolvers.push(resolve);
    });
  }
  finishNextPrepare(): void {
    const fn = this.prepareResolvers.shift();
    if (fn) fn();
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

function okResolveResponse(token: string): Response {
  return new Response(
    JSON.stringify({
      status: "OK",
      sessionToken: token,
      expiresAtEpochMs: Date.now() + 60000,
      streamUrl: "/gateway/" + token + "/master",
      container: "MP4",
      mimeType: "video/mp4",
      selectedSource: {
        sourceId: "s_" + token,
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

test("Gate2 regression: stopAndClose during in-flight resolvePlayback must not start playback and must close resolved token", async () => {
  const closedTokens: string[] = [];
  let resolveFetch!: (res: Response) => void;

  const mockFetch = ((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (url.endsWith("/api/v2/playback/resolve")) {
      return new Promise<Response>((resolve) => {
        resolveFetch = resolve;
      });
    }
    if (url.endsWith("/api/v2/playback/close")) {
      if (init && init.body) {
        closedTokens.push(JSON.parse(String(init.body)).sessionToken);
      }
      return Promise.resolve(
        new Response(JSON.stringify({ closed: true }), {
          status: 200,
          headers: { "Content-Type": "application/json" }
        })
      );
    }
    return Promise.resolve(new Response("{}", { status: 200 }));
  }) as typeof fetch;

  const adapter = new DeferredAdapter();
  const controller = new PlayerController({
    apiClient: new ApiClient("http://localhost:8095", mockFetch),
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("unused");
    }
  });

  try {
    const playPromise = controller.playTitle(sampleDetails, "default", "en");
    await new Promise((r) => setTimeout(r, 10));

    // User presses Back/Return while /api/v2/playback/resolve is still awaiting network I/O
    await controller.stopAndClose(false);

    resolveFetch(okResolveResponse("tok_aborted_inflight"));

    await new Promise((r) => setTimeout(r, 15));
    adapter.finishNextPrepare();
    await playPromise.catch(() => undefined);

    assert.equal(
      controller.stateManager.getState(),
      "NONE",
      "Player must remain NONE when stopAndClose() aborted an in-flight resolvePlayback()"
    );
    assert.equal(controller.getSnapshot().open, false);
    assert.equal(adapter.calls.includes("play"), false);
    assert.deepEqual(
      closedTokens,
      ["tok_aborted_inflight"],
      "Stale sessionToken returned after abort must be closed via /api/v2/playback/close"
    );
  } finally {
    controller.dispose();
  }
});

test("Gate2 regression: rapid playTitle supersede during in-flight resolvePlayback must close superseded sessionToken", async () => {
  const closedTokens: string[] = [];
  const pendingResolves: Array<(res: Response) => void> = [];

  const mockFetch = ((input: RequestInfo | URL, init?: RequestInit) => {
    const url = String(input);
    if (url.endsWith("/api/v2/playback/resolve")) {
      return new Promise<Response>((resolve) => {
        pendingResolves.push(resolve);
      });
    }
    if (url.endsWith("/api/v2/playback/close")) {
      if (init && init.body) {
        closedTokens.push(JSON.parse(String(init.body)).sessionToken);
      }
      return Promise.resolve(
        new Response(JSON.stringify({ closed: true }), {
          status: 200,
          headers: { "Content-Type": "application/json" }
        })
      );
    }
    return Promise.resolve(new Response("{}", { status: 200 }));
  }) as typeof fetch;

  const adapter = new DeferredAdapter();
  const controller = new PlayerController({
    apiClient: new ApiClient("http://localhost:8095", mockFetch),
    adapter,
    usingAvPlay: true,
    getVideoElement: () => {
      throw new Error("unused");
    }
  });

  try {
    const p1 = controller.playTitle(sampleDetails, "default", "en");
    await new Promise((r) => setTimeout(r, 5));
    const p2 = controller.playTitle(sampleDetails, "default", "en");
    await new Promise((r) => setTimeout(r, 5));

    assert.equal(pendingResolves.length, 2);
    pendingResolves[0](okResolveResponse("tok_first"));
    pendingResolves[1](okResolveResponse("tok_second"));

    await new Promise((r) => setTimeout(r, 15));
    adapter.finishNextPrepare();
    await new Promise((r) => setTimeout(r, 15));
    adapter.finishNextPrepare();
    await Promise.all([p1.catch(() => undefined), p2.catch(() => undefined)]);

    assert.equal(
      closedTokens.includes("tok_first"),
      true,
      "Superseded sessionToken tok_first must be closed via /api/v2/playback/close"
    );

    await controller.stopAndClose(false);
    assert.equal(closedTokens.includes("tok_second"), true);
  } finally {
    controller.dispose();
  }
});

test("Gate2 regression: SubtitleManager switching tracks cancels pending embedded clear timer and setCues([]) clears overlay", async () => {
  const mgr = new SubtitleManager();
  const overlay = { textContent: "" as string | null };
  mgr.setOverlayTarget(overlay);

  // Embedded subtitle schedules a 50ms auto-clear timer
  mgr.onEmbeddedSubtitleChange(50, "Embedded cue");
  assert.equal(overlay.textContent, "Embedded cue");

  // User switches to a JSON subtitle track before the 50ms timer expires
  await mgr.loadTrack(
    { trackId: "en", lang: "en", label: "English", format: "vtt", cueUrl: "/api/v2/subtitles/t/en" },
    async () => [{ startMs: 0, endMs: 5000, text: "External cue" }]
  );
  mgr.onCurrentPlayTime(1000);
  assert.equal(overlay.textContent, "External cue");

  await new Promise((r) => setTimeout(r, 80));
  assert.equal(
    overlay.textContent,
    "External cue",
    "Stale embeddedClearTimer must not wipe out newly loaded subtitle track"
  );

  // Clearing cues with setCues([]) must immediately clear stale text on overlayTarget
  mgr.setCues([]);
  assert.equal(overlay.textContent, "");
});

test("Gate2 regression: SearchView rapid input followed by filter chip click cancels stale debounce timer", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    const requestedUrls: string[] = [];
    const mockFetch = (async (input: RequestInfo | URL) => {
      const url = String(input);
      requestedUrls.push(url);
      if (url.includes("/api/v4/people/search")) {
        return new Response(
          JSON.stringify({
            data: [
              {
                personId: 42,
                name: "Sacha Goedegebure",
                knownForDepartment: "Directing",
                knownForTitles: ["Big Buck Bunny"]
              }
            ],
            meta: { requestId: "p1", page: 1, pageSize: 1, hasMore: false }
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response(
        JSON.stringify({
          data: [
            {
              canonicalId: "opensources:bbb",
              mediaType: "MOVIE",
              title: "Big Buck Bunny",
              year: 2008
            }
          ],
          meta: { requestId: "s1", page: 1, pageSize: 1, hasMore: false }
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }) as typeof fetch;

    const api = new ApiClient("http://localhost:8095", mockFetch);
    await act(async () => {
      render(
        h(SearchView, { apiClient: api, region: "IN", onSelectTitle: () => {} }),
        dom.root as unknown as Element
      );
    });

    const input = dom.document.getElementById("search-input")!;
    const peopleChip = dom.root.querySelectorAll(".chip-btn").find((b) => b.textContent === "People")!;

    // 1. User types query (schedules 350ms debounce with initial typeFilter="")
    await act(async () => {
      input.value = "Sacha";
      input.dispatchEvent({ type: "input", target: input });
    });

    // 2. User immediately clicks "People" chip (<350ms) -> searches people
    await act(async () => {
      peopleChip.click();
      await flushPromises(20);
    });
    assert.ok(dom.root.querySelector(".person-card"), "People results should render immediately after chip click");

    // 3. Wait past the 350ms debounce window; stale timer must NOT overwrite People results with All-types search
    await act(async () => {
      await flushPromises(420);
    });
    assert.equal(
      requestedUrls.some((u) => u.includes("/api/v4/search")),
      false,
      "Stale 350ms debounce timer must be cancelled when clicking a filter chip; saw requests: " +
        JSON.stringify(requestedUrls)
    );
    assert.ok(
      dom.root.querySelector(".person-card"),
      "People cards must remain visible instead of being overwritten by stale All-types debounce"
    );
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});
