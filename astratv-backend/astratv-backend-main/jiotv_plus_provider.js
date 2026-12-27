/**
 * Jio TV Plus Provider (powered by jiotvplus_sources.js / PlusTvProvider)
 *
 * Replaces the legacy allinonereborn2.online M3U scraper with PlusTvProvider
 * (npoint catalog + plustvapi.streamxyess.workers.dev resolver).
 */

const fs = require('fs');
const path = require('path');
const { plusTvProvider } = require('./jiotvplus_sources.js');

const DATA_DIR = path.join(__dirname, 'data');
const JIOPLUS_CACHE_PATH = path.join(DATA_DIR, 'jiotv_plus_channels.json');
const JIOPLUS_CONFIG_PATH = path.join(DATA_DIR, 'jiotv_plus_config.json');

const DEFAULT_CONFIG = {
    autoReloadOnStartup: true,
    refreshIntervalHours: 6,
    catalogUrl: plusTvProvider.catalogUrl,
    resolverUrl: plusTvProvider.resolverUrl,
    autoSyncOn403: true
};

function hexToBase64Url(hex) {
    return Buffer.from(String(hex).trim(), 'hex')
        .toString('base64')
        .replace(/\+/g, '-')
        .replace(/\//g, '_')
        .replace(/=+$/, '');
}

class JioTvPlusProvider {
    constructor() {
        this.config = { ...DEFAULT_CONFIG };
        this.channels = [];
        this.channelMap = new Map();
        this.lastRefreshedAt = 0;
        this.isSyncing = false;
        this.lastError = null;
        this.resolveCache = new Map();
        this.refreshTimer = null;

        this.init();
    }

    get refreshIntervalMs() {
        const hours = this.config.refreshIntervalHours || 6;
        return hours * 60 * 60 * 1000;
    }

    loadConfig() {
        try {
            if (fs.existsSync(JIOPLUS_CONFIG_PATH)) {
                const parsed = JSON.parse(fs.readFileSync(JIOPLUS_CONFIG_PATH, 'utf8'));
                this.config = Object.assign({}, DEFAULT_CONFIG, parsed);
                if (typeof this.config.refreshIntervalHours === 'number') {
                    this.config.refreshIntervalHours = Math.max(6, Math.min(12, this.config.refreshIntervalHours));
                }
            } else {
                fs.writeFileSync(JIOPLUS_CONFIG_PATH, JSON.stringify(DEFAULT_CONFIG, null, 2), 'utf8');
            }
        } catch (e) {
            console.warn('[Jio TV Plus] Config load warning:', e.message);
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
        } catch (e) {
            console.warn('[Jio TV Plus] Config save warning:', e.message);
        }
        return this.config;
    }

    loadCache() {
        try {
            if (!fs.existsSync(JIOPLUS_CACHE_PATH)) return;
            const parsed = JSON.parse(fs.readFileSync(JIOPLUS_CACHE_PATH, 'utf8'));
            if (parsed && Array.isArray(parsed.channels) && parsed.channels.length > 0 && parsed.source === 'plustv-api') {
                this.channels = parsed.channels;
                this.channelMap = new Map(this.channels.map(c => [String(c.channelId), c]));
                this.lastRefreshedAt = parsed.lastRefreshedAt || 0;
                plusTvProvider.channels = this.channels;
                plusTvProvider.channelMap = this.channelMap;
                plusTvProvider.lastRefreshedAt = this.lastRefreshedAt;
            }
        } catch (e) {
            console.warn('[Jio TV Plus] Cache load warning:', e.message);
        }
    }

    saveCache() {
        try {
            if (!fs.existsSync(DATA_DIR)) fs.mkdirSync(DATA_DIR, { recursive: true });
            fs.writeFileSync(JIOPLUS_CACHE_PATH, JSON.stringify({
                source: 'plustv-api',
                lastRefreshedAt: this.lastRefreshedAt,
                totalChannels: this.channels.length,
                channels: this.channels
            }, null, 2), 'utf8');
        } catch (e) {
            console.warn('[Jio TV Plus] Cache save warning:', e.message);
        }
    }

    init() {
        this.loadConfig();
        this.loadCache();

        const cacheAge = Date.now() - this.lastRefreshedAt;
        const cacheIsStale = this.channels.length === 0 || cacheAge > this.refreshIntervalMs;

        if (this.config.autoReloadOnStartup || cacheIsStale) {
            setTimeout(() => {
                this.syncPlaylist().catch(err => {
                    console.warn(`[Jio TV Plus] Startup sync warning: ${err.message}`);
                });
            }, 800);
        }
        this.startRefreshTimer();
    }

    startRefreshTimer() {
        if (this.refreshTimer) clearInterval(this.refreshTimer);
        this.refreshTimer = setInterval(() => {
            this.syncPlaylist().catch(err => {
                console.warn(`[Jio TV Plus] Periodic refresh warning: ${err.message}`);
            });
        }, this.refreshIntervalMs);
    }

    async syncPlaylist() {
        if (this.isSyncing) return this.channels;
        this.isSyncing = true;
        try {
            const list = await plusTvProvider.syncChannels();
            this.channels = list.map(ch => ({
                ...ch,
                streamUrl: `/api/jioplus/live/${ch.channelId}.mpd`,
                serverStreamUrl: `/api/jioplus/live/${ch.channelId}.mpd`,
                licenseKeyUrl: `/api/jioplus/key/${ch.channelId}`
            }));
            this.channelMap = new Map(this.channels.map(c => [String(c.channelId), c]));
            plusTvProvider.channels = this.channels;
            plusTvProvider.channelMap = this.channelMap;
            this.lastRefreshedAt = Date.now();
            this.lastError = null;
            this.saveCache();
            console.log(`[Jio TV Plus] Synced ${this.channels.length} channels via PlusTvProvider (jiotvplus_sources.js).`);
            return this.channels;
        } catch (err) {
            this.lastError = err.message;
            throw err;
        } finally {
            this.isSyncing = false;
        }
    }

    async resolveStream(channelId, forceFresh = false) {
        const cleanId = String(channelId).replace(/^(jioplus|plustv)-/, '');
        const cached = this.resolveCache.get(cleanId);
        if (!forceFresh && cached && (Date.now() - cached.timestamp < 20 * 60 * 1000)) {
            return cached.data;
        }
        const resolved = await plusTvProvider.resolveStream(cleanId);
        this.resolveCache.set(cleanId, { data: resolved, timestamp: Date.now() });
        return resolved;
    }

    handleStream403(channelId) {
        const cleanId = String(channelId).replace(/^(jioplus|plustv)-/, '');
        this.resolveCache.delete(cleanId);
    }

    async getKey(channelId) {
        const cleanId = String(channelId).replace(/^(jioplus|plustv)-/, '');
        try {
            const resolved = await this.resolveStream(cleanId);
            const keyMap = {};
            if (typeof resolved.all_keys === 'string') {
                for (const pair of resolved.all_keys.split(',')) {
                    const [kid, k] = pair.split(':').map(s => s.trim().toLowerCase());
                    if (/^[0-9a-f]{32}$/.test(kid) && /^[0-9a-f]{32}$/.test(k)) {
                        keyMap[kid] = k;
                    }
                }
            } else if (resolved.all_keys && typeof resolved.all_keys === 'object') {
                for (const [kid, k] of Object.entries(resolved.all_keys)) {
                    if (/^[0-9a-f]{32}$/i.test(kid) && /^[0-9a-f]{32}$/i.test(k)) {
                        keyMap[kid.toLowerCase()] = k.toLowerCase();
                    }
                }
            }
            if (Object.keys(keyMap).length === 0 && resolved.keyId && resolved.key) {
                keyMap[String(resolved.keyId).toLowerCase()] = String(resolved.key).toLowerCase();
            }
            const keys = Object.entries(keyMap).map(([kid, k]) => ({
                kty: 'oct',
                k: hexToBase64Url(k),
                kid: hexToBase64Url(kid)
            }));
            if (keys.length > 0) {
                return { keys, type: 'temporary', hdnea: resolved.cookie || '' };
            }
        } catch (err) {
            console.warn(`[Jio TV Plus] Key resolve error for ${cleanId}:`, err.message);
        }

        const ch = this.getChannel(cleanId);
        if (ch && ch.keyId && ch.key) {
            return {
                keys: [{
                    kty: 'oct',
                    k: hexToBase64Url(ch.key),
                    kid: hexToBase64Url(ch.keyId)
                }],
                type: 'temporary'
            };
        }
        return null;
    }

    getChannel(channelId) {
        const cleanId = String(channelId).replace(/^(jioplus|plustv)-/, '');
        return this.channelMap.get(cleanId) || null;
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
                (c.category && c.category.toLowerCase().replace(/[^a-z0-9]+/g, '-') === categoryId)
            );
        }
        if (search) {
            filtered = filtered.filter(c =>
                (c.name && c.name.toLowerCase().includes(search)) ||
                (c.category && c.category.toLowerCase().includes(search)) ||
                (c.language && c.language.toLowerCase().includes(search)) ||
                String(c.channelId) === search
            );
        }
        const total = filtered.length;
        const pageItems = limit > 0 ? filtered.slice(offset, offset + limit) : filtered;
        return { total, limit: limit || total, offset, channels: pageItems };
    }

    getCategories() {
        const counts = {};
        this.channels.forEach(c => {
            const grp = c.category || 'General';
            counts[grp] = (counts[grp] || 0) + 1;
        });
        const sortedGroups = Object.entries(counts).sort((a, b) => b[1] - a[1]);
        return [
            { id: 'all', name: `⭐ ALL JIO TV PLUS (${this.channels.length})`, count: this.channels.length },
            ...sortedGroups.map(([grp, count]) => ({
                id: grp.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'general',
                name: `${grp.toUpperCase()} (${count})`,
                count,
                rawGroup: grp
            }))
        ];
    }

    getStatus() {
        return {
            status: this.channels.length > 0 ? 'Active' : 'Syncing',
            provider: 'Jio TV Plus (PlusTvProvider)',
            source: 'jiotvplus_sources.js',
            totalChannels: this.channels.length,
            lastRefreshedAt: this.lastRefreshedAt ? new Date(this.lastRefreshedAt).toISOString() : null,
            lastError: this.lastError,
            config: this.config
        };
    }
}

const jioTvPlusProvider = new JioTvPlusProvider();

module.exports = { jioTvPlusProvider };
