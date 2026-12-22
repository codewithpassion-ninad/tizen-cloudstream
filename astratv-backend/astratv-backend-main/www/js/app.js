/**
 * AstraTV - TiviMate Style IPTV Player for Android TV
 * Main Application Orchestrator
 */

/* global PlaylistService, generateDynamicEpg, IptvPlayerEngine, EpgManager, MultiViewManager, DpadController */

var AppIcons = (typeof window !== 'undefined' && window.AppIcons) 
    ? window.AppIcons 
    : (typeof globalThis !== 'undefined' && globalThis.AppIcons ? globalThis.AppIcons : { get: () => '' });

// Helper utilities for resilient DOM operations
function safeGet(id) {
    return document.getElementById(id);
}

function safeText(id, text) {
    const el = safeGet(id);
    if (el) el.textContent = text !== undefined && text !== null ? text : '';
}

function safeSrc(id, src, fallback = 'assets/banner.jpg') {
    const el = safeGet(id);
    if (el) el.src = src || fallback;
}

function safeOn(id, event, handler) {
    const el = safeGet(id);
    if (el) {
        el.addEventListener(event, handler);
    }
}

class AstraTvApp {
    constructor() {
        // Initial channels: EliteStreams 💎 (Highest Quality 1080p FHD Broadcast Feeds)
        const savedProv = (typeof localStorage !== 'undefined') ? (localStorage.getItem('astratv_active_provider') || 'elitestreams') : 'elitestreams';
        const getChannelsSource = () => {
            const elitestreams = (typeof window !== 'undefined' && window.ELITESTREAMS_CHANNELS) || (typeof ELITESTREAMS_CHANNELS !== 'undefined' ? ELITESTREAMS_CHANNELS : null);
            const sonyzeestar = (typeof window !== 'undefined' && window.SONY_ZEE_STAR_CHANNELS) || (typeof SONY_ZEE_STAR_CHANNELS !== 'undefined' ? SONY_ZEE_STAR_CHANNELS : null);
            const jioplus = (typeof window !== 'undefined' && window.JIOTV_PLUS_CHANNELS) || (typeof JIOTV_PLUS_CHANNELS !== 'undefined' ? JIOTV_PLUS_CHANNELS : null);
            const livebox = (typeof window !== 'undefined' && window.LIVEBOX_CHANNELS) || (typeof LIVEBOX_CHANNELS !== 'undefined' ? LIVEBOX_CHANNELS : null);
            const sample = (typeof window !== 'undefined' && window.SAMPLE_CHANNELS) || (typeof SAMPLE_CHANNELS !== 'undefined' ? SAMPLE_CHANNELS : null);
            if (savedProv === 'elitestreams' && Array.isArray(elitestreams) && elitestreams.length > 0) return [...elitestreams];
            if (savedProv === 'sonyzeestar' && Array.isArray(sonyzeestar) && sonyzeestar.length > 0) return [...sonyzeestar];
            if (savedProv === 'jioplus' && Array.isArray(jioplus) && jioplus.length > 0) return [...jioplus];
            if (savedProv === 'livebox' && Array.isArray(livebox) && livebox.length > 0) return [...livebox];
            if (Array.isArray(elitestreams) && elitestreams.length > 0) return [...elitestreams];
            if (Array.isArray(sonyzeestar) && sonyzeestar.length > 0) return [...sonyzeestar];
            if (Array.isArray(jioplus) && jioplus.length > 0) return [...jioplus];
            if (Array.isArray(livebox) && livebox.length > 0) return [...livebox];
            if (Array.isArray(sample) && sample.length > 0) return [...sample];
            return [];
        };
        this.channels = getChannelsSource();
        this.epgData = typeof generateDynamicEpg === 'function' ? generateDynamicEpg(this.channels) : {};
        this.currentChannelIndex = 0;
        this.currentCategory = 'All Channels';
        this.searchQuery = '';

        // EPG Focus Coordinates
        this.epgFocusedChannelIndex = 0;
        this.epgFocusedProgramIndex = 0;

        // Menu Focus
        this.focusedMenuItemIndex = 0;
        this.focusedChannelListIndex = 0;

        // Timers
        this.osdTimer = null;
        this.toastTimer = null;

        // 1. Core Services & Video Player (SYNCHRONOUS IMMEDIATE INIT)
        const PlaylistServiceClass = (typeof window !== 'undefined' && window.PlaylistService) || (typeof PlaylistService !== 'undefined' ? PlaylistService : null);
        this.playlistService = PlaylistServiceClass ? new PlaylistServiceClass() : null;

        const videoElement = safeGet('main-video');
        const PlayerEngineClass = (typeof window !== 'undefined' && window.IptvPlayerEngine) || (typeof IptvPlayerEngine !== 'undefined' ? IptvPlayerEngine : null);
        this.player = PlayerEngineClass ? new PlayerEngineClass(videoElement) : null;

        // 2. EPG & Multi-View
        const EpgClass = (typeof window !== 'undefined' && window.EpgManager) || (typeof EpgManager !== 'undefined' ? EpgManager : null);
        this.epgManager = EpgClass ? new EpgClass(this.channels, this.epgData) : null;

        const multiContainer = safeGet('multiview-surface');
        const MultiViewClass = (typeof window !== 'undefined' && window.MultiViewManager) || (typeof MultiViewManager !== 'undefined' ? MultiViewManager : null);
        this.multiView = MultiViewClass ? new MultiViewClass(multiContainer, this.channels) : null;

        // 3. D-Pad Controller (IMMEDIATE SO REMOTE / KEYS WORK INSTANTLY)
        const DpadClass = (typeof window !== 'undefined' && window.DpadController) || (typeof DpadController !== 'undefined' ? DpadController : null);
        this.dpad = DpadClass ? new DpadClass(this) : null;

        // 4. Bind Events & UI
        this.bindPlayerEvents();
        this.setupQuickActions();
        this.setupModals();
        this._initCategoryTabsSync();
        this._initIdleHintBar();

        // 5. Render channel list and start playback directly in fullscreen video with sleek OSD mini-banner
        this.renderChannelListItems();
        if (this.channels.length > 0) {
            this.playChannelByIndex(0);
            this.showOsdBanner();
        }

        // 6. Asynchronous Background Server Sync
        this.syncServerData();

        // 7. Jio TV Plus Auto-Refresh Interval (Every 6 to 12 Hours)
        // Automatically keeps community streaming tokens (__hdnea__=...) continuously valid
        if (this._jioPlusClientTimer) clearInterval(this._jioPlusClientTimer);
        this._jioPlusClientTimer = setInterval(async () => {
            if (this.playlistService && this.playlistService.getProvider() === 'jioplus') {
                console.log('[AstraTV] 6-hour client refresh triggered for Jio TV Plus session tokens...');
                try {
                    await this.playlistService.refreshJioPlusTokens();
                    this.channels = await this.playlistService.loadInitialChannels();
                    this.renderChannelListItems();
                    await this.updateJioPlusBannerUI();
                    this.showNotification('Jio TV Plus session tokens auto-refreshed (6h cycle)');
                } catch (e) {
                    console.warn('[AstraTV] Client auto-refresh error:', e);
                }
            }
        }, 6 * 60 * 60 * 1000);

        // Live EPG ticker
        setInterval(() => {
            if (this.epgManager && typeof this.epgManager.updateTimeMarker === 'function') {
                this.epgManager.updateTimeMarker();
            }
            this.updateOsdProgress();
        }, 15000);

        // 8. Zero-Config Local Wi-Fi Auto-Discovery for Android TV
        this.initAutoDiscovery();
    }

    async syncServerData() {
        try {
            await this.setupCategoryTabs();
            const serverChannels = await this.playlistService.loadInitialChannels();
            if (Array.isArray(serverChannels) && serverChannels.length > 0) {
                console.log(`[AstraTV] Background sync loaded ${serverChannels.length} server channels.`);
                this.channels = serverChannels;
                this.epgData = typeof generateDynamicEpg === 'function' ? generateDynamicEpg(this.channels) : {};
                this.epgManager = new EpgManager(this.channels, this.epgData);
                if (this.multiView) this.multiView.channels = this.channels;
                this.renderChannelListItems();
                if (!this.player.currentChannel || !this.player.video || this.player.video.paused) {
                    this.playChannelByIndex(0);
                }
                const prov = this.playlistService.getProvider();
                const provName = prov === 'elitestreams' ? 'EliteStreams (1080p FHD)' : (prov === 'sonyzeestar' ? 'Sony · Zee · Star (1080p FHD)' : (prov === 'jioplus' ? 'Jio TV Plus' : (prov === 'jio' ? 'JioTV Live' : 'Livebox Pro')));
                this.showNotification(`Connected to ${provName} (${serverChannels.length} channels)`);
            }
        } catch (err) {
            console.warn("[AstraTV] Background server sync error:", err.message || err);
        }
    }

    async initAutoDiscovery() {
        // Never flood local Wi-Fi with 1,000 parallel requests on startup to protect live stream bandwidth
        if (!window.astraDiscovery) return;
        const currentSaved = (typeof localStorage !== 'undefined') ? localStorage.getItem('astratv_api_server') : null;
        if (currentSaved) {
            // Already configured (e.g. Render cloud backend or saved PC server)
            return;
        }
        // Try quick mDNS or loopback only (1 quick probe, zero subnet flood)
        try {
            const check = await window.astraDiscovery.probeUrl('http://astratv.local:3000', 500);
            if (check && check.success) {
                window.astraDiscovery.saveAndNotify('http://astratv.local:3000', check.data);
                this.syncServerData();
            }
        } catch (e) { }
    }

    bindPlayerEvents() {
        const bufferSpinner = safeGet('player-buffering-spinner');
        const errorToast = safeGet('player-error-toast');

        this.player.on('buffering', (isBuffering) => {
            if (bufferSpinner) {
                if (isBuffering) {
                    bufferSpinner.style.display = 'flex';
                    if (this._spinnerSafetyTimer) clearTimeout(this._spinnerSafetyTimer);
                    this._spinnerSafetyTimer = setTimeout(() => {
                        bufferSpinner.style.display = 'none';
                    }, 3500);
                } else {
                    if (this._spinnerSafetyTimer) clearTimeout(this._spinnerSafetyTimer);
                    bufferSpinner.style.display = 'none';
                }
            }
        });

        this.player.on('streamFallback', (data) => {
            console.log('[AstraTV] Auto-switched to working fallback stream:', data);
            this.showNotification(`Playing verified live stream for ${data.channel?.name || 'Channel'}`);
        });

        this.player.on('streamFailed', (data) => {
            console.warn('[AstraTV] Stream failed completely:', data);
            this.showNotification(data?.error || 'Channel stream offline. Please choose another channel.');
        });

        this.player.on('error', (err) => {
            console.warn("Stream playback issue:", err);
            if (errorToast) {
                errorToast.textContent = "Stream source unreachable. Trying fallback...";
                errorToast.classList.add('visible');
                setTimeout(() => errorToast.classList.remove('visible'), 4000);
            }
        });

        this.player.on('aspectRatioChanged', (data) => {
            safeText('osd-ch-aspect', data.label);
            this.showNotification(`Aspect Ratio: ${data.label}`);
        });

        this.player.on('clarityModeChanged', (data) => {
            safeText('osd-ch-clarity', `AI: ${data.label}`);
            const badge = safeGet('osd-btn-clarity');
            if (badge) {
                if (data.id !== 'off') {
                    badge.classList.add('active-boost');
                } else {
                    badge.classList.remove('active-boost');
                }
            }
            this.showNotification(`AI Clarity Boost: ${data.label}`);
        });

        this.player.on('colorModeChanged', (data) => {
            safeText('osd-ch-color', data.label);
            const badge = safeGet('osd-btn-color');
            if (badge) {
                if (data.id !== 'off') {
                    badge.classList.add('active-boost');
                } else {
                    badge.classList.remove('active-boost');
                }
            }
            this.showNotification(`Color Grade: ${data.label}`);
        });

        this.player.on('hdrModeChanged', (data) => {
            safeText('osd-ch-hdr', data.label.split(' (')[0]);
            const badge = safeGet('osd-btn-hdr');
            if (badge) {
                if (data.id !== 'sdr') {
                    badge.classList.add('active-boost');
                } else {
                    badge.classList.remove('active-boost');
                }
            }
            this.showNotification(`HDR Mode: ${data.label}`);
        });

        this.player.on('qualitiesAvailable', (qualities) => {
            const el = safeGet('osd-ch-res');
            if (el) {
                const count = qualities ? qualities.length : 0;
                const currCh = this.channels[this.currentChannelIndex];
                el.textContent = count > 1 ? `Auto (${qualities[0].height || 'HD'}p)` : (currCh?.resolution || '1080p');
            }
        });

        this.player.on('qualitySelected', (data) => {
            safeText('osd-ch-res', data.name);
            this.showNotification(`Quality switched to: ${data.name}`);
        });

        this.player.on('qualityChanged', (data) => {
            safeText('osd-ch-res', `${data.height}p (${data.bitrate}k)`);
        });

        this.player.on('audioTracksAvailable', (tracks) => {
            const el = safeGet('osd-ch-audio');
            if (el && tracks && tracks.length > 0) {
                el.textContent = tracks[0].name;
            }
        });

        this.player.on('audioTrackSelected', (track) => {
            safeText('osd-ch-audio', track.name);
            this.showNotification(`Audio Track: ${track.name}`);
        });

        this.player.on('volumeChanged', (data) => {
            this.showNotification(data.muted ? 'Muted' : `Volume: ${Math.round(data.volume * 100)}%`);
        });

        this.player.on('fpsUpdate', (data) => {
            const val = safeGet('osd-fps-val');
            const badge = safeGet('osd-fps-badge');
            if (val && data.fps > 0) {
                val.textContent = `${data.fps} FPS`;
                if (badge) {
                    if (data.isSmooth) {
                        badge.style.borderColor = 'rgba(16,185,129,0.35)';
                        badge.style.color = '#34d399';
                    } else {
                        badge.style.borderColor = 'rgba(234,179,8,0.4)';
                        badge.style.color = '#facc15';
                    }
                }
            }
        });

        this.player.on('channelChange', (channel) => {
            this.updateOsdContent(channel);
            this.showOsdBanner();
        });
    }

    playChannelByIndex(index) {
        if (!this.channels || this.channels.length === 0) return;
        
        // Wrap index within boundaries
        const safeIndex = ((index % this.channels.length) + this.channels.length) % this.channels.length;
        this.currentChannelIndex = safeIndex;
        const channel = this.channels[safeIndex];
        if (!channel) return;

        this.player.playChannel(channel);

        // If in multi-view, update focused slot
        if (this.multiView && this.multiView.mode !== 'single') {
            this.multiView.changeChannelOnFocusedSlot(channel);
        }

        // Fast Zapping: Pre-warm immediate neighbor channels in server cache during idle time
        this.prewarmNeighborChannels(safeIndex);
    }

    prewarmNeighborChannels(currentIndex) {
        // Disabled on budget & mobile devices to dedicate 100% bandwidth to the active video stream
        return;
    }

    nextChannel() {
        if (!this.channels || this.channels.length === 0) return;
        const nextIndex = (this.currentChannelIndex + 1) % this.channels.length;
        this.playChannelByIndex(nextIndex);
    }

    previousChannel() {
        if (!this.channels || this.channels.length === 0) return;
        const prevIndex = (this.currentChannelIndex - 1 + this.channels.length) % this.channels.length;
        this.playChannelByIndex(prevIndex);
    }

    zapToChannelNumber(num) {
        if (!this.channels) return;
        const foundIndex = this.channels.findIndex(c => c && c.number === num);
        if (foundIndex !== -1) {
            this.playChannelByIndex(foundIndex);
        } else {
            this.showNotification(`Channel ${num} not found`);
        }
    }

    // ==================== OSD MINI-BANNER ====================

    showOsdBanner() {
        const banner = safeGet('osd-channel-banner');
        if (!banner) return;
        banner.classList.add('visible');
        this._scheduleTopbarHide();

        clearTimeout(this.osdTimer);
        this.osdTimer = setTimeout(() => {
            banner.classList.remove('visible');
        }, 4500);
    }

    hideOsdBanner() {
        const banner = safeGet('osd-channel-banner');
        if (banner) banner.classList.remove('visible');
        clearTimeout(this.osdTimer);
    }

    updateOsdContent(channel) {
        if (!channel) {
            channel = this.channels[this.currentChannelIndex] || {
                number: 1,
                name: "AstraTV Stream",
                logo: "assets/banner.jpg",
                resolution: "1080p",
                audio: "Stereo"
            };
        }

        safeText('osd-ch-number', (channel.number || 1).toString().padStart(2, '0'));
        safeText('osd-ch-name', channel.name || 'Live Channel');
        safeSrc('osd-ch-logo', channel.logo);
        safeText('osd-ch-res', channel.resolution || '1080p FHD');
        safeText('osd-ch-audio', channel.audio || 'Stereo 192k');

        const currClarity = this.player ? this.player.getCurrentClarityMode() : null;
        if (currClarity) {
            safeText('osd-ch-clarity', `AI: ${currClarity.label}`);
            const clarityBadge = safeGet('osd-btn-clarity');
            if (clarityBadge) {
                if (currClarity.id !== 'off') {
                    clarityBadge.classList.add('active-boost');
                } else {
                    clarityBadge.classList.remove('active-boost');
                }
            }
        }

        const currColor = this.player ? this.player.getCurrentColorMode() : null;
        if (currColor) {
            safeText('osd-ch-color', currColor.label);
            const colorBadge = safeGet('osd-btn-color');
            if (colorBadge) {
                if (currColor.id !== 'off') {
                    colorBadge.classList.add('active-boost');
                } else {
                    colorBadge.classList.remove('active-boost');
                }
            }
        }

        const currHdr = this.player ? this.player.getCurrentHdrMode() : null;
        if (currHdr) {
            safeText('osd-ch-hdr', currHdr.label.split(' (')[0]);
            const hdrBadge = safeGet('osd-btn-hdr');
            if (hdrBadge) {
                if (currHdr.id !== 'sdr') {
                    hdrBadge.classList.add('active-boost');
                } else {
                    hdrBadge.classList.remove('active-boost');
                }
            }
        }

        if (this.epgManager && channel.id) {
            const { current, next } = this.epgManager.getCurrentAndNextProgram(channel.id);

            if (current) {
                safeText('osd-prog-title', current.title || 'Live Program');
                const startStr = this.epgManager.formatTime(current.startTime);
                const endStr = this.epgManager.formatTime(current.endTime);
                safeText('osd-prog-time', `${startStr} - ${endStr}`);
            }

            if (next) {
                const nextStartStr = this.epgManager.formatTime(next.startTime);
                safeText('osd-next-prog', `Next: ${nextStartStr} - ${next.title}`);
            } else {
                safeText('osd-next-prog', '');
            }
        }

        this.updateOsdProgress();
    }

    updateOsdProgress() {
        const channel = this.channels[this.currentChannelIndex];
        if (!channel || !this.epgManager) return;

        const { current } = this.epgManager.getCurrentAndNextProgram(channel.id);
        if (current && current.startTime && current.endTime) {
            const now = Date.now();
            const startMs = current.startTime instanceof Date ? current.startTime.getTime() : new Date(current.startTime).getTime();
            const endMs = current.endTime instanceof Date ? current.endTime.getTime() : new Date(current.endTime).getTime();
            const total = endMs - startMs;
            const elapsed = now - startMs;
            const pct = Math.min(100, Math.max(0, (elapsed / (total || 1)) * 100));
            
            const fill = safeGet('osd-prog-progress');
            if (fill) fill.style.width = `${pct}%`;

            const minsLeft = Math.max(0, Math.round((endMs - now) / 60000));
            safeText('osd-prog-left', `${minsLeft}m left`);
        }
    }

    showChannelNumberBadge(numStr) {
        const badge = safeGet('osd-zap-badge');
        if (badge) {
            badge.textContent = numStr;
            badge.style.display = 'block';
        }
    }

    hideChannelNumberBadge() {
        const badge = safeGet('osd-zap-badge');
        if (badge) badge.style.display = 'none';
    }

    // ==================== 2D EPG TV GUIDE ====================

    showEpg() {
        const epgOverlay = safeGet('epg-overlay');
        if (epgOverlay) epgOverlay.classList.add('visible');
        if (this.dpad) this.dpad.setContext('EPG_GRID');

        const headerElem = safeGet('epg-timeline-header');
        const chColElem = safeGet('epg-channels-column');
        const progGridElem = safeGet('epg-programs-matrix');

        if (this.epgManager) {
            if (headerElem) this.epgManager.renderTimelineHeader(headerElem);
            if (chColElem && progGridElem) this.epgManager.renderGrid(chColElem, progGridElem);
        }

        // Synchronize vertical scroll between scroll-area and left channels column
        const scrollArea = safeGet('epg-scroll-area');
        if (scrollArea && chColElem && !scrollArea.dataset.scrollSynced) {
            scrollArea.dataset.scrollSynced = 'true';
            scrollArea.addEventListener('scroll', () => {
                chColElem.scrollTop = scrollArea.scrollTop;
            }, { passive: true });
        }

        this.epgFocusedChannelIndex = this.currentChannelIndex;
        this.focusEpgCell(this.epgFocusedChannelIndex, 0);

        // Auto-scroll timeline to current time marker
        setTimeout(() => {
            const marker = safeGet('epg-current-time-marker');
            if (marker && scrollArea) {
                const markerPos = parseInt(marker.style.left || '0', 10);
                scrollArea.scrollLeft = Math.max(0, markerPos - 300);
            }
        }, 50);
    }

    hideEpg() {
        const epgOverlay = safeGet('epg-overlay');
        if (epgOverlay) epgOverlay.classList.remove('visible');
        if (this.dpad) this.dpad.setContext('FULLSCREEN_VIDEO');
    }

    focusEpgCell(chIndex, progIndex) {
        const progGridElem = safeGet('epg-programs-matrix');
        if (!progGridElem) return;
        const rows = progGridElem.querySelectorAll('.epg-row, .epg-program-row');
        if (!rows || !rows[chIndex]) return;

        const row = rows[chIndex];
        const cells = row.querySelectorAll('.epg-program-cell, .epg-prog-cell');
        if (!cells || cells.length === 0) return;

        // Clear previous focused
        document.querySelectorAll('.epg-program-cell.focused, .epg-prog-cell.focused').forEach(c => c.classList.remove('focused'));
        document.querySelectorAll('.epg-ch-row.focused, .epg-channel-item.focused').forEach(c => c.classList.remove('focused'));

        const targetIndex = Math.max(0, Math.min(cells.length - 1, progIndex));
        const cell = cells[targetIndex];
        if (cell) {
            cell.classList.add('focused');
            cell.scrollIntoView({ behavior: 'auto', block: 'nearest', inline: 'nearest' });
        }

        // Highlight matching channel row
        const chColElem = safeGet('epg-channels-column');
        if (chColElem) {
            const chItems = chColElem.querySelectorAll('.epg-ch-row, .epg-channel-item');
            if (chItems && chItems[chIndex]) {
                chItems[chIndex].classList.add('focused');
            }
        }

        this.epgFocusedChannelIndex = chIndex;
        this.epgFocusedProgramIndex = targetIndex;

        // Update EPG detail preview card
        const ch = this.channels[chIndex];
        if (ch) {
            this.updateEpgDetailCard(ch, targetIndex);
        }
    }

    updateEpgDetailCard(channel, progIndex) {
        if (!channel || !this.epgData) return;
        const programs = this.epgData[channel.id] || [];
        const prog = programs[progIndex];
        if (!prog) return;

        safeText('epg-detail-title', prog.title);
        if (this.epgManager) {
            safeText('epg-detail-time', `${this.epgManager.formatTime(prog.startTime)} - ${this.epgManager.formatTime(prog.endTime)} (${prog.durationMinutes || 60} min)`);
        }
        safeText('epg-detail-desc', prog.description);
        safeSrc('epg-detail-ch-logo', channel.logo);
        safeText('epg-detail-ch-name', `${channel.number || ''}. ${channel.name || ''}`);
        safeText('epg-detail-category', prog.category || channel.category || 'Live');
    }

    moveEpgFocus(direction) {
        if (!this.channels || this.channels.length === 0) return;
        if (direction === 'UP') {
            if (this.epgFocusedChannelIndex > 0) {
                this.focusEpgCell(this.epgFocusedChannelIndex - 1, this.epgFocusedProgramIndex);
            }
        } else if (direction === 'DOWN') {
            if (this.epgFocusedChannelIndex < this.channels.length - 1) {
                this.focusEpgCell(this.epgFocusedChannelIndex + 1, this.epgFocusedProgramIndex);
            }
        } else if (direction === 'LEFT') {
            if (this.epgFocusedProgramIndex > 0) {
                this.focusEpgCell(this.epgFocusedChannelIndex, this.epgFocusedProgramIndex - 1);
            }
        } else if (direction === 'RIGHT') {
            this.focusEpgCell(this.epgFocusedChannelIndex, this.epgFocusedProgramIndex + 1);
        }
    }

    selectEpgFocusedItem() {
        this.playChannelByIndex(this.epgFocusedChannelIndex);
        this.hideEpg();
    }

    // ==================== QUICK MENU & DRAWERS ====================

    openQuickMenu() {
        const menu = safeGet('quick-menu-drawer');
        if (menu) menu.classList.add('open');
        const topbar = safeGet('app-topbar');
        if (topbar) topbar.classList.add('visible');
        if (this.dpad) this.dpad.setContext('QUICK_MENU');
        this.focusedMenuItemIndex = 0;
        this.highlightMenuItem(0);
    }

    closeQuickMenu() {
        const menu = safeGet('quick-menu-drawer');
        if (menu) menu.classList.remove('open');
        if (this.dpad) this.dpad.setContext('FULLSCREEN_VIDEO');
        this._scheduleTopbarHide();
    }

    highlightMenuItem(index) {
        const items = document.querySelectorAll('#quick-menu-drawer .menu-btn');
        if (!items || items.length === 0) return;
        items.forEach((item, idx) => {
            if (idx === index) {
                item.classList.add('focused');
                try {
                    item.focus({ preventScroll: true });
                } catch(e) {
                    if (typeof item.focus === 'function') item.focus();
                }
            } else {
                item.classList.remove('focused');
            }
        });
        this.focusedMenuItemIndex = index;
    }

    moveMenuFocus(dir) {
        const items = document.querySelectorAll('#quick-menu-drawer .menu-btn');
        if (!items || items.length === 0) return;
        if (dir === 'UP') {
            this.focusedMenuItemIndex = (this.focusedMenuItemIndex - 1 + items.length) % items.length;
        } else if (dir === 'DOWN') {
            this.focusedMenuItemIndex = (this.focusedMenuItemIndex + 1) % items.length;
        }
        this.highlightMenuItem(this.focusedMenuItemIndex);
    }

    triggerFocusedMenuItem() {
        const items = document.querySelectorAll('#quick-menu-drawer .menu-btn');
        if (!items || items.length === 0) return;
        const active = items[this.focusedMenuItemIndex];
        if (active && typeof active.click === 'function') active.click();
    }

    // Channel List Side Drawer
    openChannelListDrawer() {
        const drawer = safeGet('channel-list-drawer');
        if (drawer) drawer.classList.add('open');
        const topbar = safeGet('app-topbar');
        if (topbar) topbar.classList.add('visible');
        if (this.dpad) this.dpad.setContext('CHANNEL_LIST');

        // Fast-path: Only reconstruct DOM if category, search, or channels array changed
        const listContainer = safeGet('drawer-channels-list');
        const needsRender = !listContainer || 
                            listContainer.children.length === 0 || 
                            this._lastRenderedCategory !== this.currentCategory || 
                            this._lastRenderedQuery !== this.searchQuery ||
                            this._lastRenderedChannelsLen !== (this.channels ? this.channels.length : 0);

        if (needsRender) {
            this.renderChannelListItems();
        }

        this.focusedChannelListIndex = Math.max(0, Math.min(this.channels.length - 1, this.currentChannelIndex));
        this.highlightChannelListItem(this.focusedChannelListIndex);

        // Defer non-critical banner updates until after drawer slide completes
        if (this.playlistService) {
            setTimeout(() => {
                if (typeof this.updateJioPlusBannerUI === 'function') this.updateJioPlusBannerUI();
            }, 250);
        }
    }

    closeChannelListDrawer() {
        const drawer = safeGet('channel-list-drawer');
        if (drawer) drawer.classList.remove('open');
        if (this.dpad) this.dpad.setContext('FULLSCREEN_VIDEO');
        this._scheduleTopbarHide();
    }

    renderChannelListItems() {
        const listContainer = safeGet('drawer-channels-list');
        if (!listContainer) return;
        listContainer.innerHTML = '';

        this._filteredChannels = this.getFilteredChannels();
        this._renderedChannelCount = 0;
        this._lastRenderedCategory = this.currentCategory;
        this._lastRenderedQuery = this.searchQuery;
        this._lastRenderedChannelsLen = this.channels ? this.channels.length : 0;

        if (this._filteredChannels.length === 0) {
            const inboxIcon = (window.AppIcons) ? AppIcons.get('inbox', 'ui-icon-xl') : '📭';
            listContainer.innerHTML = `
                <div style="padding: 40px 16px; text-align: center; color: var(--text-muted); font-size: 14px; line-height: 1.7;">
                    <div style="margin-bottom: 12px; color: var(--text-dim); display: flex; justify-content: center;">${inboxIcon}</div>
                    No channels found for "${this.searchQuery || this.currentCategory}".<br>
                    Try searching <strong style="color:var(--text-secondary);">Star</strong>, <strong style="color:var(--text-secondary);">Sony</strong>, or <strong style="color:var(--text-secondary);">Zee</strong>.
                </div>
            `;
            return;
        }

        // Attach scroll listener once for progressive loading as user scrolls
        if (!listContainer._hasScrollHandler) {
            listContainer._hasScrollHandler = true;
            listContainer.addEventListener('scroll', () => {
                if (listContainer.scrollTop + listContainer.clientHeight >= listContainer.scrollHeight - 300) {
                    this.renderChannelListBatch(40);
                }
            }, { passive: true });
        }

        // Render initial batch of 40 channels (sub-3ms DOM build time for 60fps UI)
        this.renderChannelListBatch(40);
    }

    renderChannelListBatch(batchSize = 40) {
        const listContainer = safeGet('drawer-channels-list');
        if (!listContainer || !this._filteredChannels) return;

        const startIdx = this._renderedChannelCount;
        const endIdx = Math.min(this._filteredChannels.length, startIdx + batchSize);
        if (startIdx >= endIdx) return;

        const currentCh = this.channels[this.currentChannelIndex] || this._filteredChannels[0];
        const frag = document.createDocumentFragment();

        for (let idx = startIdx; idx < endIdx; idx++) {
            const ch = this._filteredChannels[idx];
            if (!ch) continue;
            const item = document.createElement('div');
            const isActive = currentCh && ch.id === currentCh.id;
            item.className = `channel-list-item ${isActive ? 'active' : ''} ${ch.isFavorite ? 'fav' : ''}`;
            item.dataset.index = idx.toString();
            
            const progInfo = this.epgManager ? this.epgManager.getCurrentAndNextProgram(ch.id) : null;
            const progTitle = (progInfo && progInfo.current) ? progInfo.current.title : 'Live';
            const starSvg = (window.AppIcons)
                ? AppIcons.get(ch.isFavorite ? 'star' : 'starOutline', 'ui-icon-xs')
                : (ch.isFavorite ? '★' : '☆');

            const initials = (ch.name || 'TV').substring(0, 2).toUpperCase();
            const logoHtml = ch.logo
                ? `<img src="${ch.logo}" alt="" loading="lazy" decoding="async" onerror="this.outerHTML='<div class=\\'ch-logo-fallback\\'>${initials}</div>'">`
                : `<div class="ch-logo-fallback">${initials}</div>`;

            item.innerHTML = `
                <span class="ch-num">${(ch.number || idx + 1).toString().padStart(2, '0')}</span>
                <div class="ch-logo-wrap">
                    ${logoHtml}
                </div>
                <div class="ch-meta">
                    <div class="ch-name">${ch.name || 'Channel'}</div>
                    <div class="ch-prog">${progTitle}</div>
                </div>
                <div class="ch-right-meta">
                    ${ch.resolution ? `<span class="badge badge-res">${ch.resolution}</span>` : ''}
                    <span class="ch-fav-star">${starSvg}</span>
                </div>
            `;
            item.addEventListener('click', () => {
                const fullIndex = this.channels.findIndex(c => c && c.id === ch.id);
                if (fullIndex !== -1) {
                    this.playChannelByIndex(fullIndex);
                } else {
                    this.player.playChannel(ch);
                    this.updateOsdContent(ch);
                }
                this.closeChannelListDrawer();
            });
            frag.appendChild(item);
        }

        listContainer.appendChild(frag);
        this._renderedChannelCount = endIdx;
    }

    getFilteredChannels() {
        if (!Array.isArray(this.channels)) return [];
        let list = this.channels;

        if (this.currentCategory === 'fav' || this.currentCategory === 'Favorites') {
            list = list.filter(c => c && c.isFavorite);
        }

        if (this.searchQuery && this.searchQuery.trim().length > 0) {
            const q = this.searchQuery.trim().toLowerCase();
            list = list.filter(c => 
                c && (
                    (c.name && c.name.toLowerCase().includes(q)) || 
                    (c.category && c.category.toLowerCase().includes(q)) ||
                    (c.number && c.number.toString() === q)
                )
            );
        }

        return list;
    }

    highlightChannelListItem(idx) {
        const listContainer = safeGet('drawer-channels-list');
        if (!listContainer) return;
        const totalFiltered = this._filteredChannels ? this._filteredChannels.length : 0;
        if (totalFiltered === 0) return;

        // Auto-render next batch if focused near the bottom of loaded chunk
        while (idx >= this._renderedChannelCount - 5 && this._renderedChannelCount < totalFiltered) {
            this.renderChannelListBatch(40);
        }

        const items = listContainer.children;
        if (items.length === 0) return;

        this.focusedChannelListIndex = Math.max(0, Math.min(items.length - 1, idx));

        // Fast O(1) focus switch instead of looping over all elements
        const prevFocused = listContainer.querySelector('.focused');
        if (prevFocused) prevFocused.classList.remove('focused');

        const current = items[this.focusedChannelListIndex];
        if (current) {
            current.classList.add('focused');
            // Direct zero-jank container scrollTop for smooth Android TV D-Pad navigation
            const itemTop = current.offsetTop;
            const itemBottom = itemTop + current.offsetHeight;
            const viewTop = listContainer.scrollTop;
            const viewBottom = viewTop + listContainer.clientHeight;
            if (itemTop < viewTop) {
                listContainer.scrollTop = itemTop - 8;
            } else if (itemBottom > viewBottom) {
                listContainer.scrollTop = itemBottom - listContainer.clientHeight + 8;
            }
        }
    }

    moveChannelListFocus(dir) {
        const total = this._filteredChannels ? this._filteredChannels.length : 0;
        if (total === 0) return;
        if (dir === 'UP') {
            this.focusedChannelListIndex = (this.focusedChannelListIndex - 1 + total) % total;
        } else if (dir === 'DOWN') {
            this.focusedChannelListIndex = (this.focusedChannelListIndex + 1) % total;
        }
        this.highlightChannelListItem(this.focusedChannelListIndex);
    }

    selectFocusedChannelListItem() {
        const filtered = this._filteredChannels || this.getFilteredChannels();
        const ch = filtered[this.focusedChannelListIndex];
        if (ch) {
            const fullIndex = this.channels.findIndex(c => c && c.id === ch.id);
            if (fullIndex !== -1) {
                this.playChannelByIndex(fullIndex);
            } else {
                this.player.playChannel(ch);
                this.updateOsdContent(ch);
            }
            this.closeChannelListDrawer();
        }
    }

    /** Shows topbar temporarily and queues auto-hide */
    _scheduleTopbarHide() {
        const topbar = safeGet('app-topbar');
        const idleBar = safeGet('idle-hint-bar');
        if (!topbar) return;
        const drawerOpen = document.querySelector('#channel-list-drawer.open, #quick-menu-drawer.open, #epg-overlay.visible');
        if (drawerOpen) return;
        clearTimeout(this._topbarTimer);
        this._topbarTimer = setTimeout(() => {
            topbar.classList.remove('visible');
            if (idleBar) idleBar.classList.add('visible');
        }, 3500);
        topbar.classList.add('visible');
        if (idleBar) idleBar.classList.remove('visible');
    }

    // ==================== MODALS & INPUT ====================

    setupModals() {
        // Provider Switcher in Channel Drawer
        safeOn('provider-btn-elitestreams', 'click', () => this.switchProvider('elitestreams'));
        safeOn('provider-btn-sonyzeestar', 'click', () => this.switchProvider('sonyzeestar'));
        safeOn('provider-btn-livebox', 'click', () => this.switchProvider('livebox'));
        safeOn('provider-btn-jioplus', 'click', () => this.switchProvider('jioplus'));

        const initialProv = this.playlistService ? this.playlistService.getProvider() : 'elitestreams';
        const btnElite = safeGet('provider-btn-elitestreams');
        const btnSony = safeGet('provider-btn-sonyzeestar');
        const btnLive = safeGet('provider-btn-livebox');
        const btnJio = safeGet('provider-btn-jioplus');
        if (btnElite) btnElite.classList.toggle('active', initialProv === 'elitestreams');
        if (btnSony) btnSony.classList.toggle('active', initialProv === 'sonyzeestar');
        if (btnLive) btnLive.classList.toggle('active', initialProv === 'livebox');
        if (btnJio) btnJio.classList.toggle('active', initialProv === 'jioplus');

        // Quick Menu EliteStreams button
        safeOn('btn-open-elitestreams', 'click', () => {
            this.closeQuickMenu();
            this.switchProvider('elitestreams');
        });

        // Quick Menu Sony Zee Star button
        safeOn('btn-open-sonyzeestar', 'click', () => {
            this.closeQuickMenu();
            this.switchProvider('sonyzeestar');
        });

        // Quick Menu Jio TV Plus button
        safeOn('btn-open-jioplus', 'click', () => {
            this.closeQuickMenu();
            this.switchProvider('jioplus');
        });

        // EliteStreams manual token & feed sync button
        safeOn('btn-elitestreams-refresh', 'click', async (e) => {
            if (e && typeof e.stopPropagation === 'function') e.stopPropagation();
            const btn = safeGet('btn-elitestreams-refresh');
            if (btn) {
                btn.disabled = true;
                btn.textContent = '🔄 Syncing...';
            }
            try {
                this.showNotification('Refreshing EliteStreams 1080p broadcast feeds & tokens...');
                const res = await this.playlistService.refreshEliteStreamsTokens();
                const count = (res && res.status && res.status.totalChannels) ? res.status.totalChannels : 1277;
                if (this.playlistService.getProvider() === 'elitestreams') {
                    this.channels = await this.playlistService.loadInitialChannels();
                    this.renderChannelListItems();
                }
                await this.updateEliteStreamsBannerUI();
                this.showNotification(`EliteStreams tokens & feeds refreshed (${count} channels)`);
            } catch (err) {
                this.showNotification(`EliteStreams sync failed: ${err.message || err}`);
            } finally {
                if (btn) {
                    btn.disabled = false;
                    btn.textContent = '🔄 Sync Now';
                }
            }
        });

        // Jio TV Plus manual token sync button (Forces M3U reload & fresh __hdnea__ tokens)
        safeOn('btn-jioplus-refresh', 'click', async (e) => {
            if (e && typeof e.stopPropagation === 'function') e.stopPropagation();
            const btn = safeGet('btn-jioplus-refresh');
            if (btn) {
                btn.disabled = true;
                btn.textContent = '🔄 Syncing...';
            }
            try {
                this.showNotification('Refreshing Jio TV Plus community playlist tokens...');
                const res = await this.playlistService.refreshJioPlusTokens();
                const count = (res && res.status && res.status.totalChannels) ? res.status.totalChannels : 1204;
                if (this.playlistService.getProvider() === 'jioplus') {
                    this.channels = await this.playlistService.loadInitialChannels();
                    this.renderChannelListItems();
                }
                await this.updateJioPlusBannerUI();
                this.showNotification(`Jio TV Plus session tokens refreshed (${count} channels)`);
            } catch (err) {
                this.showNotification(`Token sync failed: ${err.message || err}`);
            } finally {
                if (btn) {
                    btn.disabled = false;
                    btn.textContent = '🔄 Sync Now';
                }
            }
        });
        // Trigger Android TV Software Keyboard (IME) on input focus/click
        ['channel-search-input', 'xtream-server', 'xtream-user', 'xtream-pass'].forEach(id => {
            const el = safeGet(id);
            if (el) {
                const showIme = () => {
                    if (window.AndroidTVKeyboard && typeof window.AndroidTVKeyboard.show === 'function') {
                        window.AndroidTVKeyboard.show();
                    }
                };
                el.addEventListener('focus', showIme);
                el.addEventListener('click', showIme);
            }
        });

        // ==================== CHANNEL DRAWER ON-SCREEN TV SEARCH KEYBOARD & VOICE ====================
        const searchInput = safeGet('channel-search-input');
        const kbToggleBtn = safeGet('btn-toggle-search-kb');
        const voiceSearchBtn = safeGet('btn-voice-search');
        const drawerKb = safeGet('drawer-tv-keyboard');

        if (voiceSearchBtn && searchInput) {
            voiceSearchBtn.addEventListener('click', (e) => {
                if (e && e.stopPropagation) e.stopPropagation();
                const SpeechRecognition = window.SpeechRecognition || window.webkitSpeechRecognition;
                if (!SpeechRecognition) {
                    if (this.showNotification) {
                        this.showNotification('Voice search: Please use on-screen keyboard');
                    }
                    return;
                }
                try {
                    const recognition = new SpeechRecognition();
                    recognition.continuous = false;
                    recognition.interimResults = false;
                    recognition.lang = 'en-IN';
                    voiceSearchBtn.classList.add('listening');
                    const origPlaceholder = searchInput.placeholder;
                    searchInput.placeholder = 'Listening... Speak channel name';

                    recognition.onresult = (event) => {
                        if (event.results && event.results[0] && event.results[0][0]) {
                            const transcript = event.results[0][0].transcript;
                            if (transcript) {
                                searchInput.value = transcript.trim();
                                searchInput.dispatchEvent(new Event('input', { bubbles: true }));
                            }
                        }
                    };
                    recognition.onerror = (err) => {
                        console.warn('[Voice Search] Error:', err);
                    };
                    recognition.onend = () => {
                        voiceSearchBtn.classList.remove('listening');
                        searchInput.placeholder = origPlaceholder;
                    };
                    recognition.start();
                } catch (err) {
                    console.error('[Voice Search] Launch error:', err);
                    voiceSearchBtn.classList.remove('listening');
                }
            });
        }

        if (kbToggleBtn && drawerKb) {
            kbToggleBtn.addEventListener('click', (e) => {
                if (e && e.stopPropagation) e.stopPropagation();
                const isOpen = drawerKb.style.display !== 'none';
                drawerKb.style.display = isOpen ? 'none' : 'flex';
                kbToggleBtn.classList.toggle('active', !isOpen);
                if (!isOpen && window.AndroidTVKeyboard) {
                    window.AndroidTVKeyboard.show();
                }
            });
        }

        if (searchInput && drawerKb && kbToggleBtn) {
            searchInput.addEventListener('focus', () => {
                drawerKb.style.display = 'flex';
                kbToggleBtn.classList.add('active');
                if (window.AndroidTVKeyboard) {
                    window.AndroidTVKeyboard.show();
                }
            });
        }

        document.querySelectorAll('.tv-kb-key').forEach(btn => {
            btn.addEventListener('click', (e) => {
                if (e && e.stopPropagation) e.stopPropagation();
                const key = btn.dataset.key;
                if (!searchInput) return;
                if (key === 'clear') {
                    searchInput.value = '';
                } else if (key === 'backspace') {
                    searchInput.value = searchInput.value.slice(0, -1);
                } else {
                    searchInput.value += key;
                }
                searchInput.dispatchEvent(new Event('input', { bubbles: true }));
            });
        });

        document.querySelectorAll('.tv-chip-btn').forEach(btn => {
            btn.addEventListener('click', (e) => {
                if (e && e.stopPropagation) e.stopPropagation();
                const term = btn.dataset.search || '';
                if (searchInput) {
                    searchInput.value = term;
                    searchInput.dispatchEvent(new Event('input', { bubbles: true }));
                }
            });
        });

        // Xtream Codes Modal
        const xtreamModal = safeGet('modal-xtream');
        const m3uModal = safeGet('modal-m3u');

        safeOn('btn-open-xtream', 'click', () => {
            this.closeQuickMenu();
            if (xtreamModal) xtreamModal.classList.add('visible');
            if (this.dpad) this.dpad.setContext('MODAL');
        });

        safeOn('btn-open-m3u', 'click', () => {
            this.closeQuickMenu();
            if (m3uModal) m3uModal.classList.add('visible');
            if (this.dpad) this.dpad.setContext('MODAL');
        });

        safeOn('xtream-submit-btn', 'click', async () => {
            const serverInput = safeGet('xtream-server');
            const userInput = safeGet('xtream-user');
            const passInput = safeGet('xtream-pass');

            const server = serverInput ? serverInput.value : '';
            const user = userInput ? userInput.value : '';
            const pass = passInput ? passInput.value : '';

            if (!server || !user || !pass) {
                alert("Please enter Server URL, Username, and Password");
                return;
            }

            try {
                this.showNotification("Authenticating Xtream Codes...");
                // Save configuration dynamically to backend server
                await fetch('/api/xtream/config', {
                    method: 'POST',
                    headers: { 'Content-Type': 'application/json' },
                    body: JSON.stringify({ server, username: user, password: pass })
                }).catch(() => {});

                try {
                    localStorage.setItem('astratv_xtream_server', server);
                    localStorage.setItem('astratv_xtream_user', user);
                    localStorage.setItem('astratv_xtream_pass', pass);
                } catch(e) {}

                const newChannels = await this.playlistService.connectXtreamCodes(server, user, pass);
                if (newChannels && newChannels.length > 0) {
                    this.channels = newChannels;
                    this.currentChannelIndex = 0;
                    this.epgData = generateDynamicEpg(newChannels);
                    this.epgManager = new EpgManager(this.channels, this.epgData);
                    if (this.multiView) this.multiView.channels = this.channels;
                    this.closeAllModals();
                    this.playChannelByIndex(0);
                    this.showNotification(`Loaded ${newChannels.length} Xtream channels!`);
                }
            } catch (err) {
                alert(`Xtream Connection Failed: ${err.message || err}`);
            }
        });

        // M3U Submit
        safeOn('m3u-submit-btn', 'click', () => {
            const m3uTextArea = safeGet('m3u-textarea');
            const m3uText = m3uTextArea ? m3uTextArea.value : '';
            if (!m3uText.trim()) return;

            const newChannels = this.playlistService.parseM3U(m3uText);
            if (newChannels && newChannels.length > 0) {
                this.channels = newChannels;
                this.currentChannelIndex = 0;
                this.epgData = generateDynamicEpg(newChannels);
                this.epgManager = new EpgManager(this.channels, this.epgData);
                if (this.multiView) this.multiView.channels = this.channels;
                this.closeAllModals();
                this.playChannelByIndex(0);
                this.showNotification(`Loaded ${newChannels.length} M3U channels!`);
            } else {
                alert("No valid channels found in M3U playlist.");
            }
        });

        // M3U File Upload
        safeOn('m3u-file-input', 'change', (e) => {
            const target = e.target;
            const file = target && target.files ? target.files[0] : null;
            if (file) {
                const reader = new FileReader();
                reader.onload = (event) => {
                    const txtArea = safeGet('m3u-textarea');
                    if (txtArea && event.target) {
                        txtArea.value = event.target.result;
                    }
                };
                reader.readAsText(file);
            }
        });

        // ==================== HDR TONE MAPPING MODAL ====================
        const openHdr = () => this.openHdrModal();
        safeOn('osd-btn-hdr', 'click', openHdr);
        safeOn('action-hdr-open', 'click', () => { this.closeQuickMenu(); openHdr(); });

        // ==================== CLARITY BOOST MODAL ====================
        const openClarity = () => this.openClarityModal();
        safeOn('osd-btn-clarity', 'click', openClarity);
        safeOn('action-clarity-open', 'click', () => { this.closeQuickMenu(); openClarity(); });

        // ==================== FAST LUMA PEAKING & VIBRANCE MODAL ====================
        const openColor = () => this.openColorModal();
        safeOn('osd-btn-color', 'click', openColor);
        safeOn('action-color-open', 'click', () => { this.closeQuickMenu(); openColor(); });

        // ==================== QUALITY MODAL ====================
        const openQuality = () => this.openQualityModal();
        safeOn('osd-btn-quality', 'click', openQuality);
        safeOn('action-quality-open', 'click', () => { this.closeQuickMenu(); openQuality(); });

        // ==================== ASPECT RATIO MODAL ====================
        const openAspect = () => this.openAspectModal();
        safeOn('osd-btn-aspect', 'click', openAspect);
        safeOn('action-aspect-open', 'click', () => { this.closeQuickMenu(); openAspect(); });

        // ==================== AUDIO TRACK MODAL ====================
        const openAudio = () => this.openAudioModal();
        safeOn('osd-btn-audio', 'click', openAudio);
        safeOn('action-audio-open', 'click', () => { this.closeQuickMenu(); openAudio(); });

        // ==================== 1GB RAM & PERFORMANCE MODAL ====================
        const openPerf = () => this.openPerformanceModal();
        safeOn('action-performance-open', 'click', () => { this.closeQuickMenu(); openPerf(); });

        // Close buttons
        document.querySelectorAll('.modal-close-btn').forEach(btn => {
            btn.addEventListener('click', () => this.closeAllModals());
        });
    }

    openHdrModal() {
        const modal = safeGet('modal-hdr');
        const container = safeGet('hdr-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        const modes = this.player ? this.player.getHdrModes() : [];
        const currentIdx = this.player ? this.player.currentHdrIndex : 0;
        const isHdrDisplay = this.player ? this.player.isDisplayHdrSupported : false;
        const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;

        modes.forEach((mode, idx) => {
            const card = document.createElement('div');
            card.className = `option-select-card ${currentIdx === idx ? 'active' : ''}`;
            const iconSvg = (window.AppIcons) ? AppIcons.get('sun', 'ui-icon-xs') : '';
            card.innerHTML = `
                <div class="option-card-left">
                    <span class="option-card-title">${iconSvg} ${mode.label}</span>
                    <span class="option-card-desc">${mode.desc}</span>
                </div>
                <div class="option-card-right">
                    <span class="option-bitrate-pill" style="color: #fbbf24;">${idx === 0 && isHdrDisplay ? 'Display HDR Active' : (idx === 4 ? 'Rec.709' : '0 MB RAM')}</span>
                    <div class="option-check-circle">${checkSvg}</div>
                </div>
            `;
            card.addEventListener('click', () => {
                if (this.player) this.player.setHdrMode(idx);
                this.closeAllModals();
            });
            container.appendChild(card);
        });

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    openClarityModal() {
        const modal = safeGet('modal-clarity');
        const container = safeGet('clarity-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        const modes = this.player ? this.player.getClarityModes() : [];
        const currentIdx = this.player ? this.player.currentClarityIndex : 0;
        const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;

        modes.forEach((mode, idx) => {
            const card = document.createElement('div');
            card.className = `option-select-card ${currentIdx === idx ? 'active' : ''}`;
            const iconSvg = (window.AppIcons) ? AppIcons.get('sparkles', 'ui-icon-xs') : '';
            card.innerHTML = `
                <div class="option-card-left">
                    <span class="option-card-title">${iconSvg} ${mode.label}</span>
                    <span class="option-card-desc">${mode.desc}</span>
                </div>
                <div class="option-card-right">
                    <span class="option-bitrate-pill" style="color: #c084fc;">${idx === 0 ? 'Bypass' : '0 MB RAM'}</span>
                    <div class="option-check-circle">${checkSvg}</div>
                </div>
            `;
            card.addEventListener('click', () => {
                if (this.player) this.player.setClarityMode(idx);
                this.closeAllModals();
            });
            container.appendChild(card);
        });

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    openColorModal() {
        const modal = safeGet('modal-color');
        const container = safeGet('color-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        const modes = this.player ? this.player.getColorModes() : [];
        const currentIdx = this.player ? this.player.currentColorModeIndex : 0;
        const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;

        modes.forEach((mode, idx) => {
            const card = document.createElement('div');
            card.className = `option-select-card ${currentIdx === idx ? 'active' : ''}`;
            const iconSvg = (window.AppIcons) ? AppIcons.get('palette', 'ui-icon-xs') : '';
            card.innerHTML = `
                <div class="option-card-left">
                    <span class="option-card-title">${iconSvg} ${mode.label}</span>
                    <span class="option-card-desc">${mode.desc}</span>
                </div>
                <div class="option-card-right">
                    <span class="option-bitrate-pill" style="color: #f472b6;">${idx === 0 ? 'Bypass' : '0 MB RAM'}</span>
                    <div class="option-check-circle">${checkSvg}</div>
                </div>
            `;
            card.addEventListener('click', () => {
                if (this.player) this.player.setColorMode(idx);
                this.closeAllModals();
            });
            container.appendChild(card);
        });

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    openQualityModal() {
        const modal = safeGet('modal-quality');
        const container = safeGet('quality-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        const qualities = this.player ? this.player.getVideoQualities() : [];
        const currentIdx = this.player ? this.player.currentQualityIndex : -1;
        const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;
        const iconSvg = (window.AppIcons) ? AppIcons.get('settings', 'ui-icon-xs') : '';

        // Auto option (Hero card spanning full width)
        const autoCard = document.createElement('div');
        autoCard.className = `option-select-card auto-card ${currentIdx === -1 ? 'active' : ''}`;
        autoCard.dataset.index = "-1";
        autoCard.innerHTML = `
            <div class="option-card-left">
                <span class="option-card-title">${iconSvg} Auto (Adaptive Bitrate)</span>
                <span class="option-card-desc">Automatically adjusts resolution to match network bandwidth</span>
            </div>
            <div class="option-card-right">
                <span class="option-bitrate-pill">Dynamic ABR</span>
                <div class="option-check-circle">${checkSvg}</div>
            </div>
        `;
        autoCard.addEventListener('click', () => {
            if (this.player) this.player.setVideoQuality(-1);
            this.closeAllModals();
        });
        container.appendChild(autoCard);

        qualities.forEach(q => {
            if (q.index === -1) return; // Skip duplicate auto
            const card = document.createElement('div');
            card.className = `option-select-card ${currentIdx === q.index ? 'active' : ''}`;
            card.dataset.index = q.index.toString();

            const h = q.height || parseInt(q.name, 10) || 0;
            let resLabel = `${h}p`;
            if (h >= 1080) resLabel = '1080p FHD';
            else if (h >= 720) resLabel = '720p HD';
            else if (h >= 540) resLabel = '540p qHD';
            else if (h >= 360) resLabel = '360p SD';
            else if (h > 0) resLabel = `${h}p Low`;

            const brFormatted = q.bitrate ? (q.bitrate >= 1000 ? `${(q.bitrate / 1000).toFixed(1)} Mbps` : `${q.bitrate} kbps`) : '';
            const dimen = q.width ? `${q.width}×${q.height}` : resLabel;

            card.innerHTML = `
                <div class="option-card-left">
                    <span class="option-card-title">${iconSvg} ${resLabel}</span>
                    <span class="option-card-desc">${dimen}</span>
                </div>
                <div class="option-card-right">
                    ${brFormatted ? `<span class="option-bitrate-pill">${brFormatted}</span>` : ''}
                    <div class="option-check-circle">${checkSvg}</div>
                </div>
            `;
            card.addEventListener('click', () => {
                if (this.player) this.player.setVideoQuality(q.index);
                this.closeAllModals();
            });
            container.appendChild(card);
        });

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    openAspectModal() {
        const modal = safeGet('modal-aspect');
        const container = safeGet('aspect-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        const modes = this.player ? this.player.getAspectRatioModes() : [];
        const currentIdx = this.player ? this.player.currentAspectIndex : 0;
        const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;
        const iconSvg = (window.AppIcons) ? AppIcons.get('aspect', 'ui-icon-xs') : '';

        modes.forEach((mode, idx) => {
            const card = document.createElement('div');
            card.className = `option-select-card ${currentIdx === idx ? 'active' : ''}`;
            card.innerHTML = `
                <div class="option-card-left">
                    <span class="option-card-title">${iconSvg} ${mode.label}</span>
                    <span class="option-card-desc">${mode.desc}</span>
                </div>
                <div class="option-card-right">
                    <div class="option-check-circle">${checkSvg}</div>
                </div>
            `;
            card.addEventListener('click', () => {
                if (this.player) this.player.setAspectRatio(idx);
                this.closeAllModals();
            });
            container.appendChild(card);
        });

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    openAudioModal() {
        const modal = safeGet('modal-audio');
        const container = safeGet('audio-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        const tracks = this.player ? this.player.getAudioTracks() : [];
        const currentIdx = this.player ? this.player.currentAudioTrackIndex : 0;
        const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;
        const iconSvg = (window.AppIcons) ? AppIcons.get('volume', 'ui-icon-xs') : '';

        tracks.forEach((track, idx) => {
            const card = document.createElement('div');
            card.className = `option-select-card ${currentIdx === idx ? 'active' : ''}`;
            card.innerHTML = `
                <div class="option-card-left">
                    <span class="option-card-title">${iconSvg} ${track.name}</span>
                    <span class="option-card-desc">Language: ${(track.lang || 'und').toUpperCase()} • ${track.channels === 6 ? '5.1 Surround' : 'Stereo 2.0'} • ${track.codec || 'AAC'}</span>
                </div>
                <div class="option-card-right">
                    <span class="option-bitrate-pill">${track.channels > 2 ? 'Surround' : 'Stereo'}</span>
                    <div class="option-check-circle">${checkSvg}</div>
                </div>
            `;
            card.addEventListener('click', () => {
                if (this.player) this.player.setAudioTrack(idx);
                this.closeAllModals();
            });
            container.appendChild(card);
        });

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    openPerformanceModal() {
        const modal = safeGet('modal-performance');
        const container = safeGet('perf-options-list');
        if (!modal || !container) return;
        container.innerHTML = '';

        if (window.PerformanceManager) {
            const telemetry = window.PerformanceManager.getTelemetry();
            const ramText = safeGet('perf-ram-text');
            const ramBar = safeGet('perf-ram-bar');
            const detProfile = safeGet('perf-detected-profile');
            const detCores = safeGet('perf-detected-cores');
            const detGpu = safeGet('perf-detected-gpu');

            if (ramText) ramText.textContent = `${telemetry.usedHeapMB} MB / ${telemetry.totalHeapMB} MB`;
            if (ramBar) ramBar.style.width = `${Math.min(100, Math.max(5, (telemetry.usedHeapMB / telemetry.totalHeapMB) * 100))}%`;
            if (detProfile) detProfile.textContent = telemetry.isLowSpec ? '1GB Android TV' : 'High Spec TV';
            if (detCores) detCores.textContent = `${telemetry.cores} Cores`;
            if (detGpu) detGpu.textContent = telemetry.isLowSpec ? 'Mali-450 Protected' : 'Mali Full Effects';

            const profiles = window.PerformanceManager.getProfiles();
            const currentProfileId = window.PerformanceManager.currentProfile;
            const checkSvg = `<svg class="ui-icon ui-icon-xs" viewBox="0 0 24 24" fill="none" stroke="currentColor" stroke-width="3" stroke-linecap="round" stroke-linejoin="round"><polyline points="20 6 9 17 4 12"/></svg>`;
            const iconSvg = (window.AppIcons) ? AppIcons.get('cpu', 'ui-icon-xs') : '';

            profiles.forEach(p => {
                const card = document.createElement('div');
                card.className = `option-select-card ${currentProfileId === p.id ? 'active' : ''}`;
                card.innerHTML = `
                    <div class="option-card-left">
                        <span class="option-card-title">${iconSvg} ${p.name}</span>
                        <span class="option-card-desc">${p.desc}</span>
                    </div>
                    <div class="option-card-right">
                        <div class="option-check-circle">${checkSvg}</div>
                    </div>
                `;
                card.addEventListener('click', () => {
                    window.PerformanceManager.setProfile(p.id);
                    this.showNotification(`Hardware Profile: ${p.name}`);
                    this.closeAllModals();
                });
                container.appendChild(card);
            });
        }

        // Server IP binding
        const inputServer = safeGet('input-api-server');
        const btnSaveServer = safeGet('btn-save-server');
        const statusEl = safeGet('perf-server-status');
        if (inputServer) {
            inputServer.value = localStorage.getItem('astratv_api_server') || (window.getAstraApiBase ? window.getAstraApiBase() : 'https://astratv-backend.onrender.com');
        }
        if (btnSaveServer && !btnSaveServer._bound) {
            btnSaveServer._bound = true;
            btnSaveServer.addEventListener('click', async () => {
                const val = (inputServer.value || '').trim();
                if (val) {
                    localStorage.setItem('astratv_api_server', val);
                } else {
                    localStorage.removeItem('astratv_api_server');
                }
                if (statusEl) statusEl.textContent = 'Testing...';
                try {
                    const testUrl = (window.resolveAstraUrl ? window.resolveAstraUrl('/api/xtream/status') : '/api/xtream/status');
                    const r = await fetch(testUrl);
                    if (r.ok) {
                        if (statusEl) {
                            statusEl.textContent = '● Connected!';
                            statusEl.style.color = '#10b981';
                        }
                        this.showNotification('Backend Connected Successfully!');
                    } else {
                        throw new Error('Status: ' + r.status);
                    }
                } catch (e) {
                    if (statusEl) {
                        statusEl.textContent = '● Failed';
                        statusEl.style.color = '#ef4444';
                    }
                    this.showNotification('Could not reach server: ' + e.message);
                }
            });
        }

        // Auto-detect PC on Wi-Fi button (Zero manual typing on Android TV)
        const btnAutoDetect = safeGet('btn-auto-detect-server');
        if (btnAutoDetect && !btnAutoDetect._bound) {
            btnAutoDetect._bound = true;
            btnAutoDetect.addEventListener('click', async () => {
                if (statusEl) {
                    statusEl.textContent = 'Scanning Wi-Fi...';
                    statusEl.style.color = '#a5b4fc';
                }
                this.showNotification('Scanning Wi-Fi network for AstraTV PC...');
                if (window.astraDiscovery) {
                    const found = await window.astraDiscovery.autoDiscover((prog) => {
                        if (statusEl) statusEl.textContent = prog;
                    });
                    if (found) {
                        if (inputServer) inputServer.value = found;
                        if (statusEl) {
                            statusEl.textContent = '● Found & Connected!';
                            statusEl.style.color = '#10b981';
                        }
                        this.showNotification(`Found & Connected to PC (${found})!`);
                        await this.syncServerData();
                    } else {
                        if (statusEl) {
                            statusEl.textContent = '● Not Found';
                            statusEl.style.color = '#ef4444';
                        }
                        this.showNotification('Could not find PC on this Wi-Fi. Ensure PC is running node run.js.');
                    }
                }
            });
        }

        // Purge RAM button binding
        const btnPurge = safeGet('btn-purge-ram');
        if (btnPurge && !btnPurge._bound) {
            btnPurge._bound = true;
            btnPurge.addEventListener('click', () => {
                if (window.PerformanceManager) window.PerformanceManager.forcePurgeMemory();
                if (this.player && this.player.hls) {
                    try { this.player.hls.trigger(Hls.Events.BUFFER_FLUSHING, { startOffset: 0, endOffset: Infinity, type: 'video' }); } catch (e) {}
                }
                this.showNotification('RAM & Video Buffers Purged!');
                this.closeAllModals();
            });
        }

        modal.classList.add('visible');
        if (this.dpad) this.dpad.setContext('MODAL');
    }

    closeAllModals() {
        document.querySelectorAll('.modal-overlay').forEach(m => m.classList.remove('visible'));
        if (this.dpad) this.dpad.setContext('FULLSCREEN_VIDEO');
    }

    async switchProvider(providerName) {
        if (!this.playlistService) return;
        this.playlistService.setProvider(providerName);

        const btnElite = safeGet('provider-btn-elitestreams');
        const btnSonyZeeStar = safeGet('provider-btn-sonyzeestar');
        const btnLivebox = safeGet('provider-btn-livebox');
        const btnJioPlus = safeGet('provider-btn-jioplus');
        if (btnElite && btnElite.classList) {
            btnElite.classList.toggle('active', providerName === 'elitestreams');
        }
        if (btnSonyZeeStar && btnSonyZeeStar.classList) {
            btnSonyZeeStar.classList.toggle('active', providerName === 'sonyzeestar');
        }
        if (btnLivebox && btnLivebox.classList) {
            btnLivebox.classList.toggle('active', providerName === 'livebox');
        }
        if (btnJioPlus && btnJioPlus.classList) {
            btnJioPlus.classList.toggle('active', providerName === 'jioplus');
        }

        const label = providerName === 'elitestreams'
            ? 'EliteStreams (Highest Quality 1080p FHD)'
            : (providerName === 'sonyzeestar' 
                ? 'Sony · Zee · Star (1080p FHD)' 
                : (providerName === 'jioplus' 
                    ? 'Jio TV Plus (Community Scraper)' 
                    : 'Livebox Pro (Star-Network)'));
        this.showNotification(`Switched to ${label}`);

        const badge = safeGet('drawer-provider-badge');
        if (badge) {
            badge.textContent = providerName === 'elitestreams' ? 'EliteStreams 1080p' : (providerName === 'sonyzeestar' ? '1080p FHD' : (providerName === 'jioplus' ? 'JioTV+ Relay' : 'FHD IPTV'));
        }

        // Sync banner states in drawer
        this.updateEliteStreamsBannerUI();
        this.updateJioPlusBannerUI();

        try {
            this.channels = await this.playlistService.loadInitialChannels();
            if (!Array.isArray(this.channels) || this.channels.length === 0) {
                this.channels = providerName === 'sonyzeestar'
                    ? (typeof SONY_ZEE_STAR_CHANNELS !== 'undefined' ? [...SONY_ZEE_STAR_CHANNELS] : [])
                    : (providerName === 'jioplus'
                        ? (typeof JIOTV_PLUS_CHANNELS !== 'undefined' ? [...JIOTV_PLUS_CHANNELS] : [])
                        : (typeof LIVEBOX_CHANNELS !== 'undefined' ? [...LIVEBOX_CHANNELS] : []));
            }
            this.currentChannelIndex = 0;
            this.epgData = typeof generateDynamicEpg === 'function' ? generateDynamicEpg(this.channels) : {};
            this.epgManager = new EpgManager(this.channels, this.epgData);
            if (this.multiView) this.multiView.channels = this.channels;

            await this.setupCategoryTabs();
            this.renderChannelListItems();

            if (this.channels && this.channels.length > 0) {
                this.playChannelByIndex(0);
            }
        } catch (err) {
            console.error("[AstraTV] Provider switch error:", err);
            this.showNotification("Error switching provider.");
        }
    }

    async updateEliteStreamsBannerUI(status) {
        const banner = safeGet('drawer-elitestreams-banner');
        if (!banner) return;

        const currentProvider = this.playlistService ? this.playlistService.getProvider() : 'elitestreams';
        if (currentProvider !== 'elitestreams') {
            banner.style.display = 'none';
            return;
        }

        banner.style.display = 'flex';
        try {
            const st = status || await this.playlistService.getEliteStreamsStatus();
            const userEl = safeGet('drawer-elitestreams-user');
            const subEl = safeGet('drawer-elitestreams-sub');
            if (userEl && st) {
                userEl.textContent = `EliteStreams (${st.totalChannels || 1277} Channels · 1080p FHD)`;
            }
            if (subEl && st) {
                const minsAgo = typeof st.lastRefreshedAgoMinutes === 'number'
                    ? (st.lastRefreshedAgoMinutes <= 1 ? 'Just now' : `${st.lastRefreshedAgoMinutes}m ago`)
                    : 'Active';
                const nextIn = typeof st.nextRefreshInMinutes === 'number'
                    ? (st.nextRefreshInMinutes >= 60 ? `${(st.nextRefreshInMinutes / 60).toFixed(1)}h` : `${st.nextRefreshInMinutes}m`)
                    : '6h';
                subEl.textContent = `Direct Broadcaster OTT CDN · Synced: ${minsAgo} · Auto-Refresh: ${nextIn}`;
            }
        } catch (e) {
            console.warn('[AstraTV] updateEliteStreamsBannerUI error:', e);
        }
    }

    async updateJioPlusBannerUI(status) {
        const banner = safeGet('drawer-jioplus-banner');
        if (!banner) return;

        const currentProvider = this.playlistService ? this.playlistService.getProvider() : 'livebox';
        if (currentProvider !== 'jioplus') {
            banner.style.display = 'none';
            return;
        }

        banner.style.display = 'flex';
        try {
            const st = status || await this.playlistService.getJioPlusStatus();
            const userEl = safeGet('drawer-jioplus-user');
            const subEl = safeGet('drawer-jioplus-sub');
            if (userEl && st) {
                userEl.textContent = `Jio TV Plus (${st.totalChannels || 1204} Channels)`;
            }
            if (subEl && st) {
                const minsAgo = typeof st.lastRefreshedAgoMinutes === 'number'
                    ? (st.lastRefreshedAgoMinutes <= 1 ? 'Just now' : `${st.lastRefreshedAgoMinutes}m ago`)
                    : 'Active';
                const nextIn = typeof st.nextRefreshInMinutes === 'number'
                    ? (st.nextRefreshInMinutes >= 60 ? `${(st.nextRefreshInMinutes / 60).toFixed(1)}h` : `${st.nextRefreshInMinutes}m`)
                    : '6h';
                subEl.textContent = `Auto-Refresh: Every ${st.autoRefreshHours || 6}h • Synced: ${minsAgo} • Next: ${nextIn}`;
            }
        } catch (e) {
            console.warn('[AstraTV] updateJioPlusBannerUI error:', e);
        }
    }

    async setupCategoryTabs() {
        const tabsContainer = document.querySelector('.cat-tabs-scroll');
        if (!tabsContainer) return;

        // Sync Provider Pill Button State
        const currentProvider = this.playlistService ? this.playlistService.getProvider() : 'elitestreams';
        const btnElite = safeGet('provider-btn-elitestreams');
        const btnSony = safeGet('provider-btn-sonyzeestar');
        const btnLivebox = safeGet('provider-btn-livebox');
        const btnJioPlus = safeGet('provider-btn-jioplus');
        if (btnElite && btnElite.classList) btnElite.classList.toggle('active', currentProvider === 'elitestreams');
        if (btnSony && btnSony.classList) btnSony.classList.toggle('active', currentProvider === 'sonyzeestar');
        if (btnLivebox && btnLivebox.classList) btnLivebox.classList.toggle('active', currentProvider === 'livebox');
        if (btnJioPlus && btnJioPlus.classList) btnJioPlus.classList.toggle('active', currentProvider === 'jioplus');

        // Live Search
        const searchInput = safeGet('channel-search-input');
        if (searchInput && !searchInput.dataset.initialized) {
            searchInput.dataset.initialized = 'true';
            searchInput.value = '';
            let searchTimer = null;
            searchInput.addEventListener('input', (e) => {
                const target = e.target;
                this.searchQuery = target && target.value ? target.value.trim() : '';
                this.renderChannelListItems();

                clearTimeout(searchTimer);
                if (this.searchQuery.length >= 2) {
                    searchTimer = setTimeout(async () => {
                        const results = await this.playlistService.searchChannels(this.searchQuery);
                        if (results && results.length > 0) {
                            this.channels = results;
                            this.currentChannelIndex = 0;
                            this.epgData = generateDynamicEpg(results);
                            this.epgManager = new EpgManager(this.channels, this.epgData);
                            if (this.multiView) this.multiView.channels = this.channels;
                            this.renderChannelListItems();
                        }
                    }, 350);
                }
            });
        }

        // Populate Xtream Codes modal inputs from server config / localStorage dynamically
        fetch('/api/xtream/status').then(r => r.json()).then(cfg => {
            const serverInput = safeGet('xtream-server');
            const userInput = safeGet('xtream-user');
            const passInput = safeGet('xtream-pass');
            if (serverInput && !serverInput.value) {
                serverInput.value = cfg.serverUrl || localStorage.getItem('astratv_xtream_server') || '';
            }
            if (userInput && !userInput.value) {
                userInput.value = cfg.username || localStorage.getItem('astratv_xtream_user') || '';
            }
            if (passInput && !passInput.value) {
                passInput.value = localStorage.getItem('astratv_xtream_pass') || '';
            }
        }).catch(() => {});

        const categories = await this.playlistService.fetchCategories();
        tabsContainer.innerHTML = '';

        if (categories && categories.length > 0) {
            categories.forEach((cat, idx) => {
                const btn = document.createElement('button');
                btn.className = `cat-tab ${idx === 0 ? 'active' : ''}`;
                btn.dataset.category = cat.name;
                btn.dataset.id = cat.id;
                btn.textContent = `${cat.name}${cat.count ? ` (${cat.count})` : ''}`;
                tabsContainer.appendChild(btn);
            });

            // Add Favorites tab
            const favBtn = document.createElement('button');
            favBtn.className = 'cat-tab';
            favBtn.dataset.category = 'Favorites';
            favBtn.dataset.id = 'fav';
            favBtn.innerHTML = `${(window.AppIcons) ? AppIcons.get('star', 'ui-icon-xs') : '★'} Favorites`;
            tabsContainer.appendChild(favBtn);

            this.currentCategory = categories[0].name;
        }

        const tabs = tabsContainer.querySelectorAll('.cat-tab');
        tabs.forEach(tab => {
            tab.addEventListener('click', async () => {
                tabs.forEach(t => t.classList.remove('active'));
                tab.classList.add('active');
                const catId = tab.dataset.id;
                this.currentCategory = tab.dataset.category || 'All';

                const catChannels = await this.playlistService.fetchChannelsByCategory(catId);
                if (catChannels && catChannels.length > 0) {
                    this.channels = catChannels;
                    this.currentChannelIndex = 0;
                    this.focusedChannelListIndex = 0;
                    if (this.multiView) this.multiView.channels = this.channels;
                }

                this.renderChannelListItems();
                const listContainer = safeGet('drawer-channels-list');
                if (listContainer) listContainer.scrollTop = 0;
            });
        });
    }

    // ==================== QUICK ACTION DRAWER BUTTONS ====================

    setupQuickActions() {
        // Quick Action Buttons
        safeOn('action-guide', 'click', () => {
            this.closeQuickMenu();
            this.showEpg();
        });

        safeOn('action-fav', 'click', () => {
            const current = this.channels[this.currentChannelIndex];
            if (!current) return;
            const isFav = this.playlistService.toggleFavorite(current.id);
            this.showNotification(isFav ? `Added "${current.name}" to Favorites ★` : `Removed "${current.name}" from Favorites`);
            this.updateOsdContent(current);
        });

        safeOn('action-pip', 'click', () => {
            if (this.player) this.player.togglePictureInPicture();
        });

        // Multi-view toggles
        safeOn('action-mv-1', 'click', () => {
            if (this.multiView) this.multiView.setMode('single');
            const mainV = safeGet('main-video');
            const multiV = safeGet('multiview-surface');
            if (mainV) mainV.style.display = 'block';
            if (multiV) multiV.style.display = 'none';
            this.showNotification("Multi-View: Solo (1 Screen)");
            this.closeQuickMenu();
        });

        safeOn('action-mv-2', 'click', () => {
            const mainV = safeGet('main-video');
            const multiV = safeGet('multiview-surface');
            if (mainV) mainV.style.display = 'none';
            if (multiV) multiV.style.display = 'grid';
            if (this.multiView) this.multiView.setMode('dual');
            this.showNotification("Multi-View: Dual Screen (50/50)");
            this.closeQuickMenu();
        });

        safeOn('action-mv-4', 'click', () => {
            const mainV = safeGet('main-video');
            const multiV = safeGet('multiview-surface');
            if (mainV) mainV.style.display = 'none';
            if (multiV) multiV.style.display = 'grid';
            if (this.multiView) this.multiView.setMode('quad');
            this.showNotification("Multi-View: Quad Screen (2x2 Grid)");
            this.closeQuickMenu();
        });

        // Interactive Bottom Hint Bar Buttons (Works for Remote, Mouse & Touch)
        const bindHint = (id, action) => {
            const el = safeGet(id);
            if (!el) return;
            const handler = (e) => {
                if (e && typeof e.stopPropagation === 'function') e.stopPropagation();
                action();
            };
            el.addEventListener('click', handler);
            el.addEventListener('touchstart', (e) => {
                if (e && typeof e.stopPropagation === 'function') e.stopPropagation();
                action();
            }, { passive: true });
        };

        bindHint('hint-btn-channels', () => this.openChannelListDrawer());
        bindHint('hint-btn-menu', () => this.openQuickMenu());
        bindHint('hint-btn-info', () => this.showOsdBanner());
        bindHint('hint-btn-guide', () => this.showEpg());
        bindHint('hint-btn-zap-prev', () => { this.previousChannel(); this.showOsdBanner(); });
        bindHint('hint-btn-zap-next', () => { this.nextChannel(); this.showOsdBanner(); });

        // Click / Touch on video surface toggles Channel List Drawer
        const playerContainer = safeGet('player-container');
        if (playerContainer) {
            playerContainer.addEventListener('click', (e) => {
                if (e && e.target && e.target.closest('#channel-list-drawer, #quick-menu-drawer, .modal-backdrop, #idle-hint-bar')) {
                    return;
                }
                const drawer = safeGet('channel-list-drawer');
                if (drawer && drawer.classList.contains('open')) {
                    this.closeChannelListDrawer();
                } else {
                    this.openChannelListDrawer();
                }
            });
        }
    }

    showNotification(msg) {
        const toast = safeGet('app-toast');
        if (!toast) return;
        toast.textContent = msg;
        toast.classList.add('visible');
        clearTimeout(this.toastTimer);
        this.toastTimer = setTimeout(() => toast.classList.remove('visible'), 2800);
    }

    /** Immediately initialize category tabs synchronously on boot */
    _initCategoryTabsSync() {
        const tabsContainer = document.querySelector('.cat-tabs-scroll');
        if (!tabsContainer || tabsContainer.children.length > 0) return;

        const defaultCats = [
            { id: 'all', name: 'All Channels' },
            { id: 'entertainment', name: 'Entertainment' },
            { id: 'movies', name: 'Movies' },
            { id: 'sports', name: 'Sports' },
            { id: 'news', name: 'News' },
            { id: 'kids', name: 'Kids' },
            { id: 'fav', name: 'Favorites' }
        ];

        defaultCats.forEach((cat, idx) => {
            const btn = document.createElement('button');
            btn.className = `cat-tab ${idx === 0 ? 'active' : ''}`;
            btn.dataset.category = cat.name;
            btn.dataset.id = cat.id;
            if (cat.id === 'fav') {
                btn.innerHTML = `${(window.AppIcons) ? AppIcons.get('star', 'ui-icon-xs') : '★'} Favorites`;
            } else {
                btn.textContent = cat.name;
            }
            btn.addEventListener('click', (e) => {
                e.stopPropagation();
                document.querySelectorAll('.cat-tabs-scroll .cat-tab').forEach(t => t.classList.remove('active'));
                btn.classList.add('active');
                this.currentCategory = cat.name;
                this.renderChannelListItems();
            });
            tabsContainer.appendChild(btn);
        });
    }

    /** Initialize idle hint bar on startup */
    _initIdleHintBar() {
        const idleBar = safeGet('idle-hint-bar');
        const topbar = safeGet('app-topbar');
        setTimeout(() => {
            if (idleBar) idleBar.classList.add('visible');
            if (topbar) topbar.classList.remove('visible');
        }, 2000);
    }
}

function _dismissSplash() {
    // Delegates to globally guaranteed dismiss from index.html
    if (typeof window !== 'undefined' && typeof window._astraHideSplash === 'function') {
        window._astraHideSplash();
    }
}

function bootAstraApp() {
    try {
        if (!window.app) {
            window.app = new AstraTvApp();
        }
        // Dismiss splash immediately after app object is created
        _dismissSplash();
    } catch (err) {
        console.error('[AstraTV] Boot error:', err);
        setTimeout(_dismissSplash, 500);
    }
}

if (typeof window !== 'undefined') {
    window.AstraTvApp = AstraTvApp;
    if (document.readyState === 'loading') {
        window.addEventListener('DOMContentLoaded', bootAstraApp);
    } else {
        bootAstraApp();
    }
} else if (typeof module !== 'undefined' && module.exports) {
    console.log("[AstraTV] app.js is a client-side bundle loaded in the browser via index.html.");
    console.log("[AstraTV] To start the AstraTV server, run: node server.js (or npm start).");
    module.exports = AstraTvApp;
}
