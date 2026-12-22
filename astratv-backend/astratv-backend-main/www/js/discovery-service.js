/**
 * AstraTV - Zero-Config Wi-Fi Auto-Discovery Service
 * Automatically detects the AstraTV PC Backend on the local Wi-Fi network
 * Eliminates the need to manually type IP addresses on Android TV remotes!
 */

class AstraDiscoveryService {
    constructor() {
        this.isScanning = false;
        this.foundServerUrl = null;
    }

    /**
     * Extracts the local IP subnet prefix using WebRTC ICE candidate probing
     * Supported natively by Android TV WebViews, Chromium, and Chrome
     */
    async getLocalSubnetPrefix() {
        return new Promise((resolve) => {
            try {
                const RTCPC = window.RTCPeerConnection || window.webkitRTCPeerConnection || window.mozRTCPeerConnection;
                if (!RTCPC) return resolve(null);
                const pc = new RTCPC({ iceServers: [] });
                pc.createDataChannel('discovery');
                pc.createOffer().then(o => pc.setLocalDescription(o)).catch(() => resolve(null));
                let resolved = false;
                pc.onicecandidate = (e) => {
                    if (!e || !e.candidate || !e.candidate.candidate) return;
                    const ipMatch = e.candidate.candidate.match(/(?:[0-9]{1,3}\.){3}[0-9]{1,3}/);
                    if (ipMatch && ipMatch[0] && !ipMatch[0].startsWith('127.')) {
                        const parts = ipMatch[0].split('.');
                        if (parts.length === 4) {
                            resolved = true;
                            const prefix = `${parts[0]}.${parts[1]}.${parts[2]}`;
                            try { pc.close(); } catch(err) {}
                            resolve(prefix);
                        }
                    }
                };
                setTimeout(() => { 
                    if (!resolved) {
                        try { pc.close(); } catch(err) {}
                        resolve(null);
                    }
                }, 1000);
            } catch (err) {
                resolve(null);
            }
        });
    }

    /**
     * Probes a specific IP/URL to check if an AstraTV backend is running on it
     */
    async probeUrl(targetBaseUrl, timeoutMs = 800) {
        const cleanUrl = targetBaseUrl.replace(/\/+$/, '');
        try {
            const controller = typeof AbortController !== 'undefined' ? new AbortController() : null;
            const timer = controller ? setTimeout(() => controller.abort(), timeoutMs) : null;
            const res = await fetch(`${cleanUrl}/api/discovery`, controller ? { signal: controller.signal } : {});
            if (timer) clearTimeout(timer);
            if (res.ok) {
                const data = await res.json();
                if (data && (data.service === 'AstraTV' || data.port === 3000)) {
                    return { success: true, url: cleanUrl, data };
                }
            }
        } catch (e) { }
        return { success: false };
    }

    /**
     * Scans local Wi-Fi for AstraTV backend in fast parallel batches
     */
    async autoDiscover(onProgress = null) {
        if (this.isScanning) return this.foundServerUrl;
        this.isScanning = true;

        try {
            // 1. Check if a saved server is already working
            const saved = (typeof localStorage !== 'undefined') ? localStorage.getItem('astratv_api_server') : null;
            if (saved) {
                if (onProgress) onProgress(`Checking saved server (${saved})...`);
                const check = await this.probeUrl(saved, 1000);
                if (check.success) {
                    this.isScanning = false;
                    this.foundServerUrl = saved;
                    return saved;
                }
            }

            // 2. Try mDNS standard hostnames and local loopbacks
            const standardCandidates = ['http://astratv.local:3000', 'http://127.0.0.1:3000', 'http://localhost:3000'];
            for (const candidate of standardCandidates) {
                if (onProgress) onProgress(`Probing ${candidate}...`);
                const check = await this.probeUrl(candidate, 600);
                if (check.success) {
                    this.saveAndNotify(candidate, check.data);
                    this.isScanning = false;
                    return candidate;
                }
            }

            // 3. Detect local Wi-Fi subnet
            if (onProgress) onProgress('Detecting Wi-Fi subnet...');
            const detectedPrefix = await this.getLocalSubnetPrefix();

            const subnets = [];
            if (detectedPrefix) subnets.push(detectedPrefix);
            // Common Indian home router subnets (JioFiber, Airtel, TP-Link, Tenda)
            ['192.168.1', '192.168.29', '192.168.0', '192.168.31'].forEach(s => {
                if (!subnets.includes(s)) subnets.push(s);
            });

            // 4. Fast Parallel Subnet Probe (Batches of 25 parallel requests with 650ms timeout)
            for (const subnet of subnets) {
                if (onProgress) onProgress(`Scanning ${subnet}.1–254 on port 3000...`);
                const BATCH_SIZE = 25;
                for (let i = 1; i <= 254; i += BATCH_SIZE) {
                    const batchIps = [];
                    for (let j = i; j < i + BATCH_SIZE && j <= 254; j++) {
                        batchIps.push(`http://${subnet}.${j}:3000`);
                    }

                    const results = await Promise.all(batchIps.map(targetUrl => this.probeUrl(targetUrl, 650)));
                    const matched = results.find(r => r && r.success);
                    if (matched) {
                        if (onProgress) onProgress(`Found AstraTV at ${matched.url}!`);
                        this.saveAndNotify(matched.url, matched.data);
                        this.isScanning = false;
                        return matched.url;
                    }
                }
            }

            if (onProgress) onProgress('Auto-detection complete. Server not found on Wi-Fi.');
            return null;
        } finally {
            this.isScanning = false;
        }
    }

    saveAndNotify(url, meta = null) {
        this.foundServerUrl = url;
        if (typeof localStorage !== 'undefined') {
            localStorage.setItem('astratv_api_server', url);
        }
        console.log(`[Discovery] Automatically connected to AstraTV PC Server at: ${url}`, meta);
    }
}

// Global Singleton
if (typeof window !== 'undefined') {
    window.AstraDiscoveryService = AstraDiscoveryService;
    window.astraDiscovery = new AstraDiscoveryService();
}
