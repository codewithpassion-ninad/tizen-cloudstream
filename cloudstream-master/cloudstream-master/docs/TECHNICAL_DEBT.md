# Technical Debt Register & Reconciliation

> **Last Reconciled:** 2026-12-22
> **Target Hardware:** Samsung 2020 4-Series `20TV_BASIC2` (`T-KTS2UABC-2743.0`, Tizen 5.5, Chromium M69, 1080p @ 60fps, <=20 Mbps, no DTS/AV1)
> **Scope Rule:** This register is the single source of truth for all 12 identified technical debts (**TD-01** through **TD-12**). No dependent milestone in [MASTER_ROADMAP.md](file:///d:/d/NINAD/PROJECTS/tv-tpk/cloudstream-master/cloudstream-master/docs/MASTER_ROADMAP.md) may begin until its gating debts are resolved or explicitly deferred under the rules below.

---

## 1. Standardized Status Classifications

| Status | Meaning |
| :--- | :--- |
| `OPEN_BLOCKER` | Active security or correctness blocker; blocks Track B expansion or dependent milestones until contained/resolved. |
| `OPEN_HIGH` | High-priority architectural, media-pipeline, or playback gap; must be resolved in its assigned gate before release. |
| `OPEN_MEDIUM` | Moderate operational, metadata, or packaging gap; tracked with concrete tests and runbook steps. |
| `PARTIALLY_MITIGATED` | Core guards or subset implementation verified in tests, but full scope or physical `20TV_BASIC2` verification remains open. |
| `IMPLEMENTED_UNVERIFIED` | Code exists on disk, but runtime/integration or physical-device verification has not yet been completed. |
| `IMPLEMENTED_VERIFIED` | Implemented and verified via automated tests and/or physical-device validation against measurable acceptance criteria. |
| `DEFERRED_ACCEPTED` | Explicitly deferred with documented reason, compensating mitigation, target milestone, reconsideration trigger, and acceptance criterion. |

---

## 2. Summary Matrix (TD-01 through TD-12)

| ID | Title | Severity | Status | Disposition | Gating / Target Milestone |
| :--- | :--- | :--- | :--- | :--- | :--- |
| **TD-01** | In-process CloudStream `.jar`/`.cs3` execution vs `PluginWorker` | Critical | `PARTIALLY_MITIGATED` | Arbitrary install/repo flows disabled (`403`) + curated SHA-256 allowlist + `PluginWorkerClient` verification/probing wired in `TizenPluginManager` (`PluginWorkerAndAdaptersTest` 6/6); `MainAPI` runtime execution remains curated in-process until full `M7-A` runtime isolation | Immediate Security Gate -> `M7-A` (blocks `M7-B` arbitrary plugins) |
| **TD-02** | Missing `manifest.json` in installed plugin `.jar` archives | High | `PARTIALLY_MITIGATED` | Immediate SHA-256 allowlist + out-of-process `verifyPlugin`/`probePlugin` in `PluginWorkerClient` (`verifyManifest` still rejects missing `manifest.json`); full manifest/sidecar enforcement for arbitrary plugins in `M7-A` | Immediate Security Gate -> `M7-A` |
| **TD-03** | Unauthenticated `/admin/*`, `/api/v4/*`, and `CORS anyHost()` | Critical | `PARTIALLY_MITIGATED` | Admin secret/local-dev bypass + trusted-origin CORS + admin-gated sync/config + verified backup snapshot export + verified dry-run restore inspection -> Full pairing/CSRF/backup-restore in `M8` | Immediate Security Gate (blocks Track B expansion) -> `M8` |
| **TD-04** | FFmpeg binary & chunked seek limitations | High | `PARTIALLY_MITIGATED` | Host FFmpeg verified (`FfmpegRealBinaryTest` 2/2 pass, `GatewayAndHardwareCompatibilityTest` 6/6 pass) + `?startMs=` restart-seek & cancellation tested; chunked `200 OK` seek limits & physical `20TV_BASIC2` soak remain open | Pre-M5 / Media Pipeline Gate -> `M9` soak |
| **TD-05** | AVPlay mid-stream audio-track switching fallback | High | `PARTIALLY_MITIGATED` | Reopen fallback sequence (`reopenForAudioTrackSwitch`) implemented and verified in `tests/run-tests.mjs` (`34/34` pass); physical `20TV_BASIC2` validation pending (`sdb devices`: `0`) | Pre-M5 / Physical TV Check |
| **TD-06** | Heuristic-based CloudStream codec & metadata detection | Medium | `PARTIALLY_MITIGATED` | Explicit metadata-confidence enum/API propagation and `MANIFEST_VERIFIED` promotion for validated HLS playback sources implemented; broader manifest enrichment and FFprobe/media-probed coverage still pending | Pre-M5 / Media Pipeline Gate |
| **TD-07** | Subtitle format matrix & embedded callback limits | Medium | `PARTIALLY_MITIGATED` | Explicit backend rejection for bitmap subtitle hints plus parser edge tests implemented (`SubtitleNormalizerTest` 11/11); frontend DOM tests (`34/34`) pass; physical `20TV_BASIC2` verification remains open | Pre-M5 / Media Pipeline Gate |
| **TD-08** | SQLite single-lock write serialization & contention | Medium | `DEFERRED_ACCEPTED` | Keep SQLite WAL default (`SQLiteConcurrencyBenchmarkTest` 1/1 pass); add broader `M9` load soak and PostgreSQL scale trigger (`M10`) | `M9` (benchmark) / `M10` (PG portability) |
| **TD-09** | Tizen CLI `.wgt` packaging requires non-sandboxed terminal & rebuild | Medium | `IMPLEMENTED_VERIFIED` | Rebuilt & signed `tizen-app/CloudStream TV.wgt` (`70,760 B`, `2026-12-22 20:49:14`, SHA-256 `6E9C7C0FB4E8B8881B65ABD0619A45E869B8524B46448768D8493447E2D93CEE`) via `package-wgt.bat`; physical `sdb install` pending (`sdb devices`: `0`) | Closed (packaging) / `M9` release |
| **TD-10** | Eager 3-season TMDB TV-details limit (`TmdbClient.kt:381`) | Medium | `PARTIALLY_MITIGATED` | Backend lazy season endpoint + `nextUpEpisode` + `DetailsView.tsx` lazy `Season 1..N` UI/UX implemented (`CatalogAndV4RoutesTest` 27/27, `34/34` frontend); full M5 multi-provider episode/offline caching open | `M5` |
| **TD-11** | Chromium M69 JS/CSS compatibility restrictions | Medium | `PARTIALLY_MITIGATED` | M69 Babel/CSS build guards & static scan pass (`0` `?.`, `??`, `inset:`, `aspect-ratio:`, flex `gap`; `34/34` tests pass); physical `20TV_BASIC2` layout/D-pad check pending (`sdb devices`: `0`) | Ongoing (`M5`–`M9` physical TV checks) |
| **TD-12** | Custom DOM harness instead of Playwright/Puppeteer/jsdom | Low | `DEFERRED_ACCEPTED` | Formalize 3-level frontend verification (`34/34` DOM harness + M69 build check + physical TV) | `M9` |

---

## 3. Detailed Technical Debt Records

### TD-01 — In-Process CloudStream `.jar`/`.cs3` Execution vs Out-of-Process `PluginWorker`
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** Critical
- **Code Evidence (Updated 2026-12-22):** `PluginWorkerClient` (`worker/PluginWorkerClient.kt` + `worker/PluginWorkerMain.kt`) is now wired into `TizenPluginManager.kt` via `WorkerConfig` (`TIZEN_FF_PLUGIN_WORKER` default `true`, `-Xmx128m` heap cap, `5,000ms` timeout, `fallbackInProcessOnWorkerFailure`, stderr discard/drain, cleared child environment, watchdog kill/restart, and JVM shutdown hook). Before loading any curated JAR, `TizenPluginManager` executes out-of-process `verifyPlugin` (and `probePlugin` support in `PluginWorkerMain`). However, `MainAPI` runtime execution for the 5 curated SHA-256 allowlisted JARs (`providersForPluginsDir`) still runs in-process via `CloudStreamCompatProvider` / `URLClassLoader`. `AdminRoutes.kt` continues returning `403` for `POST /admin/plugins/install` (`PLUGIN_INSTALL_DISABLED`) and `POST /admin/repos` (`PLUGIN_REPOSITORIES_DISABLED`), and `TizenPluginManager.kt` rejects non-allowlisted archives.
- **Verified Evidence (2026-12-22):** `PluginWorkerAndAdaptersTest` (`6/6` pass) and `PluginAllowlistTest` (`1/1` pass) verify cleared worker environment (no server secrets), out-of-process `verifyPlugin` / `probePlugin` execution, fail-closed rejection when configured, watchdog restart after failure, and clean `shutdownWorker()`.
- **Risk:** While curated JAR verification/probing now runs out-of-process, `MainAPI` runtime execution for the 5 curated allowlisted JARs still executes inside the `:tizenServer` JVM with access to process memory and local resources.
- **Immediate Security Gate Containment (Before Track B):**
  1. Disable arbitrary user-supplied `.jar`/`.cs3` URL installation while `MainAPI` plugins execute in-process (`403 PLUGIN_INSTALL_DISABLED`).
  2. Restrict loading strictly to the 5 curated, explicitly allowlisted plugin JARs verified by SHA-256 hash and out-of-process `PluginWorkerClient` pre-check.
  3. Disable repository auto-installation of unreviewed plugins (`403 PLUGIN_REPOSITORIES_DISABLED`).
  4. Document clearly in Admin UI and docs that in-process allowlisted `MainAPI` execution is **not** a full runtime sandbox.
- **Target Resolution (`M7-A`):** Move `MainAPI` runtime execution itself (search/details/link extraction) into the out-of-process `PluginWorker` JVM running under an unprivileged OS user (never `SecurityManager`, which is permanently disabled in JDK 24+), with authenticated IPC, memory/CPU/execution-time limits, secret/DB isolation, and manifest enforcement. `M7-B` arbitrary plugin onboarding remains strictly blocked until full `M7-A` runtime isolation tests pass.

### TD-02 — Missing `manifest.json` in Installed Plugin Archives
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** High
- **Code Evidence (Updated 2026-12-22):** None of the 5 curated `.jar` files in `tizen-server-data/plugins/` contain `manifest.json`. `PluginWorkerMain` action `"verifyManifest"` continues returning `MISSING_MANIFEST_JSON` when `manifest.json` is absent (`PluginWorkerAndAdaptersTest`), while `TizenPluginManager` runs out-of-process `"verifyPlugin"` (SHA-256 pinning + ZIP integrity) and enforces `APPROVED_PLUGIN_HASHES` before loading curated archives via `findPluginClassName`.
- **Immediate Security Gate Containment:**
  - Pin and verify the exact SHA-256 hashes of the 5 curated plugin JARs (recorded in [PROVIDER_INTEGRATION_MATRIX.md](file:///d:/d/NINAD/PROJECTS/tv-tpk/cloudstream-master/cloudstream-master/docs/PROVIDER_INTEGRATION_MATRIX.md)). Reject any unapproved or hash-mismatched archive.
- **Target Resolution (`M7-A`):** Require valid `manifest.json` or signed sidecar metadata (plugin ID, version, author, entry class, declared capabilities, SHA-256) before `PluginWorker` executes any arbitrary/admin-uploaded plugin.

### TD-03 — Unauthenticated `/admin/*`, `/api/v4/*`, and Open `CORS anyHost()`
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** Critical
- **Code Evidence:** `Server.kt` no longer installs `anyHost()` CORS and now only enables CORS for configured `TIZEN_TRUSTED_ORIGINS`. `AdminRoutes.kt` requires admin auth for `/admin`, `/admin/logs`, provider config/test/reset/toggle, repo/install flows, and now supports browser login/logout with an encrypted `HttpOnly` admin session cookie. `AdminAccess.kt` now issues a per-session CSRF token inside the encrypted admin session payload and `AdminRoutes.kt` requires that CSRF token for session-backed HTML/form admin mutations while preserving existing header-auth/JSON admin API compatibility. `V4Routes.kt` requires admin auth for `POST /api/v4/library/sync` without also requiring consumer auth, and consumer-gated v4 routes now accept admin auth, enforce device-token profile binding when present, and reject non-default `profileId` access from unbound plain consumer tokens when consumer auth is enabled. `HealthAndStateRoutes.kt` now applies the same bound-profile/admin-override rules to current legacy `/api/v2/profiles`, `/api/v2/history/progress`, and `/api/v2/watchlist`, and blocks consumer-side profile create/update while consumer auth is enabled. `AdminRoutes.kt` now also supports admin-managed rebinding/unbinding of registered consumer device tokens through `POST /admin/consumer-devices/{id}/binding`, backed by `DeviceTokenRegistry.updateProfileBinding(...)`, plus admin pairing listing/approval/revoke endpoints. `PairingRegistry.kt` and `V4Routes.kt` now implement feature-gated 6-digit TV pairing primitives at `POST /api/v4/auth/pair/start`, `approve`, `poll`, and `revoke` using compatibility-safe file persistence in `pairing-requests.json`, short expiry, approval-attempt rate limiting, and issuance of the same persistent hashed device tokens enforced by consumer auth. `Server.kt` now assigns one request-scoped correlation ID and exposes it consistently in `X-Request-Id`, server request logs, and every `V4Meta.requestId` envelope emitted by that request. `AdminAccess.kt` now restricts the unsafe no-auth bypass to literal loopback peer socket addresses only, ignoring spoofable `X-Forwarded-For`, `X-Real-IP`, and `Host` header values.
- **Immediate Security Gate Containment (Before Track B):**
  1. Restrict zero-login mode strictly to an explicitly configured local development flag (e.g., `TIZEN_DEV_NO_AUTH=true` bound to loopback/LAN dev).
  2. Never expose unrestricted `/admin/*` endpoints on a network-facing server without an administrator secret/session.
  3. Require administrator authentication for provider installation, repository updates, configuration changes (TMDB/Jellyfin), and library synchronization.
  4. Replace `CORS anyHost()` with configured trusted origins.
  5. Document local dev vs production LAN access clearly.
- **Target Resolution (`M8`):** Separate administrator session authentication from TV device bearer tokens, plus 6-digit QR/PIN TV pairing with attempt limits, rate limiting, and token revocation.
- **Remaining Gap:** Consumer-vs-admin separation now exists as an opt-in device-token abstraction with persistent registered consumer tokens plus optional shared-token fallback (`TIZEN_FF_CONSUMER_AUTH`, `TIZEN_CONSUMER_SHARED_TOKEN`), registered device tokens can now be bound or rebound to a single profile for consumer-gated v4 routes plus current legacy `/api/v2` profile/history/watchlist flows, admins can revoke or reassign those bindings, session-backed admin browser forms now require CSRF tokens, and a first backend-only 6-digit TV pairing flow now exists behind `TIZEN_FF_TV_PAIRING`. Request correlation is now aligned across `X-Request-Id`, server logs, and v4 envelopes, and `playbackSessionId` now propagates through playback resolve responses, gateway/subtitle headers, telemetry ingestion/echo, admin log JSON, and gateway warning/debug logs; admin ops endpoints now expose artwork-cache stats/clear plus expired playback/telemetry pruning; admin-only `/api/v4/metrics` now exposes current provider health/failure summaries, playback/telemetry/cache counters, runtime gateway reconnect counters, and FFmpeg stream activity/error counters; `POST /admin/backup/create` now exports a consistent SQLite snapshot into `dataDir/backups`; `GET /admin/backups` now inventories backup files with recognition, migration-version, and integrity metadata; `POST /admin/restore/verify` now performs admin-only dry-run backup inspection for files under `dataDir`, running `PRAGMA integrity_check` plus temp-copy migration verification without touching the live DB; `POST /admin/restore/plan` now returns a non-mutating preflight plan with suggested safety-backup/staging paths and rollback guidance; and `POST /admin/restore/apply` now performs staged live restore with safety-backup export, post-swap validation, and rollback-aware failure handling. Full browser admin pairing UX, broader remaining route-family coverage, and richer time-series/latency diagnostics still remain open.

### TD-04 — FFmpeg Binary & Limited Seeking on Chunked Transcoded Responses
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** High
- **Code Evidence & Environment Check (Updated 2026-12-22):** `FfmpegProcessor.kt` reads `TIZEN_FFMPEG_PATH` or `PATH`, plans bounded remux/audio-transcode work through `FfmpegRunner`, force-destroys processes on cancellation, and `StreamGateway.kt` distinguishes direct-play byte-range streaming from chunked FFmpeg streaming. `DiscoveryAndPlaybackRoutes.kt` returns `/gateway/{token}/master?startMs={resumeMs}` for FFmpeg-required resumed sessions so resume semantics are explicit for transcoded/remuxed playback. On the current Windows host, `ffmpeg` (`Gyan.FFmpeg` 9.1) is now installed and verified.
- **Verified Evidence (2026-12-22):** `:tizenServer:test` passes `FfmpegRealBinaryTest` (`2/2` pass: real MKV->MP4 remux, AC-3->AAC transcode, `?startMs=2000` seek, and process cancellation) and `GatewayAndHardwareCompatibilityTest` (`6/6` pass: structured `422` rejection when FFmpeg is disabled/absent, MKV/DTS remux/audio-transcode planning, chunked `200 OK` FFmpeg gateway responses without `Accept-Ranges`, and `?startMs=` `-ss` command generation).
- **Remaining Resolution Work:**
  1. **Operational Semantics:** Keep documenting that chunked FFmpeg `200 OK` is not a seekable `206` byte-range response; `?startMs=` is a backend restart-seek mechanism for FFmpeg-required sessions, not generic direct-play byte-range seeking.
  2. **Physical Hardware Soak:** Verify live remuxed/transcoded playback, seeking, and sustained soak on physical `20TV_BASIC2` once attached via `sdb`.

### TD-05 — Samsung AVPlay Mid-Stream Audio-Track Switching Limitations
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** High
- **Code Evidence:** `tizen-app/src/player/PlayerController.ts` performs the AVPlay fallback flow when native `setSelectTrack("AUDIO", index)` fails: preserve current position and subtitle selection/offset, stop and close, reopen the same authorized gateway session, `prepareAsync`, select the requested track, `seekTo(savedPosition)`, resume playback or re-pause depending on the prior state, and restore subtitle state. `AudioTrackManager.ts`, `PlayerAdapter.ts`, `App.tsx`, and `PlayerOverlay.tsx` ensure the active audio track is only marked after confirmed success.
- **Verification State (2026-12-22):** `npm --prefix tizen-app run typecheck` (`tsc --noEmit`) exits `0`, `npm --prefix tizen-app run build` (`node build.mjs`) exits `0`, and `npm --prefix tizen-app test` (`node tests/run-tests.mjs`) passes **34/34** (0 failed, 0 skipped), including `PlayerOverlay` + `PlayerController` HUD controls, AVPlay audio fallback toast, subtitles, delay, source switch & error recovery. Physical `20TV_BASIC2` validation remains pending (`sdb devices` returned `0` attached devices).
- **Remaining Verification Work:**
  1. Verify on physical `20TV_BASIC2` (once connected via `sdb`) with multi-audio content that native switch is attempted first, fallback reopens cleanly, playback position is preserved, subtitles are restored, and the UI never marks the new track active before success.

### TD-06 — Heuristic-Based CloudStream Codec and Media Metadata Detection
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** Medium
- **Code Evidence:** `MediaProvider.kt` now defines explicit `SourceMetadataConfidence` (`PROVIDER_DECLARED`, `MANIFEST_VERIFIED`, `MEDIA_PROBED`, `HEURISTIC_INFERRED`, `UNKNOWN`); `CloudStreamCompatProvider.kt` marks `parseLinkHints` output as `HEURISTIC_INFERRED`; `DiscoveryAndPlaybackRoutes.kt`, `V2Dtos.kt`, `V4Models.kt`, and `ContentMatcher.kt` propagate metadata confidence into source summaries; HLS-prevalidated playback selections are upgraded to `MANIFEST_VERIFIED`; playback resolution now persists selected-source metadata into `media_assets`; and `/api/v4/titles/{canonicalId}/sources` reuses cached asset provenance/fields, preferring stronger cached verified metadata over weaker live/provider-declared metadata where appropriate.
- **Verified Evidence (2026-12-20):** `:tizenServer:test --tests com.lagradost.cloudstream.tizen.m3.HlsAnalyserTest --tests com.lagradost.cloudstream.tizen.m3.PlaybackAndGatewayIntegrationTest --tests com.lagradost.cloudstream.tizen.v4.CatalogAndV4RoutesTest` passes with direct regression coverage asserting CloudStream compatibility sources are labeled `HEURISTIC_INFERRED`, successfully HLS-validated playback sources are upgraded to `MANIFEST_VERIFIED`, playback-selected verified assets are persisted into `media_assets`, and cached `/api/v4/titles/{canonicalId}/sources` rows reuse stored provenance/metadata. The broader targeted backend subset including `StateAndAdminRoutesTest`, `PluginAllowlistTest`, `SubtitleNormalizerTest`, and `GatewayAndHardwareCompatibilityTest` also passes.
- **Remaining Resolution Work:**
  - Extend manifest-derived enrichment beyond playback-selected/cached-source paths where available, so validated HLS analysis can safely fill more catalog/detail fields without overstating certainty.
  - Use optional `ffprobe` when FFmpeg is configured to elevate trustworthy progressive-source metadata to `MEDIA_PROBED`.
  - Keep missing or untrusted fields explicitly `UNKNOWN` instead of implying compatibility, and expand tests proving missing metadata is never presented as guaranteed verified codec information.

### TD-07 — Subtitle-Format Limitations & Embedded AVPlay Callback Dependency
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** Medium
- **Code Evidence:** `SubtitleNormalizer.kt` parses `VTT`, `SRT`, and `ASS` (plain-text cue extraction) into JSON cue arrays rendered in a DOM overlay (`SubtitleManager.ts`), `AVPlayAdapter.ts` pipes `onsubtitlechange` callbacks into the same overlay, and `SubtitleNormalizer.kt` now explicitly rejects bitmap subtitle hints (`PGS`, `SUP`, `VobSub`, `IDX/SUB`) as unsupported on this TV instead of silently heuristically parsing them.
- **Explicit Support Matrix:**
  - `SRT` (external): **Supported**
  - `WebVTT` (external): **Supported**
  - `ASS/SSA` (external): **Plain-text cue subset supported** (complex vector drawing/positioning/karaoke tags stripped; full ASS styling not promised)
  - Embedded AVPlay text subtitles: **Supported only when AVPlay `onsubtitlechange` exposes them**
  - `PGS` / `VobSub` (bitmap subtitles): **Explicitly Unsupported**
- **Verified Evidence (2026-12-22):** `:tizenServer:test` passes `SubtitleNormalizerTest` (`11/11`) and `PlaybackAndGatewayIntegrationTest` (`7/7`) with coverage for malformed cue tolerance, Unicode/RTL text, overlapping cues, and `422 UNSUPPORTED_SUBTITLE_FORMAT` behavior at the subtitle endpoint, and `tizen-app` passes `34/34` DOM harness tests including subtitle delay/appearance drawers.
- **Remaining Work:** Physical `20TV_BASIC2` validation (`sdb devices` currently `0` attached devices) of live delay adjustments, rapid track-switch race behavior, `visibilitychange` lifecycle around subtitle rendering, and embedded AVPlay subtitle callback behavior still remains.

### TD-08 — SQLite Single-Lock Write Serialization & Concurrent-Write Contention
- **Status:** `DEFERRED_ACCEPTED` | **Severity:** Medium
- **Code Evidence:** `DatabaseManager.kt:89` enables `PRAGMA journal_mode = WAL;`.
- **Verified Evidence (2026-12-22):** `:tizenServer:test` passes `SQLiteConcurrencyBenchmarkTest` (`1/1`) with concurrent write coverage across `watch_history.upsertProgress`, `telemetry_logs.insert`, and `playback_sessions.createSession`, asserting end-state row counts plus bounded p95/max operation latency under the current SQLite WAL + serialized-transaction design.
- **Deferral Justification:**
  - **Reason:** Single-household LAN deployment does not justify PostgreSQL operational overhead during Track A / M5–M9.
  - **Compensating Mitigation:** SQLite WAL mode + short transactions + bounded batch writes.
  - **Assigned Milestones:** `M9` (measured concurrency benchmarks) and `M10` (optional PostgreSQL portability).
  - **Reconsideration Trigger:** Observed `SQLITE_BUSY` lock contention or p95 write/API latency exceeding SPEC budgets under concurrent watch-history + telemetry + library sync tests (not an arbitrary user count).
  - **Measurable Acceptance Criterion:** Automated `M9` benchmark measuring concurrent watch-history writes, telemetry writes, library-sync batches, lock-wait duration, transaction duration, and API latency under load.

### TD-09 — Tizen CLI `.wgt` Packaging Requires Non-Sandboxed Terminal & Rebuild
- **Status:** `IMPLEMENTED_VERIFIED` | **Severity:** Medium
- **Verified Evidence (2026-12-22):** `tizen-app/CloudStream TV.wgt` was rebuilt and signed via `package-wgt.bat` (`70,760` bytes, LastWriteTime `2026-12-22 20:49:14`, SHA-256 `6E9C7C0FB4E8B8881B65ABD0619A45E869B8524B46448768D8493447E2D93CEE`). Archive inspection confirms `app.js` (`252,132` bytes), `styles.css` (`49,391` bytes), `index.html`, and `config.xml` match workspace disk files byte-for-byte alongside `author-signature.xml` and `signature1.xml`.
- **Remaining Operational Note:**
  - Run `package-wgt.bat` from a non-sandboxed terminal whenever `tizen-app/` changes, verify `.wgt` timestamp and SHA-256, and run `sdb install` + launch on physical `20TV_BASIC2` once attached (`sdb devices` currently returns `0` attached devices).

### TD-10 — Eager Three-Season TMDB TV-Details Limit
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** Medium
- **Code Evidence:** `TmdbClient.kt:381` applies `.take(3)` when eagerly fetching TV seasons.
- **Updated State (2026-12-22):** `GET /api/v4/titles/{canonicalId}/seasons/{seasonNumber}` lazy-loads TMDB-backed seasons on demand via `ContentMatcher.getTitleSeason(...)` and `TmdbClient.getSeasonEpisodes(...)`, while preserving `GET /api/v4/titles/{canonicalId}` eager first-3-season behavior and exposing `nextUpEpisode`. On the frontend, `DetailsView.tsx` now implements the M69 UI/UX cinematic backdrop, Next Up spotlight card, lazy `Season 1..N` pill selector (`getTitleSeasonV4`), Cast portraits with monogram fallback, Trailers & Clips, and Collection `.card-row` grid.
- **Verified Evidence (2026-12-22):** `CatalogAndV4RoutesTest` (`27/27` pass), `Gate2AdversarialChallengesTest` (`3/3` pass in `:tizenServer:test` `22` suites / `150` tests), and `tizen-app` (`34/34` pass, including `adversarial-gate2-regressions.test.ts` + `SearchView.tsx`/`DetailsView.tsx` fixes) verify lazy season fetching, `nextUpEpisode` resolution, persisted provider episode mapping reuse, and `DetailsView` season-switching behavior.
- **Remaining Work:** `TD-10` is not fully closed yet because season payload retrieval remains TMDB-backed with in-memory caching only and still depends on providers exposing season/episode structure at least once before mappings can be persisted.

### TD-11 — Chromium M69 JavaScript/CSS Compatibility Restrictions
- **Status:** `PARTIALLY_MITIGATED` | **Severity:** Medium
- **Verified Evidence (2026-12-22):** After completing the M69 UI/UX transformation and Gate 2 regression fixes across `SearchView.tsx`, `DetailsView.tsx`, `SourcePickerModal.tsx`, `PlayerOverlay.tsx`, `SettingsView.tsx`, `Icons.tsx`, and `styles.css`, `tsc --noEmit` exits `0`, `node build.mjs` produces `dist/app.js` (`252,132` bytes) with exit `0`, `node tests/run-tests.mjs` passes **34/34**, and static M69 scans confirm `0` optional chaining (`?.`), `0` nullish coalescing (`??`), `0` CSS `inset:`, `0` CSS `aspect-ratio:`, and `0` CSS `display: flex` + `gap`/`row-gap`/`column-gap` across `tizen-app/src/**`, `tizen-app/styles.css`, and `tizen-app/dist/app.js`.
- **Remaining Work:** Retain strict Babel `chrome 69` + CSS validation guards across all milestones and verify actual rendering, 10-foot typography, and D-pad navigation on physical `20TV_BASIC2` (`sdb devices` currently returns `0` attached devices).

### TD-12 — Missing Playwright/Puppeteer/Selenium/jsdom & Custom DOM Harness Reliance
- **Status:** `DEFERRED_ACCEPTED` | **Severity:** Low
- **Deferral Justification:**
  - **Reason:** Adding headless browser/jsdom dependencies is unnecessary overhead when targeting a real `20TV_BASIC2` WebKit/Chromium M69 TV engine.
  - **Compensating Mitigation:** `34` automated tests on `tests/run-tests.mjs` (`34/34` pass) (custom DOM harness + local HTTP E2E) + M69 AST/CSS validator.
  - **Assigned Milestone:** `M9` (formalize 3-level frontend verification).
  - **Reconsideration Trigger:** Any UI/layout regression escaping the custom DOM harness and M69 build guard.
  - **Measurable Acceptance Criterion:** Passing 3-level verification: (1) Node/Preact/dom-harness tests (`34/34` pass), (2) Chromium M69 production build validation, and (3) physical `20TV_BASIC2` UI/remote verification with 1920x1080 & 1366x768 screenshot review (`sdb devices` currently `0`).
