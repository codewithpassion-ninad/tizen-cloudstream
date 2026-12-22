/**
 * Jio TV Plus (Community Clearkey Relay) Provider
 * 
 * Implements:
 * 1. Auto-reload on startup from external community M3U (AllInOne Reborn)
 * 2. Background 6-hour periodic auto-refresh timer to prevent session token (__hdnea__) expiration
 * 3. Fast local disk caching (data/jiotv_plus_channels.json)
 * 4. ClearKey JSON proxy and MPEG-DASH manifest rewriting with CORS headers
 * 5. Manual refresh trigger via /api/jioplus/refresh
 */

const https = require('https');
const http = require('http');
const fs = require('fs');
const path = require('path');

const DATA_DIR = path.join(__dirname, 'data');
const JIOPLUS_CACHE_PATH = path.join(DATA_DIR, 'jiotv_plus_channels.json');
const JIOPLUS_CONFIG_PATH = path.join(DATA_DIR, 'jiotv_plus_config.json');

const DEFAULT_CONFIG = {
    autoReloadOnStartup: true,
    refreshIntervalHours: 6, // 6 to 12 hours refresh cycle
    playlistUrl: 'https://allinonereborn2.online/jiotv-m3u/jtv.m3u8',
    userAgent: '@allinone_reborn',
    autoSyncOn403: true
};

class JioTvPlusProvider {
    constructor() {
        this.config = { ...DEFAULT_CONFIG };
        this.channels = [];
        this.channelMap = new Map();
        this.lastRefreshedAt = 0;
        this.isSyncing = false;
        this.lastError = null;
        this.keyCache = new Map();
        this.refreshTimer = null;
        this.last403SyncAt = 0;

        this.init();
    }

    loadConfig() {
        try {
            if (fs.existsSync(JIOPLUS_CONFIG_PATH)) {
                const raw = fs.readFileSync(JIOPLUS_CONFIG_PATH, 'utf8');
                const parsed = JSON.parse(raw);
                this.config = Object.assign({}, DEFAULT_CONFIG, parsed);
                // Clamp interval to between 6 and 12 hours
                if (typeof this.config.refreshIntervalHours === 'number') {
                    this.config.refreshIntervalHours = Math.max(6, Math.min(12, this.config.refreshIntervalHours));
                }
                console.log(`[Jio TV Plus] Loaded config (Auto-reload on startup: ${this.config.autoReloadOnStartup}, Refresh interval: ${this.config.refreshIntervalHours}h)`);
            } else {
                fs.writeFileSync(JIOPLUS_CONFIG_PATH, JSON.stringify(DEFAULT_CONFIG, null, 2), 'utf8');
            }
        } catch (e) {
            console.warn('[Jio TV Plus] Error loading config, using defaults:', e.message);
        }
    }

    saveConfig(newConfig = {}) {
        try {
            this.config = Object.assign(this.config, newConfig);
            if (typeof this.config.refreshIntervalHours === 'number') {
                this.config.refreshIntervalHours = Math.max(6, Math.min(12, this.config.refreshIntervalHours));
            }
            fs.writeFileSync(JIOPLUS_CONFIG_PATH, JSON.stringify(this.config, null, 2), 'utf8');
            this.startRefreshTimer();
            console.log(`[Jio TV Plus] Config updated and saved to disk.`);
            return this.config;
        } catch (e) {
            console.warn('[Jio TV Plus] Failed to save config:', e.message);
            return this.config;
        }
    }

    get refreshIntervalMs() {
        const hours = this.config.refreshIntervalHours || 6;
        return hours * 60 * 60 * 1000;
    }

    init() {
        this.loadConfig();
        this.loadCache();

        const cacheAge = Date.now() - this.lastRefreshedAt;
        const cacheIsStale = this.channels.length === 0 || cacheAge > this.refreshIntervalMs;

        // Auto-reload on startup implementation:
        // If autoReloadOnStartup is true, or if cache is missing/stale, trigger fresh sync
        if (this.config.autoReloadOnStartup || cacheIsStale) {
            console.log(`[Jio TV Plus] Startup auto-reload triggered (autoReloadOnStartup=${this.config.autoReloadOnStartup}, cacheAge=${(cacheAge / (60 * 1000)).toFixed(1)}m). Refreshing session tokens in background...`);
            setTimeout(() => {
                this.syncPlaylist().catch(err => {
                    console.warn(`[Jio TV Plus] Startup auto-reload warning: ${err.message}`);
                });
            }, 1200);
        } else {
            console.log(`[Jio TV Plus] Cache is fresh (${this.channels.length} channels, updated ${(cacheAge / (60 * 1000)).toFixed(1)} mins ago). Next scheduled refresh in ${Math.round((this.refreshIntervalMs - cacheAge) / 60000)} mins.`);
        }

        // Start periodic auto-refresh timer (every 6 to 12 hours)
        this.startRefreshTimer();
    }

    startRefreshTimer() {
        if (this.refreshTimer) clearInterval(this.refreshTimer);
        const intervalMs = this.refreshIntervalMs;
        const hours = this.config.refreshIntervalHours || 6;
        console.log(`[Jio TV Plus] Scheduled periodic auto-refresh every ${hours} hours.`);

        this.refreshTimer = setInterval(() => {
            console.log(`[Jio TV Plus] Periodic timer (${hours}h) elapsed. Refreshing community playlist session tokens...`);
            this.syncPlaylist().catch(err => {
                console.warn(`[Jio TV Plus] Periodic ${hours}h refresh error: ${err.message}`);
            });
        }, intervalMs);
    }

    loadCache() {
        try {
            if (fs.existsSync(JIOPLUS_CACHE_PATH)) {
                const stat = fs.statSync(JIOPLUS_CACHE_PATH);
                const raw = fs.readFileSync(JIOPLUS_CACHE_PATH, 'utf8');
                const parsed = JSON.parse(raw);
                if (Array.isArray(parsed) && parsed.length > 0) {
                    this.channels = parsed;
                    this.channelMap = new Map();
                    this.channels.forEach(c => this.channelMap.set(String(c.channelId), c));
                    this.lastRefreshedAt = stat.mtimeMs;
                    console.log(`[Jio TV Plus] Loaded ${this.channels.length} channels from disk cache.`);
                }
            }
        } catch (e) {
            console.warn('[Jio TV Plus] Failed to read disk cache:', e.message);
        }
    }

    async handleStream403(channelId) {
        if (!this.config.autoSyncOn403) return;
        const now = Date.now();
        // Throttle 403-triggered syncs to at most once per 60 seconds
        if (now - this.last403SyncAt < 60000 || this.isSyncing) {
            return;
        }
        this.last403SyncAt = now;
        console.warn(`[Jio TV Plus] Stream 403 detected on channel ${channelId}. Session token expired early. Triggering immediate background playlist sync...`);
        this.syncPlaylist().catch(e => {
            console.warn('[Jio TV Plus] 403 recovery sync error:', e.message);
        });
    }

    async syncPlaylist() {
        if (this.isSyncing) {
            console.log('[Jio TV Plus] Sync already in progress, skipping duplicate call.');
            return this.channels;
        }

        this.isSyncing = true;
        const targetUrl = this.config.playlistUrl || 'https://allinonereborn2.online/jiotv-m3u/jtv.m3u8';
        console.log(`[Jio TV Plus] Fetching fresh M3U playlist from ${targetUrl} ...`);

        try {
            const rawM3u = await this.downloadUrl(targetUrl, 18000);
            const parsedChannels = this.parseM3U(rawM3u);

            if (parsedChannels.length > 0) {
                this.channels = parsedChannels;
                this.channelMap = new Map();
                this.channels.forEach(c => this.channelMap.set(String(c.channelId), c));
                this.lastRefreshedAt = Date.now();
                this.lastError = null;

                // Save to disk cache
                try {
                    fs.writeFileSync(JIOPLUS_CACHE_PATH, JSON.stringify(this.channels, null, 2), 'utf8');
                    console.log(`[Jio TV Plus] Saved ${this.channels.length} fresh channels to ${JIOPLUS_CACHE_PATH}`);
                } catch (writeErr) {
                    console.warn('[Jio TV Plus] Disk cache write warning:', writeErr.message);
                }

                const hours = this.config.refreshIntervalHours || 6;
                console.log(`[Jio TV Plus] Successfully reloaded ${this.channels.length} channels with fresh session tokens. Next sync in ${hours} hours.`);
                return this.channels;
            } else {
                throw new Error('Downloaded playlist contained 0 valid channels.');
            }
        } catch (err) {
            this.lastError = err.message;
            console.error(`[Jio TV Plus] Sync failed: ${err.message}. Retaining existing ${this.channels.length} channels in memory.`);
            throw err;
        } finally {
            this.isSyncing = false;
        }
    }

    parseM3U(m3uText) {
        const lines = m3uText.split(/\r?\n/);
        const channels = [];
        let current = null;
        let index = 1;

        for (let i = 0; i < lines.length; i++) {
            const line = lines[i].trim();
            if (!line) continue;

            if (line.startsWith('#EXTINF:')) {
                const tvgIdMatch = line.match(/tvg-id="([^"]*)"/i);
                const logoMatch = line.match(/tvg-logo="([^"]*)"/i);
                const groupMatch = line.match(/group-title="([^"]*)"/i);
                const commaIdx = line.lastIndexOf(',');
                const channelName = commaIdx !== -1 ? line.substring(commaIdx + 1).trim() : `Channel ${index}`;

                const sId = (tvgIdMatch && tvgIdMatch[1]) ? tvgIdMatch[1] : String(index);
                const category = (groupMatch && groupMatch[1]) ? groupMatch[1].trim() : 'General';
                const isHD = channelName.toLowerCase().includes('hd') || channelName.toLowerCase().includes('fhd');

                current = {
                    id: `jioplus-${sId}`,
                    number: index++,
                    streamId: sId,
                    channelId: sId,
                    name: channelName,
                    category: category,
                    categoryId: category.toLowerCase().replace(/[^a-z0-9]/g, '-'),
                    logo: (logoMatch && logoMatch[1]) ? logoMatch[1] : 'assets/banner.jpg',
                    streamUrl: `/api/jioplus/live/${sId}.mpd`,
                    licenseKeyUrl: `/api/jioplus/key/${sId}`,
                    resolution: isHD ? '1080p FHD' : 'HD 720p',
                    audio: 'Dolby 5.1',
                    isFavorite: index <= 10,
                    provider: 'jioplus',
                    source: 'community-clearkey'
                };
            } else if (current && line.startsWith('#KODIPROP:inputstream.adaptive.license_key=')) {
                current.rawLicenseKeyUrl = line.substring(line.indexOf('=') + 1).trim();
            } else if (current && line.startsWith('#EXTHTTP:')) {
                try {
                    const parsedJson = JSON.parse(line.substring(9).trim());
                    if (parsedJson.cookie) {
                        current.cookie = parsedJson.cookie;
                    }
                } catch (e) {}
            } else if (current && line.startsWith('http')) {
                current.directStreamUrl = line;
                channels.push(current);
                current = null;
            }
        }

        return channels;
    }

    downloadUrl(targetUrl, timeoutMs = 12000) {
        return new Promise((resolve, reject) => {
            const parsed = new URL(targetUrl);
            const req = https.get({
                hostname: parsed.hostname,
                port: parsed.port || 443,
                path: parsed.pathname + parsed.search,
                headers: {
                    'User-Agent': this.config.userAgent || '@allinone_reborn',
                    'Accept': '*/*'
                },
                timeout: timeoutMs
            }, (res) => {
                if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
                    let nextLoc = res.headers.location;
                    if (nextLoc.startsWith('/')) {
                        nextLoc = `${parsed.protocol}//${parsed.hostname}${nextLoc}`;
                    }
                    return resolve(this.downloadUrl(nextLoc, timeoutMs));
                }
                if (res.statusCode !== 200) {
                    return reject(new Error(`HTTP ${res.statusCode} from ${parsed.hostname}`));
                }
                let body = '';
                res.on('data', chunk => body += chunk);
                res.on('end', () => resolve(body));
            });

            req.on('timeout', () => {
                req.destroy();
                reject(new Error(`Timeout after ${timeoutMs}ms downloading playlist`));
            });
            req.on('error', (err) => reject(err));
        });
    }

    getStatus() {
        const intervalMs = this.refreshIntervalMs;
        const nextRefreshMs = this.lastRefreshedAt ? Math.max(0, (this.lastRefreshedAt + intervalMs) - Date.now()) : 0;
        const hours = this.config.refreshIntervalHours || 6;
        return {
            status: 'Active (Community Scraper)',
            provider: 'Jio TV Plus (Community Clearkey Relay)',
            notice: `Unofficial third-party Clearkey scraper. Tokens automatically reload on startup and refresh every ${hours} hours.`,
            totalChannels: this.channels.length,
            lastRefreshed: this.lastRefreshedAt ? new Date(this.lastRefreshedAt).toISOString() : null,
            lastRefreshedAgoMinutes: this.lastRefreshedAt ? Math.round((Date.now() - this.lastRefreshedAt) / 60000) : null,
            nextRefresh: this.lastRefreshedAt ? new Date(this.lastRefreshedAt + intervalMs).toISOString() : null,
            nextRefreshInMinutes: Math.round(nextRefreshMs / 60000),
            autoRefreshHours: hours,
            autoReloadOnStartup: Boolean(this.config.autoReloadOnStartup),
            autoSyncOn403: Boolean(this.config.autoSyncOn403),
            isSyncing: this.isSyncing,
            lastError: this.lastError,
            sourceUrl: this.config.playlistUrl || 'https://allinonereborn2.online/jiotv-m3u/jtv.m3u8'
        };
    }

    getCategories() {
        const counts = {};
        this.channels.forEach(c => {
            const grp = c.category || 'General';
            counts[grp] = (counts[grp] || 0) + 1;
        });

        const sortedGroups = Object.entries(counts).sort((a, b) => b[1] - a[1]);
        const jioplusCats = [
            { id: 'all', name: `⭐ ALL JIO TV PLUS (${this.channels.length})`, count: this.channels.length },
            ...sortedGroups.map(([grp, count]) => ({
                id: grp.toLowerCase().replace(/[^a-z0-9]/g, '-'),
                name: `${grp.toUpperCase()} (${count})`,
                count: count,
                rawGroup: grp
            }))
        ];

        return jioplusCats.filter(c => c.count > 0);
    }

    getChannels(options = {}) {
        const categoryId = (options.category_id || options.category || 'all').toLowerCase();
        const search = (options.search || '').trim().toLowerCase();
        const limit = parseInt(options.limit || '0', 10);
        const offset = parseInt(options.offset || '0', 10);

        let filtered = this.channels;
        if (categoryId && categoryId !== 'all') {
            filtered = filtered.filter(c => 
                c.categoryId === categoryId || 
                (c.category && c.category.toLowerCase().replace(/[^a-z0-9]/g, '-') === categoryId)
            );
        }

        if (search) {
            filtered = filtered.filter(c => 
                (c.name && c.name.toLowerCase().includes(search)) || 
                (c.category && c.category.toLowerCase().includes(search)) ||
                (String(c.channelId) === search) ||
                (String(c.number) === search)
            );
        }

        const total = filtered.length;
        const pageItems = limit > 0 ? filtered.slice(offset, offset + limit) : filtered;

        return {
            total,
            limit: limit || total,
            offset,
            channels: pageItems
        };
    }

    getChannel(channelId) {
        const cleanId = String(channelId).replace(/^jioplus-/, '');
        return this.channelMap.get(cleanId) || null;
    }

    async getKey(channelId) {
        const cleanId = String(channelId).replace(/^jioplus-/, '');
        const cached = this.keyCache.get(cleanId);
        if (cached && (Date.now() - cached.timestamp < 30 * 60 * 1000)) {
            return cached.data;
        }

        try {
            const keyUrl = `https://allinonereborn2.online/jtv-fetch/keyid.php?id=${cleanId}`;
            const rawBody = await this.downloadUrl(keyUrl, 6000);
            const parsed = JSON.parse(rawBody);
            this.keyCache.set(cleanId, { data: parsed, timestamp: Date.now() });
            return parsed;
        } catch (e) {
            console.warn(`[Jio TV Plus] ClearKey fetch error for ${cleanId}:`, e.message);
            return null;
        }
    }
}

// Singleton instance
const jioTvPlusProvider = new JioTvPlusProvider();

module.exports = {
    jioTvPlusProvider
};
