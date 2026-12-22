import assert from "node:assert/strict";
import http from "node:http";
import test from "node:test";
import { h, render } from "preact";
import { act } from "preact/test-utils";
import { ApiClient, DEFAULT_PROFILE_PREFERENCES } from "../src/api/client";
import { HealthResponse, HomeResponse, TitleDetailsResponse, WatchlistItemDto } from "../src/api/types";
import { App } from "../src/components/App";
import { BrowseView } from "../src/components/BrowseView";
import { DetailsView } from "../src/components/DetailsView";
import { HomeView } from "../src/components/HomeView";
import { LibraryView } from "../src/components/LibraryView";
import { MediaCard } from "../src/components/MediaCard";
import { SearchView } from "../src/components/SearchView";
import { SettingsView } from "../src/components/SettingsView";
import { Sidebar } from "../src/components/Sidebar";
import { SourcePickerModal, formatIncompatibilityReason } from "../src/components/SourcePickerModal";
import { WatchlistView } from "../src/components/WatchlistView";
import { getVisibleFocusables } from "../src/navigation/spatialNav";
import { flushPromises, installMockDom } from "./dom-harness";

function makeHealth(includeLive = false): HealthResponse {
  const providers = [
    {
      id: "opensources",
      name: "OpenSources",
      kind: "OPEN_SOURCE",
      enabled: true,
      healthStatus: "HEALTHY",
      failureCount: 0,
      capabilities: ["CATALOG", "SEARCH", "DETAILS", "PLAYBACK"]
    },
    {
      id: "jellyfin",
      name: "Home Jellyfin",
      kind: "PERSONAL_LIBRARY",
      enabled: true,
      healthStatus: "NEEDS_AUTH",
      failureCount: 1,
      lastError: "HTTP 401",
      capabilities: ["PERSONAL_LIBRARY", "CATALOG", "PLAYBACK"]
    }
  ];
  if (includeLive) {
    providers.push({
      id: "live-tv",
      name: "Live Channels",
      kind: "LIVE",
      enabled: true,
      healthStatus: "HEALTHY",
      failureCount: 0,
      capabilities: ["LIVE", "CATALOG", "PLAYBACK"]
    });
  }
  return {
    status: "ok",
    version: "4.1.0",
    dbMigrationVersion: 2,
    defaultProfileId: "default",
    providers,
    featureFlags: { enableCommercialOffers: false }
  };
}

test("Sidebar renders Milestone 3 nav items and hides Live unless enabled LIVE provider exists", async () => {
  const dom = installMockDom();
  try {
    const navigated: string[] = [];
    await act(async () => {
      render(
        h(Sidebar, {
          activeView: "home",
          prevView: "home",
          statusText: "Connected",
          statusOk: true,
          activeProfile: { id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" },
          health: makeHealth(false),
          onNavigate: (v) => navigated.push(v)
        }),
        dom.root as unknown as Element
      );
    });

    const labels = dom.root.querySelectorAll(".nav-label").map((el) => el.textContent);
    assert.deepEqual(labels, ["Home", "Movies", "Series", "Anime", "Library", "My List", "Search", "Settings"]);
    assert.equal(dom.root.querySelector('[data-nav="live"]'), null);

    await act(async () => {
      render(
        h(Sidebar, {
          activeView: "movies",
          prevView: "home",
          statusText: "Connected",
          statusOk: true,
          activeProfile: null,
          health: makeHealth(true),
          onNavigate: (v) => navigated.push(v)
        }),
        dom.root as unknown as Element
      );
    });
    const labelsWithLive = dom.root.querySelectorAll(".nav-label").map((el) => el.textContent);
    assert.equal(labelsWithLive.includes("Live"), true);
    dom.root.querySelector('[data-nav="library"]')!.click();
    assert.deepEqual(navigated, ["library"]);
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});

test("HomeView hides empty rails, shows partial-result warning, skeleton, error/offline banner, and MediaCard artwork fallback", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    const api = new ApiClient("http://localhost:8095");
    let refreshed = 0;
    let openedSettings = 0;

    // 1. Skeleton state while loading without data
    await act(async () => {
      render(
        h(HomeView, {
          apiClient: api,
          homeData: null,
          loading: true,
          error: null,
          onSelectTitle: () => {},
          onPlayHero: () => {},
          onRefresh: () => { refreshed++; },
          onOpenSettings: () => { openedSettings++; }
        }),
        dom.root as unknown as Element
      );
    });
    assert.ok(dom.document.getElementById("home-skeletons"));

    // 2. Populated Home with an empty rail (must be hidden), partialResults=true, and missing-artwork card fallback
    const homeData: HomeResponse = {
      profileId: "default",
      region: "IN",
      partialResults: true,
      providerWarnings: [{ providerId: "slow-prov", status: "TIMEOUT", message: "Timed out after 2500ms" }],
      hero: {
        id: "opensources:sintel",
        canonicalId: "opensources:sintel",
        providerId: "opensources",
        mediaId: "sintel",
        title: "Sintel",
        mediaType: "MOVIE",
        year: 2010
      },
      sections: [
        { id: "empty-sec", title: "Empty Section", kind: "trending", items: [] },
        {
          id: "open-sec",
          title: "Open Movies",
          kind: "open_sources",
          items: [
            {
              id: "opensources:bbb",
              canonicalId: "opensources:bbb",
              providerId: "opensources",
              mediaId: "bbb",
              title: "Big Buck Bunny",
              mediaType: "MOVIE",
              year: 2008,
              posterArtworkUrl: null
            }
          ]
        }
      ]
    };

    await act(async () => {
      render(
        h(HomeView, {
          apiClient: api,
          homeData,
          loading: false,
          error: null,
          onSelectTitle: () => {},
          onPlayHero: () => {},
          onRefresh: () => { refreshed++; },
          onOpenSettings: () => { openedSettings++; }
        }),
        dom.root as unknown as Element
      );
    });

    assert.ok(dom.document.getElementById("home-partial-badge"));
    assert.equal(dom.root.querySelector('[data-section-id="empty-sec"]'), null);
    assert.ok(dom.root.querySelector('[data-section-id="open-sec"]'));
    assert.ok(dom.root.querySelector(".card-poster-fallback"));
    assert.ok(dom.root.querySelector(".fallback-icon-wrap"));

    // 3. Artwork image onError triggers fallback monogram cleanly
    await act(async () => {
      render(
        h(MediaCard, {
          item: {
            id: "opensources:tears",
            canonicalId: "opensources:tears",
            providerId: "opensources",
            mediaId: "tears",
            title: "Tears of Steel",
            mediaType: "MOVIE",
            posterArtworkUrl: "/api/v2/artwork/broken?w=300"
          },
          apiClient: api,
          onSelect: () => {}
        }),
        dom.root as unknown as Element
      );
    });
    const imgEl = dom.root.querySelector("img");
    assert.ok(imgEl);
    await act(async () => {
      imgEl!.dispatchEvent({ type: "error" });
    });
    assert.ok(dom.root.querySelector(".card-poster-fallback"));
    assert.ok(dom.root.querySelector(".fallback-icon-wrap"));

    // 4. Offline / error banner triggers Retry & Server Settings
    await act(async () => {
      render(
        h(HomeView, {
          apiClient: api,
          homeData: null,
          loading: false,
          error: "Network unreachable",
          onSelectTitle: () => {},
          onPlayHero: () => {},
          onRefresh: () => { refreshed++; },
          onOpenSettings: () => { openedSettings++; }
        }),
        dom.root as unknown as Element
      );
    });
    const banner = dom.document.getElementById("home-error-banner");
    assert.ok(banner);
    const btns = banner!.querySelectorAll("button");
    btns[0].click();
    btns[1].click();
    assert.equal(refreshed, 1);
    assert.equal(openedSettings, 1);
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});

test("BrowseView, LibraryView, SearchView, WatchlistView, DetailsView, SourcePickerModal & SettingsView E2E against local HTTP server", async () => {
  const requests: Array<{ method: string; url: string; body?: string }> = [];
  let librarySynced = false;
  let watchedState = false;
  let watchlistItems: WatchlistItemDto[] = [
    {
      profileId: "default",
      canonicalId: "opensources:sintel",
      title: "Sintel",
      mediaType: "MOVIE",
      addedAt: 1000
    }
  ];

  const server = http.createServer((req, res) => {
    const chunks: Buffer[] = [];
    req.on("data", (c) => chunks.push(c));
    req.on("end", () => {
      const bodyStr = Buffer.concat(chunks).toString("utf8");
      const url = req.url || "/";
      requests.push({ method: req.method || "GET", url, body: bodyStr });
      res.setHeader("Content-Type", "application/json");

      if (url.startsWith("/api/v2/health")) {
        res.end(JSON.stringify(makeHealth(false)));
        return;
      }
      if (url.startsWith("/api/v2/profiles")) {
        res.end(JSON.stringify({
          activeProfileId: "default",
          profiles: [{ id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" }]
        }));
        return;
      }
      if (url.startsWith("/api/v4/home")) {
        res.end(JSON.stringify({
          data: {
            profileId: "default",
            region: "IN",
            hero: {
              canonicalId: "opensources:bbb",
              mediaType: "MOVIE",
              title: "Big Buck Bunny",
              year: 2008,
              providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }],
              playbackSummary: "PLAYABLE_IN_APP",
              availabilitySummary: { primaryState: "PLAYABLE_IN_APP", offerCount: 1, playableInAppCount: 1, externalOfferCount: 0 }
            },
            sections: [
              {
                id: "open-movies",
                title: "Open Movies",
                kind: "open_sources",
                items: [
                  {
                    canonicalId: "opensources:bbb",
                    mediaType: "MOVIE",
                    title: "Big Buck Bunny",
                    year: 2008,
                    providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }],
                    playbackSummary: "PLAYABLE_IN_APP",
                    availabilitySummary: { primaryState: "PLAYABLE_IN_APP", offerCount: 1, playableInAppCount: 1, externalOfferCount: 0 }
                  }
                ]
              }
            ],
            partialResults: false,
            providerWarnings: []
          },
          meta: { requestId: "r1", page: 1, pageSize: 20, hasMore: false }
        }));
        return;
      }
      if (url.startsWith("/api/v4/browse")) {
        const isPage2 = url.includes("page=2");
        res.end(JSON.stringify({
          data: [
            {
              canonicalId: isPage2 ? "opensources:tears" : "opensources:bbb",
              mediaType: "MOVIE",
              title: isPage2 ? "Tears of Steel" : "Big Buck Bunny",
              year: isPage2 ? 2012 : 2008,
              providerBadges: [{ id: "opensources", name: "OpenSources", kind: "PLAYABLE" }],
              playbackSummary: "PLAYABLE_IN_APP"
            }
          ],
          meta: { requestId: "r2", page: isPage2 ? 2 : 1, pageSize: 20, hasMore: !isPage2 }
        }));
        return;
      }
      if (url.startsWith("/api/v4/library/sync")) {
        librarySynced = true;
        res.end(JSON.stringify({ data: { syncedCount: 2, mappedCount: 2, durationMs: 12 }, meta: { requestId: "r3", page: 1, pageSize: 20, hasMore: false } }));
        return;
      }
      if (url.startsWith("/api/v4/library")) {
        res.end(JSON.stringify({
          data: {
            collections: [{ id: "lib1", name: "NAS Movies", collectionType: "movies", providerId: "jellyfin", itemCount: 1 }],
            items: [
              {
                canonicalId: "jellyfin:m1",
                mediaType: "MOVIE",
                title: librarySynced ? "Synced Nas Film" : "Initial Nas Film",
                year: 2022,
                providerBadges: [{ id: "jellyfin", name: "Home Jellyfin", kind: "PERSONAL_LIBRARY" }],
                playbackSummary: "PLAYABLE_IN_APP"
              }
            ]
          },
          meta: { requestId: "r4", page: 1, pageSize: 20, hasMore: false }
        }));
        return;
      }
      if (url.startsWith("/api/v4/search")) {
        res.end(JSON.stringify({
          data: url.includes("q=empty")
            ? []
            : [
                {
                  canonicalId: "opensources:bbb",
                  mediaType: "MOVIE",
                  title: "Big Buck Bunny",
                  year: 2008,
                  providerBadges: [
                    { id: "opensources", name: "OpenSources", kind: "PLAYABLE" },
                    { id: "jellyfin", name: "Home Jellyfin", kind: "PLAYABLE" }
                  ],
                  playbackSummary: "PLAYABLE_IN_APP"
                }
              ],
          meta: { requestId: "r5", page: 1, pageSize: 1, hasMore: false }
        }));
        return;
      }
      if (url.includes("/sources")) {
        res.end(JSON.stringify({
          data: [
            {
              providerId: "opensources",
              providerName: "OpenSources",
              providerItemId: "bbb",
              assetType: "FEATURE_FILM",
              authorizationMode: "IN_APP_AUTHORIZED",
              label: "Direct MP4 1080p",
              qualityLabel: "1080p",
              container: "MP4",
              videoCodec: "h264",
              audioCodec: "aac",
              compatible: true
            },
            {
              providerId: "jellyfin",
              providerName: "Home Jellyfin",
              providerItemId: "bbb-4k",
              assetType: "FEATURE_FILM",
              authorizationMode: "IN_APP_AUTHORIZED",
              label: "4K AV1 MKV",
              qualityLabel: "2160p",
              container: "MKV",
              videoCodec: "av01",
              audioCodec: "dts",
              compatible: false,
              reason: "Exceeds 1080p and AV1 is unsupported"
            }
          ],
          meta: { requestId: "r6", page: 1, pageSize: 2, hasMore: false }
        }));
        return;
      }
      if (url.startsWith("/api/v4/titles/")) {
        res.end(JSON.stringify({
          data: {
            canonicalId: "opensources:hls-mux",
            mediaType: "SERIES",
            title: "Blender Series",
            year: 2020,
            overview: "Multi-season test series",
            genres: ["Animation"],
            runtimeMs: 600000,
            inWatchlist: false,
            resumePositionMs: watchedState ? 600000 : 0,
            primaryAction: "PLAY",
            availabilityState: "PLAYABLE_IN_APP",
            trailers: [{ id: "t1", name: "Official Trailer", assetType: "TRAILER", site: "YouTube", key: "k1", externalUrl: "https://youtube.com/watch?v=k1" }],
            cast: [{ name: "Sacha", character: "Director" }],
            episodes: [
              { id: "s1e1", seasonNumber: 1, episodeNumber: 1, name: "Pilot", durationMs: 600000, providerItemId: "ep1", resumePositionMs: 0, completed: false },
              { id: "s2e1", seasonNumber: 2, episodeNumber: 1, name: "Return", durationMs: 600000, providerItemId: "ep2", resumePositionMs: 300000, completed: false }
            ],
            similar: [{ canonicalId: "opensources:sintel", mediaType: "MOVIE", title: "Sintel", year: 2010 }],
            offers: [],
            sources: [{ providerId: "opensources", providerName: "OpenSources", providerItemId: "bbb", assetType: "FEATURE_FILM", authorizationMode: "IN_APP_AUTHORIZED", label: "Direct MP4 1080p", compatible: true }]
          },
          meta: { requestId: "r7", page: 1, pageSize: 1, hasMore: false }
        }));
        return;
      }
      if (url.startsWith("/api/v4/history/watched")) {
        const parsed = JSON.parse(bodyStr || "{}");
        watchedState = Boolean(parsed.completed);
        res.end(JSON.stringify({ data: { saved: true }, meta: { requestId: "r8", page: 1, pageSize: 1, hasMore: false } }));
        return;
      }
      if (url.startsWith("/api/v2/watchlist") && req.method === "DELETE") {
        watchlistItems = [];
        res.end(JSON.stringify({ deleted: true }));
        return;
      }
      if (url.startsWith("/api/v2/watchlist")) {
        res.end(JSON.stringify(watchlistItems));
        return;
      }
      if (url.includes("/preferences")) {
        res.end(JSON.stringify({ data: { id: "default", name: "Family", isKids: false, preferredLang: "ja", subtitleLang: "en", subtitleStyle: bodyStr }, meta: { requestId: "r9", page: 1, pageSize: 1, hasMore: false } }));
        return;
      }
      res.end("{}");
    });
  });

  await new Promise<void>((resolve) => server.listen(0, "127.0.0.1", resolve));
  const port = (server.address() as { port: number }).port;
  const serverUrl = `http://127.0.0.1:${port}`;
  const dom = installMockDom({ serverUrl });

  try {
    const api = new ApiClient(serverUrl);

    // 1. App mounts and connects to real HTTP mock server
    await act(async () => {
      render(h(App, {}), dom.root as unknown as Element);
    });
    await act(async () => {
      await flushPromises(150);
    });
    assert.ok(dom.document.getElementById("view-home"));
    const statusTxt = dom.document.getElementById("server-status")!.textContent || "";
    assert.equal(statusTxt.includes("Connected"), true, "Expected Connected status, got: " + statusTxt);

    // 2. Navigate to Movies -> BrowseView filters & pagination
    await act(async () => {
      dom.root.querySelector('[data-nav="movies"]')!.click();
    });
    await act(async () => {
      await flushPromises(80);
    });
    assert.ok(dom.document.getElementById("view-browse-movie"));
    assert.equal(dom.root.querySelector(".card-title")!.textContent, "Big Buck Bunny");
    const nextBtn = dom.root.querySelectorAll(".pagination-bar button").find((b) => b.textContent === "Next")!;
    await act(async () => {
      nextBtn.click();
    });
    await act(async () => {
      await flushPromises(80);
    });
    assert.equal(dom.root.querySelector(".card-title")!.textContent, "Tears of Steel");

    // 3. Navigate to Library -> Sync Now triggers /api/v4/library/sync & reloads
    await act(async () => {
      dom.root.querySelector('[data-nav="library"]')!.click();
    });
    await act(async () => {
      await flushPromises(80);
    });
    assert.ok(dom.document.getElementById("view-library"));
    assert.equal(dom.root.querySelector(".card-title")!.textContent, "Initial Nas Film");
    await act(async () => {
      dom.document.getElementById("btn-library-sync")!.click();
    });
    await act(async () => {
      await flushPromises(100);
    });
    assert.equal(dom.root.querySelector(".card-title")!.textContent, "Synced Nas Film");

    // 4. SearchView debouncing (350ms), multi-provider badges & empty state
    await act(async () => {
      render(
        h(SearchView, { apiClient: api, region: "IN", onSelectTitle: () => {} }),
        dom.root as unknown as Element
      );
    });
    const searchInput = dom.document.getElementById("search-input")!;
    await act(async () => {
      searchInput.value = "Bunny";
      searchInput.dispatchEvent({ type: "input", target: searchInput });
      await flushPromises(420);
    });
    const badgeTexts = dom.root.querySelectorAll(".card-source-badge").map((b) => b.textContent);
    assert.deepEqual(badgeTexts, ["OpenSources", "Home Jellyfin"]);

    await act(async () => {
      searchInput.value = "empty";
      searchInput.dispatchEvent({ type: "input", target: searchInput });
      await flushPromises(420);
    });
    assert.ok(dom.root.querySelector(".empty-state-card"));

    // 5. DetailsView: zero commercial offers, trailers separated, season tabs, Mark Watched, and SourcePickerModal
    let detailsPayload: TitleDetailsResponse | null = null;
    detailsPayload = await api.getTitleDetailsV4("opensources:hls-mux");
    let markedWatchedCalls = 0;
    await act(async () => {
      render(
        h(DetailsView, {
          apiClient: api,
          details: detailsPayload,
          loading: false,
          error: null,
          onPlayTitle: () => {},
          onPlayEpisode: () => {},
          onOpenSourcePicker: () => {},
          onToggleWatchlist: () => {},
          onToggleWatched: () => { markedWatchedCalls++; },
          onSelectTitle: () => {},
          onBack: () => {}
        }),
        dom.root as unknown as Element
      );
    });
    const detailsHtml = dom.root.innerHTML;
    assert.equal(detailsHtml.includes("Open Official Service"), false);
    assert.equal(detailsHtml.includes("Trailers & Clips"), true);
    const season2Btn = dom.root.querySelectorAll(".chip-btn").find((b) => b.textContent === "Season 2")!;
    await act(async () => { season2Btn.click(); });
    assert.equal(dom.root.querySelectorAll(".episode-btn").length, 1);
    assert.equal(dom.root.querySelector(".episode-btn")!.textContent!.includes("Return"), true);
    dom.document.getElementById("btn-toggle-watched")!.click();
    assert.equal(markedWatchedCalls, 1);

    // SourcePickerModal displays compatible & incompatible sources with reasons
    let pickedSourceId = "";
    await act(async () => {
      render(
        h(SourcePickerModal, {
          apiClient: api,
          details: detailsPayload!,
          onSelectSource: (s) => { pickedSourceId = s.providerItemId; },
          onClose: () => {}
        }),
        dom.root as unknown as Element
      );
    });
    await flushPromises(40);
    const sourceBtns = dom.root.querySelectorAll(".source-option-btn");
    assert.equal(sourceBtns.length, 2);
    assert.equal(sourceBtns[1].disabled, true);
    assert.equal(sourceBtns[1].textContent!.includes("AV1 is unsupported"), true);
    sourceBtns[0].click();
    assert.equal(pickedSourceId, "bbb");

    // 6. WatchlistView remove & empty state
    let removedCid = "";
    await act(async () => {
      render(
        h(WatchlistView, {
          apiClient: api,
          items: watchlistItems,
          loading: false,
          error: null,
          onSelectTitle: () => {},
          onRemove: (cid) => { removedCid = cid; },
          onRefresh: () => {}
        }),
        dom.root as unknown as Element
      );
    });
    dom.root.querySelector(".watchlist-remove-btn")!.click();
    assert.equal(removedCid, "opensources:sintel");

    await act(async () => {
      render(
        h(WatchlistView, {
          apiClient: api,
          items: [],
          loading: false,
          error: null,
          onSelectTitle: () => {},
          onRemove: () => {},
          onRefresh: () => {}
        }),
        dom.root as unknown as Element
      );
    });
    assert.ok(dom.root.querySelector(".empty-state-card"));

    // 7. SettingsView preferences, provider health table, and TMDB attribution
    let savedPrefs: typeof DEFAULT_PROFILE_PREFERENCES | null = null;
    await act(async () => {
      render(
        h(SettingsView, {
          serverUrl,
          health: makeHealth(false),
          activeProfile: { id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" },
          preferences: DEFAULT_PROFILE_PREFERENCES,
          testMessage: "Connected",
          onSaveServerUrl: () => {},
          onSavePreferences: (p) => { savedPrefs = p; }
        }),
        dom.root as unknown as Element
      );
    });
    assert.equal(dom.root.innerHTML.includes("NEEDS_AUTH"), true);
    assert.equal(dom.root.innerHTML.includes("not endorsed or certified by TMDB"), true);
    const jpBtn = dom.root.querySelectorAll(".chip-btn").find((b) => b.textContent === "JP")!;
    const subPlusBtn = dom.root.querySelectorAll(".chip-btn").find((b) => b.textContent === "+250ms")!;
    await act(async () => {
      jpBtn.click();
      subPlusBtn.click();
    });
    dom.document.getElementById("btn-save-preferences")!.click();
    assert.equal(savedPrefs!.region, "JP");
    assert.equal(savedPrefs!.subtitle.defaultDelayMs, 250);
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
    if (typeof (server as unknown as { closeAllConnections?: () => void }).closeAllConnections === "function") {
      (server as unknown as { closeAllConnections: () => void }).closeAllConnections();
    }
    await new Promise<void>((resolve) => server.close(() => resolve()));
  }
});

test("SettingsView sub-nav tabs toggle .hidden panels, omit Profiles when absent, and keep spatial focus inside active tab", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    // 1. Without profiles/onSwitchProfile: Profiles tab & panel must be omitted
    await act(async () => {
      render(
        h(SettingsView, {
          serverUrl: "http://localhost:8095",
          health: makeHealth(false),
          activeProfile: { id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" },
          preferences: DEFAULT_PROFILE_PREFERENCES,
          testMessage: "Connected",
          onSaveServerUrl: () => {},
          onSavePreferences: () => {}
        }),
        dom.root as unknown as Element
      );
    });

    assert.equal(dom.root.querySelector('[data-settings-tab="profiles"]'), null);
    assert.equal(dom.document.getElementById("settings-panel-profiles"), null);

    // Default active tab is "server" ("Connection")
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-server")!.className), false);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-playback")!.className), true);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-providers")!.className), true);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-about")!.className), true);

    // Spatial nav must skip hidden panels (#btn-save-preferences not in visible focusables while Connection active)
    const serverFocusables = getVisibleFocusables(dom.root as unknown as Element);
    assert.equal(serverFocusables.some((el) => el.id === "server-save-btn"), true);
    assert.equal(serverFocusables.some((el) => el.id === "btn-save-preferences"), false);

    // 2. With profiles & onSwitchProfile: Profiles tab & panel appear and toggle cleanly
    const switchedTo: string[] = [];
    await act(async () => {
      render(
        h(SettingsView, {
          serverUrl: "http://localhost:8095",
          health: makeHealth(false),
          activeProfile: { id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" },
          profiles: [
            { id: "default", name: "Family", isKids: false, preferredLang: "en", subtitleLang: "en" },
            { id: "kids", name: "Kids", isKids: true, preferredLang: "en", subtitleLang: "en" }
          ],
          preferences: DEFAULT_PROFILE_PREFERENCES,
          testMessage: "Connected",
          onSaveServerUrl: () => {},
          onSavePreferences: () => {},
          onSwitchProfile: (p) => switchedTo.push(p.id)
        }),
        dom.root as unknown as Element
      );
    });

    assert.ok(dom.root.querySelector('[data-settings-tab="profiles"]'));
    assert.ok(dom.document.getElementById("settings-panel-profiles"));

    // Toggle to Playback & Subtitles tab
    await act(async () => {
      dom.root.querySelector('[data-settings-tab="playback"]')!.click();
    });
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-server")!.className), true);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-playback")!.className), false);
    const playbackFocusables = getVisibleFocusables(dom.root as unknown as Element);
    assert.equal(playbackFocusables.some((el) => el.id === "btn-save-preferences"), true);
    assert.equal(playbackFocusables.some((el) => el.id === "server-save-btn"), false);

    // Toggle to Profiles tab and click Kids profile
    await act(async () => {
      dom.root.querySelector('[data-settings-tab="profiles"]')!.click();
    });
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-profiles")!.className), false);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-playback")!.className), true);
    const kidsBtn = dom.document.getElementById("settings-panel-profiles")!.querySelectorAll(".chip-btn").find((b) => (b.textContent || "").includes("Kids"))!;
    kidsBtn.click();
    assert.deepEqual(switchedTo, ["kids"]);

    // Toggle to Providers & Health and About & Attribution
    await act(async () => {
      dom.root.querySelector('[data-settings-tab="providers"]')!.click();
    });
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-providers")!.className), false);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-profiles")!.className), true);

    await act(async () => {
      dom.root.querySelector('[data-settings-tab="about"]')!.click();
    });
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-about")!.className), false);
    assert.equal(/\bhidden\b/.test(dom.document.getElementById("settings-panel-providers")!.className), true);
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});

test("SearchView clear button, empty input debounce cancellation, People cards, and no-results recovery", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    let searchRequests = 0;
    const mockFetch = (async (input: RequestInfo | URL) => {
      const url = String(input);
      searchRequests += 1;
      if (url.includes("/api/v4/people/search")) {
        return new Response(
          JSON.stringify({
            data: [
              {
                personId: 42,
                name: "Sacha Goedegebure",
                knownForDepartment: "Directing",
                profileArtworkUrl: "/api/v2/artwork/person-42",
                knownForTitles: ["Big Buck Bunny"]
              }
            ],
            meta: { requestId: "p1", page: 1, pageSize: 1, hasMore: false }
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      if (url.includes("/api/v4/people/42")) {
        return new Response(
          JSON.stringify({
            data: {
              personId: 42,
              name: "Sacha Goedegebure",
              knownForDepartment: "Directing",
              biography: "Dutch filmmaker",
              credits: [{ canonicalId: "opensources:bbb", mediaType: "MOVIE", title: "Big Buck Bunny", year: 2008 }]
            },
            meta: { requestId: "p2", page: 1, pageSize: 1, hasMore: false }
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response(
        JSON.stringify({
          data: url.includes("q=nomatch")
            ? []
            : [{ canonicalId: "opensources:bbb", mediaType: "MOVIE", title: "Big Buck Bunny", year: 2008 }],
          meta: { requestId: "s1", page: 1, pageSize: 1, hasMore: false }
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      );
    }) as typeof fetch;

    const api = new ApiClient("http://localhost:8095", mockFetch);
    await act(async () => {
      render(h(SearchView, { apiClient: api, region: "IN", onSelectTitle: () => {} }), dom.root as unknown as Element);
    });

    // Idle discovery state has no #search-clear
    assert.equal(dom.document.getElementById("search-clear"), null);
    assert.equal(dom.root.querySelector(".empty-state-rich")!.textContent!.includes("Stream-First Unified Search"), true);

    // Typing schedules debounce; emptying input before 350ms must cancel debounce and keep 0 requests
    const input = dom.document.getElementById("search-input")!;
    await act(async () => {
      input.value = "Sintel";
      input.dispatchEvent({ type: "input", target: input });
    });
    assert.ok(dom.document.getElementById("search-clear"));
    await act(async () => {
      input.value = "   ";
      input.dispatchEvent({ type: "input", target: input });
      await flushPromises(400);
    });
    assert.equal(searchRequests, 0);
    assert.equal(dom.document.getElementById("search-clear"), null);

    // No relevant results state + Clear Search recovery via #search-clear
    await act(async () => {
      input.value = "nomatch";
      input.dispatchEvent({ type: "input", target: input });
      await flushPromises(400);
    });
    assert.equal(dom.root.querySelector(".empty-state-rich")!.textContent!.includes("No matching titles found"), true);

    await act(async () => {
      dom.document.getElementById("search-clear")!.click();
    });
    assert.equal(dom.document.getElementById("search-input")!.value, "");
    assert.equal(dom.root.querySelector(".empty-state-rich")!.textContent!.includes("Stream-First Unified Search"), true);

    // People search + Person card + image fallback + Person detail header
    const peopleChip = dom.root.querySelectorAll(".chip-btn").find((b) => b.textContent === "People")!;
    await act(async () => {
      peopleChip.click();
    });
    await act(async () => {
      input.value = "Sacha";
      input.dispatchEvent({ type: "input", target: input });
      await flushPromises(420);
    });
    const personCard = dom.root.querySelector(".person-card")!;
    assert.ok(personCard);
    const personImg = personCard.querySelector("img")!;
    await act(async () => {
      personImg.dispatchEvent({ type: "error" });
    });
    assert.ok(personCard.querySelector(".person-avatar-fallback"));
    await act(async () => {
      personCard.click();
      await flushPromises(50);
    });
    assert.ok(dom.root.querySelector(".person-detail-card"));
    assert.equal(dom.root.querySelector(".media-card .card-title")!.textContent, "Big Buck Bunny");
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});

test("SourcePickerModal sorts compatible sources first and formats plain-English incompatibility reasons", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    const mockFetch = (async () =>
      new Response(
        JSON.stringify({
          data: [
            {
              providerId: "jellyfin",
              providerName: "Home Jellyfin",
              providerItemId: "bad-4k",
              assetType: "FEATURE_FILM",
              authorizationMode: "IN_APP_AUTHORIZED",
              label: "4K AV1 DTS",
              qualityLabel: "2160p",
              container: "MKV",
              videoCodec: "av01",
              audioCodec: "dts",
              height: 2160,
              bitrateBps: 32000000,
              compatible: false,
              reason: "AV1 is unsupported"
            },
            {
              providerId: "opensources",
              providerName: "OpenSources",
              providerItemId: "good-1080",
              assetType: "FEATURE_FILM",
              authorizationMode: "IN_APP_AUTHORIZED",
              label: "Direct MP4 1080p",
              qualityLabel: "1080p",
              container: "MP4",
              videoCodec: "h264",
              audioCodec: "aac",
              height: 1080,
              compatible: true
            }
          ],
          meta: { requestId: "sp1", page: 1, pageSize: 2, hasMore: false }
        }),
        { status: 200, headers: { "Content-Type": "application/json" } }
      )) as typeof fetch;

    const api = new ApiClient("http://localhost:8095", mockFetch);
    const details: TitleDetailsResponse = {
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

    await act(async () => {
      render(
        h(SourcePickerModal, {
          apiClient: api,
          details,
          onSelectSource: () => {},
          onClose: () => {}
        }),
        dom.root as unknown as Element
      );
    });
    await flushPromises(40);

    const btns = dom.root.querySelectorAll(".source-option-btn");
    assert.equal(btns.length, 2);
    // Compatible source must be sorted first
    assert.equal(btns[0].disabled, false);
    assert.equal(btns[0].textContent!.includes("Ready to Play"), true);
    assert.equal(btns[1].disabled, true);
    assert.equal(btns[1].textContent!.includes("AV1 is unsupported"), true);
    assert.equal(btns[1].textContent!.includes("Incompatible"), true);

    const fallbackMsg = formatIncompatibilityReason({
      providerId: "p",
      providerName: "P",
      providerItemId: "x",
      assetType: "FEATURE_FILM",
      authorizationMode: "IN_APP_AUTHORIZED",
      label: "4K Stream",
      height: 2160,
      videoCodec: "av01",
      compatible: false,
      reason: null
    });
    assert.equal(fallbackMsg.includes("1080p"), true);
    assert.equal(fallbackMsg.includes("AV1"), true);
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});

test("DetailsView renders Next Up spotlight, Cast portrait fallback, Collection .card-row, and disabled unavailable Play button", async () => {
  const dom = installMockDom({ serverUrl: "http://localhost:8095" });
  try {
    const mockFetch = (async (input: RequestInfo | URL) => {
      const url = String(input);
      if (url.includes("/api/v4/collections/77")) {
        return new Response(
          JSON.stringify({
            data: {
              collectionId: 77,
              name: "Blender Open Collection",
              parts: [
                { canonicalId: "opensources:sintel", mediaType: "MOVIE", title: "Sintel", year: 2010 }
              ]
            },
            meta: { requestId: "c1", page: 1, pageSize: 1, hasMore: false }
          }),
          { status: 200, headers: { "Content-Type": "application/json" } }
        );
      }
      return new Response("{}", { status: 200, headers: { "Content-Type": "application/json" } });
    }) as typeof fetch;

    const api = new ApiClient("http://localhost:8095", mockFetch);
    const details: TitleDetailsResponse = {
      id: "tmdb:999",
      canonicalId: "tmdb:999",
      providerId: "tmdb",
      mediaId: "999",
      title: "Metadata Only Show",
      mediaType: "SERIES",
      tags: ["Sci-Fi"],
      inWatchlist: false,
      resumePositionMs: 0,
      primaryAction: "UNAVAILABLE",
      availabilityState: "UNAVAILABLE",
      nextUpEpisode: {
        id: "ep1",
        mediaId: "ep1",
        title: "Pilot",
        season: 1,
        episode: 1,
        durationMs: 1200000,
        resumePositionMs: 600000
      },
      episodes: [
        { id: "ep1", mediaId: "ep1", title: "Pilot", season: 1, episode: 1, durationMs: 1200000, resumePositionMs: 600000 }
      ],
      cast: [
        { name: "Alice Vance", character: "Lead", profileArtworkUrl: "/api/v2/artwork/cast-1" },
        { name: "Bob Smith", character: "Support", profileArtworkUrl: null }
      ],
      collectionId: 77,
      collectionName: "Blender Open Collection",
      providers: []
    };

    await act(async () => {
      render(
        h(DetailsView, {
          apiClient: api,
          details,
          loading: false,
          error: null,
          onPlayTitle: () => {},
          onPlayEpisode: () => {},
          onOpenSourcePicker: () => {},
          onToggleWatchlist: () => {},
          onToggleWatched: () => {},
          onSelectTitle: () => {},
          onBack: () => {}
        }),
        dom.root as unknown as Element
      );
    });

    const playBtn = dom.document.getElementById("btn-details-play")!;
    assert.equal(playBtn.disabled, true);
    assert.equal(/\bis-unavailable\b/.test(playBtn.className), true);

    assert.ok(dom.document.getElementById("btn-next-up-play"));

    // Cast portrait uses /api/v2/artwork/cast-1 and falls back to monogram on error
    const castImg = dom.root.querySelector(".cast-avatar-img")!;
    assert.equal(castImg.src, "http://localhost:8095/api/v2/artwork/cast-1");
    await act(async () => {
      castImg.dispatchEvent({ type: "error" });
    });
    assert.equal(dom.root.querySelectorAll(".cast-avatar-fallback").length, 2);

    // Explore Collection renders .card-row (not unstyled .rail-row)
    const exploreBtn = dom.root.querySelectorAll("button").find((b) => (b.textContent || "").includes("Explore Collection"))!;
    await act(async () => {
      exploreBtn.click();
      await flushPromises(40);
    });
    assert.ok(dom.root.querySelector("#view-details .card-row .media-card"));
  } finally {
    render(null, dom.root as unknown as Element);
    dom.cleanup();
  }
});
