const http = require('http');
const https = require('https');
const fs = require('fs');
const path = require('path');
const url = require('url');
const os = require('os');
const { spawn } = require('child_process');
let FFMPEG_BIN = 'ffmpeg';
try { FFMPEG_BIN = require('ffmpeg-static') || 'ffmpeg'; } catch (e) {}

const PORT = parseInt(process.env.PORT, 10) || 3000;

const MIME_TYPES = {
    '.html': 'text/html',
    '.css': 'text/css',
    '.js': 'application/javascript',
    '.json': 'application/json',
    '.png': 'image/png',
    '.jpg': 'image/jpeg',
    '.jpeg': 'image/jpeg',
    '.svg': 'image/svg+xml',
    '.ico': 'image/x-icon'
};

// ==================== JIO TV PLUS PROVIDER ADAPTER ====================
const { jioTvPlusProvider } = require('./jiotv_plus_provider.js');

// ==================== ELITESTREAMS PROVIDER ADAPTER ====================
const { eliteStreamsProvider } = require('./elitestreams_provider.js');

// ==================== AUTOMATED 1080P FHD VERIFIER ====================
const { runFhdVerificationJob, scheduleFhdMaintenance, getStatus: getFhdJobStatus } = require('./auto_fhd_verifier.js');

// ==================== DYNAMIC CONFIGURATION LOADER ====================
const CONFIG_PATH = path.join(__dirname, 'data', 'xtream_config.json');
let xtreamConfig = {
    server: process.env.XTREAM_SERVER || 'http://livebox.pro',
    username: process.env.XTREAM_USER || 'civic2',
    password: process.env.XTREAM_PASS || 'civic2',
    providerName: process.env.XTREAM_NAME || 'Livebox Pro (Star-Network)'
};

function loadXtreamConfig() {
    try {
        if (fs.existsSync(CONFIG_PATH)) {
            const raw = fs.readFileSync(CONFIG_PATH, 'utf8');
            xtreamConfig = Object.assign(xtreamConfig, JSON.parse(raw));
            console.log(`[Config] Loaded Xtream configuration for ${xtreamConfig.providerName} (${xtreamConfig.server})`);
        }
    } catch (e) {
        console.warn("[Config] Error loading xtream_config.json:", e.message);
    }
}
loadXtreamConfig();

// Top Channels Priority List (Loaded dynamically from data/top_channels.json)
const TOP_CHANNELS_PATH = path.join(__dirname, 'data', 'top_channels.json');
let TOP_30_HINDI_IDS = [];
function loadTopChannels() {
    try {
        if (fs.existsSync(TOP_CHANNELS_PATH)) {
            TOP_30_HINDI_IDS = JSON.parse(fs.readFileSync(TOP_CHANNELS_PATH, 'utf8'));
            console.log(`[Config] Loaded ${TOP_30_HINDI_IDS.length} top priority channels from top_channels.json.`);
        }
    } catch (e) {
        console.warn("[Config] Error loading top_channels.json:", e.message);
    }
}
loadTopChannels();

// Clean Indian Live Channels (Direct CDN / Broadcaster Streams)
const REAL_CHANNELS_PATH = path.join(__dirname, 'data', 'indian_channels.json');
const CATEGORIES_PATH = path.join(__dirname, 'data', 'indian_categories.json');
let realChannelsList = [];
let indianCategories = [];
let realChannelMap = new Map();
let lastRealChannelsMtime = 0;
function loadRealChannels(force = false) {
    try {
        if (fs.existsSync(REAL_CHANNELS_PATH)) {
            const stat = fs.statSync(REAL_CHANNELS_PATH);
            if (force || stat.mtimeMs !== lastRealChannelsMtime) {
                lastRealChannelsMtime = stat.mtimeMs;
                realChannelsList = JSON.parse(fs.readFileSync(REAL_CHANNELS_PATH, 'utf8'));
                realChannelMap = new Map();
                realChannelsList.forEach(c => {
                    realChannelMap.set(String(c.streamId), c);
                    realChannelMap.set(String(c.id), c);
                });
                console.log(`[Config] Loaded ${realChannelsList.length} Indian live channels.`);
            }
        }
        if (fs.existsSync(CATEGORIES_PATH)) {
            indianCategories = JSON.parse(fs.readFileSync(CATEGORIES_PATH, 'utf8'));
        }
    } catch (e) {
        console.warn("[Config] Error loading indian_channels.json:", e.message);
    }
}
loadRealChannels(true);


// ==================== XTREAM CODES CACHE ====================
const CACHE_PATH = path.join(__dirname, 'data', 'livebox_cache.json');
let cachedData = null;

function loadCache() {
    try {
        if (fs.existsSync(CACHE_PATH)) {
            const raw = fs.readFileSync(CACHE_PATH, 'utf8');
            cachedData = JSON.parse(raw);
            console.log(`[Xtream Cache] Loaded ${cachedData.streams.length} channels across ${cachedData.categories.length} categories.`);
        }
    } catch (e) {
        console.error("[Xtream Cache] Error loading cache:", e.message);
    }
}

loadCache();

function formatStream(s, idx, catMap) {
    const sId = Number(s.stream_id);
    if (realChannelMap.has(sId)) {
        const rc = realChannelMap.get(sId);
        return {
            id: `livebox-${rc.streamId}`,
            number: idx + 1,
            streamId: rc.streamId,
            name: rc.name,
            categoryId: rc.categoryId,
            category: rc.category,
            logo: rc.logo,
            streamUrl: `/api/live/${rc.streamId}.m3u8`,
            fallbackUrl: LIVEBOX_EXACT_STREAMS[rc.streamId] || rc.directStreamUrl || resolveStreamByName(rc.name, rc.streamId),
            resolution: rc.resolution,
            audio: rc.audio,
            isFavorite: idx < 6,
            provider: 'livebox'
        };
    }

    const is4K = s.name.toUpperCase().includes('4K') || s.name.toUpperCase().includes('UHD');
    const isFHD = s.name.toUpperCase().includes('FHD') || s.name.toUpperCase().includes('ᶠᴴᴰ');
    const res = is4K ? '4K UHD' : (isFHD ? '1080p FHD' : 'HD 720p');

    // Clean up country or provider tags for clean TV display
    let cleanName = s.name
        .replace(/^UK:\s*/i, '')
        .replace(/^IN:\s*/i, '')
        .replace(/^CRIC\s*\|\|\s*/i, '')
        .replace(/\s*\(4K\)\.?/i, ' 4K')
        .replace(/\s*\(FHD\)/i, ' HD')
        .replace(/\s*ᶠᴴᴰ/g, ' HD')
        .replace(/\s*⁴ᵏ/g, ' 4K')
        .replace(/\s*ᴴᴰ/g, ' HD')
        .trim();

    let logo = s.stream_icon && s.stream_icon.startsWith('http') ? s.stream_icon : 'assets/banner.jpg';
    return {
        id: `livebox-${s.stream_id}`,
        number: idx + 1,
        streamId: s.stream_id,
        name: cleanName || s.name,
        categoryId: s.category_id,
        category: catMap[s.category_id] || 'General',
        logo: logo,
        streamUrl: `/api/live/${s.stream_id}.m3u8`,
        fallbackUrl: resolveStreamByName(cleanName || s.name, s.stream_id),
        resolution: res,
        audio: 'Stereo AAC',
        isFavorite: false,
        provider: 'livebox'
    };
}

// High-Speed Direct Stream Resolver & Redirect Cache (Fast Zapping Engine)
// High-Speed Direct Stream Resolver & Redirect Cache (Fast Zapping Engine)
const directStreamCache = new Map();

function getDirectStreamUrl(rawUrl) {
    return new Promise((resolve) => {
        const cached = directStreamCache.get(rawUrl);
        const now = Date.now();
        if (cached && (now - cached.timestamp < 10 * 60 * 1000)) {
            return resolve(cached.url);
        }

        const client = rawUrl.startsWith('https') ? https : http;
        let resolved = false;
        const finish = (url) => {
            if (!resolved) {
                resolved = true;
                resolve(url);
            }
        };

        const req = client.get(rawUrl, { timeout: 3000 }, (res) => {
            if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
                const hop1 = res.headers.location;
                const c2 = hop1.startsWith('https') ? https : http;
                const r2 = c2.get(hop1, { timeout: 3000 }, (res2) => {
                    const finalUrl = (res2.statusCode >= 300 && res2.statusCode < 400 && res2.headers.location)
                        ? res2.headers.location
                        : hop1;
                    directStreamCache.set(rawUrl, { url: finalUrl, timestamp: Date.now() });
                    finish(finalUrl);
                });
                r2.on('timeout', () => { r2.destroy(); finish(hop1); });
                r2.on('error', () => finish(hop1));
            } else {
                directStreamCache.set(rawUrl, { url: rawUrl, timestamp: Date.now() });
                finish(rawUrl);
            }
        });
        req.on('timeout', () => { req.destroy(); finish(rawUrl); });
        req.on('error', () => finish(rawUrl));
    });
}

function prewarmTopStreams() {
    setTimeout(async () => {
        if (!TOP_30_HINDI_IDS || TOP_30_HINDI_IDS.length === 0) return;
        const toWarm = TOP_30_HINDI_IDS.slice(0, 10);
        console.log(`[FastZap Engine] Background pre-warming ${toWarm.length} priority channels...`);
        for (const streamId of toWarm) {
            const rawUrl = `${xtreamConfig.server}/live/${encodeURIComponent(xtreamConfig.username)}/${encodeURIComponent(xtreamConfig.password)}/${streamId}.m3u8`;
            await getDirectStreamUrl(rawUrl).catch(() => {});
            await new Promise(r => setTimeout(r, 150));
        }
        console.log(`[FastZap Engine] Fast zap cache ready: ${directStreamCache.size} direct streams cached.`);
    }, 1500);
}


// ==================== JIO TV PLUS DATA STORE ====================
const JIOPLUS_CHANNELS_PATH = path.join(__dirname, 'data', 'jiotv_plus_channels.json');
let jioPlusChannels = [];
let jioPlusMap = new Map();
let lastJioPlusMtime = 0;

function loadJioPlusData(force = false) {
    try {
        if (fs.existsSync(JIOPLUS_CHANNELS_PATH)) {
            const stat = fs.statSync(JIOPLUS_CHANNELS_PATH);
            if (force || stat.mtimeMs !== lastJioPlusMtime) {
                lastJioPlusMtime = stat.mtimeMs;
                const raw = fs.readFileSync(JIOPLUS_CHANNELS_PATH, 'utf8');
                jioPlusChannels = JSON.parse(raw);
                jioPlusMap = new Map();
                jioPlusChannels.forEach(c => jioPlusMap.set(String(c.channelId), c));
                console.log(`[Jio TV Plus] Loaded ${jioPlusChannels.length} channels.`);
            }
        }
    } catch (e) {
        console.error("[Jio TV Plus] Failed to read jiotv_plus_channels.json:", e.message);
    }
}
loadJioPlusData(true);

// ==================== SONY · ZEE · STAR DATA STORE ====================
const SONY_ZEE_STAR_PATH = path.join(__dirname, 'data', 'sony_zee_star_channels.json');
let sonyZeeStarChannels = [];
let sonyZeeStarMap = new Map();
let lastSonyZeeStarMtime = 0;

function loadSonyZeeStarData(force = false) {
    try {
        if (fs.existsSync(SONY_ZEE_STAR_PATH)) {
            const stat = fs.statSync(SONY_ZEE_STAR_PATH);
            if (force || stat.mtimeMs !== lastSonyZeeStarMtime) {
                lastSonyZeeStarMtime = stat.mtimeMs;
                const raw = fs.readFileSync(SONY_ZEE_STAR_PATH, 'utf8');
                sonyZeeStarChannels = JSON.parse(raw);
                sonyZeeStarMap = new Map();
                sonyZeeStarChannels.forEach(c => sonyZeeStarMap.set(String(c.channelId), c));
                console.log(`[Sony·Zee·Star] Loaded ${sonyZeeStarChannels.length} curated 100% working channels.`);
            }
        }
    } catch (e) {
        console.error("[Sony·Zee·Star] Failed to read sony_zee_star_channels.json:", e.message);
    }
}
loadSonyZeeStarData(true);

// Jio TV Plus Clearkey Cache
const jioPlusKeyCache = new Map();
async function getJioPlusKey(rawChannelId) {
    const channelId = String(rawChannelId).replace(/^jioplus-/, '');
    const cached = jioPlusKeyCache.get(channelId);
    if (cached && (Date.now() - cached.timestamp < 30 * 60 * 1000)) {
        return cached.data;
    }
    try {
        const resp = await makeHttpsRequest({
            hostname: 'allinonereborn2.online',
            port: 443,
            path: `/jtv-fetch/keyid.php?id=${channelId}`,
            method: 'GET',
            headers: { 'User-Agent': '@allinone_reborn' }
        });
        if (resp.statusCode === 200 && resp.body) {
            const data = JSON.parse(resp.body);
            jioPlusKeyCache.set(channelId, { data, timestamp: Date.now() });
            return data;
        }
    } catch (e) {
        console.warn(`[Jio TV Plus] Key fetch error for ${channelId}:`, e.message);
    }
    return null;
}


// Verified 1-to-1 High-Speed Live Streams for Real Channels
const LIVEBOX_EXACT_STREAMS = {
    // 1. Dangal TV HD
    9366: 'https://live-dangal.akamaized.net/liveabr/playlist.m3u8',
    // 2. Dangal 2 HD
    9365: 'https://live-dangal2.akamaized.net/liveabr/playlist.m3u8',
    // 3. Manoranjan Prime
    1474: 'https://cdn.pishow.tv/ott/live/1474/master.m3u8',
    // 4. B4U Bhojpuri
    9367: 'https://cdnb4u.wiseplayout.com/B4U_Bhojpuri/master.m3u8',
    // 5. Bhojpuri Cinema
    1033: 'https://live-bhojpuri.akamaized.net/liveabr/playlist.m3u8',
    // 6. DD India HD
    16: 'https://d2gvyg6lvauoko.cloudfront.net/230226/ddindia/chunks.m3u8',
    // 7. NDTV Good Times
    1448: 'https://amg01448-samsungin-ndtvgoodtimes-samsungin-ad-gp.amagi.tv/playlist/amg01448-samsungin-ndtvgoodtimes-samsungin/playlist.m3u8',
    // 8. B4U Movies
    419: 'https://cdn.pishow.tv/ott/live/419/master.m3u8',
    9369: 'https://cdn.pishow.tv/ott/live/419/master.m3u8', // alias
    // 9. B4U Kadak
    227: 'https://cdn.pishow.tv/ott/live/227/master.m3u8',
    796272: 'https://cdn.pishow.tv/ott/live/227/master.m3u8', // alias
    // 10. 9X Jhakaas HD
    9370: 'https://amg01281-9xmediapvtltd-9xjhakaas-samsungin-ci2cs.amagi.tv/playlist/amg01281-9xmediapvtltd-9xjhakaas-samsungin/playlist.m3u8',
    // 11. 9X Jalwa HD
    23791: 'https://wiselp.wiseplayout.com/9X_Jalwa/master.m3u8',
    // 12. 9X Tashan HD
    1613: 'https://amg01281-9xmediapvtltd-9xtashan-samsungin-xz1sd.amagi.tv/playlist/amg01281-9xmediapvtltd-9xtashan-samsungin/playlist.m3u8',
    // 13. B4U Music HD
    415: 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8',
    773734: 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8', // alias
    130045: 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8', // alias
    // 14. ETV Music HD
    1080: 'https://cc-szivnms4rlah6.akamaized.net/WWBI/Amagi/ETV_Music_IN/playlist.m3u8',
    // 15. Epic Music
    576: 'https://mumt04.tangotv.in/m18aqlK4EPICMUSIC/index.m3u8',
    // 16. Aaj Tak HD
    23795: 'https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8',
    379603: 'https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8',
    // 17. India TV HD
    7432: 'https://pl-indiatvnews.akamaized.net/out/v1/db79179b608641ceaa5a4d0dd0dca8da/index.m3u8',
    // 18. ABP News HD
    7430: 'https://d2l4ar6y3mrs4k.cloudfront.net/live-streaming/abpnews-livetv/master.m3u8',
    // 19. Zee News HD
    7259: 'https://dknttpxmr0dwf.cloudfront.net/index_57.m3u8',
    // 20. News18 India HD
    1801: 'https://n18syndication.akamaized.net/bpk-tv/News18_India_NW18_MOB/output01/master.m3u8',
    // 21. TV9 Bharatvarsh HD
    909: 'https://dyjmyiv3bp2ez.cloudfront.net/pub-iotv9hinjzgtpe/liveabr/playlist.m3u8',
    // 22. DD News HD
    811: 'https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/0811cd8c37ca4c409d5385a6cd2fa18b/index.m3u8',
    // 23. NDTV India
    2102: 'https://ndtvregional.akamaized.net/hls/live/2102726-b/ndtvmpcg/master_1.m3u8',
    // 24. NDTV 24x7
    247: 'https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/in/YuppTV/NDTV24x7.m3u8',
    // 25. NDTV Profit
    2107: 'https://ndtvprofit.akamaized.net/hls/live/2107404/ndtvprofit/master_1.m3u8',
    // 26. DW English HD
    2015: 'https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/index.m3u8',
    // 27. DD Sports HD
    213049: 'https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/b17adfe543354fdd8d189b110617cddd/index.m3u8',
    // 28. Eurosport HD
    124287: 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8',
    9400: 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8', // alias
    98870: 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8', // alias
    // 29. Red Bull TV HD
    590964: 'https://rbmn-live.akamaized.net/hls/live/590964/BoRB-AT/master.m3u8',
    // 30. Cartoon Network HD
    7438: 'https://drk6xq0vhn.gpcdn.net/live/cn_hd_abr/index.m3u8',
    // 31. Discovery Kids HD
    6800: 'https://drk6xq0vhn.gpcdn.net/live/discovery_kids_abr/index.m3u8',
    // 32. The Jungle Book 24x7
    4001: 'https://cc-4bhi5osabejc9.akamaized.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-4bhi5osabejc9/junglebook.m3u8',
    // 33. NASA TV Live 4K/FHD
    2014075: 'https://ntv1.akamaized.net/hls/live/2014075/NASA-NTV1-HLS/master.m3u8'
};

const DISTINCT_FALLBACK_STREAMS = [
    "https://live-dangal.akamaized.net/liveabr/playlist.m3u8",
    "https://live-dangal2.akamaized.net/liveabr/playlist.m3u8",
    "https://amg01281-9xmediapvtltd-9xjhakaas-samsungin-ci2cs.amagi.tv/playlist/amg01281-9xmediapvtltd-9xjhakaas-samsungin/playlist.m3u8",
    "https://wiselp.wiseplayout.com/9X_Jalwa/master.m3u8",
    "https://amg01281-9xmediapvtltd-9xtashan-samsungin-xz1sd.amagi.tv/playlist/amg01281-9xmediapvtltd-9xtashan-samsungin/playlist.m3u8",
    "https://cdnb4u.wiseplayout.com/B4U_Bhojpuri/master.m3u8",
    "https://cdn.pishow.tv/ott/live/419/master.m3u8",
    "https://cdn.pishow.tv/ott/live/227/master.m3u8",
    "https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8",
    "https://pl-indiatvnews.akamaized.net/out/v1/db79179b608641ceaa5a4d0dd0dca8da/index.m3u8",
    "https://d2l4ar6y3mrs4k.cloudfront.net/live-streaming/abpnews-livetv/master.m3u8",
    "https://dknttpxmr0dwf.cloudfront.net/index_57.m3u8",
    "https://n18syndication.akamaized.net/bpk-tv/News18_India_NW18_MOB/output01/master.m3u8",
    "https://dyjmyiv3bp2ez.cloudfront.net/pub-iotv9hinjzgtpe/liveabr/playlist.m3u8",
    "https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/b17adfe543354fdd8d189b110617cddd/index.m3u8",
    "https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8",
    "https://drk6xq0vhn.gpcdn.net/live/cn_hd_abr/index.m3u8",
    "https://cc-4bhi5osabejc9.akamaized.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-4bhi5osabejc9/junglebook.m3u8",
    "https://ntv1.akamaized.net/hls/live/2014075/NASA-NTV1-HLS/master.m3u8"
];

function resolveStreamByName(channelName, channelId) {
    const sId = Number(channelId);
    if (sId && LIVEBOX_EXACT_STREAMS[sId]) {
        return LIVEBOX_EXACT_STREAMS[sId];
    }
    const name = (channelName || '').toLowerCase();

    // 1. Entertainment
    if (name.includes('dangal 2')) return 'https://live-dangal2.akamaized.net/liveabr/playlist.m3u8';
    if (name.includes('dangal')) return 'https://live-dangal.akamaized.net/liveabr/playlist.m3u8';
    if (name.includes('manoranjan')) return 'https://cdn.pishow.tv/ott/live/1474/master.m3u8';
    if (name.includes('b4u bhojpuri')) return 'https://cdnb4u.wiseplayout.com/B4U_Bhojpuri/master.m3u8';
    if (name.includes('bhojpuri cinema')) return 'https://live-bhojpuri.akamaized.net/liveabr/playlist.m3u8';
    if (name.includes('dd india')) return 'https://d2gvyg6lvauoko.cloudfront.net/230226/ddindia/chunks.m3u8';
    if (name.includes('good times')) return 'https://amg01448-samsungin-ndtvgoodtimes-samsungin-ad-gp.amagi.tv/playlist/amg01448-samsungin-ndtvgoodtimes-samsungin/playlist.m3u8';

    // 2. Movies
    if (name.includes('b4u movies') || name.includes('movies')) return 'https://cdn.pishow.tv/ott/live/419/master.m3u8';
    if (name.includes('b4u kadak') || name.includes('kadak')) return 'https://cdn.pishow.tv/ott/live/227/master.m3u8';

    // 3. Music
    if (name.includes('jhakaas')) return 'https://amg01281-9xmediapvtltd-9xjhakaas-samsungin-ci2cs.amagi.tv/playlist/amg01281-9xmediapvtltd-9xjhakaas-samsungin/playlist.m3u8';
    if (name.includes('jalwa')) return 'https://wiselp.wiseplayout.com/9X_Jalwa/master.m3u8';
    if (name.includes('tashan')) return 'https://amg01281-9xmediapvtltd-9xtashan-samsungin-xz1sd.amagi.tv/playlist/amg01281-9xmediapvtltd-9xtashan-samsungin/playlist.m3u8';
    if (name.includes('b4u music')) return 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8';
    if (name.includes('etv music')) return 'https://cc-szivnms4rlah6.akamaized.net/WWBI/Amagi/ETV_Music_IN/playlist.m3u8';
    if (name.includes('epic music')) return 'https://mumt04.tangotv.in/m18aqlK4EPICMUSIC/index.m3u8';

    // 4. News
    if (name.includes('aaj tak')) return 'https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8';
    if (name.includes('india tv')) return 'https://pl-indiatvnews.akamaized.net/out/v1/db79179b608641ceaa5a4d0dd0dca8da/index.m3u8';
    if (name.includes('abp')) return 'https://d2l4ar6y3mrs4k.cloudfront.net/live-streaming/abpnews-livetv/master.m3u8';
    if (name.includes('zee news')) return 'https://dknttpxmr0dwf.cloudfront.net/index_57.m3u8';
    if (name.includes('news 18') || name.includes('news18')) return 'https://n18syndication.akamaized.net/bpk-tv/News18_India_NW18_MOB/output01/master.m3u8';
    if (name.includes('tv9')) return 'https://dyjmyiv3bp2ez.cloudfront.net/pub-iotv9hinjzgtpe/liveabr/playlist.m3u8';
    if (name.includes('dd news')) return 'https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/0811cd8c37ca4c409d5385a6cd2fa18b/index.m3u8';
    if (name.includes('ndtv 24x7')) return 'https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/in/YuppTV/NDTV24x7.m3u8';
    if (name.includes('ndtv profit')) return 'https://ndtvprofit.akamaized.net/hls/live/2107404/ndtvprofit/master_1.m3u8';
    if (name.includes('ndtv india') || name.includes('ndtv')) return 'https://ndtvregional.akamaized.net/hls/live/2102726-b/ndtvmpcg/master_1.m3u8';
    if (name.includes('dw')) return 'https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/index.m3u8';

    // 5. Sports
    if (name.includes('dd sports')) return 'https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/b17adfe543354fdd8d189b110617cddd/index.m3u8';
    if (name.includes('eurosport') || name.includes('sport') || name.includes('cric')) return 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8';
    if (name.includes('red bull')) return 'https://rbmn-live.akamaized.net/hls/live/590964/BoRB-AT/master.m3u8';

    // 6. Kids
    if (name.includes('cartoon') || name.includes('cn')) return 'https://drk6xq0vhn.gpcdn.net/live/cn_hd_abr/index.m3u8';
    if (name.includes('discovery kids')) return 'https://drk6xq0vhn.gpcdn.net/live/discovery_kids_abr/index.m3u8';
    if (name.includes('jungle')) return 'https://cc-4bhi5osabejc9.akamaized.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-4bhi5osabejc9/junglebook.m3u8';

    // 7. Science / Space / Documentary
    if (name.includes('nasa') || name.includes('space') || name.includes('doc')) return 'https://ntv1.akamaized.net/hls/live/2014075/NASA-NTV1-HLS/master.m3u8';

    // No guessing: return null so the system never plays an unrelated channel
    return null;
}

function findFallbackStreamForChannel(channelId, channelName) {
    return resolveStreamByName(channelName, channelId);
}

function readJsonBody(req) {
    return new Promise((resolve) => {
        let body = '';
        req.on('data', chunk => {
            body += chunk;
            if (body.length > 2e6) req.destroy();
        });
        req.on('end', () => {
            try {
                resolve(body ? JSON.parse(body) : {});
            } catch (e) {
                resolve({});
            }
        });
        req.on('error', () => resolve({}));
    });
}

function makeHttpsRequest(options, postData) {
    return new Promise((resolve, reject) => {
        const req = https.request(options, (res) => {
            let data = '';
            res.on('data', chunk => { data += chunk; });
            res.on('end', () => {
                resolve({ statusCode: res.statusCode, headers: res.headers, body: data });
            });
        });
        req.on('error', (err) => reject(err));
        req.setTimeout(8000, () => {
            req.abort();
            reject(new Error('Request timeout'));
        });
        if (postData) {
            req.write(postData);
        }
        req.end();
    });
}


// ==================== HTTP SERVER ====================
const server = http.createServer(async (req, res) => {
    const parsedUrl = url.parse(req.url, true);
    let pathname = parsedUrl.pathname;

    res.setHeader('Access-Control-Allow-Origin', '*');
    res.setHeader('Access-Control-Allow-Methods', 'GET, POST, OPTIONS');
    res.setHeader('Access-Control-Allow-Headers', 'Content-Type, Authorization');

    if (req.method === 'OPTIONS') {
        res.writeHead(200);
        res.end();
        return;
    }

    // ==================== AUTO-DISCOVERY & HEALTH ENDPOINTS ====================
    // 0. Instant Auto-Discovery Beacon for Android TV & Local Clients
    if (pathname === '/api/discovery' || pathname === '/api/ping') {
        const os = require('os');
        res.writeHead(200, {
            'Content-Type': 'application/json',
            'Access-Control-Allow-Origin': '*',
            'Cache-Control': 'no-cache'
        });
        res.end(JSON.stringify({
            service: 'AstraTV',
            version: '2.0',
            hostname: os.hostname(),
            port: PORT,
            timestamp: Date.now()
        }));
        return;
    }

    // ==================== XTREAM API ENDPOINTS ====================

    // 1. Status
    if (pathname === '/api/xtream/status' || pathname === '/api/status') {
        loadRealChannels();
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
            status: 'Active',
            provider: 'Indian Live Channels (Direct CDN)',
            serverUrl: 'Direct Broadcaster CDNs',
            totalChannels: realChannelsList.length,
            categoriesCount: (indianCategories && indianCategories.length) || 50,
            syncedAt: new Date().toISOString()
        }));
        return;
    }

    // 1b. Update Xtream Config dynamically
    if (pathname === '/api/xtream/config' && req.method === 'POST') {
        const body = await readJsonBody(req);
        if (body.server && body.username) {
            xtreamConfig.server = body.server.replace(/\/+$/, '');
            xtreamConfig.username = body.username;
            if (body.password !== undefined) xtreamConfig.password = body.password;
            if (body.providerName) xtreamConfig.providerName = body.providerName;
            try {
                fs.writeFileSync(CONFIG_PATH, JSON.stringify(xtreamConfig, null, 2), 'utf8');
                console.log(`[Config] Updated Xtream configuration: ${xtreamConfig.server}`);
            } catch (e) {
                console.error("[Config] Error writing xtream_config.json:", e.message);
            }
            res.writeHead(200, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({ success: true, config: xtreamConfig }));
            return;
        }
    }

    // 2. Ordered Categories (Indian Live TV Categories)
    if (pathname === '/api/xtream/categories' || pathname === '/api/categories') {
        loadRealChannels();
        if (indianCategories && indianCategories.length > 0) {
            res.writeHead(200, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify(indianCategories));
            return;
        }
        if (realChannelsList && realChannelsList.length > 0) {
            const catCounts = {};
            realChannelsList.forEach(c => {
                const cat = c.category || 'General';
                catCounts[cat] = (catCounts[cat] || 0) + 1;
            });

            const orderedList = [
                { id: 'all', name: `⭐ ALL INDIAN CHANNELS (${realChannelsList.length})`, count: realChannelsList.length }
            ];

            Object.entries(catCounts).forEach(([catName, count]) => {
                const catId = catName.toLowerCase().replace(/[^a-z0-9]/g, '-');
                orderedList.push({
                    id: catId,
                    name: catName,
                    count: count
                });
            });

            res.writeHead(200, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify(orderedList));
            return;
        }

        if (!cachedData) {
            res.writeHead(503, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({ error: 'Cache initializing' }));
            return;
        }

        const counts = {};
        cachedData.streams.forEach(s => {
            counts[s.category_id] = (counts[s.category_id] || 0) + 1;
        });

        // Curated Priority Category IDs
        const priorityOrder = [
            'top30', // Custom Top 30 Hindi
            '338',   // INDIA | ENTERTAINMENT
            '339',   // INDIA | HINDI MOVIES
            '5',     // SPORTS | CRICKET
            '356',   // SPORTS | INDIA
            '77',    // INDIA | NEWS
            '337',   // INDIA | DOCUMENTARY
            '341',   // INDIA | MUSIC
            '32',    // INDIA | KIDS
            '282',   // HINDI | MOVIES 24/7
            '283',   // HINDI | WEB SERIES 24/7
            '578',   // REAL 4K | 2160P
            '190',   // PPV | LIVE EVENTS
            '837'    // BIGG BOSS 24X7
        ];

        const catMap = {};
        cachedData.categories.forEach(c => { catMap[c.category_id] = c; });

        const orderedList = [];

        orderedList.push({
            id: 'top30',
            name: '⭐ TOP 30 HINDI (FHD)',
            count: TOP_30_HINDI_IDS.length
        });

        priorityOrder.forEach(id => {
            if (id !== 'top30' && catMap[id] && counts[id]) {
                orderedList.push({
                    id: id,
                    name: catMap[id].category_name,
                    count: counts[id]
                });
            }
        });

        cachedData.categories.forEach(c => {
            if (!priorityOrder.includes(c.category_id) && counts[c.category_id]) {
                orderedList.push({
                    id: c.category_id,
                    name: c.category_name,
                    count: counts[c.category_id]
                });
            }
        });

        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify(orderedList));
        return;
    }

    // 3. Channels Query (Category, Search, Limit, Offset)
    if (pathname === '/api/xtream/channels' || pathname === '/api/channels') {
        loadRealChannels();
        if (realChannelsList && realChannelsList.length > 0) {
            const categoryId = (parsedUrl.query.category_id || parsedUrl.query.category || 'all').toLowerCase();
            const search = (parsedUrl.query.search || '').trim().toLowerCase();
            const limit = parseInt(parsedUrl.query.limit || '500', 10);
            const offset = parseInt(parsedUrl.query.offset || '0', 10);

            let matched = realChannelsList;
            if (categoryId && categoryId !== 'all') {
                if (categoryId === 'top30') {
                    matched = realChannelsList.slice(0, 30);
                } else if (categoryId === 'fav') {
                    matched = realChannelsList.filter(c => c && c.isFavorite);
                } else if (categoryId === 'hindi') {
                    matched = realChannelsList.filter(c => c && c.language === 'Hindi');
                } else if (categoryId === 'marathi') {
                    matched = realChannelsList.filter(c => c && c.language === 'Marathi');
                } else {
                    matched = realChannelsList.filter(c => 
                        (c.genreId && c.genreId.toLowerCase() === categoryId) ||
                        (c.categoryId && c.categoryId.toLowerCase() === categoryId) || 
                        (c.category && c.category.toLowerCase().replace(/[^a-z0-9]/g, '-') === categoryId) ||
                        (c.category && c.category.toLowerCase().includes(categoryId)) ||
                        (c.genre && c.genre.toLowerCase() === categoryId)
                    );
                }
            }

            if (search) {
                matched = matched.filter(c => 
                    (c.name && c.name.toLowerCase().includes(search)) || 
                    (c.category && c.category.toLowerCase().includes(search)) ||
                    (String(c.number) === search)
                );
            }

            const totalCount = matched.length;
            const pageItems = limit > 0 ? matched.slice(offset, offset + limit) : matched;
            res.writeHead(200, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({
                total: totalCount,
                limit: limit,
                offset: offset,
                channels: pageItems
            }));
            return;
        }

        if (!cachedData) {
            res.writeHead(503, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({ error: 'Cache not ready' }));
            return;
        }

        const categoryId = parsedUrl.query.category_id || parsedUrl.query.category;
        const search = (parsedUrl.query.search || '').trim().toLowerCase();
        const limit = parseInt(parsedUrl.query.limit || '150', 10);
        const offset = parseInt(parsedUrl.query.offset || '0', 10);

        const catMap = {};
        cachedData.categories.forEach(c => { catMap[c.category_id] = c.category_name; });

        let filtered = [];

        if (categoryId === 'top30') {
            TOP_30_HINDI_IDS.forEach(id => {
                const s = cachedData.streams.find(item => item.stream_id === id);
                if (s) filtered.push(s);
            });
        } else if (categoryId && categoryId !== 'all') {
            filtered = cachedData.streams.filter(s => s.category_id === categoryId);
        } else {
            const topSet = new Set(TOP_30_HINDI_IDS);
            const topStreams = cachedData.streams.filter(s => topSet.has(s.stream_id));
            const remaining = cachedData.streams.filter(s => !topSet.has(s.stream_id));
            filtered = [...topStreams, ...remaining];
        }

        if (search) {
            filtered = cachedData.streams.filter(s => {
                const sId = Number(s.stream_id);
                const realName = realChannelMap.has(sId) ? realChannelMap.get(sId).name : s.name;
                return realName.toLowerCase().includes(search) || s.name.toLowerCase().includes(search);
            });
        }

        const totalCount = filtered.length;
        const pageItems = filtered.slice(offset, offset + limit).map((s, idx) => formatStream(s, offset + idx, catMap));

        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
            total: totalCount,
            limit: limit,
            offset: offset,
            channels: pageItems
        }));
        return;
    }

    // 3b. Reload Channels dynamically
    if (pathname === '/api/channels/reload' || pathname === '/api/xtream/reload') {
        loadRealChannels(true);
        loadTopChannels();
        loadJioPlusData(true);
        loadSonyZeeStarData(true);
        eliteStreamsProvider.loadCache();
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({ success: true, count: realChannelsList.length, channels: realChannelsList }));
        return;
    }

    // 3c. Automated FHD Verifier Job Status
    if (pathname === '/api/channels/status' || pathname === '/api/fhd/status') {
        const jobStatus = getFhdJobStatus();
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
            provider: 'Indian Live TV (Direct Broadcaster CDNs)',
            quality: '1080p Full HD',
            totalChannels: realChannelsList ? realChannelsList.length : 0,
            job: jobStatus
        }));
        return;
    }

    // 3d. Trigger Immediate FHD Auto-Verification Job
    if (pathname === '/api/channels/auto-verify' || pathname === '/api/fhd/verify') {
        runFhdVerificationJob().then(result => {
            loadRealChannels(true);
            console.log(`[AutoJob] Verification trigger finished: ${realChannelsList.length} channels ready.`);
        }).catch(err => {
            console.error('[AutoJob] Verification trigger error:', err);
        });

        res.writeHead(202, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
            status: 'started',
            message: '1080p FHD channel verification job started in background. In-memory channels will refresh automatically.',
            currentChannels: realChannelsList ? realChannelsList.length : 0
        }));
        return;
    }

    // 4. Initial Lineup
    if (pathname === '/api/xtream/initial' || pathname === '/api/channels/initial') {
        loadRealChannels();
        if (realChannelsList && realChannelsList.length > 0) {
            res.writeHead(200, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify(realChannelsList));
            return;
        }

        if (!cachedData) {
            res.writeHead(503, { 'Content-Type': 'application/json' });
            res.end(JSON.stringify({ error: 'Cache not ready' }));
            return;
        }

        const catMap = {};
        cachedData.categories.forEach(c => { catMap[c.category_id] = c.category_name; });

        const topChannels = [];
        TOP_30_HINDI_IDS.forEach(id => {
            const s = cachedData.streams.find(item => item.stream_id === id);
            if (s) topChannels.push(s);
        });

        const extraNewsAnd4K = cachedData.streams.filter(s => 
            s.category_id === '77' || s.category_id === '578'
        ).slice(0, 30);

        const initialList = [...topChannels, ...extraNewsAnd4K];
        const formatted = initialList.map((s, idx) => formatStream(s, idx, catMap));

        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify(formatted));
        return;
    }

    // ==================== ELITESTREAMS API ENDPOINTS (HIGHEST QUALITY 1080P FHD) ====================

    // EliteStreams Status
    if (pathname === '/api/elitestreams/status') {
        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(eliteStreamsProvider.getStatus()));
        return;
    }

    // EliteStreams Refresh
    if (pathname === '/api/elitestreams/refresh' && (req.method === 'POST' || req.method === 'GET')) {
        try {
            console.log('[EliteStreams] Manual token & channel refresh requested...');
            await eliteStreamsProvider.syncChannels();
            res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({
                success: true,
                message: 'EliteStreams 1080p broadcast feeds & tokens successfully refreshed.',
                status: eliteStreamsProvider.getStatus()
            }));
        } catch (err) {
            res.writeHead(502, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ success: false, error: err.message }));
        }
        return;
    }

    // EliteStreams Config
    if (pathname === '/api/elitestreams/config') {
        if (req.method === 'POST') {
            const body = await readJsonBody(req);
            const updated = eliteStreamsProvider.saveConfig(body);
            res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ success: true, config: updated }));
            return;
        }
        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(eliteStreamsProvider.config));
        return;
    }

    // EliteStreams Categories
    if (pathname === '/api/elitestreams/categories') {
        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(eliteStreamsProvider.getCategories()));
        return;
    }

    // EliteStreams Channels List
    if (pathname === '/api/elitestreams/channels' || pathname === '/api/elitestreams/initial') {
        const categoryId = parsedUrl.query.category_id || 'all';
        const search = (parsedUrl.query.search || '').trim().toLowerCase();
        const limit = parseInt(parsedUrl.query.limit || '0', 10);
        const offset = parseInt(parsedUrl.query.offset || '0', 10);

        const result = eliteStreamsProvider.getChannels({
            category_id: categoryId,
            search: search,
            limit: limit,
            offset: offset
        });

        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(pathname === '/api/elitestreams/initial' ? result.channels : result));
        return;
    }

    // EliteStreams ClearKey Proxy
    const eliteKeyMatch = pathname.match(/^\/api\/elitestreams\/key\/([^\/]+)$/);
    if (eliteKeyMatch) {
        const channelId = eliteKeyMatch[1];
        const keyData = await eliteStreamsProvider.getKey(channelId);
        if (keyData) {
            res.writeHead(200, {
                'Content-Type': 'application/json',
                'Access-Control-Allow-Origin': '*',
                'Cache-Control': 'public, max-age=1800'
            });
            res.end(JSON.stringify(keyData));
        } else {
            res.writeHead(404, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: 'ClearKey not found for channel' }));
        }
        return;
    }

    // EliteStreams Live Stream Manifest Resolver & Rewriter (.mpd)
    const eliteLiveMpdMatch = pathname.match(/^\/api\/elitestreams\/live\/([^\/]+)\.mpd$/);
    if (eliteLiveMpdMatch) {
        const channelId = String(eliteLiveMpdMatch[1]).replace(/^elite-/, '');
        const ch = eliteStreamsProvider.getChannel(channelId);
        if (!ch || (!ch.directStreamUrl && !ch.streamUrl)) {
            res.writeHead(404, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: 'EliteStreams channel or stream URL not found' }));
            return;
        }

        let directTargetUrl = ch.directStreamUrl || ch.streamUrl;
        if (ch.cookie) {
            const aclM = ch.cookie.match(/acl=([^~*]+)/);
            const tokenM = ch.cookie.match(/__hdnea__=([^;\r\n\s]+)/);
            if (aclM && tokenM) {
                const aclPath = aclM[1].replace(/\/+$/, '');
                directTargetUrl = `https://jiotvpllive.cdn.jio.com${aclPath}/index.mpd?__hdnea__=${tokenM[1]}`;
            } else if (tokenM && !directTargetUrl.includes('__hdnea__=')) {
                const tokenStr = `__hdnea__=${tokenM[1]}`;
                const cleanUrl = directTargetUrl.replace(/([^:])\/\/+/g, '$1/');
                directTargetUrl = `${cleanUrl}${cleanUrl.includes('?') ? '&' : '?'}${tokenStr}`;
            }
        }

        try {
            const reqUrl = directTargetUrl;
            const reqHeaders = { 'User-Agent': 'plaYtv/7.1.5' };
            if (ch.cookie) reqHeaders['Cookie'] = ch.cookie;

            const parsedObj = new URL(reqUrl);
            const client = parsedObj.protocol === 'https:' ? https : http;

            client.get(reqUrl, { headers: reqHeaders }, (cRes) => {
                if (cRes.statusCode >= 300 && cRes.statusCode < 400 && cRes.headers.location) {
                    res.writeHead(302, { 'Location': cRes.headers.location, 'Access-Control-Allow-Origin': '*' });
                    res.end();
                    return;
                }
                // If upstream returns 403 or non-200 (e.g. cloud datacenter IP blocked by Jio CDN),
                // redirect client directly so the residential/mobile Indian IP plays without block!
                if (cRes.statusCode !== 200) {
                    console.warn(`[EliteStreams] Upstream returned ${cRes.statusCode} for ${channelId}, redirecting client to direct CDN URL...`);
                    res.writeHead(302, { 'Location': directTargetUrl, 'Access-Control-Allow-Origin': '*' });
                    res.end();
                    return;
                }
                let mpd = '';
                cRes.on('data', chunk => mpd += chunk);
                cRes.on('end', () => {
                    if (!mpd || mpd.trim().length === 0 || !mpd.includes('<MPD')) {
                        console.warn(`[EliteStreams] Empty or non-MPD response from upstream for ${channelId}, redirecting to direct CDN URL...`);
                        res.writeHead(302, { 'Location': directTargetUrl, 'Access-Control-Allow-Origin': '*' });
                        res.end();
                        return;
                    }

                    let rewritten = mpd;
                    let baseDash = '';
                    const aclM = (ch.cookie || directTargetUrl || '').match(/acl=([^~*]+)/);
                    if (aclM) {
                        const aclPath = aclM[1].replace(/\/+$/, '');
                        baseDash = `https://jiotvpllive.cdn.jio.com${aclPath}/dash/`;
                    } else {
                        const cleanUrl = reqUrl.replace(/([^:])\/\/+/g, '$1/').split('?')[0];
                        baseDash = cleanUrl.replace(/index\.mpd.*$/, 'dash/').replace(/\/+dash\/+$/, '/dash/');
                    }

                    if (rewritten.includes('<BaseURL>dash/</BaseURL>')) {
                        rewritten = rewritten.replace(/<BaseURL>dash\/<\/BaseURL>/g, `<BaseURL>${baseDash}</BaseURL>`);
                    } else if (rewritten.includes('<BaseURL>')) {
                        rewritten = rewritten.replace(/<BaseURL>[^<]*<\/BaseURL>/g, `<BaseURL>${baseDash}</BaseURL>`);
                    } else {
                        rewritten = rewritten.replace(/<MPD([^>]*)>/, `<MPD$1>\n  <BaseURL>${baseDash}</BaseURL>`);
                    }

                    // Convert Widevine UUID to ClearKey UUID for Shaka Player
                    rewritten = rewritten.replace(/urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED/gi, 'urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b');

                    // Inject __hdnea__ token into segment templates if cookie has it
                    if (ch.cookie && ch.cookie.includes('__hdnea__=')) {
                        const m = ch.cookie.match(/__hdnea__=([^;\r\n\s]+)/);
                        if (m) {
                            const tokenStr = `__hdnea__=${m[1]}`.replace(/&/g, '&amp;');
                            rewritten = rewritten.replace(/initialization="([^"?]+)(?:\?[^"]*)?"/g, (match, p1) => `initialization="${p1}?${tokenStr}"`);
                            rewritten = rewritten.replace(/media="([^"?]+)(?:\?[^"]*)?"/g, (match, p1) => `media="${p1}?${tokenStr}"`);
                        }
                    }

                    res.writeHead(200, {
                        'Content-Type': 'application/dash+xml',
                        'Access-Control-Allow-Origin': '*',
                        'Cache-Control': 'no-cache'
                    });
                    res.end(rewritten);
                });
            }).on('error', (err) => {
                console.warn(`[EliteStreams] CDN fetch error for ${channelId}:`, err.message);
                res.writeHead(302, { 'Location': directTargetUrl, 'Access-Control-Allow-Origin': '*' });
                res.end();
            });
        } catch (e) {
            console.error(`[EliteStreams] Manifest error for ${channelId}:`, e.message);
            res.writeHead(302, { 'Location': directTargetUrl, 'Access-Control-Allow-Origin': '*' });
            res.end();
        }
        return;
    }

    // EliteStreams HLS Stream Proxy/Redirect (.m3u8)
    const eliteLiveHlsMatch = pathname.match(/^\/api\/elitestreams\/live\/([^\/]+)\.m3u8$/);
    if (eliteLiveHlsMatch) {
        const channelId = String(eliteLiveHlsMatch[1]).replace(/^elite-/, '');
        const ch = eliteStreamsProvider.getChannel(channelId);
        if (ch && ch.directStreamUrl) {
            res.writeHead(302, { 'Location': ch.directStreamUrl, 'Access-Control-Allow-Origin': '*' });
            res.end();
        } else {
            res.writeHead(404, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: 'Stream not found' }));
        }
        return;
    }

    // ==================== JIO TV PLUS API ENDPOINTS (PLUSTV PROVIDER) ====================

    // 13. Jio TV Plus Status
    if (pathname === '/api/jioplus/status' || pathname === '/api/plustv/status') {
        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(jioTvPlusProvider.getStatus()));
        return;
    }

    // 13b. Manual Force Refresh Endpoint
    if ((pathname === '/api/jioplus/refresh' || pathname === '/api/plustv/refresh') && (req.method === 'POST' || req.method === 'GET')) {
        try {
            console.log('[Jio TV Plus] Manual refresh requested...');
            await jioTvPlusProvider.syncPlaylist();
            res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({
                success: true,
                message: 'Jio TV Plus catalog successfully refreshed via jiotvplus_sources.js.',
                status: jioTvPlusProvider.getStatus()
            }));
        } catch (err) {
            res.writeHead(502, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ success: false, error: err.message }));
        }
        return;
    }

    // 13c. Configure Auto-Reload on Startup & 6-12 Hour Refresh Interval
    if (pathname === '/api/jioplus/config') {
        if (req.method === 'POST') {
            const body = await readJsonBody(req);
            const updated = jioTvPlusProvider.saveConfig(body);
            res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ success: true, config: updated, status: jioTvPlusProvider.getStatus() }));
            return;
        } else {
            res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ config: jioTvPlusProvider.config, status: jioTvPlusProvider.getStatus() }));
            return;
        }
    }

    // 13c. Jio TV Plus Categories
    if (pathname === '/api/jioplus/categories' || pathname === '/api/plustv/categories') {
        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(jioTvPlusProvider.getCategories()));
        return;
    }

    // 14. Jio TV Plus Channels List
    if (pathname === '/api/jioplus/channels' || pathname === '/api/jioplus/initial' || pathname === '/api/plustv/channels') {
        const categoryId = parsedUrl.query.category_id || 'all';
        const search = (parsedUrl.query.search || '').trim().toLowerCase();
        const limit = parseInt(parsedUrl.query.limit || '0', 10);
        const offset = parseInt(parsedUrl.query.offset || '0', 10);

        const result = jioTvPlusProvider.getChannels({
            category_id: categoryId,
            search,
            limit,
            offset
        });

        res.writeHead(200, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
        res.end(JSON.stringify(pathname === '/api/jioplus/initial' ? result.channels : result));
        return;
    }

    // 15. Jio TV Plus Clearkey Proxy
    const jioPlusKeyMatch = pathname.match(/^\/api\/(?:jioplus|plustv)\/key\/([^\/]+)$/);
    if (jioPlusKeyMatch) {
        const channelId = jioPlusKeyMatch[1];
        const keyData = await jioTvPlusProvider.getKey(channelId);
        if (keyData) {
            res.writeHead(200, {
                'Content-Type': 'application/json',
                'Access-Control-Allow-Origin': '*',
                'Cache-Control': 'public, max-age=900'
            });
            res.end(JSON.stringify(keyData));
        } else {
            res.writeHead(404, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: 'License key not found for channel' }));
        }
        return;
    }

    // 16. Jio TV Plus Live Stream Manifest Resolver (PlusTvProvider)
    const jioPlusLiveMatch = pathname.match(/^\/api\/(?:jioplus|plustv)\/live\/([^\/]+)\.mpd$/);
    if (jioPlusLiveMatch) {
        const channelId = String(jioPlusLiveMatch[1]).replace(/^(jioplus|plustv)-/, '');
        try {
            const resolved = await jioTvPlusProvider.resolveStream(channelId);
            const sep = resolved.mpd_url.includes('?') ? '&' : '?';
            const signedMpdUrl = resolved.cookie ? `${resolved.mpd_url}${sep}${resolved.cookie}` : resolved.mpd_url;
            res.writeHead(302, {
                'Location': signedMpdUrl,
                'Access-Control-Allow-Origin': '*',
                'Cache-Control': 'no-cache'
            });
            res.end();
        } catch (e) {
            console.error(`[Jio TV Plus] Resolve error for ${channelId}:`, e.message);
            res.writeHead(502, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: e.message }));
        }
        return;
    }

    // ==================== JIO TV PLUS UNENCRYPTED HLS RELAY (FOR SAMSUNG TV AVPLAY) ====================
    if (pathname.startsWith('/api/jioplus/hls/')) {
        const parts = pathname.replace('/api/jioplus/hls/', '').split('/').filter(Boolean);
        const channelId = String(parts[0] || '').replace(/^(jioplus|plustv)-/, '');
        const fileName = parts[1] || 'stream.m3u8';
        if (!channelId) {
            res.writeHead(400, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: 'Missing channelId' }));
            return;
        }
        if (!global.__jioHlsJobs) global.__jioHlsJobs = {};
        const jobMap = global.__jioHlsJobs;
        const outDir = path.join(os.tmpdir(), 'astratv-jio-hls', channelId);
        fs.mkdirSync(outDir, { recursive: true });
        const m3u8Path = path.join(outDir, 'stream.m3u8');

        const ensureJioHlsJob = async () => {
            const existing = jobMap[channelId];
            if (existing && existing.proc && !existing.proc.killed) {
                existing.lastAccess = Date.now();
                return existing;
            }
            const resolved = await jioTvPlusProvider.resolveStream(channelId);
            const sep = resolved.mpd_url.includes('?') ? '&' : '?';
            const signedMpdUrl = resolved.cookie ? `${resolved.mpd_url}${sep}${resolved.cookie}` : resolved.mpd_url;
            const keyMap = {};
            if (typeof resolved.all_keys === 'string') {
                for (const pair of resolved.all_keys.split(',')) {
                    const [kid, k] = pair.split(':').map(s => s.trim().toLowerCase());
                    if (/^[0-9a-f]{32}$/.test(kid) && /^[0-9a-f]{32}$/.test(k)) keyMap[kid] = k;
                }
            }
            let aKey = resolved.key;
            let vKey = resolved.key;
            try {
                const mpdXml = await new Promise((resolveXml, rejectXml) => {
                    https.get(signedMpdUrl, { headers: { 'User-Agent': 'Mozilla/5.0' }, timeout: 8000 }, rXml => {
                        let b = '';
                        rXml.on('data', d => b += d);
                        rXml.on('end', () => resolveXml(b));
                    }).on('error', rejectXml);
                });
                const audioSet = mpdXml.match(/<AdaptationSet[^>]*contentType="audio"[\s\S]*?<\/AdaptationSet>/i);
                const videoSet = mpdXml.match(/<AdaptationSet[^>]*contentType="video"[\s\S]*?<\/AdaptationSet>/i);
                const aKidM = audioSet && audioSet[0].match(/cenc:default_KID="([^"]+)"/i);
                const vKidM = videoSet && videoSet[0].match(/cenc:default_KID="([^"]+)"/i);
                const aKid = aKidM ? aKidM[1].replace(/-/g, '').toLowerCase() : '';
                const vKid = vKidM ? vKidM[1].replace(/-/g, '').toLowerCase() : '';
                if (aKid && keyMap[aKid]) aKey = keyMap[aKid];
                else {
                    const vals = Object.values(keyMap);
                    if (vals.length > 0) aKey = vals[vals.length - 1];
                }
                if (vKid && keyMap[vKid]) vKey = keyMap[vKid];
            } catch (e) {}

            try {
                for (const f of fs.readdirSync(outDir)) fs.unlinkSync(path.join(outDir, f));
            } catch (e) {}

            const args = [
                '-hide_banner', '-loglevel', 'warning',
                '-cenc_decryption_key', aKey, '-i', signedMpdUrl,
                '-cenc_decryption_key', vKey, '-i', signedMpdUrl,
                '-map', '0:a:0', '-map', '1:v:0',
                '-c', 'copy', '-f', 'hls',
                '-hls_time', '4', '-hls_list_size', '8',
                '-hls_flags', 'independent_segments+delete_segments+omit_endlist+temp_file',
                '-hls_segment_filename', path.join(outDir, 'seg_%05d.ts'),
                m3u8Path
            ];
            console.log(`[JioHLS] Starting FFmpeg decrypt+HLS for ${channelId}`);
            const proc = spawn(FFMPEG_BIN, args, { windowsHide: true });
            const job = { proc, lastAccess: Date.now(), stopping: false };
            jobMap[channelId] = job;
            proc.stderr.on('data', d => {
                const msg = d.toString().trim();
                if (msg) console.log(`[JioHLS:${channelId}] ${msg}`);
            });
            proc.on('exit', () => {
                if (jobMap[channelId] === job) delete jobMap[channelId];
            });
            if (!global.__jioHlsSweeper) {
                global.__jioHlsSweeper = setInterval(() => {
                    const now = Date.now();
                    for (const id of Object.keys(jobMap)) {
                        const j = jobMap[id];
                        if (now - j.lastAccess > 5 * 60 * 1000) {
                            j.stopping = true;
                            try { j.proc.kill('SIGTERM'); } catch (e) {}
                            delete jobMap[id];
                        }
                    }
                }, 30000);
            }
            return job;
        };

        try {
            const job = await ensureJioHlsJob();
            job.lastAccess = Date.now();
            if (fileName === 'stream.m3u8') {
                const waitStart = Date.now();
                const trySend = () => {
                    if (fs.existsSync(m3u8Path)) {
                        const txt = fs.readFileSync(m3u8Path, 'utf8');
                        if (txt.includes('.ts')) {
                            res.writeHead(200, {
                                'Content-Type': 'application/vnd.apple.mpegurl',
                                'Access-Control-Allow-Origin': '*',
                                'Cache-Control': 'no-cache, no-store, must-revalidate'
                            });
                            res.end(txt);
                            return;
                        }
                    }
                    if (Date.now() - waitStart > 20000) {
                        res.writeHead(504, { 'Content-Type': 'text/plain', 'Access-Control-Allow-Origin': '*' });
                        res.end('JioHLS startup timed out');
                        return;
                    }
                    setTimeout(trySend, 400);
                };
                trySend();
                return;
            }
            const safeFile = path.basename(fileName);
            const segPath = path.join(outDir, safeFile);
            if (!safeFile.endsWith('.ts') || !fs.existsSync(segPath)) {
                res.writeHead(404, { 'Content-Type': 'text/plain', 'Access-Control-Allow-Origin': '*' });
                res.end('Segment not found');
                return;
            }
            res.writeHead(200, { 'Content-Type': 'video/mp2t', 'Access-Control-Allow-Origin': '*', 'Cache-Control': 'no-cache' });
            fs.createReadStream(segPath).pipe(res);
        } catch (err) {
            res.writeHead(502, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: err.message }));
        }
        return;
    }

    // ==================== SONY · ZEE · STAR EXCLUSIVE PLAYLIST API ====================
    // 17. Status
    if (pathname === '/api/sonyzeestar/status') {
        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify({
            status: 'Active',
            provider: 'Sony · Zee · Star',
            totalChannels: sonyZeeStarChannels.length,
            hd1080pChannels: sonyZeeStarChannels.filter(c => c.resolution.includes('1080p')).length
        }));
        return;
    }

    // 18. Categories
    if (pathname === '/api/sonyzeestar/categories') {
        const counts = {};
        sonyZeeStarChannels.forEach(c => {
            const cat = c.category || 'General';
            counts[cat] = (counts[cat] || 0) + 1;
        });

        const sonyCount = sonyZeeStarChannels.filter(c => c.network === 'Sony Network').length;
        const starCount = sonyZeeStarChannels.filter(c => c.network === 'Star Network').length;
        const zeeCount = sonyZeeStarChannels.filter(c => c.network === 'Zee Network').length;
        const hdCount = sonyZeeStarChannels.filter(c => c.resolution.includes('1080p')).length;

        const categories = [
            { id: 'all', name: `⭐ ALL SONY · ZEE · STAR (${sonyZeeStarChannels.length})`, count: sonyZeeStarChannels.length },
            { id: '1080p', name: `💎 1080p FHD EXCLUSIVE (${hdCount})`, count: hdCount },
            { id: 'sports', name: `⚽ SPORTS (${counts['Sports'] || 0})`, count: counts['Sports'] || 0 },
            { id: 'movies', name: `🎬 MOVIES (${counts['Movies'] || 0})`, count: counts['Movies'] || 0 },
            { id: 'entertainment', name: `📺 ENTERTAINMENT (${counts['Entertainment'] || 0})`, count: counts['Entertainment'] || 0 },
            { id: 'sony', name: `🔴 SONY NETWORK (${sonyCount})`, count: sonyCount },
            { id: 'star', name: `⭐ STAR NETWORK (${starCount})`, count: starCount },
            { id: 'zee', name: `🔵 ZEE NETWORK (${zeeCount})`, count: zeeCount }
        ];

        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify(categories));
        return;
    }

    // 19. Channels
    if (pathname === '/api/sonyzeestar/channels' || pathname === '/api/sonyzeestar/initial') {
        const categoryId = (parsedUrl.query.category_id || 'all').toLowerCase();
        const search = (parsedUrl.query.search || '').trim().toLowerCase();

        let filtered = sonyZeeStarChannels;
        if (categoryId && categoryId !== 'all') {
            if (categoryId === '1080p') {
                filtered = filtered.filter(c => c.resolution.includes('1080p'));
            } else if (categoryId === 'sony') {
                filtered = filtered.filter(c => c.network === 'Sony Network');
            } else if (categoryId === 'star') {
                filtered = filtered.filter(c => c.network === 'Star Network');
            } else if (categoryId === 'zee') {
                filtered = filtered.filter(c => c.network === 'Zee Network');
            } else {
                filtered = filtered.filter(c => 
                    c.categoryId === categoryId || 
                    (c.category && c.category.toLowerCase().replace(/[^a-z0-9]/g, '-') === categoryId)
                );
            }
        }

        if (search) {
            filtered = filtered.filter(c => 
                (c.name && c.name.toLowerCase().includes(search)) || 
                (c.category && c.category.toLowerCase().includes(search)) ||
                (c.network && c.network.toLowerCase().includes(search)) ||
                (String(c.number) === search)
            );
        }

        res.writeHead(200, { 'Content-Type': 'application/json' });
        res.end(JSON.stringify(pathname === '/api/sonyzeestar/initial' ? filtered : {
            total: filtered.length,
            channels: filtered
        }));
        return;
    }

    // 20. Direct M3U8 Playlist file endpoint
    if (pathname === '/api/sonyzeestar/playlist.m3u8' || pathname === '/sony_zee_star_1080p.m3u8') {
        const m3uPath = path.join(__dirname, 'sony_zee_star_1080p.m3u8');
        if (fs.existsSync(m3uPath)) {
            res.writeHead(200, {
                'Content-Type': 'application/x-mpegurl',
                'Access-Control-Allow-Origin': '*',
                'Content-Disposition': 'inline; filename="sony_zee_star_1080p.m3u8"'
            });
            fs.createReadStream(m3uPath).pipe(res);
            return;
        }
    }


    // 12. Xtream Live Stream Direct Resolver & Redirect Proxy (Instant Zap)
    const xtreamLiveMatch = pathname.match(/^\/api\/live\/(\d+)\.m3u8/);
    if (xtreamLiveMatch) {
        const streamId = parseInt(xtreamLiveMatch[1], 10);
        let resolvedUrl = LIVEBOX_EXACT_STREAMS[streamId];
        if (!resolvedUrl) {
            let chName = null;
            if (realChannelMap.has(streamId)) {
                const rc = realChannelMap.get(streamId);
                chName = rc.name;
                resolvedUrl = rc.directStreamUrl || rc.streamUrl;
            } else if (cachedData && cachedData.streams) {
                const found = cachedData.streams.find(s => Number(s.stream_id) === streamId);
                if (found) chName = found.name;
            }
            if (!resolvedUrl) {
                resolvedUrl = resolveStreamByName(chName, streamId);
            }
        }

        console.log(`[Livebox Proxy] Channel ${streamId} -> ${resolvedUrl}`);
        res.writeHead(302, {
            'Location': resolvedUrl,
            'Access-Control-Allow-Origin': '*',
            'Cache-Control': 'public, max-age=180'
        });
        res.end();
        return;
    }

    // ==================== FFMPEG HLS RESTREAMER (/api/restream/:id/...) ====================
    if (pathname.startsWith('/api/restream/')) {
        const parts = pathname.replace('/api/restream/', '').split('/').filter(Boolean);
        const streamId = parts[0];
        const fileName = parts[1] || 'stream.m3u8';
        const RESTREAM_SOURCES = {
            star_sports_1_hd: 'http://rgkkw.live/live/1Aoen7elp5/IgMJ60tmAa/9397.ts',
            star_sports_select_2: 'https://rgkkw.live/live/1Aoen7elp5/IgMJ60tmAa/148801.ts',
            sony_sports_ten_3: 'http://rgkkw.live:8080/live/4dfoydR2gZ/clever3still/98863.ts'
        };
        const upstreamUrl = RESTREAM_SOURCES[streamId];
        if (!upstreamUrl) {
            res.writeHead(404, { 'Content-Type': 'application/json', 'Access-Control-Allow-Origin': '*' });
            res.end(JSON.stringify({ error: 'Unknown restream channel id' }));
            return;
        }
        if (!global.__restreamJobs) global.__restreamJobs = {};
        const jobMap = global.__restreamJobs;
        const outDir = path.join(os.tmpdir(), 'astratv-restream', streamId);
        fs.mkdirSync(outDir, { recursive: true });
        const m3u8Path = path.join(outDir, 'stream.m3u8');

        function startFfmpegJob() {
            const existing = jobMap[streamId];
            if (existing && existing.proc && !existing.proc.killed) {
                existing.lastAccess = Date.now();
                return existing;
            }
            try {
                for (const f of fs.readdirSync(outDir)) {
                    fs.unlinkSync(path.join(outDir, f));
                }
            } catch (e) {}
            const args = [
                '-hide_banner', '-loglevel', 'warning',
                '-user_agent', 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36',
                '-reconnect', '1',
                '-reconnect_streamed', '1',
                '-reconnect_at_eof', '1',
                '-reconnect_delay_max', '2',
                '-rw_timeout', '10000000',
                '-i', upstreamUrl,
                '-c', 'copy',
                '-f', 'hls',
                '-hls_time', '4',
                '-hls_list_size', '8',
                '-hls_flags', 'independent_segments+delete_segments+omit_endlist+temp_file',
                '-hls_segment_filename', path.join(outDir, 'seg_%05d.ts'),
                m3u8Path
            ];
            console.log(`[Restream] Starting FFmpeg HLS job for ${streamId} -> ${upstreamUrl}`);
            const proc = spawn('ffmpeg', args, { windowsHide: true });
            const job = { proc, lastAccess: Date.now(), stopping: false };
            jobMap[streamId] = job;
            proc.stderr.on('data', d => {
                const msg = d.toString().trim();
                if (msg) console.log(`[Restream:${streamId}] ${msg}`);
            });
            proc.on('exit', (code) => {
                console.log(`[Restream] FFmpeg ${streamId} exited with code ${code}`);
                if (jobMap[streamId] === job) delete jobMap[streamId];
                if (!job.stopping && Date.now() - job.lastAccess < 60000) {
                    setTimeout(startFfmpegJob, 1500);
                }
            });
            if (!global.__restreamSweeper) {
                global.__restreamSweeper = setInterval(() => {
                    const now = Date.now();
                    for (const id of Object.keys(jobMap)) {
                        const j = jobMap[id];
                        if (now - j.lastAccess > 5 * 60 * 1000) {
                            console.log(`[Restream] Stopping idle job ${id}`);
                            j.stopping = true;
                            try { j.proc.kill('SIGTERM'); } catch (e) {}
                            delete jobMap[id];
                        }
                    }
                }, 30000);
            }
            return job;
        }

        const job = startFfmpegJob();
        job.lastAccess = Date.now();

        if (fileName === 'stream.m3u8') {
            const waitStart = Date.now();
            const trySendPlaylist = () => {
                if (fs.existsSync(m3u8Path)) {
                    const txt = fs.readFileSync(m3u8Path, 'utf8');
                    if (txt.includes('.ts')) {
                        res.writeHead(200, {
                            'Content-Type': 'application/vnd.apple.mpegurl',
                            'Access-Control-Allow-Origin': '*',
                            'Cache-Control': 'no-cache, no-store, must-revalidate'
                        });
                        res.end(txt);
                        return;
                    }
                }
                if (Date.now() - waitStart > 15000) {
                    res.writeHead(504, { 'Content-Type': 'text/plain', 'Access-Control-Allow-Origin': '*' });
                    res.end('FFmpeg restream startup timed out');
                    return;
                }
                setTimeout(trySendPlaylist, 400);
            };
            trySendPlaylist();
            return;
        }

        const safeFile = path.basename(fileName);
        const segPath = path.join(outDir, safeFile);
        if (!safeFile.endsWith('.ts') || !fs.existsSync(segPath)) {
            res.writeHead(404, { 'Content-Type': 'text/plain', 'Access-Control-Allow-Origin': '*' });
            res.end('Segment not found');
            return;
        }
        res.writeHead(200, {
            'Content-Type': 'video/mp2t',
            'Access-Control-Allow-Origin': '*',
            'Cache-Control': 'no-cache'
        });
        fs.createReadStream(segPath).pipe(res);
        return;
    }

    // ==================== TEST LOG RECEIVER ====================
    if (pathname === '/test_log_receiver' && req.method === 'POST') {
        let body = '';
        req.on('data', c => body += c);
        req.on('end', () => {
            console.log('>>> [BROWSER LOG]:', body);
            res.writeHead(200);
            res.end();
        });
        return;
    }

    // ==================== STATIC FILE SERVING ====================

    if (pathname === '/') pathname = '/index.html';
    let filePath = path.join(__dirname, 'www', pathname);
    if (!fs.existsSync(filePath)) {
        filePath = path.join(__dirname, pathname);
    }
    const ext = path.extname(filePath).toLowerCase();
    const contentType = MIME_TYPES[ext] || 'application/octet-stream';

    fs.readFile(filePath, (err, content) => {
        if (err) {
            if (err.code === 'ENOENT') {
                res.writeHead(404, { 'Content-Type': 'text/plain' });
                res.end('404 Not Found');
            } else {
                res.writeHead(500);
                res.end(`Server Error: ${err.code}`);
            }
        } else {
            const headers = { 'Content-Type': contentType };
            if (ext === '.html' || ext === '.js' || ext === '.css') {
                headers['Cache-Control'] = 'no-cache, no-store, must-revalidate';
            }
            res.writeHead(200, headers);
            res.end(content);
        }
    });
});

server.on('error', (err) => {
    if (err.code === 'EADDRINUSE') {
        console.warn(`\n⚠️  [Server] Port ${PORT} is already in use by an active instance.`);
        console.log(`👉 The active instance will continue serving at http://localhost:${PORT}\n`);
    } else {
        console.error('[Server] Fatal server error:', err);
    }
});

server.listen(PORT, () => {
    console.log(`🚀 AstraTV Server running at: http://localhost:${PORT}`);
    console.log(`🇮🇳 Indian Live TV Provider: Active (${realChannelsList.length} channels ready - Direct Broadcaster CDNs)`);
    console.log(`✨ Mode: Single Verified Working Playlist (Livebox & Jio TV Plus disabled)`);

    // Start background automated 1080p channel maintenance job
    const autoVerifyEnabled = process.env.AUTO_VERIFY !== 'false';
    const intervalHours = parseFloat(process.env.FHD_VERIFY_INTERVAL_HOURS || '6');
    if (autoVerifyEnabled) {
        scheduleFhdMaintenance(intervalHours, () => {
            loadRealChannels(true);
            console.log(`[AutoJob] Live server channels synchronized (${realChannelsList.length} active channels).`);
        });

        if (process.env.AUTO_VERIFY_ON_BOOT === 'true') {
            setTimeout(async () => {
                console.log('[AutoJob] Initial startup verification running in background...');
                await runFhdVerificationJob();
                loadRealChannels(true);
            }, 3000);
        }
    }
});

module.exports = server;
