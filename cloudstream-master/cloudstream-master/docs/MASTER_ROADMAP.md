# Universal Entertainment Hub — Master Product & Engineering Roadmap

**Document Status:** Active Baseline (v4.1 Track A + Track B Milestones 5–10)  
**Target Primary Hardware:** Samsung 2020 4-Series Smart TV (`20TV_BASIC2`, Firmware `T-KTS2UABC-2743.0`, Tizen OS 5.5 / Chromium M69)  
**Hardware Envelope:** Max `1920x1080 @ 60fps`, `20 Mbps`, H.264 / HEVC `Level 4.1`, SDR/standard HDR10 (no AV1, no Dolby Vision, no DTS / TrueHD)  
**Architecture Baseline:** Modular monolith (`:tizenServer` Kotlin + Ktor `3.5.0` / Netty on port `8095`, SQLite `tizen-hub.db` schema v2, `tizen-app/` Preact `10.24.3` + TypeScript transpiled for Chrome `69` -> `.wgt`)

---

## Scope Management Rules (Binding)

1. **Stabilize Track A (R1–R4) First:** Complete, integrate, and verify all Track A v4.1 stabilization and core Milestone 3/4 deliverables before beginning Track B Milestones 5–10.
2. **Preserve Existing Functionality & DB Compatibility:** Keep `Migrations.LATEST_VERSION = 2` and all existing `/api/v2/*`, `/api/v4/*`, `/gateway/*`, and `/admin/*` contracts backward-compatible. Never destroy or reset `tizen-server-data/tizen-hub.db` or encrypted TMDB/Jellyfin credentials stored via `CryptoService` (`master.key`).
3. **No Unrequested Infrastructure:** Remain a single-node Kotlin/Ktor modular monolith + SQLite + Tizen Preact `.wgt`. Do not introduce Redis, PostgreSQL, Kubernetes, or microservices unless a measured operational requirement in Track B justifies it.
4. **Feature-Flag Gating:** All incomplete, experimental, or Track B capabilities MUST remain gated behind `FeatureFlags` (`tizenServer/.../config/FeatureFlags.kt`):
   - `enableCommercialOffers` (`TIZEN_FF_COMMERCIAL_OFFERS`, default `false`) — keeps TMDB `watch/providers` commercial rent/buy/subscription clutter hidden in the v4.1 primary journey.
   - `enableCloudStreamPlugins` (`TIZEN_FF_CLOUDSTREAM_PLUGINS`, default `true`) — enables vetted `.jar`/`.cs3` `CLOUDSTREAM_COMPAT` adapters in `ProviderManager`.
   - `enableCloudStreamHomeRails` (`TIZEN_FF_CLOUDSTREAM_HOME_RAILS`, default `false`) — prevents slow video-clip scrapers (`YouTube`, `Twitch`, `Dailymotion`, `Invidious`) from stalling `/api/v4/home`.
   - `enableFfmpegRemux` (`TIZEN_FF_FFMPEG_REMUX`, default `true`, auto-disabled at runtime when `ffmpeg` is missing).
   - `enableFfmpegAudioTranscode` (`TIZEN_FF_FFMPEG_AUDIO_TRANSCODE`, default `true`, auto-disabled at runtime when `ffmpeg` is missing).
   - `enablePlexAdapter` (`TIZEN_FF_PLEX`, default `false`) — Track B Milestone 7 gate.
   - `enableStremioAdapter` (`TIZEN_FF_STREMIO`, default `false`) — Track B Milestone 7 gate.
   - `enableTraktSync` (`TIZEN_FF_TRAKT`, default `false`) — Track B Milestone 6 gate.
   - `enableLiveTv` (`TIZEN_FF_LIVE_TV`, default `false`) — enables generic, operator-configured authorized M3U `LiveTvProvider` (`livetv-m3u`, `SsrfValidator` enforced).
5. **Truthful Completion Discipline:** Never claim the overall Universal Entertainment Hub product is complete solely because a build succeeds or Track A sprint tests pass. Every milestone requires its own automated tests, manual verification, and explicit acceptance criteria sign-off.

---

## Dependency Overview

```text
Track A (v4.1 R1–R4: Stream-First Search, Resilient Home/M4 Engine, Smooth 20TV_BASIC2 Gateway, M3 UI & Player)
   │
   ▼
[Technical Debt Closure & Milestone Advancement Gate]
   ├── Gate A: Immediate Security Containment (TD-03 Admin/CORS/Auth + TD-01/TD-02 Plugin SHA-256 Allowlist)
   ├── Gate B: Media Pipeline & Packaging Readiness (TD-04 FFmpeg, TD-05 Audio Fallback, TD-06 Provenance, TD-07 Subtitles, TD-09 .wgt)
   │
   ▼
Milestone 5: Complete Entertainment Catalogue & Series Experience (closes TD-10)
   │
   ▼
Milestone 6: User Profiles, Watch History & Personalization (depends on Track A + M5 metadata)
   │
   ▼
Milestone 7-A: Plugin Execution Security (closes TD-01, TD-02 via PluginWorker isolation)
   │   [GATED: M7-B blocked until M7-A isolation acceptance tests pass]
   ▼
Milestone 7-B: Provider Ecosystem Expansion (Plex, Stremio, Live, Admin custom providers)
   │
   ▼
Milestone 8: Administration, Observability & Operational Management (closes TD-03 full pairing/CSRF)
   │
   ▼
Milestone 9: Production Release & Reliability Engineering (verifies TD-08 benchmarks, TD-09, TD-11, TD-12 & 10-item Physical TV Sign-Off)
   │
   ▼
Milestone 10: Cross-Platform Expansion (optional PostgreSQL triggered only by TD-08 observed lock contention)
```

---

## Track A — Current Development Cycle (v4.1 R1–R4)

### 1. Objective
Stabilize and complete the end-to-end stream-first Universal Entertainment Hub across `:tizenServer`, `tizen-app/`, and `tizen-server-data/plugins/` for the Samsung 2020 4-Series TV (`20TV_BASIC2`, Tizen 5.5 / Chromium M69), resolving the `/api/v4/home` >10,000 ms timeout, eliminating `/gateway/[token]/master` 5–30s stream drops, enforcing `20TV_BASIC2` codec/level constraints, completing core Milestone 4 provider contracts & Jellyfin sync, and delivering the Milestone 3 TV browsing and in-app playback experience without commercial offer clutter.

### 2. Required Implementation Tasks
- **R1 — v4.1 Stream-First Search & Metadata Enrichment:**
  - Query enabled `CatalogProvider`s concurrently (`ProviderManager.searchWithStatus`), forwarding pagination (`page`) and excluding trailers/teasers/clips from feature-film primary results.
  - Enrich provider hits with TMDB metadata (`TmdbClient` implementing `MetadataEnrichmentProvider`) within bounded enrichment timeouts; deduplicate cross-provider matches (`tmdbId`, `imdbId`, normalized title/year/type) into one canonical card with aggregated `sources` and `providerBadges`.
  - Gate off commercial offers (`enableCommercialOffers = false`) so `offers` is empty, `GET /api/v4/titles/{id}/offers` returns `[]` without querying `watch/providers`, and no `OPEN_SERVICE` commercial clutter appears.
  - Honor explicit `(providerId, mediaId)` from Source Picker in `POST /api/v4/playback/resolve`.
  - Add `/api/v4/browse`, `/api/v4/library`, `/api/v4/library/sync`, `/api/v4/history/watched`, and `/api/v4/profiles/{id}/preferences`.
- **R2 — Home Performance, Capability Interfaces & Personal Library (SPEC Milestone 4 Core):**
  - Fix the `TimeoutCancellationException` (a subclass of `CancellationException`) rethrow bug in `ProviderManager` and `OpenSourcesProvider` so a single slow provider records a failure and degrades gracefully instead of cancelling sibling `async` providers.
  - Parallelize per-provider Home category fetches (capped at 3 categories, 2,500 ms per-provider timeout, 2,500 ms overall Home deadline) and add Home caching (60s TTL for provider rails with fresh SQLite `Continue Watching` overlay) and partial-result warnings (`partialResults`, `providerWarnings`).
  - Gate clip/live `.jar` platforms (`YouTube`, `Twitch`, `Dailymotion`, `Invidious`) off Home rails via `enableCloudStreamHomeRails = false` and scope `TizenPluginManager` to `ServerConfig.dataDir`.
  - Refactor `MediaProvider.kt` around `ProviderDescriptor`, `CatalogProvider`, `PlaybackProvider`, `PersonalLibraryProvider`, and `MetadataEnrichmentProvider`.
  - Complete `JellyfinProvider` end-to-end: authenticated `healthCheck()`, `getLibraries()`, `syncLibraryItems()` with TMDB/IMDb mapping, `20TV_BASIC2` `DeviceProfile` in `PlaybackInfo`, and bidirectional `reportPlaybackProgress()`.
  - Harden `OpenSourcesProvider` (10-minute IA metadata TTL cache, `assetType` classification, `width`/`height`/`fps`/`bitrateBps` parsing) and fix `/admin/providers/tmdb` JSON parsing.
- **R3 — Smooth Stream Gateway & `20TV_BASIC2` Hardware Compatibility:**
  - Configure Ktor Netty `responseWriteTimeoutSeconds = 0`, `requestReadTimeoutSeconds = 30`, `tcpKeepAlive = true`, and OkHttp `readTimeout(60s)`, `callTimeout(0)`, `ConnectionPool(16, 2m)`.
  - Flush `StreamGateway` every 256 KB, treat `ChannelWriteException` / `ClosedWriteChannelException` / broken-pipe errors as clean client disconnects (without triggering `StatusPages` 500 on committed responses), and implement bounded (up to 2) verified `206 Content-Range` reconnects on transient upstream `SocketTimeoutException` / `EOFException`.
  - Enforce `20TV_BASIC2` limits in `CodecCompatibility` and `HlsAnalyser`: `1920x1080`, `<= 60 fps`, `<= 20 Mbps`, H.264 `<= Level 41`, HEVC `<= Level 123` (4.1), no AV1 / Dolby Vision / HDR10+ / DTS / TrueHD, and truthful link hint parsing in `CloudStreamCompatProvider`.
  - Implement `FfmpegProcessor` with injectable `FfmpegRunner`, bounded semaphore (max 2 processes), SSRF-checked upstream piping (`pipe:0` -> `pipe:1` fragmented MP4), immediate `destroyForcibly()` on disconnect, and HTTP `422` structured `details` rejection when FFmpeg is absent or codecs are unplayable.
- **R4 — Flagship UI, Player Controls, Subtitles & Spatial Navigation (SPEC Milestone 3):**
  - Apply SPEC design tokens (`#08090D`, `#12151C`, `#1B202A`, `#F5F6F8`, `#A2A8B3`, `#3D7EFF`), 2:3 poster cards (`MediaCard.tsx`), TV safe areas (~5% horizontal, ~6% vertical at `1920x1080` scaling to `1366x768`), and Chromium M69 CSS/JS build checks (`build.mjs`).
  - Expand `Sidebar.tsx` (`Home`, `Movies`, `Series`, `Anime`, `Library`, `My List`, `Search`, conditional `Live`, `Settings`) and implement `BrowseView`, `LibraryView`, `SourcePickerModal`, enhanced `DetailsView`, `SearchView`, `SettingsView`, `PlayerOverlay` (audio, subtitles + delay + appearance, source switching, error recovery), `SubtitleManager` styling, and `App.tsx` multi-entry navigation history stack + TV back (`10009`) handling.

### 3. Dependencies on Previous Milestones
- Depends on **Milestone 0 (Baseline Audit & Stabilization)** and **v4.0 schema v2 foundations** (`Migrations.kt`, `CryptoService`, `SsrfValidator`, `HlsAnalyser`, `SubtitleNormalizer`, `AVPlayAdapter`, `PlayerController`).

### 4. Expected Deliverables
- Updated `:tizenServer` modules (`config/`, `providers/`, `catalog/`, `db/`, `playback/`, `routes/`, `Server.kt`, `TizenPluginManager.kt`).
- Updated `tizen-app/` components, player modules, `styles.css`, `build.mjs`, and built `CloudStream TV.wgt`.
- Updated backend unit/integration/fault tests (`tizenServer/src/test/**`) and frontend Chromium M69 UI/E2E tests (`tizen-app/tests/**`).
- Engineering & roadmap docs in `docs/` (`MASTER_ROADMAP.md`, `IMPLEMENTATION_STATUS.md`, `TECHNICAL_DEBT.md`, `PROVIDER_INTEGRATION_MATRIX.md`, `implementation-audit-v4.md`).

### 5. Automated Test Requirements
- `.\gradlew.bat :tizenServer:test --no-daemon` (JDK 21):
  - `Home` timeout resilience (`TimeoutCancellationException` isolation, parallel categories, partial warnings, <2.5s cold / warm cache).
  - Unified search & TMDB enrichment deduplication, trailer exclusion, `enableCommercialOffers = false` enforcement.
  - Capability interface dispatch, Jellyfin library sync & progress sync, OpenSources IA caching & offline degradation.
  - `20TV_BASIC2` H.264/HEVC Level 4.1 filtering, `CloudStreamCompatProvider` hint parsing, `FfmpegProcessor` mocked `FfmpegRunner` remux/audio-transcode/abort/missing-binary `422` tests.
  - Gateway sustained `206` streaming, client disconnect handling, and verified `Content-Range` reconnect fault tests.
- `npm --prefix tizen-app run typecheck`, `npm --prefix tizen-app test`, `npm --prefix tizen-app run build`:
  - Chromium M69 JS/CSS compatibility gates (`no ?.`, `no ??`, `no inset:`, `no aspect-ratio:`, `no flex+gap`).
  - UI/E2E harness coverage for Home (no empty rails), Browse, Library, Search, Details, Source Picker, Settings, Player drawers/subtitles/audio fallback, D-pad spatial navigation, and Back (`10009`) stack at `1920x1080` and `1366x768`.
- `package-wgt.bat` succeeds cleanly.

### 6. Manual Verification Steps
- Start `:tizenServer` on LAN (`start-tizen-server.bat`), verify `/api/v4/health`, `/api/v4/home` latency, and `/admin` TMDB/Jellyfin configuration.
- Deploy `tizen-app/CloudStream TV.wgt` to the Samsung `20TV_BASIC2` TV (Tizen 5.5) and execute the full hardware checklist in `docs/implementation-audit-v4.md` §5 (layout safe areas, D-pad & `10009` back stack, >60s sustained playback, audio track switch, subtitle track/delay/style, resume across exit).

### 7. Explicit Acceptance Criteria
- `GET /api/v4/home` completes well under 10,000 ms (target <= 2,500 ms cold, <= 800 ms warm) even when one or more providers time out or fail.
- Zero commercial rent/buy/subscription offers or "Open Official Service" links appear in Search, Details, or Playback.
- `GET /gateway/[token]/master` streams progressive MP4/HLS smoothly without 5–30s `ChannelWriteException` or `SocketTimeoutException` drops.
- Unplayable streams (4K, AV1, Dolby Vision, Level > 4.1, DTS when FFmpeg absent) are filtered or rejected with a clear user-facing HTTP `422` explanation.
- All primary TV views and in-app player controls operate cleanly via physical remote D-pad and `10009` Back key without focus traps or broken artwork.

### 8. Known Limitations
- `ffmpeg` (`Gyan.FFmpeg` 9.1) is now verified on the Windows host (`FfmpegRealBinaryTest` 2/2 pass, `GatewayAndHardwareCompatibilityTest` 6/6 pass), while chunked `200 OK` FFmpeg responses remain non-byte-range seekable (using `?startMs=` restart-seek) and live `20TV_BASIC2` FFmpeg playback soak remains pending (`TD-04`).
- `AVPlay` on Tizen 5.5 does not guarantee seamless mid-stream audio track switching across all containers; `PlayerController.ts` implements a reopen fallback that preserves position/subtitles and retries the requested track, verified in the `34/34` DOM harness (`tests/run-tests.mjs`), while physical-TV validation remains pending (`TD-05`).
- `PluginWorkerClient` is now wired into `TizenPluginManager` for out-of-process `verifyPlugin`/`probePlugin` in a cleared-env `-Xmx128m` child JVM (`PluginWorkerAndAdaptersTest` 6/6 pass), while `MainAPI` runtime execution for the 5 curated SHA-256 allowlisted JARs still runs in-process via `CloudStreamCompatProvider` / `URLClassLoader` until full `Milestone 7-A` runtime execution isolation lands (`TD-01`, `TD-02`).
- Automated backend tests (**22 suites, 150 tests, 0 failures, 0 errors, 0 skipped**, incl. `Gate2AdversarialChallengesTest` 3/3 alongside `LiveTvProviderTest` 5/5, `PluginWorkerAndAdaptersTest` 6/6, `PluginAllowlistTest` 1/1, plus `:tizenServer:installDist` Exit `0`) and frontend checks (`tsc --noEmit` Exit `0`, `node build.mjs` emitting `dist/app.js` `252,132 B` for Chromium M69, `34/34` tests in `tests/run-tests.mjs` incl. `adversarial-gate2-regressions.test.ts` and `SearchView.tsx`/`DetailsView.tsx` fixes, and static M69 scan with `0` `?.`/`??`/`inset:`/`aspect-ratio:`/flex `gap`) all pass (`TD-12`), and `tizen-app/CloudStream TV.wgt` has been rebuilt and signed (`70,760 B`, `2026-12-22 20:49:14`, SHA-256 `6E9C7C0FB4E8B8881B65ABD0619A45E869B8524B46448768D8493447E2D93CEE`). Physical `20TV_BASIC2` verification remains pending because `sdb devices` returned `0` attached devices (`TD-09`, `TD-11`).

---

## Technical Debt Closure & Milestone Advancement Gate

> **Mandatory Sequencing Rule:** No Track B feature work (starting with Milestone 5) or provider ecosystem expansion may begin until the **Immediate Security Gate** and **Media Pipeline & Packaging Gate** items below are satisfied or explicitly verified, per [TECHNICAL_DEBT.md](file:///d:/d/NINAD/PROJECTS/tv-tpk/cloudstream-master/cloudstream-master/docs/TECHNICAL_DEBT.md).

### Gate A — Immediate Security Gate (Blocks Track B & Provider Expansion)
1. **TD-03 Admin & API Containment:**
   - Restrict zero-login mode strictly to an explicitly configured local development flag; never expose unrestricted `/admin/*` endpoints on a network-facing server without an administrator secret/session.
   - Require administrator authentication for provider installation, repository updates, configuration changes, and library synchronization.
   - Replace `CORS anyHost()` with configured trusted origins, and document local dev vs production LAN access.
   - *(Full 6-digit TV pairing and approval UX remain in Milestone 8; CSRF protection for session-backed admin browser form actions plus persistent device-token enforcement/admin-managed rebinding are now partially in place across `/api/v4/*` and current legacy `/api/v2/*` profile/history/watchlist routes.)*
2. **TD-01 & TD-02 In-Process Plugin Containment:**
   - Disable arbitrary user-supplied `.jar`/`.cs3` installation while plugins execute in-process.
   - Restrict loading to the 5 curated, explicitly allowlisted plugin JARs pinned by verified SHA-256 hashes (see [PROVIDER_INTEGRATION_MATRIX.md](file:///d:/d/NINAD/PROJECTS/tv-tpk/cloudstream-master/cloudstream-master/docs/PROVIDER_INTEGRATION_MATRIX.md)).
   - Disable repository auto-installation of unreviewed plugins and document that in-process allowlisted execution is not a security sandbox.

### Gate B — Media Pipeline, Subtitle & Packaging Gate (Before M5 Feature Expansion)
1. **TD-04 FFmpeg Operational Readiness:**
   - Install a suitable FFmpeg build on the Windows host running `:tizenServer` and configure `TIZEN_FFMPEG_PATH`, enabling container remuxing, audio-only transcoding (DTS/TrueHD -> AAC), and bounded worker concurrency (keep full video transcoding disabled initially).
   - Keep **Direct-Play-Only Mode** as the clean fallback when FFmpeg is absent (truthfully rejecting unsupported streams).
   - Document explicitly that a chunked `200 OK` FFmpeg response is **not** a seekable `206` byte-range response; define and test the `?startMs=` source-restart/position-seek mechanism, MKV/TS remuxing, client-disconnect cancellation, and zero orphaned `ffmpeg` processes.
2. **TD-05 AVPlay Audio-Track Switching Fallback:**
   - Implement and test the full fallback sequence: attempt native `setSelectTrack` -> if unsupported, preserve current position & active subtitles -> stop and reopen the same authorized playback session -> re-prepare -> select requested audio track -> `seekTo(savedPosition)` -> resume playback + restore subtitles -> if reopening fails, preserve existing audio and show a clear error. Never mark a track active in UI before player confirmation.
3. **TD-06 Stream Metadata Confidence Provenance:**
   - Formalize provenance (`PROVIDER_DECLARED`, `MANIFEST_VERIFIED`, `MEDIA_PROBED`, `HEURISTIC_INFERRED`, `UNKNOWN`), inspect HLS manifests/optional `ffprobe` when available, keep unknown metadata explicitly `UNKNOWN`, and add tests proving missing metadata cannot be presented as guaranteed compatible.
4. **TD-07 Subtitle Support Matrix:**
   - Document explicit support: `SRT` & `WebVTT` (supported), `ASS/SSA` (plain-text cue subset), embedded AVPlay text subtitles (callback-dependent), and `PGS`/`VobSub` bitmap subtitles (**explicitly unsupported**). Add tests for malformed input, Unicode, cue timing, delay, track switches, and lifecycle.
5. **TD-09 & TD-11 Packaging & M69 Physical Verification:**
   - Document non-sandboxed terminal `.wgt` packaging in the developer runbook, rebuild stale `CloudStream TV.wgt` from current `dist/`, and verify Chromium M69 layout and remote-control ergonomics on physical `20TV_BASIC2`.

### Gate C — Downstream Milestone Advancement Gates
- **Before M5:** Gates A & B closed; M5 resolves `TD-10` (lazy 4+ season loading) with zero commercial availability UI.
- **Before M7-B:** `M7-A` (`PluginWorker` process isolation, IPC, limits, secret/DB isolation, manifest/sidecar verification) must pass all isolation acceptance tests.
- **Before M8 Completion:** Full admin vs TV auth separation, 6-digit QR/PIN pairing, CSRF, secret redaction, backup snapshot export, restore preflight planning, and restore/apply safeguards verified (`TD-03` full closure).
- **Before M9 Release:** `TD-08` SQLite measured concurrency benchmarks, `TD-09` signed `.wgt` release pipeline, `TD-12` 3-level frontend verification, and the **10-Item Final Validation Checklist** below must pass.
- **Before M10 PostgreSQL Migration:** Triggered only if `TD-08` benchmarks observe `SQLITE_BUSY` contention or latency target violations.

### Final Release & Physical TV Validation Checklist (Measured Baseline — 2026-12-22)
- [x] Backend final regression: `:tizenServer:test` (**22 suites, 150 tests, 0 failures, 0 errors, 0 skipped**, incl. `Gate2AdversarialChallengesTest` 3/3) and `:tizenServer:installDist` (Exit `0`) executed and passed
- [x] Frontend typecheck (`tsc --noEmit`), all tests (**34/34 passed**), Chromium M69 production build (`dist/app.js` `252,132 B`, `0` M69 violations), and signed `tizen-app/CloudStream TV.wgt` (`70,760 B`, `2026-12-22 20:49:14`, SHA-256 `6E9C7C0FB4E8B8881B65ABD0619A45E869B8524B46448768D8493447E2D93CEE`) executed and passed
- [ ] Final WGT installed and launched on the physical Samsung `20TV_BASIC2` *(pending: `sdb devices` returned `0` attached devices)*
- [ ] Home screen populated with real provider content, not just curated demo assets *(pending physical TV check)*
- [ ] Search verified against multiple enabled content-source providers *(pending physical TV check)*
- [ ] One complete movie and one series episode played through the actual provider-to-player pipeline *(pending physical TV check)*
- [ ] 60–90 minute sustained playback, seeking and recovery verified *(pending physical TV check)*
- [ ] Audio switching fallback and subtitle rendering tested on the physical TV *(pending physical TV check)*
- [ ] Watch progress persisted and Resume verified after restarting the application *(pending physical TV check)*
- [ ] Before/after screenshots reviewed at `1920x1080` and `1366x768` *(pending physical TV check)*

---

## Track B — Remaining Product Development (Milestones 5–10)

### Milestone 5: Complete Entertainment Catalogue & Series Experience

#### 1. Objective
Elevate discovery, canonical identity, and serialized viewing beyond single-shot stream matching into a complete catalogue experience with full-season TMDB/library episode trees (closing `TD-10`), collection/franchise grouping, and rich browse facets, while keeping TMDB strictly as metadata enrichment (zero commercial availability offers).

#### 2. Required Implementation Tasks
- **Full Series & Season Hierarchy (`TD-10` Closure):**
  - Extend `TmdbClient` and `ContentMatcher` from eager 3-season fetching (`TmdbClient.kt:381`) to on-demand per-season endpoint loading (`GET /api/v4/titles/{canonicalId}/seasons/{seasonNumber}`) with SQLite/in-memory caching, episode stills, air dates, and merged provider-item mappings per episode (`SxxExx`). Persist and reuse episode-level provider mappings in existing title metadata so TMDB-backed season/detail responses can keep provider linkage after a provider stops returning live episode lists.
  - Add next-up episode calculation. Backend now exposes `nextUpEpisode` in `GET /api/v4/titles/{canonicalId}` with targeted lazy season fetches when needed; remaining work is the dedicated `DetailsView` banner and `Continue Watching` subtitle/UI wiring (e.g. `S01E03`).
- **Canonical Identity & Multi-Source Merging:**
  - Expand `ContentMatcher` matching rules to normalize multi-language aliases, `original_title`, TVDB/AniList IDs (stored in `media_items.metadata_json`), and `provider_item_map` confidence scoring without merging distinct movies and series that share a title.
  - Persist `media_assets` metadata records (verified codec/resolution/duration/assetType with `TD-06` provenance) so `GET /api/v4/titles/{canonicalId}/sources` reports rich specs even before playback resolution.
- **Discovery Rails, Genres, Collections & People:**
  - Add curated/genre-filtered browse endpoints (`sort=popularity|year|rating`, multi-genre, language, and collection/franchise groupings) backed by `CatalogProvider`s + `media_items` cache.
  - Add `People` search tab (`tmdb:person:{id}` filmography view) and `Collections / Franchises` drill-down from `DetailsView`.

#### 3. Dependencies on Previous Milestones
- **Track A + Immediate Security & Media Gates:** Requires Gates A & B closed, plus working `ContentMatcher`, `TmdbClient` enrichment, `ProviderManager` capability dispatch, `DetailsView` season tabs, and `BrowseView`.

#### 4. Expected Deliverables
- Lazy season/episode API endpoint (`GET /api/v4/titles/{canonicalId}/seasons/{seasonNumber}`) and person/collection DTOs.
- Extended `ContentMatcher` alias/external-ID deduplication engine and `media_assets` persistence updater.
- Updated `BrowseView`, `SearchView` (`People` filter), and `DetailsView` (lazy season fetching, franchise row, next-up badge).

#### 5. Automated Test Requirements
- Backend tests verifying 4+ season series lazy loading, episode-level `SxxExx` matching across Jellyfin and TMDB, and non-collision of same-title movie vs series.
- Backend tests verifying `media_assets` expiry/refresh and confirming zero commercial rent/buy/subscription offers are surfaced in M5 endpoints.
- Frontend tests verifying season tab switching triggers lazy fetch and `People` search results render cleanly.

#### 6. Manual Verification Steps
- Open a 5+ season series in `DetailsView`, switch across Seasons 1–5 via D-pad, verify episode plots/durations/watched states load without lag.
- Search a title sharing a name between a movie and a series (e.g., *Fargo* or *Dune*) and confirm two distinct canonical cards appear with accurate metadata.

#### 7. Explicit Acceptance Criteria
- Series with >= 4 seasons load initial details within `<= 1.5s` (warm) and fetch arbitrary seasons on demand cleanly (`TD-10` closed).
- Movie vs Series vs Anime identity collisions are eliminated across all enabled providers.
- Search -> Details -> Authorized Sources -> Play remains the sole user journey with zero commercial rent/buy/subscription clutter.

#### 8. Known Limitations
- TMDB free-tier rate limits require aggressive local caching of season/person responses; offline mode only serves previously cached `media_items`.

---

### Milestone 6: User Profiles, Watch History & Personalization

#### 1. Objective
Transform the single default `"Family"` profile into a complete multi-profile personal entertainment system with kids/parental restrictions, cross-provider watch state synchronization, deterministic recommendations, privacy controls, and opt-in Trakt scrobbling (`enableTraktSync`).

#### 2. Required Implementation Tasks
- **Multi-Profile & Kids / Parental Controls:**
   - Add Profile Switcher screen / modal on startup or Settings (`GET/POST/DELETE /api/v2/profiles`, `PUT /api/v4/profiles/{id}/preferences`). Current backend auth boundaries already restrict consumer-authenticated legacy `/api/v2/profiles`, `/api/v2/history/progress`, and `/api/v2/watchlist` access to the default or bound profile unless admin auth is present; Milestone 6 still needs the user-facing profile-switching UX and broader profile-management flows.
  - Enforce `is_kids` and optional certification/rating ceiling (`G`, `PG`, `TV-Y`, `TV-PG`) across `/api/v4/home`, `/api/v4/browse`, `/api/v4/search`, and `DetailsView` using `media_items.certification`, plus optional 4-digit parental PIN stored hashed in DB (`schema_migrations` v3 additive migration).
- **Watch History & Deterministic Recommendations v1:**
  - Add `Recently Watched`, `Watch Again` (completed titles), and explainable `Because You Watched <Title>` / `More <Genre>` home rails computed from `watch_history` + `watchlist` + `media_items` genres.
  - Enforce monotonic progress conflict resolution (`updated_at` guard) and profile-scoped `watch_history` / `watchlist` isolation.
- **Privacy & Data Lifecycle:**
  - Add per-profile "Clear Watch History", "Clear Search History", "Delete Profile" (excluding `"default"`), and telemetry opt-out toggle in `SettingsView`.
- **Optional Trakt Sync (`enableTraktSync = false` default):**
  - Implement OAuth2 device-code pairing for Trakt in Admin/Settings when `enableTraktSync = true`, storing encrypted OAuth tokens in `provider_registry` and syncing watched/progress state asynchronously without blocking playback.

#### 3. Dependencies on Previous Milestones
- **Track A (R2, R4):** Requires `profiles` preference persistence, `watch_history`/`watchlist` repositories, and `SettingsView`.
- **Milestone 5:** Requires `media_items.certification`, genre metadata, and episode-level `SxxExx` mapping for accurate scrobbling and kids filtering.

#### 4. Expected Deliverables
- Additive SQLite migration v3 (parental PIN hash / profile rating limit / Trakt sync state table) preserving v1/v2 data.
- Profile Switcher UI (`ProfilePickerView.tsx`) and Kids-safe filtering middleware in `ContentMatcher`.
- Deterministic Recommendation builder (`RecommendationEngine.kt`) powering `Because You Watched` and `Watch Again` rails.
- Feature-flagged `TraktSyncAdapter.kt` gated by `enableTraktSync`.

#### 5. Automated Test Requirements
- Multi-profile isolation tests proving Profile A's `watch_history`, `watchlist`, and `Continue Watching` never leak to Profile B.
- Kids-mode filter tests verifying mature/unrated items are excluded from Home, Browse, and Search when `isKids = true`.
- Recommendation engine tests verifying empty-history fallback (editorial rails only) and deterministic genre/because-you-watched rail generation.
- Mocked Trakt OAuth device-code + scrobble retry/rate-limit tests with `enableTraktSync = true` and `false`.

#### 6. Manual Verification Steps
- Create a second profile (`Kids`) in Settings, switch profiles, watch a title on `Family`, switch back to `Kids`, and verify `Continue Watching` and `My List` are completely separate and mature titles are filtered out.
- Trigger `Clear Watch History` and verify `Continue Watching` disappears immediately from Home.

#### 7. Explicit Acceptance Criteria
- Zero cross-profile leakage of watch history, watchlist, or preferences.
- Kids profile enforces rating restrictions across every discovery endpoint.
- Trakt sync remains dormant when `enableTraktSync = false` and never blocks UI or playback when enabled and offline.

#### 8. Known Limitations
- Recommendations are deterministic (genre/history/TMDB-similar); collaborative ML embeddings are explicitly out of scope per SPEC v4.0 §8.2.
- Offline TV devices queue Trakt scrobbles locally only while `:tizenServer` is reachable on LAN.

---

### Milestone 7-A: Plugin Execution Security (`TD-01`, `TD-02`)

#### 1. Objective
Eliminate the critical in-process plugin execution risk (`TD-01`, `TD-02`) by isolating third-party `.jar`/`.cs3` CloudStream compatibility plugins inside a dedicated, resource-bounded `PluginWorker` process before any provider ecosystem expansion (`Milestone 7-B`) is permitted.

#### 2. Required Implementation Tasks
- **Out-of-Process `PluginWorker` Sandbox (Replaces In-Process `URLClassLoader`):**
  - Launch `.jar`/`.cs3` plugins inside a dedicated child JVM process (`PluginWorker`) running under an unprivileged OS user (never Java `SecurityManager`, which is permanently removed in JDK 24+), communicating over authenticated local loopback IPC.
  - Enforce JVM/OS memory caps (`-Xmx`), CPU and per-call execution timeouts, watchdog kill/restart on hang, zero access to `tizen-hub.db`, `master.key`, or `provider_registry` secrets, and outbound HTTP proxied through `SsrfValidator`.
  - **Current Verified State (2026-12-22):** `PluginWorkerClient` (`worker/PluginWorkerClient.kt` + `worker/PluginWorkerMain.kt`) is now wired into `TizenPluginManager` with `WorkerConfig` (`TIZEN_FF_PLUGIN_WORKER` default `true`, `-Xmx128m`, `5,000ms` timeout, `fallbackInProcessOnWorkerFailure`), stderr discard/drain, cleared child environment, `verifyPlugin`/`probePlugin` out-of-process checks, watchdog restart, and JVM shutdown hook (`PluginWorkerAndAdaptersTest` 6/6 pass). However, `MainAPI` runtime execution for the 5 curated SHA-256 allowlisted JARs still runs in-process via `CloudStreamCompatProvider`, and arbitrary `/admin/plugins/install` & `/admin/repos` remain gated (`403`) until full `MainAPI` runtime execution isolation and manifest enforcement are completed.
- **Manifest/Sidecar Verification & Plugin Approval:**
  - Require valid `manifest.json` or signed sidecar metadata + SHA-256 verification before loading, and enforce explicit admin review state (`REVIEW_REQUIRED` -> approved/enabled).

#### 3. Dependencies on Previous Milestones
- **Immediate Security Gate + Milestone 6:** Requires Gate A containment active and stable provider contracts.

#### 4. Expected Deliverables
- `:pluginWorker` Gradle subproject/module + authenticated IPC bridge inside `:tizenServer`.
- Admin UI workflows for plugin review/approval, SHA-256 verification, and disable/uninstall cleanup.

#### 5. Automated Test Requirements
- Process-isolation security tests proving a crashing, infinite-looping, or filesystem/DB-probing `.jar` plugin inside `PluginWorker` is killed/restarted without crashing `:tizenServer` or reading `tizen-hub.db`/`master.key`.
- Manifest/SHA-256 mismatch rejection tests.

#### 6. Manual Verification Steps
- Install a test `.jar` plugin in Admin, trigger an intentional timeout or exception, verify `:tizenServer` remains responsive and `PluginWorker` restarts cleanly.

#### 7. Explicit Acceptance Criteria
- Zero third-party `.jar`/`.cs3` code executes inside the main Ktor server JVM process (`TD-01` & `TD-02` closed).
- `Milestone 7-B` remains strictly gated off until all `Milestone 7-A` isolation tests pass.

#### 8. Known Limitations
- Windows vs Linux OS-level cgroup/seccomp sandboxing differs; `PluginWorker` enforces JVM heap limits, zero-secret environment, and process watchdog across both, while OS user/network namespaces apply on Linux hosts.

---

### Milestone 7-B: Provider Ecosystem Expansion

> **Gate Prerequisite:** Blocked until `Milestone 7-A` passes all process-isolation acceptance tests.

#### 1. Objective
Expand the provider ecosystem safely by shipping curated providers by default while allowing advanced users to add compatible reviewed providers through Admin, alongside `Plex` (`enablePlexAdapter`), `Stremio` (`enableStremioAdapter`), and authorized `LIVE` adapters.

#### 2. Required Implementation Tasks
- **Curated Default + Advanced Admin Provider Management:**
  - Ship curated, reviewed providers enabled by default; allow advanced users to add, test, enable/disable, and remove compatible providers through authenticated Admin workflows (`PluginWorker`-isolated for `.jar`/`.cs3`).
- **Plex Personal Library Adapter (`enablePlexAdapter = false` default):**
  - Implement `PlexProvider : PersonalLibraryProvider` supporting Plex PIN/token auth (encrypted in `provider_registry`), `getLibraries()`, `syncLibraryItems()`, TMDB/IMDb GUID mapping, `20TV_BASIC2` codec/resolution profile negotiation, and timeline progress sync.
- **Stremio Addon Protocol Adapter (`enableStremioAdapter = false` default):**
  - Implement `StremioAddonProvider` supporting reviewed `manifest.json` URLs (`catalog`, `meta`, `stream`), strict `SsrfValidator` enforcement on addon endpoints and returned stream URLs, explicit admin enablement per addon, and `CodecCompatibility` filtering of returned streams.
- **Authorized Live TV Adapter (`LIVE` capability):**
  - Support reviewed IPTV/M3U or authorized live-stream providers implementing `ProviderCapability.LIVE`, dynamically activating the conditional `Live` tab in `Sidebar.tsx`.
  - **Current Verified State (2026-12-22):** Generic, operator-configured authorized M3U `LiveTvProvider` (`livetv-m3u`) is now wired into `FeatureFlags` (`enableLiveTv` / `TIZEN_FF_LIVE_TV`, default `false`), `ServerConfig` (`liveTvPlaylistUrl`, `liveTvPlaylistName`), `ProviderManager`, `ProviderRuntimeBridge`, `V2Dtos`, and `AdminRoutes` (`POST /admin/providers/livetv` + HTML configuration form + toggle seeding) with `SsrfValidator` enforced on playlist and parsed stream URLs (`LiveTvProviderTest` 5/5 pass). `PlexProvider`, `StremioAddonProvider`, and arbitrary admin-installed plugins remain gated behind full `M7-A` closure.

#### 3. Dependencies on Previous Milestones
- **Milestone 7-A + Milestone 6:** Requires passing `PluginWorker` isolation (`M7-A`) and multi-profile history mapping (`M6`) for Plex timeline sync.

#### 4. Expected Deliverables
- `PlexProvider.kt` (gated by `enablePlexAdapter`) and `StremioAddonProvider.kt` (gated by `enableStremioAdapter`).
- Admin UI workflows for Stremio addon manifest validation, Plex PIN pairing, and advanced user provider management.

#### 5. Automated Test Requirements
- `PlexProvider` mocked API tests covering PIN pairing, library sync, GUID->TMDB mapping, playback resolution, and timeline sync.
- `StremioAddonProvider` tests covering manifest parsing, SSRF blocking of private-IP stream URLs, and `20TV_BASIC2` filtering.

#### 6. Manual Verification Steps
- Enable `TIZEN_FF_PLEX=true`, pair a LAN Plex server, sync libraries, and play a 1080p H.264 movie on `20TV_BASIC2`.
- Verify `Live` tab remains hidden in `Sidebar` when no `LIVE` provider is enabled, and appears automatically when a reviewed `LIVE` provider is enabled.

#### 7. Explicit Acceptance Criteria
- `Plex` and `Stremio` remain safely gated off by default and pass SSRF + `20TV_BASIC2` filtering when enabled.
- Every provider result carries explicit provenance (`TD-06`), capability tags, and review status.

#### 8. Known Limitations
- Stremio addons that return torrent infoHashes without HTTP/HLS endpoints cannot play directly without an external authorized HTTP stream resolver.

---

### Milestone 8: Administration, Observability & Operational Management

#### 1. Objective
Harden security boundaries between consumer TVs and server administration, provide structured observability and diagnostics, and deliver safe database backup/restore and retention management.

#### 2. Required Implementation Tasks
- **Admin Authentication & Consumer Device Pairing (SPEC §9.1):**
  - Implement 6-digit TV device pairing (`POST /api/v4/auth/pair/start`, `approve`, `poll`, `revoke`) with short expiry, brute-force rate limiting, and hashed bearer device tokens (`device_tokens` table in schema v4).
  - Current verified state: backend-only feature-gated pairing primitives now exist using compatibility-safe file persistence instead of a schema bump, and targeted tests cover start/approve/poll/revoke plus invalid-code rate limiting. Remaining work is the fuller Admin UI pairing workflow, route-family completion, and any later schema consolidation if still needed.
  - Protect `/admin/*` behind an explicit admin session/cookie + CSRF token (or LAN admin secret configured on first boot), ensuring consumer TV device tokens cannot access `/admin/*` routes.
- **Structured Observability (`requestId` + `playbackSessionId`):**
  - Propagate `requestId` across all Ktor logs, `V4Meta`, and `telemetry_logs`, and attach `playbackSessionId` to gateway/FFmpeg/AVPlay error events.
  - Current verified state: one request-scoped ID is now emitted consistently across server request logs, `X-Request-Id`, and `V4Meta.requestId`; `playbackSessionId` now also propagates through `PlaybackResolveResponse`, gateway/subtitle `X-Playback-Session-Id` headers, telemetry ingestion/echo, admin log JSON, and gateway warning/debug logs. Richer telemetry/request correlation beyond that still remains open.
  - Capture provider latency histograms, circuit breaker state transitions, gateway buffer/reconnect counts, and FFmpeg process metrics in an Admin Observability view (`/admin` + `/api/v4/metrics` admin-only).
  - Current verified state: admin-only `/api/v4/metrics` now reports current provider health/failure summaries, active playback-session count, telemetry counts, artwork-cache size stats, enabled feature flags, runtime gateway reconnect counts, and FFmpeg stream activity/error counters. Time-series/latency histograms and richer buffer-level observability still remain open.
- **Backup, Restore & Cache Operations:**
  - Implement `POST /admin/backup` (SQLite online `VACUUM INTO` snapshot + redacted provider config export, **excluding raw secrets by default** or encrypted with user-supplied passphrase) and `POST /admin/restore/verify` (dry-run schema & integrity check in a temp DB).
  - Add Admin cache controls (`artwork-cache` size/eviction stats, Home/TMDB cache clear) and automated `telemetry_logs` / `playback_sessions` pruning controls.
  - Current verified state: admin-only artwork-cache stats/clear plus expired `telemetry_logs` / `playback_sessions` pruning endpoints now exist and are test-covered; backup/restore and broader cache-control coverage still remain.

#### 3. Dependencies on Previous Milestones
- **Track A (R2, R3):** Uses `Server.kt`, `AdminRoutes.kt`, `Redactor.kt`, `CryptoService.kt`, and `DatabaseManager.kt`.
- **Milestone 7:** Incorporates `PluginWorker` health and restart metrics into the Admin dashboard.

#### 4. Expected Deliverables
- Schema v4 migration (`devices`, `device_tokens`, `pairing_requests`) + pairing & admin auth middleware.
- Upgraded Admin Web UI (`/admin`) with auth login, pairing approvals, live provider/worker diagnostics, cache controls, and backup/restore triggers.
- Structured JSON logging & correlation IDs across `:tizenServer` and `tizen-app` telemetry.

#### 5. Automated Test Requirements
- Auth & privilege-escalation tests proving unauthenticated requests and TV device tokens receive `401`/`403` on `/admin/*`, and pairing rate limits block brute-force guessing.
- Redaction audit tests verifying no `Authorization`, `X-Emby-Token`, `TMDB_READ_TOKEN`, `master.key`, or raw upstream stream URLs appear in logs, `/admin/logs`, or backup exports.
- Backup & clean-environment restore integration test verifying schema v1->v4 migration integrity and zero data loss.

#### 6. Manual Verification Steps
- Open `/admin` from a browser, sign in, approve a TV 6-digit pairing code shown on `20TV_BASIC2`, verify playback works, then revoke the device token in Admin and verify TV API calls return `401` and prompt re-pairing.
- Download a backup archive from `/admin`, inspect its JSON/SQLite contents to confirm secrets are excluded/encrypted, and run Restore Verify.

#### 7. Explicit Acceptance Criteria
- Strict separation between TV consumer tokens and Admin sessions passes security review.
- Backup and clean-environment restore verification succeeds end-to-end without leaking secrets.
- Every playback failure correlates cleanly from TV UI -> `requestId` / `playbackSessionId` -> redacted Admin diagnostics.

#### 8. Known Limitations
- Default zero-login local LAN mode must remain toggleable (`TIZEN_REQUIRE_PAIRING=true/false`) so single-household setups on trusted home LANs are not unexpectedly locked out during upgrade.

---

### Milestone 9: Production Release & Reliability Engineering

#### 1. Objective
Prepare the Universal Entertainment Hub for repeatable, supportable production releases with signed `.wgt` packaging, sustained fault/soak testing, hardware memory/FPS profiling on `20TV_BASIC2`, and user-facing legal/privacy documentation.

#### 2. Required Implementation Tasks
- **Sustained Soak, Fault-Injection & Load Verification:**
  - Run multi-hour gateway streaming soak tests (progressive 1080p MP4, multi-variant HLS, Range seeks, mid-stream upstream drops, rapid TV pause/resume/exit cycles) verifying zero memory/file-descriptor leaks and zero orphaned `ffmpeg` processes.
  - Benchmark cold/warm Home, Search, Details, and Playback Resolve latencies against SPEC §10.3 budgets (`Home <= 800ms` warm / `<= 2.5s` cold, `Search <= 1.5s`, `Details <= 1.5s`).
- **Tizen Hardware Profiling & Memory Hygiene:**
  - Profile Chromium M69 JS heap, DOM node count, and `ArtworkCache` memory usage on `20TV_BASIC2` during long catalog scrolling and back-to-back episode binge playback; enforce image dimension bounds and off-screen resource release.
- **Signed Release Pipeline & Rollback Runbook:**
  - Configure Samsung Tizen author/distributor certificate signing in `package-wgt.bat` / release scripts, reproducible `:tizenServer` distribution archives (`installDist` + versioned `CHANGELOG`), and documented DB/server rollback procedures.
- **Compliance, Attribution & Privacy Surfaces:**
  - Add complete About / Licenses / TMDB Attribution / Privacy & Content-Source Policy screen inside `SettingsView` and repository `PRIVACY.md` / `THIRD_PARTY_LICENSES.md`.

#### 3. Dependencies on Previous Milestones
- **Milestones 5–8:** Requires all core catalogue, multi-profile, `PluginWorker`, auth, backup, and observability features to be complete.

#### 4. Expected Deliverables
- Automated soak & performance benchmark test suite + CI release script producing signed `.wgt` and `:tizenServer` release bundle.
- `20TV_BASIC2` physical TV sign-off report (latencies, heap profile, 2-hour playback soak log).
- Release runbook, rollback guide, `PRIVACY.md`, and `THIRD_PARTY_LICENSES.md`.

#### 5. Automated Test Requirements
- Full regression suite (`:tizenServer:test` **22 suites / 150 tests+** + `tizen-app` **34+ tests** + M69 AST/CSS validator) passing with zero skipped tests (`TD-11`, `TD-12`).
- Measured SQLite concurrency benchmark (`TD-08`) testing concurrent watch-history writes, telemetry writes, library-sync batches, lock-wait duration, transaction duration, and API latency under load.
- Automated latency benchmark assertions against SPEC §10.3 budgets on local fixture server.
- Soak test verifying 100 consecutive playback open/seek/close cycles leave `0` open playback sessions, `0` zombie `ffmpeg` processes, and bounded heap growth (`TD-04`).

#### 6. Manual Verification Steps
- Execute the **10-Item Final Release & Physical TV Validation Checklist** above on physical `20TV_BASIC2` via `sdb install` (`TD-09`, `TD-11`, `TD-12`).
- Stream a 60–90 minute 1080p title and a multi-episode HLS series with audio switching fallback (`TD-05`), subtitles (`TD-07`), app background/foreground (`Home` -> relaunch), and Wi-Fi toggle recovery.
- Verify rollback by downgrading `.wgt` and testing DB backup restore.

#### 7. Explicit Acceptance Criteria
- 100% of SPEC §12 mandatory acceptance tests pass.
- Zero critical/high security or memory-leak findings.
- Signed `.wgt`, server bundle, checksums, and verified rollback instructions are attached to the release tag.

#### 8. Known Limitations
- Tizen TV distributor certificates bind to specific TV DUIDs unless published through Samsung Seller Office; sideloaded releases require updating the distributor profile per target TV DUID.

---

### Milestone 10: Cross-Platform Expansion

#### 1. Objective
Extend the client ecosystem beyond Samsung Tizen 5.5 TVs to additional TV and desktop/mobile surfaces (modern Tizen 6+/7+ TVs, web/desktop PWA, Android TV / Google TV, and optional PostgreSQL server mode) while reusing `:tizenServer`'s canonical `/api/v4/*` and `/gateway/*` backend.

#### 2. Required Implementation Tasks
- **Capability-Negotiated Device Profiles:**
  - Generalize `CodecCompatibility` and `PlaybackContext` from `20TV_BASIC2`-only defaults to versioned device capability profiles (e.g., `20TV_BASIC2_1080P`, `TIZEN_4K_HDR`, `DESKTOP_WEB_MODERN`, `ANDROID_TV_4K`) sent by each client on `/api/v4/playback/resolve`.
- **Standalone Web / Desktop Companion Client:**
  - Package `tizen-app/` (with responsive mouse/keyboard + gamepad support and MediaSession API) as an installable desktop/browser client served cleanly by `:tizenServer` or standalone build.
- **Additional Living-Room Clients (Android TV / Newer Tizen / LG webOS):**
  - Evaluate shared Kotlin Multiplatform / Web-wrapper or native ExoPlayer client targeting `/api/v4/*` while reusing `PlaybackSession`, `SubtitleNormalizer`, and `StreamGateway`.
- **Optional PostgreSQL Backend Portability (Measured Scale Trigger — `TD-08`):**
  - Verify `Migrations.kt` SQL portability against PostgreSQL (per SPEC v4.0 §5) behind a JDBC dialect layer. Triggered only when `TD-08` M9 benchmarks observe `SQLITE_BUSY` lock contention or failure to meet p95 latency targets (not an assumed user count).

#### 3. Dependencies on Previous Milestones
- **Milestone 9:** Requires stable, production-verified `/api/v4/*` contracts, auth/pairing, and release pipelines.

#### 4. Expected Deliverables
- Versioned `DeviceProfileRegistry` on `:tizenServer` supporting heterogeneous TV/desktop clients.
- Desktop/Web client build target and at least one additional living-room client target sharing `/api/v4/*`.
- Optional PostgreSQL JDBC migration & connection-pool configuration (opt-in; SQLite remains default).

#### 5. Automated Test Requirements
- Contract tests verifying `PlaybackResolveRequest` with distinct device profiles (`20TV_BASIC2` 1080p vs `TIZEN_4K_HDR` 2160p HEVC/AV1) ranks streams accurately per client without regressing `20TV_BASIC2` safety.
- Multi-client concurrent streaming gateway tests and PostgreSQL migration parity tests (when PG test container/fixture is enabled).

#### 6. Manual Verification Steps
- Connect both `20TV_BASIC2` (1080p target) and a modern 4K browser/TV client simultaneously to `:tizenServer` and verify each receives device-appropriate streams and isolated progress/resume state.

#### 7. Explicit Acceptance Criteria
- `20TV_BASIC2` regression suite remains 100% green while a second client profile receives higher-tier capabilities safely.
- SQLite remains zero-config default for single-node households; PostgreSQL parity is verified if enabled.

#### 8. Known Limitations
- DRM-protected commercial streams (Widevine L1 / PlayReady) on cross-platform clients remain out of scope unless official partner SDKs and licensing agreements are obtained per platform.
