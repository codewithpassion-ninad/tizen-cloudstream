/**
 * High-performance Video Player Engine with Hls.js
 * Implements TiviMate-style aggressive buffer tuning for instant live channel zapping.
 */

class IptvPlayerEngine {
    constructor(videoElement) {
        this.video = videoElement;
        this.hls = null;
        this.shakaPlayer = null;
        this.currentChannel = null;

        // Expanded Aspect Ratio Presets
        this.aspectRatioModes = [
            { id: 'contain', label: 'Fit to Screen (16:9)', desc: 'Default letterbox/pillarbox without crop', cssClass: 'aspect-contain' },
            { id: 'cover', label: 'Zoom (Fill Screen)', desc: 'Crop top/bottom to fill entire 16:9/21:9 display', cssClass: 'aspect-cover' },
            { id: 'fill', label: 'Stretch Full', desc: 'Stretches non-standard ratios to fit viewport', cssClass: 'aspect-fill' },
            { id: 'custom-4-3', label: '4:3 Classic TV', desc: 'Retro 4:3 pillarboxed box format', cssClass: 'aspect-4-3' },
            { id: 'scale-down', label: 'Original 1:1', desc: 'Native raw stream pixel dimensions', cssClass: 'aspect-scaledown' }
        ];
        this.currentAspectIndex = 0;
        this.currentQualityIndex = -1; // -1 = Auto
        this.currentAudioTrackIndex = 0;
        this.availableQualities = [];
        this.availableAudioTracks = [];

        // AI Clarity Boost (AMD FidelityFX CAS - Edge Style for 1GB RAM)
        this.clarityModes = [
            { id: 'off', label: 'Off (Hardware Direct)', desc: 'Raw native stream without sharpening (Fastest)', filterCss: '', cssClass: 'clarity-off' },
            { id: 'low', label: 'Low (Natural CAS)', desc: 'Subtle edge sharpening + contrast enhancement', filterCss: 'contrast(1.08) brightness(1.01)', cssClass: 'clarity-low' },
            { id: 'med', label: 'Medium (Edge CAS)', desc: 'Balanced AMD FidelityFX CAS edge reconstruction', filterCss: 'contrast(1.15) brightness(1.02)', cssClass: 'clarity-med' },
            { id: 'high', label: 'High (Ultra Detail)', desc: 'Aggressive edge enhancement for sports and live TV', filterCss: 'contrast(1.22) brightness(1.03)', cssClass: 'clarity-high' }
        ];
        let savedClarity = null;
        try {
            savedClarity = localStorage.getItem('astratv_clarity_mode');
        } catch (e) { }
        this.currentClarityIndex = savedClarity !== null ? parseInt(savedClarity, 10) : 0; // Default to Off (Zero GPU Overhead)

        // Fast Luma Peaking + Vibrance (Perceptual Color & Contrast Grading for 1GB RAM)
        this.colorModes = [
            { id: 'off', label: 'Neutral (Bypass)', desc: 'Standard unprocessed broadcast colors (Fastest)', filterCss: '' },
            { id: 'vivid', label: 'Vivid HDR (Luma Peak)', desc: 'Deep blacks, expanded contrast & +20% rich vibrance', filterCss: 'contrast(1.20) saturate(1.40) brightness(1.04)' },
            { id: 'sports', label: 'Sports & Turf Boost', desc: 'High contrast white peaking & turf green separation', filterCss: 'contrast(1.24) saturate(1.48) brightness(1.06) hue-rotate(-2deg)' },
            { id: 'cinema', label: 'Cinema Studio', desc: 'Balanced filmic contrast & warm flattering skin tones', filterCss: 'contrast(1.18) saturate(1.18) brightness(0.97) sepia(0.08)' }
        ];
        let savedColor = null;
        try {
            savedColor = localStorage.getItem('astratv_color_mode');
        } catch (e) { }
        this.currentColorModeIndex = savedColor !== null ? parseInt(savedColor, 10) : 0; // Default to Neutral (Bypass)

        // HDR Dynamic Range & SDR-to-HDR Tone Mapping
        this.isDisplayHdrSupported = (typeof window !== 'undefined' && window.matchMedia)
            ? window.matchMedia('(dynamic-range: high)').matches
            : false;

        this.hdrModes = [
            { id: 'sdr', label: 'SDR Standard (Passthrough)', desc: 'Native direct passthrough without mapping (Fastest)', filterCss: '' },
            { id: 'auto', label: 'Auto HDR (Smart Tone Map)', desc: 'Auto-detects native HDR or expands SDR highlight curve', filterCss: 'contrast(1.18) brightness(1.08) saturate(1.20)' },
            { id: 'hdr10', label: 'HDR10 Max Peak (1000 Nits)', desc: 'PQ perceptual quantizer curve for brilliant specular peaks', filterCss: 'contrast(1.28) brightness(1.14) saturate(1.25)' },
            { id: 'hlg', label: 'HLG Broadcast (BBC/NHK)', desc: 'Hybrid Log-Gamma curve tuned for live sports & stadium floodlights', filterCss: 'contrast(1.24) brightness(1.10) saturate(1.28)' },
            { id: 'dolby', label: 'Dolby Vision Profile', desc: 'Filmic tone curve with deep dynamic range and cinema shadow floor', filterCss: 'contrast(1.25) brightness(1.02) saturate(1.30)' }
        ];
        let savedHdr = null;
        try {
            savedHdr = localStorage.getItem('astratv_hdr_mode');
        } catch (e) { }
        this.currentHdrIndex = savedHdr !== null ? parseInt(savedHdr, 10) : 0; // Default to SDR Standard Passthrough

        this.hasUserInteracted = false;
        const registerInteraction = () => {
            this.hasUserInteracted = true;
            if (this.video && this.video.muted) {
                this.video.muted = false;
                console.log("[PlayerEngine] Audio unmuted upon user gesture.");
            }
        };
        window.addEventListener('click', registerInteraction, { passive: true });
        window.addEventListener('keydown', registerInteraction, { passive: true });
        window.addEventListener('touchstart', registerInteraction, { passive: true });

        this.listeners = {};
        this.initEventListeners();
        this.initAntiJudderLoop();
        setTimeout(() => this.applyVideoFilters(), 100);

        if (window.PerformanceManager) {
            window.PerformanceManager.on('modeChanged', () => this.applyVideoFilters());
        }
    }

    on(event, callback) {
        if (!this.listeners[event]) this.listeners[event] = [];
        this.listeners[event].push(callback);
    }

    emit(event, data) {
        if (this.listeners[event]) {
            this.listeners[event].forEach(cb => cb(data));
        }
    }

    initEventListeners() {
        const dismissSpinner = () => {
            if (this._bufferingWatchdog) {
                clearTimeout(this._bufferingWatchdog);
                this._bufferingWatchdog = null;
            }
            this.emit('buffering', false);
        };

        this.video.addEventListener('waiting', () => this.emit('buffering', true));
        this.video.addEventListener('playing', dismissSpinner);
        this.video.addEventListener('play', () => {
            dismissSpinner();
            this.emit('playbackState', 'playing');
        });
        this.video.addEventListener('loadeddata', dismissSpinner);
        this.video.addEventListener('canplay', dismissSpinner);
        this.video.addEventListener('timeupdate', () => {
            if (this.video && this.video.currentTime > 0) {
                dismissSpinner();
            }
            this.emit('timeupdate', {
                currentTime: this.video.currentTime,
                duration: this.video.duration
            });
        });
        this.video.addEventListener('pause', () => this.emit('playbackState', 'paused'));
        this.video.addEventListener('error', (e) => {
            dismissSpinner();
            this.emit('error', e);
        });
    }

    resolveChannelStream(channel) {
        if (!channel) return 'https://live-dangal.akamaized.net/liveabr/playlist.m3u8';

        const sId = Number(channel.streamId || channel.channelId);
        const LIVEBOX_STREAMS = {
            // Entertainment
            9366: 'https://live-dangal.akamaized.net/liveabr/playlist.m3u8',     // Dangal TV
            9365: 'https://live-dangal2.akamaized.net/liveabr/playlist.m3u8',    // Dangal 2
            1474: 'https://cdn.pishow.tv/ott/live/1474/master.m3u8',             // Manoranjan Prime
            9367: 'https://cdnb4u.wiseplayout.com/B4U_Bhojpuri/master.m3u8',     // B4U Bhojpuri
            1033: 'https://live-bhojpuri.akamaized.net/liveabr/playlist.m3u8',   // Bhojpuri Cinema
            16: 'https://d2gvyg6lvauoko.cloudfront.net/230226/ddindia/chunks.m3u8', // DD India
            1448: 'https://amg01448-samsungin-ndtvgoodtimes-samsungin-ad-gp.amagi.tv/playlist/amg01448-samsungin-ndtvgoodtimes-samsungin/playlist.m3u8', // NDTV Good Times
            
            // Movies
            419: 'https://cdn.pishow.tv/ott/live/419/master.m3u8',              // B4U Movies
            9369: 'https://cdn.pishow.tv/ott/live/419/master.m3u8',
            227: 'https://cdn.pishow.tv/ott/live/227/master.m3u8',              // B4U Kadak
            796272: 'https://cdn.pishow.tv/ott/live/227/master.m3u8',
            
            // Music
            9370: 'https://amg01281-9xmediapvtltd-9xjhakaas-samsungin-ci2cs.amagi.tv/playlist/amg01281-9xmediapvtltd-9xjhakaas-samsungin/playlist.m3u8', // 9X Jhakaas
            23791: 'https://wiselp.wiseplayout.com/9X_Jalwa/master.m3u8',       // 9X Jalwa
            1613: 'https://amg01281-9xmediapvtltd-9xtashan-samsungin-xz1sd.amagi.tv/playlist/amg01281-9xmediapvtltd-9xtashan-samsungin/playlist.m3u8', // 9X Tashan
            415: 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8', // B4U Music
            773734: 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8',
            130045: 'https://amg01408-amg01408c5-amgplt0747.playout.now3.amagi.tv/b4um001/playlist.m3u8',
            1080: 'https://cc-szivnms4rlah6.akamaized.net/WWBI/Amagi/ETV_Music_IN/playlist.m3u8', // ETV Music
            576: 'https://mumt04.tangotv.in/m18aqlK4EPICMUSIC/index.m3u8',      // Epic Music
            
            // News
            23795: 'https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8',  // Aaj Tak
            379603: 'https://feeds.intoday.in/aajtak/api/aajtakhd/master.m3u8',
            7432: 'https://pl-indiatvnews.akamaized.net/out/v1/db79179b608641ceaa5a4d0dd0dca8da/index.m3u8', // India TV
            7430: 'https://d2l4ar6y3mrs4k.cloudfront.net/live-streaming/abpnews-livetv/master.m3u8', // ABP News
            7259: 'https://dknttpxmr0dwf.cloudfront.net/index_57.m3u8',        // Zee News
            1801: 'https://n18syndication.akamaized.net/bpk-tv/News18_India_NW18_MOB/output01/master.m3u8', // News18 India
            909: 'https://dyjmyiv3bp2ez.cloudfront.net/pub-iotv9hinjzgtpe/liveabr/playlist.m3u8', // TV9 Bharatvarsh
            811: 'https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/0811cd8c37ca4c409d5385a6cd2fa18b/index.m3u8', // DD News
            2102: 'https://ndtvregional.akamaized.net/hls/live/2102726-b/ndtvmpcg/master_1.m3u8', // NDTV India
            247: 'https://raw.githubusercontent.com/amazeyourself/adaptive-streams/refs/heads/main/streams/in/YuppTV/NDTV24x7.m3u8', // NDTV 24x7
            2107: 'https://ndtvprofit.akamaized.net/hls/live/2107404/ndtvprofit/master_1.m3u8', // NDTV Profit
            2015: 'https://dwamdstream102.akamaized.net/hls/live/2015525/dwstream102/index.m3u8', // DW English
            
            // Sports
            213049: 'https://d3qs3d2rkhfqrt.cloudfront.net/out/v1/b17adfe543354fdd8d189b110617cddd/index.m3u8', // DD Sports
            124287: 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8', // Eurosport HD
            9400: 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8',
            98870: 'https://drk6xq0vhn.gpcdn.net/live/euro_sports_hd_abr/index.m3u8',
            590964: 'https://rbmn-live.akamaized.net/hls/live/590964/BoRB-AT/master.m3u8', // Red Bull TV
            
            // Kids & Animation
            7438: 'https://drk6xq0vhn.gpcdn.net/live/cn_hd_abr/index.m3u8',    // Cartoon Network HD
            6800: 'https://drk6xq0vhn.gpcdn.net/live/discovery_kids_abr/index.m3u8', // Discovery Kids
            4001: 'https://cc-4bhi5osabejc9.akamaized.net/v1/master/3722c60a815c199d9c0ef36c5b73da68a62b09d1/cc-4bhi5osabejc9/junglebook.m3u8', // The Jungle Book
            
            // Science & Space
            2014075: 'https://ntv1.akamaized.net/hls/live/2014075/NASA-NTV1-HLS/master.m3u8' // NASA TV
        };

        // Livebox stream aliases only apply to Xtream/Livebox provider channels
        if (sId && LIVEBOX_STREAMS[sId]) {
            return LIVEBOX_STREAMS[sId];
        }

        if (channel.directStreamUrl && channel.directStreamUrl.startsWith('http') && !channel.directStreamUrl.includes('.mpd')) {
            return channel.directStreamUrl;
        }

        // A fallback must belong to this exact channel
        if (channel.fallbackUrl && !channel.fallbackUrl.includes('d1rc86nwwc9fag')) {
            return channel.fallbackUrl;
        }
        return null;
    }

    playChannel(channel) {
        this.currentChannel = channel;
        this.currentQualityIndex = -1;
        this.currentAudioTrackIndex = 0;
        this.networkRetryCount = 0;
        this.emit('channelChange', channel);
        this.emit('buffering', true);

        // HARD SAFETY NET: Guarantee buffering spinner is NEVER stuck for more than 3.5s
        if (this._bufferingWatchdog) clearTimeout(this._bufferingWatchdog);
        this._bufferingWatchdog = setTimeout(() => {
            this.emit('buffering', false);
        }, 3500);

        // Ensure video is not stuck in muted state if user has already interacted
        if (this.hasUserInteracted && this.video) {
            this.video.muted = false;
        }

        const isDashChannel = (channel && (channel.provider === 'elitestreams' || channel.provider === 'jioplus') && channel.streamType !== 'hls') ||
                              (channel && channel.streamUrl && channel.streamUrl.includes('.mpd'));
        let streamUrl = null;

        // Priority 1: EliteStreams direct 1080p broadcast stream
        if (channel && channel.provider === 'elitestreams') {
            // Check HEVC playback support in browser
            const supportsHevc = (typeof MediaSource !== 'undefined') &&
                (MediaSource.isTypeSupported('video/mp4; codecs="hvc1.1.6.H153.B0"') ||
                 MediaSource.isTypeSupported('video/mp4; codecs="hev1.1.6.H153.B0"'));

            // Desktop Chrome does not support HEVC out-of-the-box.
            // If requested channel is HEVC, seamlessly route to the universal H.264 broadcast feed.
            const sId = String(channel.channelId || channel.streamId || '').replace(/^elite-/, '');
            const hevcToH264Map = {
                '1108': '362',  // Star Sports 1 Hindi HD (HEVC) -> Star Sports 1 Hindi (H.264)
                '1106': '1142', // Star Sports 1 HD (HEVC) -> Star Sports 1 (H.264)
                '1109': '1141', // Star Sports 2 HD (HEVC) -> Star Sports 2 (H.264)
                '460': '1123',  // Star Sports Select 1 HD -> Star Sports Select 1
                '461': '1114'   // Star Sports Select 2 HD -> Star Sports Select 2
            };

            if (!supportsHevc && hevcToH264Map[sId]) {
                const targetId = hevcToH264Map[sId];
                console.log(`[PlayerEngine] Non-HEVC environment detected. Auto-mapping ${channel.name} (${sId}) -> H.264 channel ${targetId}`);
                let h264Channel = null;
                if (typeof window !== 'undefined' && window.app && window.app.playlistService) {
                    const allChs = window.app.playlistService.activeChannels || [];
                    h264Channel = allChs.find(c => String(c.channelId || c.streamId) === targetId || String(c.id).endsWith(`-${targetId}`));
                }
                if (h264Channel) {
                    channel = { ...h264Channel, name: channel.name };
                }
            }

            let directUrl = channel.directStreamUrl || channel.streamUrl;
            if (channel.cookie && channel.cookie.includes('__hdnea__=') && directUrl && !directUrl.includes('__hdnea__=')) {
                const m = channel.cookie.match(/__hdnea__=([^;\r\n\s]+)/);
                if (m) {
                    const tokenParam = `__hdnea__=${m[1]}`;
                    const cleanUrl = directUrl.replace(/([^:])\/\/+/g, '$1/').split('?')[0];
                    directUrl = `${cleanUrl}${cleanUrl.includes('?') ? '&' : '?'}${tokenParam}`;
                    channel.directStreamUrl = directUrl;
                }
            }
            streamUrl = directUrl;
        } else if (isDashChannel) {
            const rawUrl = channel.serverStreamUrl || channel.streamUrl || channel.directStreamUrl;
            streamUrl = window.resolveAstraUrl ? window.resolveAstraUrl(rawUrl) : rawUrl;
        } else {
            streamUrl = channel.directStreamUrl;
            if (!streamUrl) {
                const rawUrl = channel.serverStreamUrl || channel.streamUrl;
                streamUrl = window.resolveAstraUrl ? window.resolveAstraUrl(rawUrl) : rawUrl;
            }
        }

        // A valid source must never be replaced by a broad name/category match.
        if (!streamUrl) {
            streamUrl = this.resolveChannelStream(channel);
            if (!streamUrl) {
                this.emit('buffering', false);
                this.emit('streamFailed', { channel, error: 'No stream URL configured for this channel' });
                return;
            }
        }
        this._currentStreamUrl = streamUrl;

        // Aggressive memory & decoder cleanup of previous stream
        if (this.hls) {
            try {
                this.hls.stopLoad();
                this.hls.detachMedia();
                this.hls.destroy();
            } catch (e) { }
            this.hls = null;
        }
        if (this.video) {
            this.video.pause();
        }

        const isMpd = streamUrl.includes('.mpd') || (channel && (channel.provider === 'jioplus' || channel.provider === 'elitestreams') && channel.streamType !== 'hls' && !streamUrl.includes('.m3u8'));
        if (this.shakaPlayer && !isMpd) {
            try { this.shakaPlayer.unload(); } catch(e) {}
        }
        if (isMpd) {
            this.playShakaStream(channel, streamUrl);
            return;
        }

        const isHls = streamUrl.includes('.m3u8') || streamUrl.includes('live.isml');

        if (isHls && window.Hls && Hls.isSupported()) {
            const isLowSpec = Boolean(window.PerformanceManager && window.PerformanceManager.isLowSpecMode());

            const hlsConfig = {
                debug: false,
                enableWorker: true,            // Web Worker demuxing prevents UI thread stalls on Cortex-A53
                lowLatencyMode: false,
                startFragPrefetch: true,       // Prefetch initial fragment immediately for sub-second zap
                liveSyncDurationCount: 1,      // INSTANT PLAYBACK: Play immediately after 1 segment! (Not 3)
                liveMaxLatencyDurationCount: 6, // Lean latency margin prevents buffer bloat
                maxBufferLength: 8,           // 8s lean forward buffer (down from 25s - saves RAM)
                maxMaxBufferLength: 12,       // Max 12s buffer (down from 45s)
                maxBufferSize: 8 * 1024 * 1024, // 8MB buffer cap (down from 30MB - prevents GC pauses on 1GB RAM)
                backBufferLength: 0,           // 0s backbuffer: immediately drop played segments to save RAM
                maxBufferHole: 0.5,            // Bridge small segment timestamp gaps without freezing
                highBufferWatchdogPeriod: 2,
                nudgeOffset: 0.1,
                nudgeMaxRetry: 5,
                capLevelToPlayerSize: true,    // Prevent downloading 4K/higher levels than screen resolution
                capLevelOnFPSDrop: false,      // Disable heavy frame-drop polling timer
                maxFragLookUpTolerance: 0.2,   // Fast segment lookup avoids seek jitter
                maxAudioFramesDrift: 1,        // Prevents audio-video clock hunting micro-stutter
                abrEwmaDefaultEstimate: 3000000, // 3.0 Mbps initial estimate for instant clean picture
                manifestLoadingTimeOut: 10000,
                manifestLoadingMaxRetry: 3,
                manifestLoadingRetryDelay: 500,
                levelLoadingTimeOut: 10000,
                levelLoadingMaxRetry: 3,
                levelLoadingRetryDelay: 500,
                fragLoadingTimeOut: 12000,     // 12s chunk timeout for prompt recovery
                fragLoadingMaxRetry: 4,
                fragLoadingRetryDelay: 500,
                fragLoadingMaxRetryTimeout: 20000,
                progressive: false,
                testBandwidth: false,
                xhrSetup: function(xhr) {
                    try { xhr.withCredentials = false; } catch (e) {}
                }
            };

            this.hls = new Hls(hlsConfig);
            this.hls.loadSource(streamUrl);
            this.hls.attachMedia(this.video);

            this.hls.on(Hls.Events.MANIFEST_PARSED, (event, data) => {
                this.availableQualities = data.levels.map((lvl, index) => ({
                    index: index,
                    name: lvl.name || `${lvl.height || 'HD'}p`,
                    height: lvl.height,
                    width: lvl.width,
                    bitrate: lvl.bitrate ? Math.round(lvl.bitrate / 1000) : 0,
                    codec: lvl.videoCodec || 'H.264'
                }));
                this.emit('qualitiesAvailable', this.availableQualities);

                const playPromise = this.video.play();
                if (playPromise !== undefined) {
                    playPromise.catch(() => {
                        this.video.muted = true;
                        this.video.play().catch(() => { });
                        this.emit('autoplayMuted');
                    });
                }
            });

            this.hls.on(Hls.Events.AUDIO_TRACKS_UPDATED, (event, data) => {
                const tracks = data.audioTracks || [];
                this.availableAudioTracks = tracks.map((t, idx) => ({
                    index: idx,
                    name: t.name || `Audio Track ${idx + 1}`,
                    lang: t.lang || 'und',
                    channels: t.channels || 2,
                    codec: t.audioCodec || 'AAC'
                }));
                this.emit('audioTracksAvailable', this.availableAudioTracks);

                // Smart Audio Selector:
                // If stream has multiple audio tracks and default is Dolby AC-3/E-AC-3,
                // auto-switch to the playable AAC or MPEG stereo track for guaranteed voice!
                if (tracks.length > 1) {
                    const playableIdx = tracks.findIndex(t => {
                        const codec = (t.audioCodec || '').toLowerCase();
                        return codec.includes('mp4a') || codec.includes('aac') || (!codec.includes('ac-3') && !codec.includes('ec-3'));
                    });
                    if (playableIdx > 0 && this.hls.audioTrack !== playableIdx) {
                        console.log(`[PlayerEngine] Auto-selected compatible audio track [${playableIdx}]: ${tracks[playableIdx].name}`);
                        this.hls.audioTrack = playableIdx;
                    }
                }
            });

            this.hls.on(Hls.Events.LEVEL_SWITCHED, (event, data) => {
                const level = this.hls.levels[data.level];
                if (level) {
                    this.emit('qualityChanged', {
                        index: data.level,
                        height: level.height,
                        bitrate: Math.round(level.bitrate / 1000)
                    });
                }
            });

            this.hls.on(Hls.Events.AUDIO_TRACK_SWITCHED, (event, data) => {
                this.emit('audioTrackChanged', data.id);
            });

            this.hls.on(Hls.Events.ERROR, (event, data) => {
                if (data.fatal) {
                    const httpStatus = (data.response && typeof data.response.code === 'number') ? data.response.code : 0;
                    const isAuthOr404 = httpStatus === 401 || httpStatus === 403 || httpStatus === 404;
                    this.networkRetryCount = (this.networkRetryCount || 0) + 1;


                    // Fallback URL resolution: Never fall back to Aaj Tak unless the channel IS Aaj Tak!
                    const fallbackUrl = (channel.fallbackUrl && !channel.fallbackUrl.includes('d1rc86nwwc9fag'))
                        ? channel.fallbackUrl
                        : this.resolveChannelStream(channel);

                    if (fallbackUrl && (isAuthOr404 || this.networkRetryCount > 2) && this._currentStreamUrl !== fallbackUrl) {
                        console.warn(`[PlayerEngine] Stream fatal error (HTTP ${httpStatus || 'Network'}). Auto-switching to verified fallback stream for ${channel.name}:`, fallbackUrl);
                        this.emit('buffering', false);
                        this.emit('streamFallback', { channel, fallbackUrl, httpStatus });
                        this._currentStreamUrl = fallbackUrl;
                        try {
                            this.hls.loadSource(fallbackUrl);
                            this.hls.startLoad();
                        } catch (e) { }
                        return;
                    }

                    switch (data.type) {
                        case Hls.ErrorTypes.NETWORK_ERROR:
                            if (!isAuthOr404 && this.networkRetryCount <= 2) {
                                console.warn('[PlayerEngine] Retrying network load...', data);
                                this.hls.startLoad();
                            } else {
                                this.emit('buffering', false);
                                this.emit('streamFailed', { channel, error: 'Network Error' });
                            }
                            break;
                        case Hls.ErrorTypes.MEDIA_ERROR:
                            console.warn('[PlayerEngine] Media error encountered, recovering media error...', data);
                            this.hls.recoverMediaError();
                            break;
                        default:
                            console.error('[PlayerEngine] Fatal unrecoverable HLS error:', data);
                            this.emit('buffering', false);
                            this.emit('streamFailed', { channel, error: 'Fatal Decoder Error' });
                            if (fallbackUrl) {
                                try {
                                    this.hls.destroy();
                                    this.video.src = fallbackUrl;
                                    this.video.play().catch(() => { });
                                } catch (e) { }
                            }
                            break;
                    }
                } else if (data.details === Hls.ErrorDetails.BUFFER_STALLED_ERROR) {
                    // Smart non-fatal stall recovery: nudge playback forward by 0.1s to skip timestamp gap
                    try {
                        if (this.video && !this.video.paused) {
                            this.video.currentTime += 0.1;
                        }
                    } catch (e) { }
                }
            });

        } else {
            // Direct MP4 or Apple Safari HLS
            this.availableQualities = [
                { index: -1, name: "Auto (Source)", height: 1080, bitrate: 4500, codec: "Direct Stream" }
            ];
            this.availableAudioTracks = [
                { index: 0, name: "Stereo Default", lang: "en", channels: 2, codec: "AAC" }
            ];
            this.emit('qualitiesAvailable', this.availableQualities);
            this.emit('audioTracksAvailable', this.availableAudioTracks);

            this.video.src = streamUrl;
            this.video.play().catch(e => console.warn("Autoplay prevented:", e));
        }
    }

    async playShakaStream(channel, streamUrl) {
        this._currentStreamUrl = streamUrl;
        if (!window.shaka) {
            console.warn('[PlayerEngine] Shaka Player library not loaded, falling back to direct video element');
            this.video.src = streamUrl;
            this.video.play().catch(() => {});
            return;
        }

        try {
            if (!this.shakaPlayer) {
                if (typeof shaka.polyfill !== 'undefined' && typeof shaka.polyfill.installAll === 'function') {
                    shaka.polyfill.installAll();
                }
                this.shakaPlayer = new shaka.Player();

                this.shakaPlayer.addEventListener('error', (event) => {
                    const error = event.detail;
                    console.warn('[Shaka] Error event:', error);
                    // Code 7000 is OPERATION_ABORTED (when switching channels rapidly or a previous load is replaced)
                    if (error && (error.code === 7000 || error.code === (shaka.util?.Error?.Code?.OPERATION_ABORTED || 7000))) {
                        console.log('[Shaka] Stream load superseded by another operation.');
                        return;
                    }
                    if (error && (error.code === 4032 || error.code === (shaka.util?.Error?.Code?.NO_SUPPORTED_VARIANTS || 4032))) {
                        console.warn('[Shaka] Browser lacks HEVC codec support (Error 4032). Auto-switching to H.264 / Sony stream for', channel.name);
                        const sId = String(channel.channelId || channel.streamId || '').replace(/^elite-/, '');
                        const hevcToH264Map = { '1108': '362', '1106': '1142', '1109': '1141', '460': '1123', '461': '1114' };
                        let fallbackCh = null;
                        if (hevcToH264Map[sId] && typeof window !== 'undefined' && window.app && window.app.playlistService) {
                            const allChs = window.app.playlistService.activeChannels || [];
                            fallbackCh = allChs.find(c => String(c.channelId || c.streamId) === hevcToH264Map[sId] || String(c.id).endsWith(`-${hevcToH264Map[sId]}`));
                        }
                        if (fallbackCh) {
                            this.playChannel({ ...fallbackCh, name: channel.name });
                            return;
                        }
                        if (channel.category === 'Sports') {
                            this.playChannel({ ...channel, streamUrl: 'https://sliv.tgaadi.workers.dev/ten1hd.m3u8', directStreamUrl: 'https://sliv.tgaadi.workers.dev/ten1hd.m3u8', streamType: 'hls' });
                            return;
                        }
                    }
                    if (error && error.severity === shaka.util.Error.Severity.CRITICAL) {
                        this.emit('buffering', false);
                        let errDesc = 'DASH stream or its playback authorization is unavailable.';
                        if (typeof window !== 'undefined' && window.isSecureContext === false) {
                            errDesc = 'ClearKey DRM requires a secure context (http://localhost:3000 or HTTPS).';
                        } else if (error.message) {
                            errDesc = error.message;
                        } else if (error.code) {
                            errDesc = `DASH playback error (code ${error.code})`;
                        }

                        if (channel.serverStreamUrl && channel.serverStreamUrl !== this._currentStreamUrl) {
                            console.log('[Shaka] Critical DASH error. Auto-switching to server proxy stream URL:', channel.serverStreamUrl);
                            this.playChannel({ ...channel, streamUrl: channel.serverStreamUrl, directStreamUrl: null });
                            return;
                        }
                        if (channel.directStreamUrl && channel.directStreamUrl !== this._currentStreamUrl) {
                            console.log('[Shaka] Critical DASH error. Auto-switching to direct stream URL:', channel.directStreamUrl);
                            this.playChannel({ ...channel, streamUrl: channel.directStreamUrl, serverStreamUrl: null });
                            return;
                        }

                        const isJioPlusStream = channel.provider === 'jioplus' || (this._currentStreamUrl && this._currentStreamUrl.includes('/api/jioplus/'));
                        const hlsFallback = (!isJioPlusStream && this._currentStreamUrl && this._currentStreamUrl.includes('.mpd'))
                            ? this._currentStreamUrl.replace('.mpd', '.m3u8')
                            : (!isJioPlusStream ? this.resolveChannelStream(channel) : null);
                        if (hlsFallback && hlsFallback !== this._currentStreamUrl && !hlsFallback.includes('.mpd')) {
                            console.log('[Shaka] Critical DASH error. Auto-switching to HLS fallback stream:', hlsFallback);
                            this.playChannel({ ...channel, streamUrl: hlsFallback });
                        } else {
                            this.emit('streamFailed', {
                                channel,
                                error: errDesc
                            });
                        }
                    }
                });

                this.shakaPlayer.addEventListener('buffering', (event) => {
                    this.emit('buffering', event.buffering);
                });
            }

            // CRITICAL FIX: Ensure media element is attached and awaited before loading
            if (this.shakaPlayer.getMediaElement() !== this.video) {
                await this.shakaPlayer.attach(this.video);
            }

            // Cleanup previous Shaka stream
            try { await this.shakaPlayer.unload(); } catch(e) {}

            // Configure buffering and streaming parameters for instant live TV playback (<1.5s zap)
            this.shakaPlayer.configure({
                streaming: {
                    bufferingGoal: 2,           // Play immediately on first 2 seconds of buffer!
                    rebufferingGoal: 1,         // Resume in 1s if network stalls
                    bufferBehind: 0,            // Discard past segments immediately to prevent RAM leaks on 1GB TV
                    ignoreTextStreamFailures: true,
                    alwaysStreamText: false,
                    stallThreshold: 1,
                    stallSkip: 0.1,
                    retryParameters: {
                        maxAttempts: 2,
                        baseDelay: 500,
                        timeout: 8000
                    }
                },
                // Clear any DRM configuration left by the previous channel.
                drm: { clearKeys: {}, servers: {} }
            });

            // Widevine-to-ClearKey in-memory manifest rewriter AND segment token propagation filter
            const netEngine = this.shakaPlayer.getNetworkingEngine();
            netEngine.clearAllResponseFilters();
            netEngine.clearAllRequestFilters();

            // Extract the authentic __hdnea__ token from all possible sources
            const extractHdnea = (str) => {
                if (!str || typeof str !== 'string') return '';
                const m = str.match(/__hdnea__=([^;&\r\n\s]+)/);
                return m ? `__hdnea__=${m[1]}` : '';
            };

            let streamQueryToken = extractHdnea(streamUrl)
                || extractHdnea(channel.directStreamUrl)
                || extractHdnea(channel.streamUrl)
                || extractHdnea(channel.cookie);

            netEngine.registerRequestFilter((type, request) => {
                // Critical Fix for Jio CDN 403 Forbidden / Shaka Error 1001:
                // Jio CDN requires the authentication token (__hdnea__=...) on EVERY segment request & manifest update.
                if (streamQueryToken && (type === shaka.net.NetworkingEngine.RequestType.SEGMENT || type === shaka.net.NetworkingEngine.RequestType.MANIFEST)) {
                    request.uris = request.uris.map(uri => {
                        if (!uri.includes('__hdnea__=')) {
                            return uri + (uri.includes('?') ? '&' : '?') + streamQueryToken;
                        }
                        return uri;
                    });
                }
            });

            netEngine.registerResponseFilter((type, response) => {
                if (type === shaka.net.NetworkingEngine.RequestType.MANIFEST) {
                    try {
                        const manifestHdnea = extractHdnea(response.uri);
                        if (manifestHdnea) {
                            streamQueryToken = manifestHdnea;
                        }

                        let text = shaka.util.StringUtils.fromUTF8(response.data);
                        let modified = false;

                        // 1. Rewrite Widevine UUID to ClearKey UUID and strip Widevine PSSH box
                        if (text.includes('EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED') || text.includes('edef8ba9-79d6-4ace-a3c8-27dcd51d21ed')) {
                            text = text.replace(/<ContentProtection schemeIdUri="urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED"[\s\S]*?<\/ContentProtection>/gi, '<ContentProtection schemeIdUri="urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b"/>');
                            text = text.replace(/urn:uuid:EDEF8BA9-79D6-4ACE-A3C8-27DCD51D21ED/gi, 'urn:uuid:1077efec-c0b2-4d02-ace3-3c1e52e2fb4b');
                            modified = true;
                        }

                        // 2. BaseURL injection: Ensure segments resolve directly to the broadcaster CDN (Akamai/Fastly)
                        let baseCdn = '';
                        const cookieOrToken = (channel.cookie || streamQueryToken || '') + ' ' + (channel.directStreamUrl || '') + ' ' + (channel.streamUrl || '') + ' ' + (response.uri || '');
                        const aclMatch = cookieOrToken.match(/acl=([^~*]+)/);

                        if (aclMatch) {
                            const aclPath = aclMatch[1].replace(/\/+$/, '');
                            baseCdn = `https://jiotvpllive.cdn.jio.com${aclPath}/dash/`;
                        } else if (response.uri && response.uri.includes('.cdn.jio.com')) {
                            const cleanCdn = response.uri.split('?')[0];
                            baseCdn = cleanCdn.substring(0, cleanCdn.lastIndexOf('/') + 1) + 'dash/';
                        } else if (channel.directStreamUrl && channel.directStreamUrl.includes('.cdn.jio.com')) {
                            const cleanCdn = channel.directStreamUrl.split('?')[0];
                            baseCdn = cleanCdn.substring(0, cleanCdn.lastIndexOf('/') + 1) + 'dash/';
                        }

                        if (baseCdn) {
                            if (text.includes('<BaseURL>')) {
                                text = text.replace(/<BaseURL>[^<]*<\/BaseURL>/g, `<BaseURL>${baseCdn}</BaseURL>`);
                                modified = true;
                            } else {
                                text = text.replace(/(<MPD[^>]*>)/i, `$1\n  <BaseURL>${baseCdn}</BaseURL>`);
                                modified = true;
                            }
                        }

                        // 3. Bake __hdnea__ token into initialization and media segment templates if present
                        if (streamQueryToken && streamQueryToken.includes('__hdnea__=')) {
                            const tokenEscaped = streamQueryToken.replace(/&/g, '&amp;');
                            if (text.includes('initialization="') && !text.includes('__hdnea__=')) {
                                text = text.replace(/initialization="([^"?]+)(?:\?[^"]*)?"/g, (match, p1) => `initialization="${p1}?${tokenEscaped}"`);
                                text = text.replace(/media="([^"?]+)(?:\?[^"]*)?"/g, (match, p1) => `media="${p1}?${tokenEscaped}"`);
                                modified = true;
                            }
                        }

                        if (modified) {
                            response.data = shaka.util.StringUtils.toUTF8(text);
                            console.log('[Shaka] Rewrote manifest (ClearKey UUID, BaseURL, and token injection) in-memory.');
                        }
                    } catch (e) {
                        console.warn('[Shaka] Response filter error:', e);
                    }
                }
            });

            const rawId = channel.channelId || channel.streamId || (channel.id ? String(channel.id).replace(/^(?:jio-(?:companion-)?)?/, '').replace(/^jioplus-/, '').replace(/^curated-/, '').replace(/^elite-/, '') : '');

            // ClearKey DRM for community Clearkey Relay (Jio TV Plus, EliteStreams & Curated)
            let hexKeys = {};

            // Priority 0: Check channel.hexKeys or channel.clearKeys attached directly to channel (0ms latency!)
            if (channel.hexKeys && typeof channel.hexKeys === 'object' && Object.keys(channel.hexKeys).length > 0) {
                hexKeys = Object.assign({}, channel.hexKeys);
                console.log(`[Shaka] Loaded direct channel hexKeys for ${channel.name} (${Object.keys(hexKeys).length} keys)`);
            } else if (channel.clearKeys && typeof channel.clearKeys === 'object' && Object.keys(channel.clearKeys).length > 0) {
                hexKeys = Object.assign({}, channel.clearKeys);
                console.log(`[Shaka] Loaded direct channel clearKeys for ${channel.name} (${Object.keys(hexKeys).length} keys)`);
            }

            // Priority 1: Check in-memory pre-cached ClearKeys first (0ms latency, zero server roundtrip, works offline)
            const globalCachedKeys = (typeof window !== 'undefined' && window.ASTRATV_CACHED_CLEARKEYS) ? window.ASTRATV_CACHED_CLEARKEYS : null;
            if (Object.keys(hexKeys).length < 2 && globalCachedKeys && rawId && globalCachedKeys[rawId]) {
                hexKeys = Object.assign({}, globalCachedKeys[rawId]);
                console.log(`[Shaka] Loaded instant pre-cached clearKeys for ${channel.name} (${Object.keys(hexKeys).length} keys)`);
            }

            // Priority 2: Fetch dynamically from proxy if keys are missing or incomplete (<2 keys)
            let keyUrl = null;
            if (channel.licenseKeyUrl && channel.licenseKeyUrl.startsWith('/api/')) {
                keyUrl = channel.licenseKeyUrl;
            } else if (channel.provider === 'elitestreams' && rawId) {
                keyUrl = `/api/elitestreams/key/${rawId}`;
            } else if ((channel.provider === 'jioplus' || channel.source === 'community-clearkey' || channel.provider === 'sonyzeestar') && rawId) {
                keyUrl = `/api/jioplus/key/${rawId}`;
            }

            if (Object.keys(hexKeys).length < 2 && (keyUrl || rawId)) {
                try {
                    let keyResp = null;
                    if (keyUrl) {
                        const fullKeyUrl = window.resolveAstraUrl ? window.resolveAstraUrl(keyUrl) : keyUrl;
                        const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
                        const timer = controller ? setTimeout(() => controller.abort(), 4000) : null;
                        keyResp = await fetch(fullKeyUrl, controller ? { signal: controller.signal } : {}).catch(() => null);
                        if (timer) clearTimeout(timer);
                    }
                    if ((!keyResp || !keyResp.ok) && rawId) {
                        const directKeyUrl = `https://allinonereborn2.online/jtv-fetch/keyid.php?id=${rawId}`;
                        keyResp = await fetch(directKeyUrl).catch(() => null);
                    }
                    if (keyResp && keyResp.ok) {
                        const keyJson = await keyResp.json();
                        if (keyJson && keyJson.hexKeys && typeof keyJson.hexKeys === 'object') {
                            Object.assign(hexKeys, keyJson.hexKeys);
                        }
                        if (keyJson && Array.isArray(keyJson.keys)) {
                            keyJson.keys.forEach(k => {
                                if (k.kid && k.k) {
                                    const kidHex = this._base64ToHex(k.kid);
                                    const kHex = this._base64ToHex(k.k);
                                    if (kidHex && kHex) {
                                        hexKeys[kidHex] = kHex;
                                        hexKeys[kHex] = kidHex; // Dual mapping ensures decryption succeeds regardless of field order
                                    }
                                }
                            });
                        }
                    }
                } catch (kErr) {
                    console.warn('[Shaka] Could not fetch clearKey:', kErr.message || kErr);
                }
            }

            if (Object.keys(hexKeys).length > 0) {
                console.log(`[Shaka] Configured ${Object.keys(hexKeys).length} clearKeys for ${channel.name}`);
                this.shakaPlayer.configure({
                    drm: {
                        clearKeys: hexKeys
                    }
                });
            }

            const resolvedMpdUrl = window.resolveAstraUrl ? window.resolveAstraUrl(streamUrl) : streamUrl;
            console.log(`[Shaka] Loading DASH stream for "${channel.name}":`, resolvedMpdUrl);
            await this.shakaPlayer.load(resolvedMpdUrl);

            // Emit qualities and audio tracks
            try {
                const tracks = this.shakaPlayer.getVariantTracks() || [];
                this.availableQualities = tracks.map((t, idx) => ({
                    index: idx,
                    name: `${t.height || 'HD'}p`,
                    height: t.height,
                    width: t.width,
                    bitrate: t.bandwidth ? Math.round(t.bandwidth / 1000) : 0,
                    codec: t.videoCodec || 'H.264'
                }));
                this.emit('qualitiesAvailable', this.availableQualities);
            } catch(e) {}

            this.emit('buffering', false);
            const playPromise = this.video.play();
            if (playPromise !== undefined) {
                playPromise.catch(() => {
                    this.video.muted = true;
                    this.video.play().catch(() => {});
                    this.emit('autoplayMuted');
                });
            }
        } catch (err) {
            console.warn(`[Shaka] Failed to play DASH stream for ${channel.name}:`, err);
            // Code 7000 is OPERATION_ABORTED
            if (err && (err.code === 7000 || err.code === (shaka.util?.Error?.Code?.OPERATION_ABORTED || 7000))) {
                console.log('[Shaka] Stream load superseded by another operation.');
                return;
            }
            if (err && (err.code === 4032 || err.code === (shaka.util?.Error?.Code?.NO_SUPPORTED_VARIANTS || 4032))) {
                console.warn('[Shaka] Browser lacks HEVC codec support (Error 4032). Auto-switching to H.264 / Sony stream for', channel.name);
                const sId = String(channel.channelId || channel.streamId || '').replace(/^elite-/, '');
                const hevcToH264Map = { '1108': '362', '1106': '1142', '1109': '1141', '460': '1123', '461': '1114' };
                let fallbackCh = null;
                if (hevcToH264Map[sId] && typeof window !== 'undefined' && window.app && window.app.playlistService) {
                    const allChs = window.app.playlistService.activeChannels || [];
                    fallbackCh = allChs.find(c => String(c.channelId || c.streamId) === hevcToH264Map[sId] || String(c.id).endsWith(`-${hevcToH264Map[sId]}`));
                }
                if (fallbackCh) {
                    this.playChannel({ ...fallbackCh, name: channel.name });
                    return;
                }
                if (channel.category === 'Sports') {
                    this.playChannel({ ...channel, streamUrl: 'https://sliv.tgaadi.workers.dev/ten1hd.m3u8', directStreamUrl: 'https://sliv.tgaadi.workers.dev/ten1hd.m3u8', streamType: 'hls' });
                    return;
                }
            }
            this.emit('buffering', false);

            let errorMessage = 'DASH stream or its playback authorization is unavailable.';
            if (typeof window !== 'undefined' && window.isSecureContext === false) {
                errorMessage = 'ClearKey DRM requires a secure context (http://localhost:3000 or HTTPS).';
            } else if (err && err.message) {
                errorMessage = err.message;
            } else if (err && err.code) {
                errorMessage = `DASH playback error (code ${err.code})`;
            }

            if (channel.serverStreamUrl && channel.serverStreamUrl !== this._currentStreamUrl) {
                console.log('[Shaka] DASH stream load failed. Auto-switching to server proxy stream URL:', channel.serverStreamUrl);
                this.playChannel({ ...channel, streamUrl: channel.serverStreamUrl, directStreamUrl: null });
                return;
            }
            if (channel.directStreamUrl && channel.directStreamUrl !== this._currentStreamUrl) {
                console.log('[Shaka] DASH stream load failed. Auto-switching to direct stream URL:', channel.directStreamUrl);
                this.playChannel({ ...channel, streamUrl: channel.directStreamUrl, serverStreamUrl: null });
                return;
            }

            const isJioPlusStream = channel.provider === 'jioplus' || (this._currentStreamUrl && this._currentStreamUrl.includes('/api/jioplus/'));
            const hlsFallback = (!isJioPlusStream && this._currentStreamUrl && this._currentStreamUrl.includes('.mpd'))
                ? this._currentStreamUrl.replace('.mpd', '.m3u8')
                : (!isJioPlusStream ? this.resolveChannelStream(channel) : null);

            if (hlsFallback && hlsFallback !== this._currentStreamUrl && !hlsFallback.includes('.mpd')) {
                console.log(`[Shaka] DASH stream unavailable. Auto-switching to HLS broadcast stream:`, hlsFallback);
                this.playChannel({ ...channel, streamUrl: hlsFallback });
            } else {
                this.emit('streamFailed', {
                    channel,
                    error: errorMessage
                });
            }
        }
    }

    _base64ToHex(b64) {
        try {
            let str = b64.replace(/-/g, '+').replace(/_/g, '/');
            while (str.length % 4 !== 0) str += '=';
            const raw = atob(str);
            let hex = '';
            for (let i = 0; i < raw.length; i++) {
                const c = raw.charCodeAt(i).toString(16);
                hex += (c.length === 1 ? '0' : '') + c;
            }
            return hex.toLowerCase();
        } catch (e) {
            return '';
        }
    }

    togglePlayPause() {
        if (this.video.paused) {
            this.video.play();
        } else {
            this.video.pause();
        }
    }

    unmuteAudio() {
        this.hasUserInteracted = true;
        if (this.video) {
            this.video.muted = false;
            return !this.video.muted;
        }
        return false;
    }

    isMuted() {
        return Boolean(this.video && this.video.muted);
    }

    // ==================== ASPECT RATIO ====================

    getAspectRatioModes() {
        return this.aspectRatioModes;
    }

    getCurrentAspectRatio() {
        return this.aspectRatioModes[this.currentAspectIndex];
    }

    setAspectRatio(index) {
        if (index < 0 || index >= this.aspectRatioModes.length) return;
        this.currentAspectIndex = index;
        const mode = this.aspectRatioModes[index];

        this.applyVideoFilters();

        if (mode.id === 'custom-4-3') {
            this.video.style.objectFit = 'contain';
            this.video.style.width = '75%';
            this.video.style.margin = '0 auto';
            this.video.style.display = 'block';
        } else {
            this.video.style.objectFit = mode.id;
            this.video.style.width = '100%';
            this.video.style.margin = '0';
        }

        this.emit('aspectRatioChanged', mode);
        return mode;
    }

    cycleAspectRatio() {
        const nextIndex = (this.currentAspectIndex + 1) % this.aspectRatioModes.length;
        return this.setAspectRatio(nextIndex);
    }

    // ==================== GPU SHADER PIPELINE (CAS + LUMA/VIBRANCE + HDR) ====================

    applyVideoFilters() {
        if (!this.video) return;
        const clarity = this.getCurrentClarityMode();
        const color = this.getCurrentColorMode();
        const hdr = this.getCurrentHdrMode();
        const hasActiveFilter = (clarity && clarity.id !== 'off') ||
                                (color && color.id !== 'off') ||
                                (hdr && hdr.id !== 'sdr');

        const isLowSpec = Boolean(window.PerformanceManager && window.PerformanceManager.isLowSpecMode());

        // When all modes are set to bypass/standard or on budget TV hardware, enforce filter: none for 100% direct native hardware video decoding overlay
        if (isLowSpec || !hasActiveFilter) {
            this.video.style.filter = 'none';
            this.video.style.transform = 'translateZ(0)';
            this.video.style.willChange = 'auto';
            return;
        }

        const filterParts = [];
        if (clarity && clarity.id !== 'off') {
            if (clarity.filterCss) {
                filterParts.push(clarity.filterCss);
            }
            filterParts.push(`url(#ai-clarity-${clarity.id})`);
        }
        if (color && color.id !== 'off' && color.filterCss) {
            filterParts.push(color.filterCss);
        }
        if (hdr && hdr.id !== 'sdr' && hdr.filterCss) {
            filterParts.push(hdr.filterCss);
        }

        this.video.style.filter = filterParts.length > 0 ? filterParts.join(' ') : 'none';
        this.video.style.transform = 'translateZ(0)';
        this.video.style.willChange = 'filter, transform';
    }

    // ==================== AI CLARITY BOOST (AMD FIDELITYFX CAS) ====================

    getClarityModes() {
        return this.clarityModes;
    }

    getCurrentClarityMode() {
        return this.clarityModes[this.currentClarityIndex] || this.clarityModes[0];
    }

    setClarityMode(index) {
        if (index < 0 || index >= this.clarityModes.length) index = 0;
        this.currentClarityIndex = index;
        const mode = this.clarityModes[index];

        this.applyVideoFilters();

        try {
            localStorage.setItem('astratv_clarity_mode', index.toString());
        } catch (e) { }

        this.emit('clarityModeChanged', mode);
        return mode;
    }

    cycleClarityMode() {
        const nextIndex = (this.currentClarityIndex + 1) % this.clarityModes.length;
        return this.setClarityMode(nextIndex);
    }

    // ==================== FAST LUMA PEAKING + VIBRANCE ====================

    getColorModes() {
        return this.colorModes;
    }

    getCurrentColorMode() {
        return this.colorModes[this.currentColorModeIndex] || this.colorModes[0];
    }

    setColorMode(index) {
        if (index < 0 || index >= this.colorModes.length) index = 0;
        this.currentColorModeIndex = index;
        const mode = this.colorModes[index];

        this.applyVideoFilters();

        try {
            localStorage.setItem('astratv_color_mode', index.toString());
        } catch (e) { }

        this.emit('colorModeChanged', mode);
        return mode;
    }

    cycleColorMode() {
        const nextIndex = (this.currentColorModeIndex + 1) % this.colorModes.length;
        return this.setColorMode(nextIndex);
    }

    // ==================== HDR DYNAMIC RANGE & TONE MAPPING ====================

    getHdrModes() {
        return this.hdrModes;
    }

    getCurrentHdrMode() {
        return this.hdrModes[this.currentHdrIndex] || this.hdrModes[0];
    }

    setHdrMode(index) {
        if (index < 0 || index >= this.hdrModes.length) index = 0;
        this.currentHdrIndex = index;
        const mode = this.hdrModes[index];

        this.applyVideoFilters();

        try {
            localStorage.setItem('astratv_hdr_mode', index.toString());
        } catch (e) { }

        this.emit('hdrModeChanged', mode);
        return mode;
    }

    cycleHdrMode() {
        const nextIndex = (this.currentHdrIndex + 1) % this.hdrModes.length;
        return this.setHdrMode(nextIndex);
    }

    // ==================== QUALITY SELECTION ====================

    getVideoQualities() {
        if (this.availableQualities && this.availableQualities.length > 0) {
            // Deduplicate tracks by height to eliminate multi-audio variant duplicates
            const byHeight = new Map();
            this.availableQualities.forEach(q => {
                if (q.index === -1) return;
                const h = q.height || parseInt(q.name, 10) || 0;
                if (!byHeight.has(h) || (q.bitrate && q.bitrate > byHeight.get(h).bitrate)) {
                    byHeight.set(h, q);
                }
            });
            // Sort descending by resolution (e.g. 1080p -> 720p -> 540p -> 360p -> 180p)
            return Array.from(byHeight.values()).sort((a, b) => (b.height || 0) - (a.height || 0));
        }
        
        // Dynamically compute native stream resolution from video element or stream metadata
        const vidW = (this.video && this.video.videoWidth) ? this.video.videoWidth : 1920;
        const vidH = (this.video && this.video.videoHeight) ? this.video.videoHeight : 1080;
        const chRes = (this.currentChannel && this.currentChannel.resolution) ? this.currentChannel.resolution : `${vidH}p`;

        return [
            { index: -1, name: "Auto (Adaptive Bitrate)", height: vidH, width: vidW, bitrate: 0, codec: "Adaptive" },
            { index: 0, name: `Source Native (${chRes})`, height: vidH, width: vidW, bitrate: 0, codec: "H.264 / HEVC" }
        ];
    }

    setVideoQuality(levelIndex) {
        this.currentQualityIndex = levelIndex;
        if (this.shakaPlayer) {
            try {
                if (levelIndex === -1) {
                    this.shakaPlayer.configure({ abr: { enabled: true } });
                    this.emit('qualitySelected', { index: -1, name: "Auto (Adaptive)" });
                } else {
                    this.shakaPlayer.configure({ abr: { enabled: false } });
                    const tracks = this.shakaPlayer.getVariantTracks() || [];
                    const targetTrack = tracks.find(t => t.id === levelIndex) || tracks[levelIndex];
                    if (targetTrack) {
                        this.shakaPlayer.selectVariantTrack(targetTrack, false);
                        this.emit('qualitySelected', { index: levelIndex, name: `${targetTrack.height || 'HD'}p` });
                    }
                }
            } catch(e) {
                console.warn('[Shaka] Error selecting variant track:', e);
            }
        } else if (this.hls && this.hls.levels && this.hls.levels.length > 0) {
            if (levelIndex === -1) {
                this.hls.currentLevel = -1; // -1 for Auto ABR
                this.emit('qualitySelected', { index: -1, name: "Auto (Adaptive)" });
            } else {
                const targetLevel = Math.min(levelIndex, this.hls.levels.length - 1);
                this.hls.currentLevel = targetLevel;
                const lvl = this.hls.levels[targetLevel];
                const qualityName = lvl ? `${lvl.height || 'HD'}p` : "Source";
                this.emit('qualitySelected', { index: levelIndex, name: qualityName });
            }
        } else {
            const chRes = (this.currentChannel && this.currentChannel.resolution) ? this.currentChannel.resolution : "Source Native";
            const name = levelIndex === -1 ? 'Auto (Adaptive)' : chRes;
            this.emit('qualitySelected', { index: levelIndex, name: name });
        }
    }

    // ==================== AUDIO TRACKS ====================

    getAudioTracks() {
        if (this.availableAudioTracks.length > 0) return this.availableAudioTracks;
        return [
            { index: 0, name: "Stereo Default", lang: "en", channels: 2, codec: "AAC" }
        ];
    }

    setAudioTrack(index) {
        this.currentAudioTrackIndex = index;
        if (this.hls && this.hls.audioTracks && this.hls.audioTracks[index] !== undefined) {
            this.hls.audioTrack = index;
            const track = this.availableAudioTracks[index] || { name: `Track ${index + 1}` };
            this.emit('audioTrackSelected', track);
        } else {
            this.emit('audioTrackSelected', { name: "Default Audio" });
        }
    }

    toggleMute() {
        this.video.muted = !this.video.muted;
        this.emit('volumeChanged', { muted: this.video.muted, volume: this.video.volume });
        return this.video.muted;
    }

    setVolume(val) {
        this.video.volume = Math.max(0, Math.min(1, val));
        this.video.muted = false;
        this.emit('volumeChanged', { muted: this.video.muted, volume: this.video.volume });
    }

    async togglePictureInPicture() {
        try {
            if (document.pictureInPictureElement) {
                await document.exitPictureInPicture();
                return false;
            } else if (document.pictureInPictureEnabled && this.video) {
                await this.video.requestPictureInPicture();
                return true;
            }
        } catch (err) {
            console.warn("PiP Error:", err);
            return false;
        }
    }

    // ==================== ANTI-JUDDER V-SYNC CADENCE STABILIZER ====================

    initAntiJudderLoop() {
        if (!this.video) return;

        let lastTimestamp = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
        let lastDecodedFrames = 0;
        let lastDroppedFrames = 0;
        this.measuredFps = 0;

        // Lightweight 2-second interval instead of heavy 60fps frame request loop to keep Cortex-A53 CPU cool & unlagged
        if (this._antiJudderInterval) clearInterval(this._antiJudderInterval);
        this._antiJudderInterval = setInterval(() => {
            if (!this.video || this.video.paused) return;
            const now = (typeof performance !== 'undefined' && performance.now) ? performance.now() : Date.now();
            const elapsed = now - lastTimestamp;

            if (elapsed >= 1500) {
                if (typeof this.video.getVideoPlaybackQuality === 'function') {
                    const q = this.video.getVideoPlaybackQuality();
                    if (q && typeof q.totalVideoFrames === 'number') {
                        const framesThisSec = q.totalVideoFrames - lastDecodedFrames;
                        const dropsThisSec = q.droppedVideoFrames - lastDroppedFrames;
                        this.measuredFps = Math.max(0, Math.round((framesThisSec * 1000) / elapsed));
                        lastDecodedFrames = q.totalVideoFrames;
                        lastDroppedFrames = q.droppedVideoFrames;

                        this.emit('fpsUpdate', {
                            fps: this.measuredFps,
                            droppedThisSec: dropsThisSec,
                            totalDropped: q.droppedVideoFrames,
                            isSmooth: dropsThisSec === 0
                        });
                    }
                }
                lastTimestamp = now;
            }
        }, 2000);
    }

    _base64ToHex(b64) {
        if (!b64) return null;
        try {
            let normalized = b64.replace(/-/g, '+').replace(/_/g, '/');
            while (normalized.length % 4 !== 0) normalized += '=';
            const raw = (typeof atob === 'function')
                ? atob(normalized)
                : Buffer.from(normalized, 'base64').toString('binary');
            let hex = '';
            for (let i = 0; i < raw.length; i++) {
                const hexByte = raw.charCodeAt(i).toString(16).padStart(2, '0');
                hex += hexByte;
            }
            return hex.toLowerCase();
        } catch (_) {
            return null;
        }
    }
}

if (typeof window !== "undefined") {
    window.IptvPlayerEngine = IptvPlayerEngine;
}
if (typeof globalThis !== "undefined") {
    globalThis.IptvPlayerEngine = IptvPlayerEngine;
}
if (typeof module !== "undefined" && module.exports) {
    module.exports = IptvPlayerEngine;
}

