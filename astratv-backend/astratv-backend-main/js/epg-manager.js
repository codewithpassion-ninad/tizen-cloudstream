/**
 * EPG Manager - Handles 2D TV Guide timeline, program blocks, and synchronization
 */

class EpgManager {
    constructor(channels, epgData) {
        this.channels = channels;
        this.epgData = epgData;
        this.pixelsPerMinute = 6; // 30 minutes = 180px
        this.windowStartTime = null;
        this.selectedChannelIndex = 0;
        this.selectedProgramIndex = 0;
        
        // Low-budget TV Optimization: 4h timeline on 1GB RAM saves 75% DOM nodes
        const isLowSpec = Boolean(window.PerformanceManager && window.PerformanceManager.isLowSpecMode());
        this.timelineHours = isLowSpec ? 4 : 12;

        this.initTimeWindow();

        if (window.PerformanceManager) {
            window.PerformanceManager.on('modeChanged', () => {
                const low = window.PerformanceManager.isLowSpecMode();
                this.timelineHours = low ? 4 : 12;
                this.initTimeWindow();
            });
        }
    }

    initTimeWindow() {
        const now = new Date();
        const isLowSpec = Boolean(window.PerformanceManager && window.PerformanceManager.isLowSpecMode());
        // In low-spec mode, start only 30m in past to keep DOM lean
        const pastOffsetHours = isLowSpec ? 0.5 : 2;
        const pastMs = pastOffsetHours * 60 * 60 * 1000;
        const pastTime = new Date(now.getTime() - pastMs);
        const minutes = pastTime.getMinutes() >= 30 ? 30 : 0;
        this.windowStartTime = new Date(pastTime.getFullYear(), pastTime.getMonth(), pastTime.getDate(), pastTime.getHours(), minutes, 0);
    }

    renderTimelineHeader(containerElement) {
        containerElement.innerHTML = '';
        const totalMinutes = this.timelineHours * 60;
        const totalWidth = totalMinutes * this.pixelsPerMinute;
        containerElement.style.width = `${totalWidth}px`;

        const frag = document.createDocumentFragment();
        let cursor = new Date(this.windowStartTime.getTime());
        const slotCount = (this.timelineHours * 60) / 30;

        for (let i = 0; i < slotCount; i++) {
            const timeSlot = document.createElement('div');
            timeSlot.className = 'epg-time-slot';
            timeSlot.style.width = `${30 * this.pixelsPerMinute}px`;

            const hours = cursor.getHours().toString().padStart(2, '0');
            const mins = cursor.getMinutes().toString().padStart(2, '0');
            timeSlot.textContent = `${hours}:${mins}`;

            frag.appendChild(timeSlot);
            cursor = new Date(cursor.getTime() + 30 * 60 * 1000);
        }
        containerElement.appendChild(frag);
    }

    renderGrid(channelsContainer, programsContainer) {
        channelsContainer.innerHTML = '';
        programsContainer.innerHTML = '';

        const totalWidth = this.timelineHours * 60 * this.pixelsPerMinute;
        programsContainer.style.width = `${totalWidth}px`;

        const chFrag = document.createDocumentFragment();
        const progFrag = document.createDocumentFragment();
        const now = new Date();

        this.channels.forEach((channel, chIndex) => {
            // 1. Channel item on Y-axis
            const chElem = document.createElement('div');
            chElem.className = `epg-ch-row ${chIndex === this.selectedChannelIndex ? 'active' : ''}`;
            chElem.dataset.channelIndex = chIndex;
            const favIcon = (window.AppIcons && channel.isFavorite) ? window.AppIcons.get('star', 'ui-icon-xs') : (channel.isFavorite ? '★' : '');
            chElem.innerHTML = `
                <span class="ch-num">${(channel.number || chIndex + 1).toString().padStart(2, '0')}</span>
                <img class="epg-ch-logo" src="${channel.logo}" alt="" loading="lazy" decoding="async" onerror="this.style.display='none'">
                <div class="epg-ch-meta">
                    <div class="epg-ch-name-cell">${channel.name}</div>
                    <div class="epg-ch-res">${channel.resolution || '1080p FHD'}</div>
                </div>
                ${favIcon ? `<span class="ch-fav-icon" style="color:#fbbf24;margin-left:auto;display:flex;align-items:center;">${favIcon}</span>` : ''}
            `;
            chFrag.appendChild(chElem);

            // 2. Program row on X-axis
            const rowElem = document.createElement('div');
            rowElem.className = 'epg-row';
            rowElem.dataset.channelId = channel.id;

            const programs = this.epgData[channel.id] || [];

            programs.forEach((prog, progIndex) => {
                // Calculate position relative to timeline window start
                const startDiffMinutes = (prog.startTime.getTime() - this.windowStartTime.getTime()) / (60 * 1000);
                const leftPx = startDiffMinutes * this.pixelsPerMinute;
                const widthPx = prog.durationMinutes * this.pixelsPerMinute;

                // Only render if in or near visible range
                if (leftPx + widthPx > 0 && leftPx < totalWidth) {
                    const isLive = prog.startTime <= now && prog.endTime > now;
                    const progElem = document.createElement('div');
                    progElem.className = `epg-program-cell ${isLive ? 'is-live' : ''}`;
                    progElem.style.left = `${Math.max(0, leftPx)}px`;
                    progElem.style.width = `${Math.max(30, widthPx - 4)}px`; // 4px margin
                    progElem.dataset.channelIndex = chIndex;
                    progElem.dataset.programIndex = progIndex;
                    progElem.tabIndex = 0;

                    let liveProgressBar = '';
                    if (isLive) {
                        const totalDuration = prog.endTime.getTime() - prog.startTime.getTime();
                        const elapsed = now.getTime() - prog.startTime.getTime();
                        const percent = Math.min(100, Math.max(0, (elapsed / totalDuration) * 100));
                        liveProgressBar = `<div class="live-progress-fill" style="position:absolute;bottom:0;left:0;height:3px;background:var(--brand-live);width:${percent}%;"></div>`;
                    }

                    const startStr = prog.startTime.toTimeString().substring(0, 5);
                    const endStr = prog.endTime.toTimeString().substring(0, 5);

                    progElem.innerHTML = `
                        <div class="epg-prog-title-cell">${prog.title}</div>
                        <div class="epg-prog-time-cell">
                            <span>${startStr} - ${endStr}</span>
                            ${isLive ? '<span class="epg-live-badge">LIVE</span>' : ''}
                        </div>
                        ${liveProgressBar}
                    `;

                    rowElem.appendChild(progElem);
                }
            });

            progFrag.appendChild(rowElem);
        });

        channelsContainer.appendChild(chFrag);
        programsContainer.appendChild(progFrag);

        this.updateTimeMarker();
    }

    updateTimeMarker() {
        const marker = document.getElementById('epg-current-time-marker');
        if (!marker) return;

        const now = new Date();
        const diffMinutes = (now.getTime() - this.windowStartTime.getTime()) / (60 * 1000);
        const leftPx = diffMinutes * this.pixelsPerMinute;

        if (leftPx >= 0) {
            marker.style.left = `${leftPx}px`;
            marker.style.display = 'block';
        } else {
            marker.style.display = 'none';
        }
    }

    getCurrentAndNextProgram(channelId) {
        const programs = this.epgData[channelId] || [];
        const now = new Date();

        let current = null;
        let next = null;

        for (let i = 0; i < programs.length; i++) {
            const p = programs[i];
            if (p.startTime <= now && p.endTime > now) {
                current = p;
                next = programs[i + 1] || null;
                break;
            } else if (p.startTime > now && !next) {
                next = p;
                break;
            }
        }

        // Fallback mock if outside window
        if (!current) {
            current = {
                title: "Live Transmission",
                startTime: new Date(now.getTime() - 15 * 60 * 1000),
                endTime: new Date(now.getTime() + 45 * 60 * 1000),
                description: "Live broadcast program currently streaming.",
                durationMinutes: 60
            };
        }
        if (!next) {
            next = {
                title: "Upcoming Feature",
                startTime: new Date(now.getTime() + 45 * 60 * 1000),
                endTime: new Date(now.getTime() + 105 * 60 * 1000),
                description: "Scheduled programming continuation."
            };
        }

        return { current, next };
    }

    formatTime(date) {
        return date.toTimeString().substring(0, 5);
    }
}

if (typeof window !== "undefined") {
    window.EpgManager = EpgManager;
}
if (typeof globalThis !== "undefined") {
    globalThis.EpgManager = EpgManager;
}
if (typeof module !== "undefined" && module.exports) {
    module.exports = EpgManager;
}

