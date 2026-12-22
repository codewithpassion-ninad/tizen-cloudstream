# Implementation Audit — Baseline (Milestone 0) & v4.1 Track A Notes

**Baseline Date:** 2026-12-15  
**v4.1 Track A Audit Update:** 2026-12-19  
**Technical Debt Reconciliation & Gate Update:** 2026-12-20  
**Target Hardware:** Samsung 2020 4-Series (`20TV_BASIC2`, Firmware `T-KTS2UABC-2743.0`, Tizen OS 5.5 / Chromium M69)  
**Hardware Limits:** Max `1920x1080 @ 60fps`, `20 Mbps`, H.264 / HEVC `Level 4.1`, no AV1, no Dolby Vision, no DTS / TrueHD  
**Server Stack:** `:tizenServer` (Kotlin + Ktor `3.5.0` / Netty on port `8095`, SQLite `tizen-server-data/tizen-hub.db` schema v2)  
**Frontend Stack:** `tizen-app/` (TypeScript + Preact `10.24.3` -> `esbuild` + Babel `chrome: "69"` -> `CloudStream TV.wgt`)

---

## 0. Technical Debt Reconciliation & Validation Snapshot (2026-12-20)

- **Reconciled Debt Register:** All 12 items (`TD-01`–`TD-12`) audited against live code, environment, and roadmap in [TECHNICAL_DEBT.md](file:///d:/d/NINAD/PROJECTS/tv-tpk/cloudstream-master/cloudstream-master/docs/TECHNICAL_DEBT.md).
- **Immediate Security & Media Gates Added:** Track B (`M5`–`M10`) is gated behind `Gate A` (`TD-03` Admin/CORS/Auth containment; `TD-01`/`TD-02` disabling arbitrary `.jar`/`.cs3` install + SHA-256 pinning of the 5 curated JARs) and `Gate B` (`TD-04` Windows FFmpeg + `?startMs=` seek behavior, `TD-05` AVPlay audio reopen-at-position fallback, `TD-06` metadata provenance, `TD-07` subtitle matrix, `TD-09` `.wgt` rebuild). `M7` is split into `M7-A` (`PluginWorker` isolation) and `M7-B` (provider expansion).
- **Observed Test & Environment Results (2026-12-20):**
  - `npm --prefix cloudstream-master\tizen-app run typecheck`: **PASS** (exit `0`).
  - `npm --prefix cloudstream-master\tizen-app test`: **PASS** (`29 / 29` tests on Node custom DOM harness + M69 AST/CSS check, `0` failed, `0` skipped).
  - `:tizenServer:test`: `UP-TO-DATE` (`16` XML suites in `tizenServer/build/test-results/test/`, `78` tests, `0` failures, `0` errors, `0` skipped).
  - Host `ffmpeg`: **NOT INSTALLED** (`where.exe ffmpeg` failed; `TIZEN_FFMPEG_PATH` unset -> Direct-Play-Only mode active).
  - `tizen-app/CloudStream TV.wgt` (`59,210 B`, `2026-12-19 23:30:53`) is **older** than `tizen-app/dist/app.js` (`200,974 B`, `2026-12-19 23:57:36`) and must be rebuilt in a non-sandboxed terminal (`TD-09`).
  - Admin-only `/api/v4/metrics` verification now includes runtime gateway reconnect counters plus FFmpeg stream activity/error counters.
- **Remaining Hardware & Integration Limitations:** Physical `20TV_BASIC2` (`T-KTS2UABC-2743.0`) verification (`.wgt` launch, multi-provider search, complete movie + episode playback, 60–90m soak, audio reopen fallback, subtitle rendering, restart + Resume, `1920x1080` & `1366x768` screenshots) has not yet been executed.

---

## 1. Milestone 0 Baseline Route & Endpoint Inventory (2026-12-15)

### Active v2 / Gateway / Admin Routes (Milestone 0 Snapshot)
| File | Route | Integration Type | Notes |
| :--- | :--- | :--- | :--- |
| `HealthAndStateRoutes.kt` | `GET /api/v2/health` | Real (DB + `ProviderManager`) | Returned version `3.1`, `dbMigrationVersion: 1`, `defaultProfileId: "default"`, and provider health. |
| `HealthAndStateRoutes.kt` | `GET /api/v2/profiles`, `POST /api/v2/profiles` | Real (SQLite) | Auto-creates default zero-login `"default"` profile. |
| `HealthAndStateRoutes.kt` | `POST /api/v2/history/progress` | Real (SQLite) | Upserts `watch_history` keyed by `(profile_id, canonical_id, item_key)`. |
| `HealthAndStateRoutes.kt` | `GET/POST/DELETE /api/v2/watchlist` | Real (SQLite) | Cross-provider watchlist. |
| `HealthAndStateRoutes.kt` | `POST /api/v2/telemetry/log` | Real (SQLite + `Redactor`) | Redacts URLs/tokens/auth headers before storing. |
| `DiscoveryAndPlaybackRoutes.kt` | `GET /api/v2/home` | Curated + Real (Jellyfin if configured) | Initially populated only by `OpenSourcesProvider` (Blender/Mux + Internet Archive). |
| `DiscoveryAndPlaybackRoutes.kt` | `GET /api/v2/search?q=` | Real (`ProviderManager`) | Queried enabled `MediaProvider`s (`OpenSources`, optional `Jellyfin`). |
| `DiscoveryAndPlaybackRoutes.kt` | `GET /api/v2/title/{id}` | Real (`ProviderManager`) | Returned metadata, episodes, `providers[]`, `inWatchlist`, `resumePositionMs`. |
| `DiscoveryAndPlaybackRoutes.kt` | `POST /api/v2/playback/resolve` | Real (`SourceRanker` + `CryptoService`) | Filters for `20TV_BASIC2`, creates encrypted `playback_sessions`, returns opaque `sessionToken`. |
| `DiscoveryAndPlaybackRoutes.kt` | `POST /api/v2/playback/close` | Real (SQLite) | Invalidates `playback_sessions` token. |
| `DiscoveryAndPlaybackRoutes.kt` | `GET /gateway/{token}/master`, `/hls/playlist`, `/hls/seg`, `/hls/key`, `/hls/map` | Real (`StreamGateway` + `HlsAnalyser` + `SsrfValidator`) | Progressive Range 206, HLS VOD rewriting, DNS/redirect SSRF blocking, `HttpRequestLifecycle` cancellation. |
| `DiscoveryAndPlaybackRoutes.kt` | `GET /api/v2/subtitles/{token}/{trackId}` | Real (`SubtitleNormalizer`) | Normalizes `.srt`/`.vtt`/`.ass` to JSON cues `[{ startMs, endMs, text }]`. |
| `DiscoveryAndPlaybackRoutes.kt` | `GET /api/v2/artwork/{artworkToken}` | Real (`ArtworkCache`) | Disk-cached artwork proxy. |
| `AdminRoutes.kt` | `GET /admin`, `GET /admin/logs`, `POST /admin/providers/jellyfin`, `POST /admin/providers/{id}/reset`, `POST /admin/providers/{id}/test` | Real (HTML + JSON) | Configures Jellyfin, resets/tests circuit breakers, inspects redacted telemetry logs. |

### Legacy v1 Routes (Still Present in `Server.kt`)
- `GET /api/proxy`, `GET /api/image`, `GET /api/links`: Disabled/410-gated (`LEGACY_ROUTE_REMOVED`).
- 5 `.jar` files in `tizen-server-data/plugins/` (`DailymotionProvider.jar`, `InternetArchiveProvider.jar`, `InvidiousProvider.jar`, `TwitchProvider.jar`, `YoutubeProvider.jar`) were isolated from `/api/v2/*` in Milestone 0 until wired in v4.1 via `TizenPluginManager` + `CloudStreamCompatProvider`.

---

## 2. Milestone 0 Frontend Screen Inventory (Baseline Snapshot)

| Screen / Component | File | Baseline Behaviour (2026-12-15) |
| :--- | :--- | :--- |
| App Shell & Sidebar | `App.tsx`, `Sidebar.tsx` | Left rail (`Home`, `Search`, `My List`, `Settings`) + Details + Player overlay. Missing `Movies`, `Series`, `Anime`, `Library` tabs. |
| Home | `HomeView.tsx` | Rendered Hero Spotlight + rails from `/api/v2/home`. Sparse demo feel with only `OpenSources`. |
| Search | `SearchView.tsx` | Simple `/api/v2/search?q=` without type filters, availability badges, or trailer/feature separation. |
| Details | `DetailsView.tsx` | Poster, title, year, plot, tags, `Play`/`Resume`, `My List`, episodes. Missing cast, trailers, source picker, similar titles. |
| Watchlist | `WatchlistView.tsx` | Grid of items from `/api/v2/watchlist`. |
| Settings | `SettingsView.tsx` | Companion server URL + Save & Test + `OpenSources`/`Jellyfin` status list. |
| Player | `PlayerOverlay.tsx`, `PlayerController.ts` | `AVPlayAdapter` (Tizen 5.5) + `HTML5Adapter`, 8-state FSM, DOM subtitle overlay, audio/subtitle pickers, seek/HUD, progress sync. |

---

## 3. Milestone 0 End-to-End Trace & Measured Baseline Metrics

### Trace 1: `GET /api/v2/search?q=Spider-Man`
1. `SearchView.tsx` -> `GET /api/v2/search?q=Spider-Man` -> `ProviderManager` -> `OpenSourcesProvider` -> `{"query":"Spider-Man","items":[]}` in **198 ms**.

### Trace 2: `GET /api/v2/search?q=Big%20Buck%20Bunny` -> Playback
1. `GET /api/v2/search?q=Big%20Buck%20Bunny` (**80 ms**) -> `opensources:bbb`.
2. `GET /api/v2/title/opensources:bbb` (**140 ms**) -> metadata + `providers[]`.
3. `POST /api/v2/playback/resolve` -> `SourceRanker` + `playback_sessions` -> `/gateway/{token}/master`.
4. `PlayerController` -> `HTML5Adapter` / `AVPlayAdapter` + `/api/v2/history/progress`.

### Baseline Bundle & API Latency Measurements
- **Frontend (`tizen-app/dist/`, prior to Track A):** `app.js` = `113,264 B` (`119,897 B` at v4.0 baseline), `styles.css` = `10,761 B`, `index.html` = `514 B`, `icon.png` = `8,334 B`, `config.xml` = `877 B`.
- **Packaged `.wgt` (`tizen-app/CloudStream TV.wgt`):** `41,327 B` (Milestone 0) -> `42,784 B` (v4.0 baseline).
- **Automated Baseline (prior to Track A edits):** `:tizenServer:test` = 14 suites / 57 tests; `tizen-app` = 4 suites / 20 tests.
- **API Latencies (localhost, Milestone 0):** `/api/v2/health` = `793 ms`, `/api/v2/home` = `163 ms`, `/api/v2/search?q=Big Buck Bunny` = `80 ms`, `/api/v2/title/opensources:bbb` = `140 ms`.

---

## 4. v4.1 Track A Architecture & Audited Codebase Delta (2026-12-19)

For full component-by-component status, see `docs/IMPLEMENTATION_STATUS.md` and `docs/TECHNICAL_DEBT.md`. Key v4.1 Track A architectural shifts verified on disk:

1. **Stream-First Architecture & Feature Flags (`config/FeatureFlags.kt`):**
   - Primary search & browse center on enabled content-source providers (`OpenSources`, `Jellyfin`, `CloudStreamCompatProvider`), with TMDB (`TmdbClient`) strictly serving metadata enrichment.
   - `enableCommercialOffers` (`TIZEN_FF_COMMERCIAL_OFFERS`) defaults to `false`; `enableCloudStreamHomeRails` defaults to `false` so slow video-clip `.jar` scrapers (`YouTube`, `Twitch`, `Dailymotion`, `Invidious`) do not stall `/api/v4/home`.
   - Track B integrations (`enablePlexAdapter`, `enableStremioAdapter`, `enableTraktSync`) are explicitly gated `false`.
2. **Resilient Provider Engine & Capability Contracts (`providers/MediaProvider.kt`, `ProviderManager.kt`, `JellyfinProvider.kt`, `OpenSourcesProvider.kt`):**
   - Capability interfaces: `ProviderDescriptor`, `CatalogProvider`, `PlaybackProvider`, `PersonalLibraryProvider`, `MetadataEnrichmentProvider`.
   - Fixed `TimeoutCancellationException` (subclass of `CancellationException`) propagation in `ProviderManager` and `OpenSourcesProvider` so a single provider timeout records a circuit failure and degrades gracefully instead of cancelling sibling `async` jobs.
   - Home category fetches are parallelized (`MAX_HOME_CATEGORIES_PER_PROVIDER = 3`, `2,500 ms` per-provider timeout, `2,500 ms` overall Home deadline).
   - `JellyfinProvider` implements `PersonalLibraryProvider` (`getLibraries()`, `syncLibraryItems()` with TMDB/IMDb extraction, authenticated `healthCheck()`, `20TV_BASIC2` `DeviceProfile`, `reportPlaybackProgress()`).
3. **Gateway Stability, `20TV_BASIC2` Level 4.1 Filtering & FFmpeg Piping (`Server.kt`, `StreamGateway.kt`, `CodecCompatibility.kt`, `SourceRanker.kt`, `FfmpegProcessor.kt`):**
   - Ktor Netty `responseWriteTimeoutSeconds = 0`, `requestReadTimeoutSeconds = 30`, `tcpKeepAlive = true`; OkHttp gateway client configured with `readTimeout = 60s`, `callTimeout = 0`, `ConnectionPool(16, 2m)`.
   - `StreamGateway` flushes every `256 KB`, swallows client-abort `ChannelWriteException` / `ClosedWriteChannelException` / broken-pipe cleanly (and `StatusPages` ignores post-commit client disconnects), and executes up to 2 verified `206 Content-Range` upstream reconnects on transient `SocketTimeoutException` / `EOFException`.
   - `CodecCompatibility` enforces H.264 `<= Level 41`, HEVC `<= Level 123` (4.1), `<= 1920x1080`, `<= 60fps`, `<= 20 Mbps`, blocking AV1, Dolby Vision, HDR10+, DTS, TrueHD, and non-feature assets (`TRAILER`/`CLIP`/`UNKNOWN`).
   - `FfmpegProcessor` provides injectable `FfmpegRunner`, bounded semaphore (max 2 concurrent processes), SSRF-checked upstream piping, and clean process termination; auto-disabled when host lacks `ffmpeg` binary (`where.exe ffmpeg` not found on current host), causing incompatible audio/containers to fail cleanly with HTTP `422` + `details`.
4. **Database Compatibility (`Migrations.kt`):**
   - SQLite schema preserved at `Migrations.LATEST_VERSION = 2` (12 tables, 9 indexes, `tizen-hub.db` `282,624` bytes) with encrypted credentials intact.
5. **Track A Completion & Verification Status (Pending Independent Gate 1 & Gate 2 Sign-Off):**
   - **Backend (A1/A2):** `TmdbClient.kt` (`MetadataEnrichmentProvider`, `enableCommercialOffers` guard), `ContentMatcher.kt` (60s TTL / stale-while-revalidate Home cache, batched history/metadata, pagination, deduplication, `browse()`, `getLibrary()`, `syncLibrary()`, `getTitleSources()`), `V4Routes.kt` (`/api/v4/browse`, `/library`, `/library/sync`, `/history/watched`, `/profiles/{id}/preferences`, explicit `providerId` resolve, `V4Error.details`), `HealthAndStateRoutes.kt` (Jellyfin progress sync), `AdminRoutes.kt` (tolerant TMDB JSON + `/admin/providers/jellyfin/sync`), and `CodecCompatibility.kt` (`HEVC_CODEC_LEVEL_REGEX`) are implemented on disk.
    - **Frontend (A3):** `App.tsx`, `styles.css`, `client.ts`, `BrowseView.tsx`, `LibraryView.tsx`, `SourcePickerModal.tsx`, `DetailsView.tsx`, `SettingsView.tsx`, `PlayerOverlay.tsx`, `Sidebar.tsx`, and `build.mjs` are implemented on disk (`dist/app.js` = `200,974 B`, `dist/styles.css` = `29,091 B`); `tizen-app/CloudStream TV.wgt` remains present at `59,210 B` but is currently stale relative to `dist/app.js` and must be rebuilt via `package-wgt.bat` / `tizen` CLI in a non-sandboxed terminal.
   - **Tests (On-Disk Inventory; Gate 1 / Gate 2 Re-Verification Pending):**
     - **Backend (`tizenServer/src/test/kotlin/**`):** **16 suites / 78 `@Test` methods** (`V4AcceptanceAndResilienceTest.kt` (`15`), `GatewayAndHardwareCompatibilityTest.kt` (`5`), `SourceRankerCodecTest.kt` (`5`), `OpenSourcesProviderTest.kt` (`3`), `CatalogAndV4RoutesTest.kt` (`4`), `PlaybackAndGatewayIntegrationTest.kt` (`6`), `SubtitleNormalizerTest.kt` (`6`), `HlsAnalyserTest.kt` (`5`), `AdversarialGatewayAndHlsTest.kt` (`3`), `AdversarialSecurityAndDbTest.kt` (`5`), `MigrationTest.kt` (`5`), `SsrfValidatorTest.kt` (`5`), `StateAndAdminRoutesTest.kt` (`3`), `CryptoAndRedactorTest.kt` (`3`), `CircuitBreakerTest.kt` (`3`), `JellyfinProviderTest.kt` (`2`)).
      - **Frontend (`tizen-app/tests/**`):** **6 suites / 29 `test(...)` cases** (`player-stack.test.ts` (`8`), `api-and-controller.test.ts` (`5`), `player-spatial-m69.test.ts` (`5`), `adversarial-player.test.ts` (`4`), `adversarial-gate2-regressions.test.ts` (`3`), `ui-e2e-views.test.ts` (`3`), plus the verified additional HUD/audio-fallback regression in the DOM harness).
    - **Pending Before Release:** Independent **Gate 1 & Gate 2 re-verification** across the final tree (`tizen-app/CloudStream TV.wgt` is currently stale relative to `dist/app.js` and requires rebuild in a non-sandboxed terminal) and physical `20TV_BASIC2` TV checklist sign-off below.

---

## 5. Physical Samsung TV (`20TV_BASIC2`) Manual Verification Checklist

**Target Device:** Samsung 2020 4-Series Smart TV (`20TV_BASIC2`)  
**Firmware:** `T-KTS2UABC-2743.0` | **OS:** Tizen OS 5.5 / Chromium M69 (`1920x1080` panel)  
**Preconditions:** PC running `:tizenServer` on LAN (`http://<LAN_IP>:8095`) and TV connected to the same LAN subnet with Developer Mode enabled.

### Phase A — Build, Server Startup & TV Sideloading
1. **Verify Backend Build & Start Server (on PC):**
   - Open PowerShell in `d:\d\NINAD\PROJECTS\tv-tpk\cloudstream-master\cloudstream-master`.
   - Set `$env:JAVA_HOME = "C:\Users\NINAD SUGANDHI\.jdks\ms-21.0.7"`.
   - Run `.\gradlew.bat :tizenServer:installDist --no-daemon` and `.\start-tizen-server.bat`.
   - Note the printed `LAN URL : http://<LAN_IP>:8095` and verify `http://localhost:8095/api/v4/health` returns HTTP `200` with `status: "ok"`.
   - Open `http://localhost:8095/admin` in a desktop browser, confirm TMDB is configured/healthy and optionally configure Jellyfin (`Server URL`, `API Key`, `Enabled`), then click **Save Jellyfin Config** and **Sync Jellyfin Library** (optionally verify connectivity via `POST /admin/providers/jellyfin/test`).
2. **Package & Install `.wgt` on Physical `20TV_BASIC2`:**
   - From a **non-sandboxed** Windows terminal (required because `tizen.bat` writes CLI logs to `C:\tizen-studio-data\cli\logs`), run `.\package-wgt.bat` and verify `tizen-app\CloudStream TV.wgt` is updated without Chromium M69 CSS/JS build errors.
   - On the TV: Open **Apps**, press `1-2-3-4-5` on the remote to verify Developer Mode is ON and Host PC IP matches `<LAN_IP>`.
   - On PC via Tizen `sdb`:
     - `C:\tizen-studio\tools\sdb.exe connect <TV_IP>:26101`
     - `C:\tizen-studio\tools\sdb.exe devices` (confirm `20TV_BASIC2` is `device`)
     - `C:\tizen-studio\tools\sdb.exe install "tizen-app\CloudStream TV.wgt"` (or `tizen install -n "CloudStream TV.wgt" -t <TV_DEVICE_NAME>`).
3. **Launch & Initial Connection:**
   - Launch **CloudStream TV** from the TV Apps launcher.
   - If the TV points to a stale URL, navigate to **Settings**, enter `http://<LAN_IP>:8095` using the on-screen IME, and select **Save & Test**.
   - **Pass Criteria:** Status pill turns green (`Connected`), Home loads in `< 3s` with Hero + populated rails (no empty rails, no `TimeoutCancellationException`).

### Phase B — Visual Safe Areas, Artwork & Spatial D-Pad / Back (`10009`) Navigation
1. **Safe Area & Typography Check (`1920x1080`):**
   - Stand ~2.5–3 meters from the TV. Verify the left sidebar rail, hero title/buttons, top header, and bottom-most row cards sit cleanly inside the TV screen without overscan clipping (~5% horizontal, ~6% vertical margin).
   - Verify 2:3 poster cards render crisply (~6 cards per row with sidebar collapsed) and any item missing artwork displays the styled monogram fallback (no broken image icon).
2. **Deterministic D-Pad Navigation (No Mouse/Keyboard):**
   - From **Home**, press **Left** -> focus enters Sidebar (rail expands smoothly showing labels).
   - Press **Down** through `Home`, `Movies`, `Series`, `Anime`, `Library`, `My List`, `Search`, `Settings` (verify `Live` is hidden when no `LIVE` provider is enabled).
   - Press **Right** from Sidebar -> focus returns cleanly to the main content area without jumping to the bottom of the page.
   - Open **Search**, select the input box, enter `"Big Buck Bunny"` using the TV IME, press **Enter** / **Search**, confirm single canonical result with source badge (no commercial rent/buy clutter, no trailer masquerading as Play).
   - Open a title in **Details**: verify `Play`/`Resume`, `Choose Source`, `+ My List`, `Mark Watched`, `Seasons & Episodes` (for series), `Trailers & Clips`, `Cast`, and `More Like This` are all reachable via D-pad.
3. **Navigation Stack & Back Key (`10009`) Test:**
   - From `Home` -> open Title A (`Details`) -> select a `More Like This` card -> opens Title B (`Details`).
   - Press TV Remote **Back (`Return` / keyCode `10009`)**:
     - First press returns from Title B to Title A (`Details`).
     - Second press returns from Title A to `Home`.
     - If in **Movies** / **Search** / **Settings**, pressing **Back** returns to `Home`; pressing **Back** on `Home` exits cleanly via `tizen.application.getCurrentApplication().exit()`.
   - Open **Choose Source** modal (`SourcePickerModal`): verify D-pad Up/Down/Left/Right stays trapped cleanly inside the modal (no focus leak to background page), and pressing **Back (`10009`)** closes the modal and returns focus to Details.

### Phase C — Live Playback Stability (`StreamGateway` & `20TV_BASIC2`)
1. **Progressive MP4 Sustained Playback (`Big Buck Bunny`):**
   - From `DetailsView`, press **Play** (or **Choose Source** -> `Direct MP4 1080p`).
   - Verify `#av-player` opens fullscreen, HUD shows title/source/timeline and auto-hides after ~5 seconds of no remote input.
   - Let playback run continuously for **at least 60–90 seconds** (past the historical 5–30s drop window).
   - **Pass Criteria:** Zero freezes, zero `ChannelWriteException` / `SocketTimeoutException` stream drops in `:tizenServer` logs, smooth 1080p playback.
2. **Seek & Remote Media Keys:**
   - Press **Enter / OK** or **Up/Down/Left/Right** -> HUD wakes immediately.
   - Press `-15s` / `+15s` buttons AND hardware remote **Rewind (`412`)** / **Fast-Forward (`417`)** / **PlayPause (`10252`)** keys.
   - **Pass Criteria:** Timeline updates accurately, stream resumes smoothly after Range `206` seeks without decoder lockup.
3. **Adaptive HLS Playback (`Blender HLS Showcase` or Jellyfin HLS):**
   - Play `hls-mux` Episode 1 (Adaptive HLS `.m3u8`).
   - Verify playback starts cleanly, `Next Ep` button appears in HUD, and pressing `Next Ep` transitions cleanly to Episode 2 without crashing `AVPlay`.
4. **Incompatible Stream Rejection (Negative Test):**
   - Attempt playback of a source exceeding `20TV_BASIC2` limits (e.g., 2160p/4K, AV1, Level 5.1, or DTS audio when FFmpeg is unavailable).
   - **Pass Criteria:** Player displays the **Playback Could Not Start** recovery modal with clear human-readable explanation and functional **Retry**, **Choose Another Source**, and **Back to Details** buttons (no spinner hang or raw stack trace).

### Phase D — Audio Language Switching & Subtitle Controls
1. **Audio Track Selection (Multi-Audio Jellyfin / MKV / HLS Title):**
   - Play a multi-audio title (e.g., English + Spanish/Japanese AAC/AC3 tracks via Jellyfin).
   - Open HUD -> select **Audio** (`#btn-audio`) -> verify `#player-drawer` opens and D-pad focus stays inside the drawer.
   - Verify incompatible tracks (e.g., DTS if any) show **Unsupported** and are disabled; select an alternate supported audio language.
   - **Pass Criteria:**
     - If `AVPlay` `setSelectTrack("AUDIO", index)` succeeds on `20TV_BASIC2`, audio switches cleanly to the selected language and drawer badge updates to **Active**.
     - If the Tizen 5.5 driver throws on mid-stream `setSelectTrack` for that container, verify the app does **not** falsely mark the new track active and instead surfaces the clear toast (*"Audio track switch unavailable mid-stream; active track unchanged."*).
   - Press **Back (`10009`)** -> closes `#player-drawer` without exiting playback.
2. **Subtitle Selection, Rendering, Delay & Appearance:**
   - Open **Subs** (`#btn-subs`) drawer -> select **English (`VTT`/`SRT`)**.
   - **Pass Criteria:** Subtitles render legibly in `#subtitle-overlay` at the bottom safe area (no clipping, HTML entities unescaped cleanly via `textContent`).
   - Test `-250ms`, `+250ms`, and `Reset` delay buttons -> verify toast/label updates and cue timing shifts accordingly.
   - Test `Small` / `Medium` / `Large` font size and `Bg: none` / `Bg: translucent` / `Bg: solid` background toggles in the player `#btn-subs` drawer (`SettingsView` uses `None` / `Translucent` / `Solid`) -> verify immediate visual change on `#subtitle-overlay`.
   - Select **Off** -> `#subtitle-overlay` clears immediately.
   - Open **Settings** -> set Preferred Subtitle Language, Font Size, Color, Background, Default Delay, and click **Save Preferences** -> relaunch a title and confirm preferences persist.

### Phase E — Watch Progress Persistence, Resume & App Lifecycle
1. **Progress & Resume:**
   - Play a movie past 30 seconds (e.g., `01:30`), press **Back (`10009`)** to exit player (wait for close), verify **Details** button changes from `Play` to `Resume`, and **Home** shows the item in **Continue Watching** with an accurate progress bar.
   - Select **Resume** -> playback restarts near `01:30`.
   - Verify **Mark Watched / Mark Unwatched** in Details toggles watched state cleanly (and updates Jellyfin when mapped).
2. **TV App Hide / Show Lifecycle:**
   - During active playback, press Samsung **Smart Hub / Home** button to background the app, wait 5 seconds, then re-open **CloudStream TV**.
   - **Pass Criteria:** `LifecycleManager` suspends/restores `AVPlay` cleanly without leaving the hardware decoder locked or requiring a TV reboot.
