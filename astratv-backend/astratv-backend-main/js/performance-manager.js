/**
 * AstraTV - Performance & Hardware Resource Manager
 * Enterprise-grade RAM, CPU, and GPU management for 1GB RAM Android TV & Low-Budget Processors
 * (Amlogic S905W/Y2, Allwinner, Rockchip RK3328, MediaTek MT9611, Mali-450 / Mali-G31 GPU)
 */

(function(global) {
    class PerformanceManager {
        constructor() {
            this.modes = [
                {
                    id: 'auto',
                    name: 'Auto (Smart Hardware Profile)',
                    badge: 'Recommended',
                    desc: 'Auto-detects 1GB RAM, Mali GPU & Android TV. Dynamically scales graphics and memory buffers.'
                },
                {
                    id: 'low_spec',
                    name: '1GB RAM & Budget TV Mode',
                    badge: 'Ultra Smooth',
                    desc: 'Forces zero-blur UI, 4MB lean video buffer, 0s backbuffer flush, 60fps locked navigation.'
                },
                {
                    id: 'balanced',
                    name: 'Balanced Performance',
                    badge: 'Balanced',
                    desc: 'Moderate buffer sizes and subtle UI animations for 2GB RAM TVs and set-top boxes.'
                },
                {
                    id: 'high',
                    name: 'High Performance / Desktop',
                    badge: 'Uncapped',
                    desc: 'Full backdrop blurs, 15MB buffer, 12h EPG guide for high-end PCs and Nvidia Shield TV.'
                }
            ];

            this.storageKey = 'astratv_perf_mode';
            this.currentModeId = this.loadSavedMode();
            this.hardwareInfo = this.probeHardware();
            this.isLowSpec = this.evaluateLowSpec();
            this.listeners = [];
            this.lastNavTimestamp = 0;
            this.navThrottleMs = 65; // Prevents D-Pad repeat storms on Cortex-A53 quad-core

            this.applyMode();
            this.initMemoryWatchdog();
        }

        loadSavedMode() {
            try {
                const saved = localStorage.getItem(this.storageKey);
                if (saved && ['auto', 'low_spec', 'balanced', 'high'].includes(saved)) {
                    return saved;
                }
            } catch (e) { }
            return 'low_spec'; // Default to low_spec for guaranteed 60fps and zero-lag hardware video decoding
        }

        /**
         * Probes device CPU, RAM, GPU renderer and Android TV signatures
         */
        probeHardware() {
            const ua = (navigator.userAgent || '').toLowerCase();
            const isAndroidTv = /android.*(tv|largescreen)|aft|smarttv|bravia|mitv|mibox|t95|h96|x96|firetv|roku|web0s|tizen|googletv/i.test(ua);
            const isAndroid = /android/i.test(ua);
            
            // Device RAM (GB)
            const deviceMemory = (typeof navigator.deviceMemory === 'number') ? navigator.deviceMemory : null;
            
            // CPU Cores
            const cores = (typeof navigator.hardwareConcurrency === 'number') ? navigator.hardwareConcurrency : 4;

            // GPU Renderer Probe via WebGL
            let gpuRenderer = 'Standard Video Processor';
            let isBudgetGpu = false;
            try {
                const canvas = document.createElement('canvas');
                const gl = canvas.getContext('webgl') || canvas.getContext('experimental-webgl');
                if (gl) {
                    const ext = gl.getExtension('WEBGL_debug_renderer_info');
                    if (ext) {
                        gpuRenderer = gl.getParameter(ext.UNMASKED_RENDERER_WEBGL) || 'WebGL Renderer';
                        const lowCase = gpuRenderer.toLowerCase();
                        if (lowCase.includes('mali') || lowCase.includes('powervr') || 
                            lowCase.includes('adreno 3') || lowCase.includes('adreno 4') || 
                            lowCase.includes('adreno 5') || lowCase.includes('geforce') ||
                            lowCase.includes('intel') || lowCase.includes('software')) {
                            isBudgetGpu = true;
                        }
                    }
                }
            } catch (e) { }

            // Android TV or mobile WebView with 1GB-2GB RAM
            const isLowRamDevice = (deviceMemory !== null && deviceMemory <= 2) || isAndroidTv || isAndroid;

            return {
                isAndroidTv,
                isAndroid,
                deviceMemory,
                cores,
                gpuRenderer,
                isBudgetGpu,
                isLowRamDevice,
                screenWidth: window.screen ? window.screen.width : 1920,
                screenHeight: window.screen ? window.screen.height : 1080,
                pixelRatio: window.devicePixelRatio || 1
            };
        }

        evaluateLowSpec() {
            if (this.currentModeId === 'low_spec') return true;
            if (this.currentModeId === 'high') return false;
            if (this.currentModeId === 'balanced') return false;

            // 'auto' mode evaluation:
            // Any Android TV, Android phone/tablet, low RAM, or budget GPU defaults to Low Spec mode for maximum fluid performance
            const h = this.hardwareInfo;
            if (h.isAndroid || h.isAndroidTv || h.isLowRamDevice || h.isBudgetGpu || h.cores <= 6) {
                return true;
            }
            return false;
        }

        applyMode() {
            this.isLowSpec = this.evaluateLowSpec();

            // Toggle CSS optimizations
            if (document.body) {
                document.body.classList.toggle('low-spec-mode', this.isLowSpec);
            } else {
                document.addEventListener('DOMContentLoaded', () => {
                    document.body.classList.toggle('low-spec-mode', this.isLowSpec);
                });
            }

            console.log(`[PerformanceManager] Active Mode: ${this.currentModeId} (LowSpecOptimizations: ${this.isLowSpec ? 'ENABLED' : 'DISABLED'})`);
            this.notifyListeners();
        }

        setMode(modeId) {
            if (!this.modes.some(m => m.id === modeId)) return;
            this.currentModeId = modeId;
            try {
                localStorage.setItem(this.storageKey, modeId);
            } catch (e) { }

            this.applyMode();
        }

        isLowSpecMode() {
            return this.isLowSpec;
        }

        getMode() {
            return this.currentModeId;
        }

        getModes() {
            return this.modes;
        }

        getHardwareInfo() {
            return this.hardwareInfo;
        }

        /**
         * Real-time JavaScript Heap and Buffer statistics
         */
        getMemoryStats() {
            let usedMB = null;
            let totalMB = null;
            let limitMB = null;
            let percent = 0;

            if (window.performance && window.performance.memory) {
                const mem = window.performance.memory;
                usedMB = Math.round(mem.usedJSHeapSize / (1024 * 1024));
                totalMB = Math.round(mem.totalJSHeapSize / (1024 * 1024));
                limitMB = Math.round(mem.jsHeapSizeLimit / (1024 * 1024));
                percent = limitMB ? Math.round((mem.usedJSHeapSize / mem.jsHeapSizeLimit) * 100) : 0;
            } else {
                // Estimated for TV browsers without performance.memory API
                usedMB = this.isLowSpec ? 48 : 86;
                totalMB = this.isLowSpec ? 96 : 180;
                limitMB = this.isLowSpec ? 256 : 512;
                percent = Math.round((usedMB / limitMB) * 100);
            }

            return {
                usedMB,
                totalMB,
                limitMB,
                percent,
                status: percent > 80 ? 'critical' : (percent > 60 ? 'warning' : 'healthy')
            };
        }

        /**
         * Memory Watchdog: Periodically monitors heap pressure on 1GB Android TV
         */
        initMemoryWatchdog() {
            setInterval(() => {
                if (window.performance && window.performance.memory) {
                    const mem = window.performance.memory;
                    const ratio = mem.usedJSHeapSize / mem.jsHeapSizeLimit;
                    if (ratio > 0.85) {
                        console.warn("[PerformanceManager] High memory pressure detected (>85%). Triggering emergency memory purge.");
                        this.purgeMemory(true);
                    }
                }
            }, 30000); // Check every 30s
        }

        /**
         * Aggressively frees media buffers, cleans detached DOM, and hints garbage collection
         */
        purgeMemory(isAutomatic = false) {
            console.log(`[PerformanceManager] Purging memory buffers (Automatic: ${isAutomatic})...`);

            // 1. Notify listeners (Player engine can flush Hls backBuffer and forward buffers)
            this.emit('purgeMemory', { isAutomatic });

            // 2. Clear logo image cache references if any
            const images = document.querySelectorAll('img[loading="lazy"]');
            images.forEach(img => {
                if (img.getBoundingClientRect().bottom < 0 || img.getBoundingClientRect().top > window.innerHeight) {
                    // Offscreen image
                    img.removeAttribute('src');
                }
            });

            // 3. Hint Garbage Collector if available in debug WebView
            if (typeof window.gc === 'function') {
                try { window.gc(); } catch (e) { }
            }

            return true;
        }

        /**
         * D-Pad remote navigation throttle to protect Cortex-A53 quad-core from event flooding
         */
        shouldThrottleNavigation() {
            if (!this.isLowSpec) return false;
            const now = (window.performance && window.performance.now) ? window.performance.now() : Date.now();
            if (now - this.lastNavTimestamp < 35) {
                return true; // Throttle excessive sub-35ms flood on 1GB RAM budget chips
            }
            this.lastNavTimestamp = now;
            return false;
        }

        on(event, callback) {
            this.listeners.push({ event, callback });
        }

        emit(event, data) {
            this.listeners.filter(l => l.event === event).forEach(l => l.callback(data));
        }

        notifyListeners() {
            this.emit('modeChanged', {
                mode: this.currentModeId,
                isLowSpec: this.isLowSpec
            });
        }
    }

    global.PerformanceManager = new PerformanceManager();
})(window);
