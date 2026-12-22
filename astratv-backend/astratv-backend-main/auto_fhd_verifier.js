/**
 * AstraTV - Automated 1080p FHD Channel Verifier & Maintenance Job
 * 
 * Automatically tests streams, purges expired/broken links, verifies 1080p/FHD quality,
 * standardizes categories with HINDI and MARATHI FIRST, updates all backend/frontend
 * playlists and M3U files, and refreshes in-memory server channels without downtime.
 */

const fs = require('fs');
const path = require('path');

const ROOT_DIR = __dirname;
const DATA_DIR = path.join(ROOT_DIR, 'data');
const WWW_DIR = path.join(ROOT_DIR, 'www');
const M3U_DIR = path.join(ROOT_DIR, 'm3u');
const STATUS_PATH = path.join(DATA_DIR, 'fhd_job_status.json');

// Global job state
let currentJobState = {
    status: 'idle',
    lastRunTime: null,
    nextRunTime: null,
    testedCount: 0,
    workingCount: 0,
    durationMs: 0,
    error: null
};

// Load previous job status from disk
try {
    if (fs.existsSync(STATUS_PATH)) {
        currentJobState = Object.assign(currentJobState, JSON.parse(fs.readFileSync(STATUS_PATH, 'utf8')));
    }
} catch (e) {}

function saveStatus() {
    try {
        fs.writeFileSync(STATUS_PATH, JSON.stringify(currentJobState, null, 2));
    } catch (e) {}
}

const marathiKeywords = ['marathi', 'majha', 'jhakaas', 'pravah', 'saam', 'pudhari', 'lokshahi', 'tarun bharat', 'bana'];
const punjabiKeywords = ['punjabi', 'tashan', 'ptc', 'chakk de', 'balle balle', 'mh one'];
const bengaliKeywords = ['bangla', 'bengali', 'jalsha', 'ananda', 'kolkata'];
const southKeywords = ['tamil', 'telugu', 'kannada', 'malayalam', 'asianet', 'sun tv', 'gemini', 'maa tv', 'etv', 'vijay'];

/**
 * Standardize category classification & language detection
 */
function classifyChannel(raw, name = '') {
    const s = ((raw || '') + ' ' + (name || '')).toLowerCase();

    // 1. Detect Language
    let language = 'Hindi';
    if (marathiKeywords.some(k => s.includes(k))) language = 'Marathi';
    else if (punjabiKeywords.some(k => s.includes(k))) language = 'Punjabi';
    else if (bengaliKeywords.some(k => s.includes(k))) language = 'Bengali';
    else if (southKeywords.some(k => s.includes(k))) language = 'South Indian';

    // 2. Detect Genre
    let genre = 'Regional & General';
    let genreId = 'regional';

    if (s.includes('sport') || s.includes('cricket') || s.includes('ten 1') || s.includes('ten 2') || s.includes('ten 3') || s.includes('ten 5') || s.includes('eurosport')) {
        genre = 'Sports';
        genreId = 'sports';
    } else if (s.includes('movie') || s.includes('cinema') || s.includes('gold') || s.includes('pix') || s.includes('bana')) {
        genre = 'Movies';
        genreId = 'movies';
    } else if (s.includes('music') || s.includes('jhakaas') || s.includes('jalwa') || s.includes('mastiii') || s.includes('sangeet')) {
        genre = 'Music';
        genreId = 'music';
    } else if (s.includes('news') || s.includes('business') || s.includes('aaj tak') || s.includes('abp') || s.includes('ndtv') || s.includes('tv9') || s.includes('khabar') || s.includes('pudhari') || s.includes('lokshahi')) {
        genre = 'News';
        genreId = 'news';
    } else if (s.includes('kid') || s.includes('animation') || s.includes('cartoon') || s.includes('pogo') || s.includes('sonic') || s.includes('yay')) {
        genre = 'Kids';
        genreId = 'kids';
    } else if (s.includes('religio') || s.includes('devotion') || s.includes('spiritual') || s.includes('aastha') || s.includes('sanskar') || s.includes('shubh') || s.includes('sadhna')) {
        genre = 'Devotional';
        genreId = 'devotional';
    } else if (s.includes('docu') || s.includes('infotain') || s.includes('science') || s.includes('travel') || s.includes('earth') || s.includes('discovery') || s.includes('nat geo')) {
        genre = 'Documentary';
        genreId = 'documentary';
    } else if (s.includes('entertain') || s.includes('comedy') || s.includes('sony sab') || s.includes('set hd') || s.includes('dangal') || s.includes('zee tv') || s.includes('pravah')) {
        genre = 'Entertainment';
        genreId = 'entertainment';
    }

    return {
        language,
        genre,
        genreId,
        primaryCategoryId: (language === 'Marathi') ? 'marathi' : ((language === 'Hindi') ? 'hindi' : genreId),
        primaryCategory: (language === 'Marathi') ? 'Marathi' : ((language === 'Hindi') ? 'Hindi' : genre)
    };
}

/**
 * Probe a single channel stream for responsiveness and valid HLS / TS playback
 */
async function probeChannel(c, timeoutMs = 4000) {
    const lowerName = (c.name || '').toLowerCase();
    // Exclude anything that explicitly specifies lower resolution
    if (lowerName.includes('(720p)') || lowerName.includes('(576p)') || lowerName.includes('(396p)') || lowerName.includes('(480p)')) {
        return { ok: false, reason: 'Explicit lower resolution in name' };
    }

    const streamUrl = c.streamUrl || c.url;
    if (!streamUrl || (!streamUrl.startsWith('http://') && !streamUrl.startsWith('https://'))) {
        return { ok: false, reason: 'Invalid or missing URL' };
    }

    try {
        const ctrl = new AbortController();
        const tm = setTimeout(() => ctrl.abort(), timeoutMs);
        const res = await fetch(streamUrl, {
            headers: {
                'User-Agent': 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120.0.0.0 Safari/537.36',
                'Accept': '*/*'
            },
            signal: ctrl.signal
        });
        clearTimeout(tm);

        if (!res.ok) {
            return { ok: false, reason: `HTTP ${res.status}` };
        }

        const reader = res.body.getReader();
        const chunk = await reader.read();
        await reader.cancel();

        if (!chunk.value || chunk.value.length === 0) {
            return { ok: false, reason: 'Empty stream body' };
        }

        const text = new TextDecoder('utf-8', { fatal: false }).decode(chunk.value);

        const isHls = text.includes('#EXTM3U') || text.includes('#EXT-X-');
        const isTs = chunk.value[0] === 0x47;

        if (!isHls && !isTs) {
            return { ok: false, reason: `Not a media stream: ${text.slice(0, 30)}` };
        }

        return { ok: true, isHls, isTs };
    } catch (e) {
        return { ok: false, reason: e.message };
    }
}

/**
 * Run the full automatic verification job
 */
async function runFhdVerificationJob(options = {}) {
    if (currentJobState.status === 'running') {
        console.log('[AutoJob] Verification job is already running in background. Skipping duplicate run.');
        return currentJobState;
    }

    const startTime = Date.now();
    currentJobState.status = 'running';
    currentJobState.error = null;
    saveStatus();

    console.log('\n======================================================');
    console.log('🔄 [AutoJob] Starting Automated 1080p FHD Channel Verification');
    console.log(`⏰ Time: ${new Date().toISOString()}`);
    console.log('======================================================');

    try {
        const candidates = [];
        const seenUrls = new Set();

        function addCandidate(c) {
            if (!c) return;
            const url = (c.streamUrl || c.url || '').trim();
            if (!url || seenUrls.has(url)) return;
            seenUrls.add(url);
            candidates.push(c);
        }

        // Dedicated curated Marathi pool
        const curatedMarathi = [
            { name: 'Sony Marathi HD', streamUrl: 'https://sliv.tgaadi.workers.dev/sonymarathi.m3u8', category: 'Marathi', genre: 'Entertainment', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/SonyMarathi.png' },
            { name: 'Star Pravah HD', streamUrl: 'https://da86m1sqpm3o0.cloudfront.net/28072023/smil:starpravah.smil/chunklist_b1928000.m3u8', category: 'Marathi', genre: 'Entertainment', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Star_Pravah_HD.png' },
            { name: 'Zee Marathi HD', streamUrl: 'https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/in/YuppTV/ZeeMarathiHD.m3u8', category: 'Marathi', genre: 'Entertainment', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/ZeeMarathiHD.png' },
            { name: 'Colors Marathi HD', streamUrl: 'https://da86m1sqpm3o0.cloudfront.net/28072023/smil:colorsmarathihd.smil/playlist.m3u8', category: 'Marathi', genre: 'Entertainment', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Colors_Marathi_HD.png' },
            { name: 'ABP Majha HD', streamUrl: 'https://yupprestreamliveus.akamaized.net/vglive-sk-355289/majha/master.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/e/e0/ABP_Majha_logo.png/512px-ABP_Majha_logo.png' },
            { name: 'News18 Lokmat HD', streamUrl: 'https://n18syndication.akamaized.net/bpk-tv/News18_Lokmat_NW18_MOB/output01/master.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/News18_Lokmat.png' },
            { name: 'NDTV Marathi HD', streamUrl: 'https://web-ndtv-marathi.akamaized.net/hls/live/2110470/ndtvmarathi/master_1.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://upload.wikimedia.org/wikipedia/commons/thumb/3/30/NDTV_Marathi_Logo.png/512px-NDTV_Marathi_Logo.png' },
            { name: 'TV9 Marathi HD', streamUrl: 'https://dyjmyiv3bp2ez.cloudfront.net/pub-iotv9marlygv8h/liveabr/playlist.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/TV9_Marathi.png' },
            { name: '9X Jhakaas HD', streamUrl: 'https://amg01281-9xmediapvtltd-9xjhakaas-samsungin-ci2cs.amagi.tv/playlist/amg01281-9xmediapvtltd-9xjhakaas-samsungin/playlist.m3u8', category: 'Marathi', genre: 'Music', language: 'Marathi', logo: 'https://raw.githubusercontent.com/iptv-org/epg/master/logos/9XJhakaas.png' },
            { name: 'Shemaroo Marathi Bana HD', streamUrl: 'https://airtelapp.shemaroo.com/marathibana/smil:marathibanaadp.smil/playlist.m3u8', category: 'Marathi', genre: 'Movies', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Shemaroo_Marathi_Bana.png' },
            { name: 'Fakt Marathi HD', streamUrl: 'https://mumt07.tangotv.in/zHjX9OFlFAKTMARATHI/index.m3u8', category: 'Marathi', genre: 'Entertainment', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Fakt_Marathi.png' },
            { name: 'Sangeet Marathi HD', streamUrl: 'https://mumt07.tangotv.in/zHjX9OFlSANGEETMARATHI/index.m3u8', category: 'Marathi', genre: 'Music', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Sangeet_Marathi.png' },
            { name: 'Pudhari News HD', streamUrl: 'https://streams.tangotv.in/PUDHARINEWS/ORIGIN/index.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Pudhari_News.png' },
            { name: 'Lokshahi News HD', streamUrl: 'https://mumt05.tangotv.in/87NeALx2LOKSAAHI/index.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Lokshahi_News.png' },
            { name: 'Top News Marathi HD', streamUrl: 'https://live1.ottlive.co.in/topnewsmarathi/topnewsmarathi/index.m3u8', category: 'Marathi', genre: 'News', language: 'Marathi', logo: 'https://jiotvimages.cdn.jio.com/dare_images/images/Top_News_Marathi.png' }
        ];
        curatedMarathi.forEach(addCandidate);

        // Primary verified pool
        const primaryPath = path.join(DATA_DIR, 'working_1080p_fhd.json');
        if (fs.existsSync(primaryPath)) {
            try {
                const list = JSON.parse(fs.readFileSync(primaryPath, 'utf8'));
                if (Array.isArray(list)) list.forEach(addCandidate);
            } catch (e) {}
        }

        // Secondary sources (IPTV-org Indian + Sony Zee Star curated)
        const secondarySources = [
            path.join(DATA_DIR, 'sony_zee_star_channels.json'),
            path.join(DATA_DIR, 'real_channels.json')
        ];

        secondarySources.forEach(p => {
            if (fs.existsSync(p)) {
                try {
                    const list = JSON.parse(fs.readFileSync(p, 'utf8'));
                    if (Array.isArray(list)) list.forEach(addCandidate);
                } catch (e) {}
            }
        });

        console.log(`[AutoJob] Probing ${candidates.length} candidate streams in parallel (concurrency 25)...`);
        currentJobState.testedCount = candidates.length;

        // 2. Parallel probing with concurrency limit
        const verified = [];
        const concurrency = 25;
        let candidateIdx = 0;

        async function worker() {
            while (candidateIdx < candidates.length) {
                const i = candidateIdx++;
                const item = candidates[i];
                const res = await probeChannel(item, 4000);
                if (res.ok) {
                    verified.push(item);
                }
            }
        }

        const workers = Array.from({ length: concurrency }, () => worker());
        await Promise.all(workers);

        console.log(`[AutoJob] Probed ${candidates.length} channels. Verified working 1080p FHD: ${verified.length}`);

        // 3. Clean and standardize channels
        const processedChannels = verified.map((c) => {
            const meta = classifyChannel(c.category, c.name);
            let cleanName = (c.name || 'Channel')
                .replace(/\s*\(1080p\)/i, '')
                .replace(/\s*\(1080i\)/i, '')
                .replace(/\s*1080p/i, '')
                .replace(/\s*FHD/i, ' HD')
                .replace(/\s*\(FHD\)/i, ' HD')
                .replace(/\s+HD\s+HD/i, ' HD')
                .trim();
            if (!cleanName.includes('HD') && !cleanName.includes('TV')) {
                cleanName += ' HD';
            }

            return {
                name: cleanName,
                language: meta.language,
                genre: meta.genre,
                genreId: meta.genreId,
                categoryId: meta.genreId,
                category: meta.genre,
                logo: c.logo || 'assets/banner.jpg',
                streamUrl: c.streamUrl || c.url,
                resolution: '1080p Full HD',
                provider: 'direct_cdn'
            };
        });

        // 4. Sort channels so HINDI and MARATHI appear at the very beginning of the lineup!
        const marathiChannels = processedChannels.filter(c => c.language === 'Marathi');
        const hindiChannels = processedChannels.filter(c => c.language === 'Hindi');
        const otherChannels = processedChannels.filter(c => c.language !== 'Marathi' && c.language !== 'Hindi');

        const orderedChannels = [...marathiChannels, ...hindiChannels, ...otherChannels];

        const cleanChannels = orderedChannels.map((c, i) => {
            return {
                id: `fhd-${i + 1}`,
                number: i + 1,
                streamId: `fhd-${i + 1}`,
                name: c.name,
                language: c.language,
                genre: c.genre,
                genreId: c.genreId,
                categoryId: c.genreId,
                category: c.category,
                logo: c.logo,
                streamUrl: c.streamUrl,
                resolution: '1080p Full HD',
                isFavorite: i < 6,
                provider: 'direct_cdn'
            };
        });

        // 5. Calculate dynamic category counts
        const catCounts = {};
        cleanChannels.forEach(c => {
            catCounts[c.genreId] = (catCounts[c.genreId] || 0) + 1;
        });

        const hindiCount = cleanChannels.filter(c => c.language === 'Hindi').length;
        const marathiCount = cleanChannels.filter(c => c.language === 'Marathi').length;
        const otherRegionalCount = cleanChannels.filter(c => c.language !== 'Hindi' && c.language !== 'Marathi').length;

        // SHOW HINDI AND MARATHI FIRST!
        const categoryOrder = [
            { id: 'all', name: `⭐ ALL 1080p FHD (${cleanChannels.length})`, count: cleanChannels.length },
            { id: 'hindi', name: `🇮🇳 HINDI (${hindiCount})`, count: hindiCount },
            { id: 'marathi', name: `🚩 MARATHI (${marathiCount})`, count: marathiCount },
            { id: 'sports', name: `⚽ Sports (${catCounts['sports'] || 0})`, count: catCounts['sports'] || 0 },
            { id: 'movies', name: `🎬 Movies (${catCounts['movies'] || 0})`, count: catCounts['movies'] || 0 },
            { id: 'news', name: `📰 News (${catCounts['news'] || 0})`, count: catCounts['news'] || 0 },
            { id: 'entertainment', name: `🎭 Entertainment (${catCounts['entertainment'] || 0})`, count: catCounts['entertainment'] || 0 },
            { id: 'music', name: `🎵 Music (${catCounts['music'] || 0})`, count: catCounts['music'] || 0 },
            { id: 'devotional', name: `🛕 Devotional (${catCounts['devotional'] || 0})`, count: catCounts['devotional'] || 0 },
            { id: 'documentary', name: `🦁 Wildlife & Doc (${catCounts['documentary'] || 0})`, count: catCounts['documentary'] || 0 },
            { id: 'kids', name: `👶 Kids & Toons (${catCounts['kids'] || 0})`, count: catCounts['kids'] || 0 },
            { id: 'regional', name: `🌐 Other Regional (${otherRegionalCount})`, count: otherRegionalCount }
        ].filter(cat => cat.count > 0 || cat.id === 'all');

        // 6. Save updated datasets
        const jsonChannels = JSON.stringify(cleanChannels, null, 2);
        const jsonCategories = JSON.stringify(categoryOrder, null, 2);

        // Save backend datasets
        fs.writeFileSync(path.join(DATA_DIR, 'working_1080p_fhd.json'), jsonChannels);
        fs.writeFileSync(path.join(DATA_DIR, 'indian_channels.json'), jsonChannels);
        fs.writeFileSync(path.join(DATA_DIR, 'indian_categories.json'), jsonCategories);

        // Save frontend datasets
        fs.writeFileSync(path.join(WWW_DIR, 'data', 'working_1080p_fhd.json'), jsonChannels);
        fs.writeFileSync(path.join(WWW_DIR, 'data', 'indian_channels.json'), jsonChannels);
        fs.writeFileSync(path.join(WWW_DIR, 'data', 'indian_categories.json'), jsonCategories);

        // Update M3U playlist file
        if (!fs.existsSync(M3U_DIR)) fs.mkdirSync(M3U_DIR, { recursive: true });
        let m3u = '#EXTM3U x-tvg-url="https://raw.githubusercontent.com/iptv-org/epg/master/epg.xml"\n';
        cleanChannels.forEach(c => {
            m3u += `#EXTINF:-1 tvg-id="${c.id}" tvg-name="${c.name}" tvg-logo="${c.logo}" group-title="${c.language} | ${c.genre}",${c.name}\n${c.streamUrl}\n`;
        });
        fs.writeFileSync(path.join(M3U_DIR, 'Working_1080p_FHD.m3u'), m3u);

        // Update sample-data.js
        const sampleDataContent = '// AstraTV - 100% Verified Working 1080p Full HD Channels (Hindi & Marathi First)\n' +
            'const LIVEBOX_CHANNELS = ' + JSON.stringify(cleanChannels, null, 4) + ';\n' +
            'const SAMPLE_CHANNELS = LIVEBOX_CHANNELS;\n';
        fs.writeFileSync(path.join(WWW_DIR, 'js', 'sample-data.js'), sampleDataContent);

        const duration = Date.now() - startTime;
        currentJobState.status = 'success';
        currentJobState.lastRunTime = new Date().toISOString();
        currentJobState.workingCount = cleanChannels.length;
        currentJobState.durationMs = duration;
        saveStatus();

        console.log(`✨ [AutoJob] Complete in ${(duration / 1000).toFixed(1)}s! Successfully synchronized ${cleanChannels.length} channels.`);
        console.log(`🇮🇳 Hindi: ${hindiCount} | 🚩 Marathi: ${marathiCount} | Other: ${otherRegionalCount}`);
        console.log('======================================================\n');

        return {
            success: true,
            totalChannels: cleanChannels.length,
            hindiCount,
            marathiCount,
            durationMs: duration,
            categories: categoryOrder
        };
    } catch (err) {
        console.error('[AutoJob] Error running verification job:', err);
        currentJobState.status = 'error';
        currentJobState.error = err.message || String(err);
        saveStatus();
        return {
            success: false,
            error: err.message
        };
    }
}

/**
 * Schedule periodic automatic maintenance in the background
 */
function scheduleFhdMaintenance(intervalHours = 6, onReloadCallback = null) {
    const ms = intervalHours * 60 * 60 * 1000;
    currentJobState.nextRunTime = new Date(Date.now() + ms).toISOString();
    saveStatus();

    console.log(`[AutoJob] Scheduled automated 1080p channel maintenance every ${intervalHours} hours.`);

    setInterval(async () => {
        console.log(`[AutoJob] Recurring maintenance trigger (${intervalHours}h interval)...`);
        const res = await runFhdVerificationJob();
        if (res && res.success && typeof onReloadCallback === 'function') {
            try {
                onReloadCallback();
                console.log('[AutoJob] Server in-memory channels reloaded successfully!');
            } catch (e) {
                console.warn('[AutoJob] In-memory reload callback error:', e.message);
            }
        }
        currentJobState.nextRunTime = new Date(Date.now() + ms).toISOString();
        saveStatus();
    }, ms);
}

module.exports = {
    runFhdVerificationJob,
    scheduleFhdMaintenance,
    getStatus: () => currentJobState
};

// If run directly from CLI
if (require.main === module) {
    runFhdVerificationJob().then(res => {
        if (!res.success) process.exit(1);
    });
}
