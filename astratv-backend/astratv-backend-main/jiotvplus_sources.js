const https = require('https');

const DEFAULT_CATALOG_URL = 'https://api.npoint.io/3564a6de494bfc2d5d00';
const DEFAULT_RESOLVER_URL = 'https://plustvapi.streamxyess.workers.dev/?id=';

function fetchJson(targetUrl, timeoutMs = 12000) {
    return new Promise((resolve, reject) => {
        const parsed = new URL(targetUrl);
        if (parsed.protocol !== 'https:') return reject(new Error('PlusTV source must use HTTPS'));
        const req = https.get(targetUrl, {
            headers: { Accept: 'application/json', 'User-Agent': 'AstraTV/1.0' },
            timeout: timeoutMs
        }, res => {
            if (res.statusCode >= 300 && res.statusCode < 400 && res.headers.location) {
                req.destroy();
                return fetchJson(new URL(res.headers.location, targetUrl).toString(), timeoutMs).then(resolve, reject);
            }
            if (res.statusCode !== 200) {
                res.resume();
                return reject(new Error(`PlusTV HTTP ${res.statusCode}`));
            }
            let body = '';
            res.setEncoding('utf8');
            res.on('data', chunk => { body += chunk; });
            res.on('end', () => {
                try {
                    resolve(JSON.parse(body));
                    return;
                } catch (_) {
                    // The resolver currently appends a plain-text status footer
                    // after its JSON array. Accept only the leading JSON value.
                    const arrayEnd = body.indexOf('\n]');
                    const objectEnd = body.indexOf('\n}');
                    const end = arrayEnd >= 0 ? arrayEnd + 2 : (objectEnd >= 0 ? objectEnd + 2 : -1);
                    if (end > 0) {
                        try { resolve(JSON.parse(body.slice(0, end))); return; } catch (_) {}
                    }
                    reject(new Error('PlusTV returned invalid JSON'));
                }
            });
        });
        req.on('timeout', () => { req.destroy(new Error('PlusTV request timed out')); });
        req.on('error', reject);
    });
}

function normalizeChannel(raw, index = 0) {
    if (!raw || !raw.channel_url) return null;
    const channelId = String(raw.channel_id || raw.id || index + 1).trim();
    const keyId = String(raw.keyId || raw.key_id || '').trim().toLowerCase();
    const key = String(raw.key || '').trim().toLowerCase();
    const category = String(raw.channel_genre || raw.category || 'General').trim() || 'General';
    const language = String(raw.language || '').trim();
    const clearKeys = /^[0-9a-f]{32}$/.test(keyId) && /^[0-9a-f]{32}$/.test(key)
        ? { [keyId]: key }
        : {};
    return {
        id: `plustv-${channelId}`,
        streamId: channelId,
        channelId,
        number: index + 1,
        name: String(raw.channel_name || raw.name || `Channel ${channelId}`).trim(),
        logo: String(raw.channel_logo || raw.logo || 'assets/banner.jpg').trim(),
        language,
        category,
        categoryId: category.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'general',
        genre: category,
        genreId: category.toLowerCase().replace(/[^a-z0-9]+/g, '-').replace(/^-|-$/g, '') || 'general',
        streamUrl: '/api/plustv/live/' + channelId + '.mpd',
        serverStreamUrl: '/api/plustv/live/' + channelId + '.mpd',
        directStreamUrl: String(raw.channel_url).trim(),
        streamType: /\.mpd(?:\?|$)/i.test(String(raw.channel_url)) ? 'dash' : 'hls',
        resolution: /4k|2160/i.test(String(raw.channel_name || '')) ? '2160p 4K' : '1080p FHD',
        // The catalog keys can lag behind the resolver. Fetch the current key
        // through the backend when playback starts instead of trusting them.
        clearKeys: {},
        licenseKeyUrl: '/api/plustv/key/' + channelId,
        keyId,
        key,
        provider: 'plustv',
        source: 'plustv-api'
    };
}

class PlusTvProvider {
    constructor(options = {}) {
        this.catalogUrl = options.catalogUrl || process.env.PLUSTV_CATALOG_URL || DEFAULT_CATALOG_URL;
        this.resolverUrl = options.resolverUrl || process.env.PLUSTV_RESOLVER_URL || DEFAULT_RESOLVER_URL;
        this.channels = [];
        this.channelMap = new Map();
        this.lastRefreshedAt = 0;
        this.lastError = null;
    }

    async syncChannels() {
        const payload = await fetchJson(`${this.catalogUrl}${this.catalogUrl.includes('?') ? '&' : '?'}v=${Date.now()}`);
        const rows = Array.isArray(payload) ? payload : (payload && (payload.channels || payload.data));
        if (!Array.isArray(rows)) throw new Error('PlusTV catalog is not an array');
        const seen = new Set();
        const list = rows.map(normalizeChannel).filter(c => c && !seen.has(c.channelId) && seen.add(c.channelId));
        if (!list.length) throw new Error('PlusTV catalog contained no usable channels');
        this.channels = list;
        this.channelMap = new Map(list.map(c => [String(c.channelId), c]));
        this.lastRefreshedAt = Date.now();
        this.lastError = null;
        return list;
    }

    async ensureLoaded() {
        if (!this.channels.length) {
            try { await this.syncChannels(); } catch (err) { this.lastError = err.message; throw err; }
        }
        return this.channels;
    }

    getChannel(id) {
        return this.channelMap.get(String(id).replace(/^plustv-/, '')) || null;
    }

    getChannels({ category_id = 'all', search = '', limit = 0, offset = 0 } = {}) {
        const cat = String(category_id || 'all').toLowerCase();
        const q = String(search || '').toLowerCase().trim();
        let list = this.channels.filter(c => cat === 'all' || c.categoryId === cat || c.language.toLowerCase() === cat);
        if (q) list = list.filter(c => `${c.name} ${c.category} ${c.language}`.toLowerCase().includes(q));
        const total = list.length;
        if (offset > 0) list = list.slice(offset);
        if (limit > 0) list = list.slice(0, limit);
        return { channels: list, total };
    }

    getCategories() {
        const counts = new Map();
        for (const c of this.channels) {
            const entry = counts.get(c.categoryId) || { id: c.categoryId, name: c.category, count: 0 };
            entry.count++;
            counts.set(c.categoryId, entry);
        }
        return [{ id: 'all', name: `⭐ ALL PLUS TV (${this.channels.length})`, count: this.channels.length }, ...counts.values()];
    }

    getStatus() {
        return {
            provider: 'PlusTV',
            totalChannels: this.channels.length,
            lastRefreshed: this.lastRefreshedAt ? new Date(this.lastRefreshedAt).toISOString() : null,
            lastError: this.lastError
        };
    }

    async resolveStream(id) {
        const payload = await fetchJson(`${this.resolverUrl}${encodeURIComponent(String(id).replace(/^plustv-/, ''))}`);
        const item = Array.isArray(payload) ? payload[0] : payload;
        if (!item || !item.mpd_url) throw new Error('PlusTV resolver returned no MPD');
        return item;
    }
}

const plusTvProvider = new PlusTvProvider();
module.exports = { PlusTvProvider, plusTvProvider, normalizeChannel, fetchJson };
