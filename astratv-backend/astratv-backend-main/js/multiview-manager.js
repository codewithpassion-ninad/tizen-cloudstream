/**
 * Multi-View Manager - Handles 2x2, 1x3, and 50/50 Multi-Screen Playback
 * Inspired by TiviMate's multi-stream matrix with dynamic audio routing.
 */

class MultiViewManager {
    constructor(containerElement, channels) {
        this.container = containerElement;
        this.channels = channels;
        this.mode = 'single'; // 'single', 'dual', 'triple', 'quad'
        this.slots = [];
        this.focusedSlotIndex = 0;
        this.hlsInstances = [];
    }

    setMode(mode) {
        this.mode = mode;
        this.renderLayout();
    }

    renderLayout() {
        this.destroyExtraPlayers();
        this.container.innerHTML = '';
        this.container.className = `video-surface-container layout-${this.mode}`;

        let slotCount = 1;
        if (this.mode === 'dual') slotCount = 2;
        if (this.mode === 'triple') slotCount = 3;
        if (this.mode === 'quad') slotCount = 4;

        this.slots = [];

        for (let i = 0; i < slotCount; i++) {
            const slotElem = document.createElement('div');
            slotElem.className = `multiview-slot ${i === this.focusedSlotIndex ? 'focused' : ''}`;
            slotElem.dataset.slotIndex = i;
            slotElem.tabIndex = 0;

            const videoElem = document.createElement('video');
            videoElem.className = 'multiview-video';
            videoElem.autoplay = true;
            videoElem.playsInline = true;
            videoElem.muted = (i !== this.focusedSlotIndex);

            const overlayElem = document.createElement('div');
            overlayElem.className = 'slot-overlay';
            const channel = (this.channels && this.channels.length > 0) ? this.channels[i % this.channels.length] : null;
            overlayElem.innerHTML = `
                <div class="slot-badge">Screen ${i + 1}</div>
                <div class="slot-ch-title">${channel ? channel.name : 'AstraTV'}</div>
            `;

            slotElem.appendChild(videoElem);
            slotElem.appendChild(overlayElem);
            this.container.appendChild(slotElem);

            this.slots.push({
                element: slotElem,
                video: videoElem,
                channel: channel,
                overlay: overlayElem
            });

            if (channel) {
                this.playStreamInSlot(i, channel);
            }

            slotElem.addEventListener('click', () => {
                this.focusSlot(i);
            });
        }
    }

    playStreamInSlot(slotIndex, channel) {
        const slot = this.slots[slotIndex];
        if (!slot || !channel || !channel.streamUrl) return;

        slot.channel = channel;
        const titleEl = slot.overlay.querySelector('.slot-ch-title');
        if (titleEl) titleEl.textContent = channel.name;

        const isHls = channel.streamUrl.includes('.m3u8') || channel.streamUrl.includes('live.isml');

        if (isHls && window.Hls && Hls.isSupported()) {
            const hls = new Hls({
                maxBufferLength: 6,
                maxMaxBufferLength: 10,
                enableWorker: true
            });
            hls.loadSource(channel.streamUrl);
            hls.attachMedia(slot.video);
            hls.on(Hls.Events.MANIFEST_PARSED, () => {
                slot.video.play().catch(() => {
                    slot.video.muted = true;
                    slot.video.play();
                });
            });
            this.hlsInstances.push(hls);
        } else {
            slot.video.src = channel.streamUrl;
            slot.video.play().catch(() => {});
        }
    }

    focusSlot(slotIndex) {
        this.focusedSlotIndex = slotIndex;
        this.slots.forEach((slot, idx) => {
            if (idx === slotIndex) {
                slot.element.classList.add('focused');
                slot.video.muted = false; // Audio routing to active screen
            } else {
                slot.element.classList.remove('focused');
                slot.video.muted = true;
            }
        });
    }

    changeChannelOnFocusedSlot(channel) {
        if (this.slots[this.focusedSlotIndex]) {
            this.playStreamInSlot(this.focusedSlotIndex, channel);
        }
    }

    destroyExtraPlayers() {
        this.hlsInstances.forEach(h => {
            try { h.destroy(); } catch (e) {}
        });
        this.hlsInstances = [];
    }
}

if (typeof window !== "undefined") {
    window.MultiViewManager = MultiViewManager;
}
if (typeof globalThis !== "undefined") {
    globalThis.MultiViewManager = MultiViewManager;
}
if (typeof module !== "undefined" && module.exports) {
    module.exports = MultiViewManager;
}

