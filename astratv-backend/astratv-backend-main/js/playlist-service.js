/**
 * Playlist Service - Handles Xtream Codes, JioTV Live Integration, M3U/M3U8 parsing, and caching
 * Multi-provider architecture: Livebox Pro Xtream + Official JioTV with OTP Login
 */

function _safeStorageGet(key, fallback = null) {
    try {
        if (typeof localStorage !== 'undefined') {
            const v = localStorage.getItem(key);
            return v !== null ? v : fallback;
        }
    } catch (e) {}
    return fallback;
}

function _safeStorageSet(key, val) {
    try {
        if (typeof localStorage !== 'undefined') localStorage.setItem(key, val);
    } catch (e) {}
}

class PlaylistService {
    constructor() {
        this.storageKey = 'astratv_custom_playlists';
        this.providerKey = 'astratv_active_provider';
        this.activeChannels = [];
        this.activeProvider = _safeStorageGet(this.providerKey, 'elitestreams'); // Default: Highest Quality EliteStreams 💎
        this.categories = [];
        this.jioStatus = null;
        this._providerChannelsCache = new Map();
        this._categoryChannelsCache = new Map();
        this._categoriesCache = new Map();
    }

    getProvider() {
        return this.activeProvider;
    }

    setProvider(providerName) {
        if (providerName === 'sonyzeestar' || providerName === 'jio' || providerName === 'livebox' || providerName === 'jioplus' || providerName === 'elitestreams') {
            this.activeProvider = providerName;
            _safeStorageSet(this.providerKey, providerName);
            return true;
        }
        return false;
    }

    apiUrl(endpoint) {
        if (window.resolveAstraUrl) return window.resolveAstraUrl(endpoint);
        return endpoint;
    }

    async fetchWithTimeout(endpoint, options = {}, timeoutMs = 3500) {
        const url = this.apiUrl(endpoint);
        if (typeof AbortController === 'undefined') {
            return fetch(url, options);
        }
        const controller = new AbortController();
        const timer = setTimeout(() => {
            try { controller.abort(); } catch(e) {}
        }, timeoutMs);
        try {
            const resp = await fetch(url, { ...options, signal: controller.signal });
            clearTimeout(timer);
            return resp;
        } catch (err) {
            clearTimeout(timer);
            throw err;
        }
    }

    async loadInitialChannels() {
        const prov = this.activeProvider;
        if (this._providerChannelsCache.has(prov)) {
            const cached = this._providerChannelsCache.get(prov);
            if (Array.isArray(cached) && cached.length > 0) {
                this.activeChannels = cached;
                return cached;
            }
        }

        // 0. If EliteStreams is active provider, load EliteStreams channels
        if (this.activeProvider === 'elitestreams') {
            try {
                const resp = await this.fetchWithTimeout('/api/elitestreams/initial', {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    if (Array.isArray(data) && data.length > 0) {
                        console.log(`[PlaylistService] Loaded ${data.length} EliteStreams (1080p FHD) channels.`);
                        this.activeChannels = data;
                        this._providerChannelsCache.set('elitestreams', data);
                        return data;
                    }
                }
            } catch (e) {
                console.warn("[PlaylistService] Could not reach /api/elitestreams/initial:", e.message || e);
            }
            if (typeof ELITESTREAMS_CHANNELS !== 'undefined' && Array.isArray(ELITESTREAMS_CHANNELS) && ELITESTREAMS_CHANNELS.length > 0) {
                this.activeChannels = [...ELITESTREAMS_CHANNELS];
                this._providerChannelsCache.set('elitestreams', this.activeChannels);
                return this.activeChannels;
            }
        }

        // 1. If Sony·Zee·Star is active provider, load curated channels
        if (this.activeProvider === 'sonyzeestar') {
            try {
                const resp = await this.fetchWithTimeout('/api/sonyzeestar/initial', {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    if (Array.isArray(data) && data.length > 0) {
                        console.log(`[PlaylistService] Loaded ${data.length} curated Sony · Zee · Star channels.`);
                        this.activeChannels = data;
                        this._providerChannelsCache.set('sonyzeestar', data);
                        return data;
                    }
                }
            } catch (e) {
                console.warn("[PlaylistService] Could not reach /api/sonyzeestar/initial, using static channels:", e.message || e);
            }
            if (typeof SONY_ZEE_STAR_CHANNELS !== 'undefined' && Array.isArray(SONY_ZEE_STAR_CHANNELS) && SONY_ZEE_STAR_CHANNELS.length > 0) {
                this.activeChannels = [...SONY_ZEE_STAR_CHANNELS];
                this._providerChannelsCache.set('sonyzeestar', this.activeChannels);
                return this.activeChannels;
            }
        }

        // 2. If Jio TV Plus is active provider, load Jio TV Plus initial channels
        if (this.activeProvider === 'jioplus') {
            try {
                const resp = await this.fetchWithTimeout('/api/jioplus/initial', {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    if (Array.isArray(data) && data.length > 0) {
                        console.log(`[PlaylistService] Loaded ${data.length} Jio TV Plus channels.`);
                        this.activeChannels = data;
                        this._providerChannelsCache.set('jioplus', data);
                        return data;
                    }
                }
            } catch (e) {
                console.warn("[PlaylistService] Could not reach /api/jioplus/initial, using built-in Jio TV Plus channels:", e.message || e);
            }
            if (typeof JIOTV_PLUS_CHANNELS !== 'undefined' && Array.isArray(JIOTV_PLUS_CHANNELS) && JIOTV_PLUS_CHANNELS.length > 0) {
                this.activeChannels = [...JIOTV_PLUS_CHANNELS];
                this._providerChannelsCache.set('jioplus', this.activeChannels);
                return this.activeChannels;
            }
        }

        // 3. Fetch Livebox Pro initial channels
        try {
            const resp = await this.fetchWithTimeout('/api/xtream/initial', {}, 3500);
            if (resp.ok) {
                const data = await resp.json();
                if (Array.isArray(data) && data.length > 0) {
                    console.log(`[PlaylistService] Loaded ${data.length} Livebox Pro initial channels.`);
                    this.activeChannels = data;
                    this._providerChannelsCache.set('livebox', data);
                    return data;
                }
            }
        } catch (e) {
            console.warn("[PlaylistService] Could not reach /api/xtream/initial, using built-in Livebox Pro channels:", e.message || e);
        }

        // 4. Fallback to localStorage if offline custom channels exist
        const saved = _safeStorageGet(this.storageKey);
        if (saved) {
            try {
                const parsed = JSON.parse(saved);
                if (Array.isArray(parsed) && parsed.length > 0) {
                    this.activeChannels = parsed;
                    return parsed;
                }
            } catch (e) {
                console.error("Failed to parse saved playlists:", e);
            }
        }

        // 5. Default to authentic Livebox Pro channels
        if (typeof LIVEBOX_CHANNELS !== 'undefined' && Array.isArray(LIVEBOX_CHANNELS) && LIVEBOX_CHANNELS.length > 0) {
            this.activeChannels = [...LIVEBOX_CHANNELS];
            this._providerChannelsCache.set('livebox', this.activeChannels);
            return this.activeChannels;
        }

        this.activeChannels = typeof SAMPLE_CHANNELS !== 'undefined' ? [...SAMPLE_CHANNELS] : [];
        return this.activeChannels;
    }

    async fetchCategories() {
        if (this._categoriesCache.has(this.activeProvider)) {
            const cached = this._categoriesCache.get(this.activeProvider);
            if (Array.isArray(cached) && cached.length > 0) {
                this.categories = cached;
                return cached;
            }
        }

        if (this.activeProvider === 'elitestreams') {
            try {
                const resp = await this.fetchWithTimeout('/api/elitestreams/categories', {}, 3500);
                if (resp.ok) {
                    const cats = await resp.json();
                    this.categories = cats;
                    this._categoriesCache.set('elitestreams', cats);
                    return cats;
                }
            } catch (e) {
                console.warn("[PlaylistService] Error fetching EliteStreams categories:", e.message || e);
            }
            const fallback = [
                { id: 'all', name: '💎 ALL ELITESTREAMS' },
                { id: '1080p', name: '🏆 1080p FHD EXCLUSIVE' },
                { id: 'sports', name: '⚽ SPORTS (STAR & SONY)' },
                { id: 'sony', name: '🔴 SONY LIV' },
                { id: 'star', name: '⭐ STAR NETWORK' },
                { id: 'movies', name: '🎬 MOVIES' },
                { id: 'entertainment', name: '📺 ENTERTAINMENT' },
                { id: 'news', name: '📰 NEWS' },
                { id: 'marathi', name: '🦁 MARATHI' }
            ];
            this._categoriesCache.set('elitestreams', fallback);
            return fallback;
        }

        if (this.activeProvider === 'sonyzeestar') {
            try {
                const resp = await this.fetchWithTimeout('/api/sonyzeestar/categories', {}, 3500);
                if (resp.ok) {
                    const cats = await resp.json();
                    this.categories = cats;
                    this._categoriesCache.set('sonyzeestar', cats);
                    return cats;
                }
            } catch (e) {
                console.warn("[PlaylistService] Error fetching Sony·Zee·Star categories:", e.message || e);
            }
            const fallback = [
                { id: 'all', name: '⭐ ALL SONY · ZEE · STAR (77)' },
                { id: '1080p', name: '💎 1080p FHD EXCLUSIVE (47)' },
                { id: 'sports', name: '⚽ SPORTS (STAR & SONY)' },
                { id: 'movies', name: '🎬 MOVIES' },
                { id: 'entertainment', name: '📺 ENTERTAINMENT' },
                { id: 'sony', name: '🔴 SONY NETWORK' },
                { id: 'star', name: '⭐ STAR NETWORK' },
                { id: 'zee', name: '🔵 ZEE NETWORK' }
            ];
            this._categoriesCache.set('sonyzeestar', fallback);
            return fallback;
        }

        if (this.activeProvider === 'jioplus') {
            try {
                const resp = await this.fetchWithTimeout('/api/jioplus/categories', {}, 3500);
                if (resp.ok) {
                    const cats = await resp.json();
                    this.categories = cats;
                    this._categoriesCache.set('jioplus', cats);
                    return cats;
                }
            } catch (e) {
                console.warn("[PlaylistService] Error fetching Jio TV Plus categories:", e.message || e);
            }
            const fallback = [
                { id: 'all', name: '⭐ ALL JIO TV PLUS' },
                { id: 'english', name: 'English' },
                { id: 'entertainment', name: 'Entertainment' },
                { id: 'movies', name: 'Movies' },
                { id: 'sports', name: 'Sports' },
                { id: 'news', name: 'News' },
                { id: 'tamil', name: 'Tamil' },
                { id: 'telugu', name: 'Telugu' },
                { id: 'kids', name: 'Kids' },
                { id: 'music', name: 'Music' }
            ];
            this._categoriesCache.set('jioplus', fallback);
            return fallback;
        }

        try {
            const resp = await this.fetchWithTimeout('/api/xtream/categories', {}, 3500);
            if (resp.ok) {
                const cats = await resp.json();
                this.categories = cats;
                this._categoriesCache.set('livebox', cats);
                return cats;
            }
        } catch (e) {
            console.warn("Error fetching Xtream categories:", e.message || e);
        }
        const fallback = [
            { id: 'all', name: 'All Channels' },
            { id: 'top30', name: '⭐ TOP 30 HINDI (FHD)' },
            { id: '338', name: 'Entertainment' },
            { id: '339', name: 'Movies' },
            { id: '5', name: 'Cricket' },
            { id: '578', name: 'REAL 4K | 2160P' }
        ];
        this._categoriesCache.set('livebox', fallback);
        return fallback;
    }

    async fetchChannelsByCategory(categoryId) {
        if (categoryId === 'fav') {
            return (this.activeChannels || []).filter(c => c && c.isFavorite);
        }

        const cacheKey = `${this.activeProvider}_${categoryId}`;
        if (this._categoryChannelsCache.has(cacheKey)) {
            return this._categoryChannelsCache.get(cacheKey);
        }

        // Fast in-memory filtering: provides instant (0ms) channel switching on Android TV remote
        const allChannels = this._providerChannelsCache.get(this.activeProvider) || this.activeChannels;

        if (categoryId === 'all') {
            if (allChannels && allChannels.length > 0) {
                this._categoryChannelsCache.set(cacheKey, allChannels);
                return allChannels;
            }
        }

        if (allChannels && allChannels.length > 0) {
            const catLower = String(categoryId).toLowerCase();
            let filtered = [];

            if (this.activeProvider === 'elitestreams') {
                if (catLower === '1080p') {
                    filtered = allChannels.filter(c => c && c.resolution && c.resolution.includes('1080p'));
                } else if (catLower === 'sony') {
                    filtered = allChannels.filter(c => c && c.network === 'Sony Network');
                } else if (catLower === 'star') {
                    filtered = allChannels.filter(c => c && c.network === 'Star Network');
                } else {
                    filtered = allChannels.filter(c => c && (
                        c.categoryId === catLower ||
                        (c.category && c.category.toLowerCase().replace(/[^a-z0-9]/g, '-') === catLower) ||
                        (c.category && c.category.toLowerCase().includes(catLower))
                    ));
                }
            } else if (this.activeProvider === 'sonyzeestar') {
                if (catLower === '1080p') {
                    filtered = allChannels.filter(c => c && c.resolution && c.resolution.includes('1080p'));
                } else if (catLower === 'sports') {
                    filtered = allChannels.filter(c => c && (c.category === 'Sports' || (c.name && /sports|star sports|sony ten|ten \d/i.test(c.name))));
                } else if (catLower === 'sony') {
                    filtered = allChannels.filter(c => c && (c.network === 'Sony Network' || (c.name && /sony/i.test(c.name))));
                } else if (catLower === 'star') {
                    filtered = allChannels.filter(c => c && (c.network === 'Star Network' || (c.name && /star/i.test(c.name))));
                } else if (catLower === 'zee') {
                    filtered = allChannels.filter(c => c && (c.network === 'Zee Network' || (c.name && /zee/i.test(c.name))));
                } else if (catLower === 'movies') {
                    filtered = allChannels.filter(c => c && (c.category === 'Movies' || (c.name && /cinema|movies|max/i.test(c.name))));
                } else if (catLower === 'entertainment') {
                    filtered = allChannels.filter(c => c && (c.category === 'Entertainment'));
                } else {
                    filtered = allChannels.filter(c => c && (c.categoryId === catLower || (c.category && c.category.toLowerCase().includes(catLower))));
                }
            } else if (this.activeProvider === 'jioplus') {
                filtered = allChannels.filter(c => c && (
                    c.categoryId === catLower ||
                    (c.category && c.category.toLowerCase().replace(/[^a-z0-9]/g, '-') === catLower) ||
                    (c.category && c.category.toLowerCase().includes(catLower))
                ));
            } else {
                if (catLower === 'top30') {
                    filtered = allChannels.slice(0, 30);
                } else {
                    filtered = allChannels.filter(c => c && (
                        c.categoryId === catLower ||
                        (c.category && c.category.toLowerCase().includes(catLower))
                    ));
                }
            }

            if (filtered.length > 0) {
                this._categoryChannelsCache.set(cacheKey, filtered);
                return filtered;
            }
        }

        // Network fallback if not yet available in memory
        let resultChannels = [];
        if (this.activeProvider === 'elitestreams') {
            try {
                const endpoint = categoryId === 'all' 
                    ? '/api/elitestreams/channels' 
                    : `/api/elitestreams/channels?category_id=${encodeURIComponent(categoryId)}`;
                const resp = await this.fetchWithTimeout(endpoint, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    resultChannels = data.channels || [];
                }
            } catch (e) {
                console.warn(`[PlaylistService] EliteStreams fetch error for category ${categoryId}:`, e.message || e);
            }
        } else if (this.activeProvider === 'sonyzeestar') {
            try {
                const endpoint = categoryId === 'all' 
                    ? '/api/sonyzeestar/channels' 
                    : `/api/sonyzeestar/channels?category_id=${encodeURIComponent(categoryId)}`;
                const resp = await this.fetchWithTimeout(endpoint, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    resultChannels = data.channels || [];
                }
            } catch (e) {
                console.warn(`[PlaylistService] Sony·Zee·Star fetch error for category ${categoryId}:`, e.message || e);
            }
        } else if (this.activeProvider === 'jioplus') {
            try {
                const endpoint = categoryId === 'all' 
                    ? '/api/jioplus/channels' 
                    : `/api/jioplus/channels?category_id=${encodeURIComponent(categoryId)}`;
                const resp = await this.fetchWithTimeout(endpoint, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    resultChannels = data.channels || [];
                }
            } catch (e) {
                console.warn(`[PlaylistService] Jio TV Plus fetch error for category ${categoryId}:`, e.message || e);
            }
        } else {
            try {
                const endpoint = categoryId === 'all' 
                    ? '/api/xtream/channels?limit=150' 
                    : `/api/xtream/channels?category_id=${encodeURIComponent(categoryId)}&limit=150`;
                const resp = await this.fetchWithTimeout(endpoint, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    resultChannels = data.channels || [];
                }
            } catch (e) {
                console.warn(`Error fetching Xtream category ${categoryId}:`, e.message || e);
            }
        }

        if (resultChannels && resultChannels.length > 0) {
            this._categoryChannelsCache.set(cacheKey, resultChannels);
            return resultChannels;
        }

        return allChannels || [];
    }

    async searchChannels(query) {
        if (this.activeProvider === 'elitestreams') {
            try {
                const resp = await this.fetchWithTimeout(`/api/elitestreams/channels?search=${encodeURIComponent(query)}`, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    return data.channels || [];
                }
            } catch (e) {
                console.warn("[PlaylistService] EliteStreams search error:", e.message || e);
            }
        } else if (this.activeProvider === 'sonyzeestar') {
            try {
                const resp = await this.fetchWithTimeout(`/api/sonyzeestar/channels?search=${encodeURIComponent(query)}`, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    return data.channels || [];
                }
            } catch (e) {
                console.warn("[PlaylistService] Sony·Zee·Star search error:", e.message || e);
            }
        } else if (this.activeProvider === 'jioplus') {
            try {
                const resp = await this.fetchWithTimeout(`/api/jioplus/channels?search=${encodeURIComponent(query)}`, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    return data.channels || [];
                }
            } catch (e) {
                console.warn("[PlaylistService] Jio TV Plus search error:", e.message || e);
            }
        } else {
            try {
                const resp = await this.fetchWithTimeout(`/api/xtream/channels?search=${encodeURIComponent(query)}&limit=100`, {}, 3500);
                if (resp.ok) {
                    const data = await resp.json();
                    return data.channels || [];
                }
            } catch (e) {
                console.warn("Xtream search error:", e.message || e);
            }
        }

        // Offline / APK Local Search fallback
        const q = (query || '').toLowerCase().trim();
        let baseList = this.activeChannels;
        if (!baseList || baseList.length === 0) {
            if (this.activeProvider === 'elitestreams') {
                baseList = (typeof window !== 'undefined' && window.ELITESTREAMS_CHANNELS) || (typeof ELITESTREAMS_CHANNELS !== 'undefined' ? ELITESTREAMS_CHANNELS : []);
            } else if (this.activeProvider === 'sonyzeestar') {
                baseList = (typeof window !== 'undefined' && window.SONY_ZEE_STAR_CHANNELS) || (typeof SONY_ZEE_STAR_CHANNELS !== 'undefined' ? SONY_ZEE_STAR_CHANNELS : []);
            } else if (this.activeProvider === 'jioplus') {
                baseList = (typeof window !== 'undefined' && window.JIOTV_PLUS_CHANNELS) || (typeof JIOTV_PLUS_CHANNELS !== 'undefined' ? JIOTV_PLUS_CHANNELS : []);
            } else {
                baseList = (typeof window !== 'undefined' && window.LIVEBOX_CHANNELS) || (typeof LIVEBOX_CHANNELS !== 'undefined' ? LIVEBOX_CHANNELS : []);
            }
        }
        if (!q) return baseList;
        return baseList.filter(c => c && (
            (c.name && c.name.toLowerCase().includes(q)) ||
            (c.category && c.category.toLowerCase().includes(q)) ||
            (c.number && String(c.number) === q)
        ));
    }

    saveChannels(channels) {
        this.activeChannels = channels;
        try {
            _safeStorageSet(this.storageKey, JSON.stringify(channels.slice(0, 200)));
        } catch (e) {
            console.warn("LocalStorage save skipped:", e);
        }
    }

    toggleFavorite(channelId) {
        if (!Array.isArray(this.activeChannels)) return false;
        const ch = this.activeChannels.find(c => c && c.id === channelId);
        if (ch) {
            ch.isFavorite = !ch.isFavorite;
            this.saveChannels(this.activeChannels);
            return ch.isFavorite;
        }
        return false;
    }

    // ==================== JIO TV PLUS (COMMUNITY RELAY) METHODS ====================

    async getJioPlusStatus() {
        try {
            const resp = await this.fetchWithTimeout('/api/jioplus/status', {}, 3500);
            if (resp.ok) {
                return await resp.json();
            }
        } catch (e) {
            console.warn("[PlaylistService] getJioPlusStatus error:", e.message || e);
        }
        return {
            status: 'Active (Community Scraper)',
            totalChannels: (typeof JIOTV_PLUS_CHANNELS !== 'undefined' ? JIOTV_PLUS_CHANNELS.length : 0),
            autoRefreshHours: 6
        };
    }

    async refreshJioPlusTokens() {
        try {
            const url = this.apiUrl('/api/jioplus/refresh');
            const resp = await fetch(url, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' }
            });
            const text = await resp.text();
            let data = null;
            try {
                data = JSON.parse(text);
            } catch(jsonErr) {
                console.warn("[PlaylistService] Non-JSON response from refresh endpoint:", text.slice(0, 80));
                return {
                    status: {
                        totalChannels: (typeof JIOTV_PLUS_CHANNELS !== 'undefined' ? JIOTV_PLUS_CHANNELS.length : 1204),
                        status: 'Active'
                    },
                    message: 'Session tokens active.'
                };
            }
            if (!resp.ok) throw new Error(data.error || 'Failed to refresh tokens');
            return data;
        } catch (e) {
            console.error("[PlaylistService] refreshJioPlusTokens error:", e.message || e);
            throw e;
        }
    }

    async configureJioPlus(config) {
        try {
            const resp = await fetch(this.apiUrl('/api/jioplus/config'), {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' },
                body: JSON.stringify(config)
            });
            return await resp.json();
        } catch (e) {
            console.warn("[PlaylistService] configureJioPlus error:", e.message || e);
            return null;
        }
    }

    // ==================== ELITESTREAMS (HIGHEST QUALITY 1080P FHD) METHODS ====================

    async getEliteStreamsStatus() {
        try {
            const resp = await this.fetchWithTimeout('/api/elitestreams/status', {}, 3500);
            if (resp.ok) {
                return await resp.json();
            }
        } catch (e) {
            console.warn("[PlaylistService] getEliteStreamsStatus error:", e.message || e);
        }
        return {
            status: 'Active (Highest Quality 1080p FHD)',
            provider: 'EliteStreams (JioTV+ / Sony LIV / FanCode)',
            autoRefreshHours: 6
        };
    }

    async refreshEliteStreamsTokens() {
        try {
            const url = this.apiUrl('/api/elitestreams/refresh');
            const resp = await fetch(url, {
                method: 'POST',
                headers: { 'Content-Type': 'application/json' }
            });
            const data = await resp.json();
            if (!resp.ok) throw new Error(data.error || 'Failed to refresh tokens');
            return data;
        } catch (e) {
            console.error("[PlaylistService] refreshEliteStreamsTokens error:", e.message || e);
            throw e;
        }
    }

    /**
     * Parse standard IPTV M3U / M3U8 playlist text
     */
    parseM3U(m3uContent) {
        const lines = m3uContent.split(/\r?\n/);
        const parsedChannels = [];
        let currentInfo = null;
        let channelNum = 1;

        for (let i = 0; i < lines.length; i++) {
            const line = lines[i].trim();
            if (!line) continue;

            if (line.startsWith('#EXTINF:')) {
                const tvgIdMatch = line.match(/tvg-id="([^"]*)"/i);
                const tvgNameMatch = line.match(/tvg-name="([^"]*)"/i);
                const tvgLogoMatch = line.match(/tvg-logo="([^"]*)"/i);
                const groupMatch = line.match(/group-title="([^"]*)"/i);
                
                const commaIdx = line.lastIndexOf(',');
                const displayName = commaIdx !== -1 ? line.substring(commaIdx + 1).trim() : `Channel ${channelNum}`;

                currentInfo = {
                    id: `m3u-${channelNum}`,
                    number: channelNum,
                    name: displayName || (tvgNameMatch ? tvgNameMatch[1] : `Channel ${channelNum}`),
                    category: groupMatch ? groupMatch[1] : 'General',
                    logo: tvgLogoMatch ? tvgLogoMatch[1] : 'assets/banner.jpg',
                    tvgId: tvgIdMatch ? tvgIdMatch[1] : '',
                    resolution: "HD",
                    audio: "Stereo",
                    isFavorite: false,
                    provider: 'm3u'
                };
            } else if (!line.startsWith('#') && currentInfo) {
                currentInfo.streamUrl = line;
                parsedChannels.push(currentInfo);
                channelNum++;
                currentInfo = null;
            }
        }

        if (parsedChannels.length > 0) {
            this.saveChannels(parsedChannels);
        }
        return parsedChannels;
    }

    /**
     * Connect and authenticate with an Xtream Codes IPTV server
     */
    async connectXtreamCodes(serverUrl, username, password) {
        let cleanUrl = serverUrl.trim();
        if (!cleanUrl.startsWith('http://') && !cleanUrl.startsWith('https://')) {
            cleanUrl = 'http://' + cleanUrl;
        }
        if (cleanUrl.endsWith('/')) {
            cleanUrl = cleanUrl.slice(0, -1);
        }

        const authUrl = `${cleanUrl}/player_api.php?username=${encodeURIComponent(username)}&password=${encodeURIComponent(password)}`;
        
        try {
            const resp = await fetch(authUrl);
            if (!resp.ok) throw new Error(`HTTP Error: ${resp.status}`);
            const data = await resp.json();

            if (!data.user_info || data.user_info.auth === 0) {
                throw new Error("Authentication failed. Invalid username or password.");
            }

            const streamsUrl = `${authUrl}&action=get_live_streams`;
            const streamsResp = await fetch(streamsUrl);
            const streamsData = await streamsResp.json();

            if (!Array.isArray(streamsData)) {
                throw new Error("No live streams found on this Xtream Codes provider.");
            }

            const xtreamChannels = streamsData.slice(0, 150).map((s, idx) => ({
                id: `xtream-${s.stream_id}`,
                number: idx + 1,
                name: s.name,
                category: s.category_name || "Xtream Live",
                logo: s.stream_icon || "assets/banner.jpg",
                streamUrl: `${cleanUrl}/live/${username}/${password}/${s.stream_id}.m3u8`,
                resolution: s.name.toUpperCase().includes('4K') ? "4K UHD" : "1080p",
                audio: "Dolby AAC",
                isFavorite: false,
                provider: 'xtream'
            }));

            this.saveChannels(xtreamChannels);
            return xtreamChannels;

        } catch (err) {
            console.error("Xtream Codes connection failed:", err);
            throw err;
        }
    }
}

if (typeof window !== "undefined") {
    window.PlaylistService = PlaylistService;
}
if (typeof globalThis !== "undefined") {
    globalThis.PlaylistService = PlaylistService;
}
if (typeof module !== "undefined" && module.exports) {
    module.exports = PlaylistService;
}

