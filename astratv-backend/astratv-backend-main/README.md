# AstraTV - TiviMate Style IPTV Player for Android TV

A high-performance IPTV player modeled after **TiviMate**, engineered for Android TV (Leanback) with a 10-foot UI, instant channel zapping, 2D EPG TV Guide grid, and Multi-View playback.

![AstraTV Banner](assets/banner.jpg)

---

## 🌟 Key Features

1. **Instant Channel Zapping**:
   - Tuned low-latency buffer thresholds (`bufferForPlayback = 800ms`) replicating TiviMate's near-instant channel transitions.
   - HLS / MPEG-TS / DASH and native stream compatibility.

2. **Iconic 2D EPG TV Guide Grid**:
   - Synchronized horizontal time timeline with 30-minute intervals and real-time live red time indicator.
   - Channel list with logos, channel numbers, and program blocks sized proportionally to duration.
   - Live progress bars showing remaining broadcast time.
   - Program detail inspection pane (Title, duration, category, description, and catchup status).

3. **Multi-View Matrix (Multi-Screen)**:
   - **Solo**: 1 Full screen
   - **Dual**: 2 Screens (50/50 split)
   - **Quad**: 4 Screens (2x2 Quad Grid)
   - Dynamic audio routing: Sound automatically routes to whichever screen currently has D-pad focus.

4. **10-Foot Leanback Remote Navigation**:
   - Full D-Pad / Remote control support with spatial navigation state machine.
   - On-screen **Virtual Android TV Remote** for desktop testing.
   - Direct channel zapping via number keys (`0`–`9`).

5. **Connected Playlist & Provider**:
   - **Active Provider**: **Livebox Pro (Star-Network)** (`http://livebox.pro`)
   - **Credentials**: Username `civic2` | Password `civic2`
   - **Library Size**: **14,860 Live Channels** across **158 Categories** (including `REAL 4K | 2160P`, `SPORTS | CRICKET`, `SPORTS | FOOTBALL`, `PPV | LIVE EVENTS`, `SPORTS | SKY UK 4K`, etc.).
   - **Instant Server Cache**: Pre-cached in `data/livebox_cache.json` with streaming endpoints for low memory footprint on TV hardware.
   - **Additional Custom Playlists**: Upload any `.m3u` / `.m3u8` or connect another Xtream Codes provider via the GUI modal.

---

## 🚀 Quick Start (Backend & Frontend)

You can run both the backend streaming server and frontend web player using any of these 1-step methods:

### Option 1: Double-Click (Windows 1-Click)
Simply double-click:
👉 **`run.bat`** (or **`start.bat`**)

### Option 2: Terminal / Command Prompt
```bash
# Start backend server & automatically launch frontend in browser
node run.js

# Or using npm
npm start
```

Backend API and Frontend Player are served at:
👉 **[http://localhost:3000](http://localhost:3000)**

---

## 🎮 Remote & Keyboard Shortcuts

| Remote Button | Keyboard Key | Action |
| :--- | :--- | :--- |
| **D-PAD UP / DOWN** | `ArrowUp` / `ArrowDown` | Previous / Next Channel (or navigate EPG rows) |
| **D-PAD LEFT / RIGHT** | `ArrowLeft` / `ArrowRight` | Open Channel List / Quick Actions (or navigate timeline) |
| **SELECT / OK** | `Enter` / `Return` | Show OSD Channel Banner / Confirm Channel Selection |
| **GUIDE** | `G` | Toggle full-screen 2D EPG TV Guide |
| **MENU** | `M` | Open Quick Actions Drawer (Aspect Ratio, Multi-View, Playlists) |
| **QUAL** | `Q` | Open Video Quality & Bitrate Selector (Auto, 1080p, 720p, etc.) |
| **ASPECT** | `R` | Open Aspect Ratio Selector (Fit 16:9, Zoom/Fill, Stretch, 4:3) |
| **AUDIO** | `A` | Open Audio Track & Language Selector (Stereo, 5.1 Surround) |
| **BACK** | `Escape` / `Backspace` | Close overlays / Return to full-screen video |
| **PLAY / PAUSE** | `Spacebar` | Toggle playback |
| **CH + / CH -** | `PageUp` / `PageDown` | Fast channel jump |
| **0 – 9** | `Number Keys` | Direct channel number zapping |

---

## 📱 Packaging into Android TV APK

### Option A: 1-Click Capacitor Build
```bash
# Add Android platform
npx @capacitor/cli add android

# Build and sync
npx @capacitor/cli sync

# Open in Android Studio to generate APK
npx @capacitor/cli open android
```

### Option B: Native Android Studio Project
A complete Kotlin + AndroidX Media3 (ExoPlayer) + Room DB native implementation is located in:
📁 `android-tv-native/`
- `app/src/main/java/com/iptv/astratv/player/IptvPlayerEngine.kt` (Media3 engine with low-latency load control)
- `app/src/main/java/com/iptv/astratv/epg/EpgDatabase.kt` (Room database with composite indexes for EPG)
- `app/src/main/java/com/iptv/astratv/epg/XmlTvParser.kt` (Streaming Gzip XMLTV pull parser)
- `app/src/main/java/com/iptv/astratv/ui/TvGuideActivity.kt` (Compose for TV & D-pad key events)
- `app/src/main/AndroidManifest.xml` (Leanback launcher & TV banner configuration)


---

## 📺 Indian IPTV M3U Playlists

<table style="width:100%; table-layout:auto;">
<colgroup>
<col style="width: 220px;" />
<col style="width: 160px;" />
<col style="width: 180px;" />
<col />
</colgroup>
<thead>
<tr>
<th style="white-space:nowrap;">Playlist File</th>
<th style="white-space:nowrap;">Fast CDN Link</th>
<th style="white-space:nowrap;">Last Updated (IST)</th>
<th style="white-space:nowrap;">Direct URL (Copy & Play)</th>
</tr>
</thead>
<tbody>
<tr><td style="white-space:nowrap;"><b>India_All.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_All.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_All.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Assamese.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Assamese.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Assamese.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Bengali.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Bengali.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Bengali.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Documentary.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Documentary.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Documentary.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_English.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_English.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_English.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Entertainment.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Entertainment.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Entertainment.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_General.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_General.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_General.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Gujarati.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Gujarati.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Gujarati.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Hindi.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Hindi.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Hindi.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Kannada.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Kannada.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Kannada.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Kids.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Kids.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Kids.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Lifestyle.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Lifestyle.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Lifestyle.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Malayalam.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Malayalam.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Malayalam.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Marathi.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Marathi.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Marathi.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Movies.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Movies.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Movies.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Music.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Music.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Music.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_News.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_News.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_News.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Odia.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Odia.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Odia.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Punjabi.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Punjabi.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Punjabi.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Religious.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Religious.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Religious.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Sports.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Sports.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Sports.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Tamil.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Tamil.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Tamil.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Telugu.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Telugu.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Telugu.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Top.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Top.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Top.m3u</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Urdu.m3u</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Urdu.m3u">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/m3u/India_Urdu.m3u</code></td></tr>
</tbody>
</table>

## 📄 Indian IPTV TXT Playlists

<table style="width:100%; table-layout:auto;">
<colgroup>
<col style="width: 220px;" />
<col style="width: 160px;" />
<col style="width: 180px;" />
<col />
</colgroup>
<thead>
<tr>
<th style="white-space:nowrap;">Playlist File</th>
<th style="white-space:nowrap;">Fast CDN Link</th>
<th style="white-space:nowrap;">Last Updated (IST)</th>
<th style="white-space:nowrap;">Direct URL (Copy & Play)</th>
</tr>
</thead>
<tbody>
<tr><td style="white-space:nowrap;"><b>India_All.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_All.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_All.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Assamese.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Assamese.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Assamese.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Bengali.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Bengali.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Bengali.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Documentary.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Documentary.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Documentary.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_English.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_English.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_English.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Entertainment.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Entertainment.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Entertainment.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_General.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_General.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_General.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Gujarati.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Gujarati.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Gujarati.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Hindi.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Hindi.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Hindi.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Kannada.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Kannada.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Kannada.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Kids.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Kids.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Kids.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Lifestyle.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Lifestyle.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Lifestyle.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Malayalam.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Malayalam.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Malayalam.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Marathi.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Marathi.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Marathi.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Movies.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Movies.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Movies.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Music.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Music.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Music.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_News.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_News.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_News.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Odia.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Odia.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Odia.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Punjabi.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Punjabi.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Punjabi.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Religious.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Religious.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Religious.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Sports.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Sports.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Sports.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Tamil.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Tamil.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Tamil.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Telugu.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Telugu.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Telugu.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Top.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Top.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Top.txt</code></td></tr>
<tr><td style="white-space:nowrap;"><b>India_Urdu.txt</b></td><td style="white-space:nowrap;"><a href="https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Urdu.txt">Download / Stream</a></td><td style="white-space:nowrap;">2026-10-18 18:50:52 IST</td><td><code>https://gh-proxy.org/https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main/txt/India_Urdu.txt</code></td></tr>
</tbody>
</table>

