/**
 * D-Pad & TV Remote Controller
 * Manages 10-foot spatial navigation, state machine, and TV keybindings
 * Full physical Android TV Remote navigation for EVERY single section
 */

class DpadController {
    constructor(app) {
        this.app = app;
        this.currentContext = 'FULLSCREEN_VIDEO'; // 'FULLSCREEN_VIDEO', 'CHANNEL_LIST', 'QUICK_MENU', 'EPG_GRID', 'MODAL'
        this.osdTimer = null;
        this.channelNumberBuffer = '';
        this.channelNumberTimer = null;

        // Drawer 6-zone matrix navigation state
        this.drawerZone = 'CHANNELS'; // 'PROVIDERS', 'BANNER', 'SEARCH', 'KEYBOARD', 'CHIPS', 'CATEGORIES', 'CHANNELS'
        this.providerFocusIndex = 0;
        this.searchFocusIndex = 0; // 0: search input, 1: voice search, 2: toggle kb
        this.kbRow = 0;
        this.kbCol = 0;
        this.chipFocusIndex = 0;
        this.categoryFocusIndex = 0;

        // Modal navigation
        this.modalFocusIndex = 0;

        // Dedicated Direct Bridge for Android TV Remote (bypasses synthetic KeyboardEvent)
        window.handleTvRemoteKey = (action) => {
            this.handleRemoteAction(action);
        };

        this.initKeyListeners();
    }

    handleRemoteAction(action) {
        if (!action) return;
        if (this.app && this.app.player && typeof this.app.player.unmuteAudio === 'function') {
            this.app.player.unmuteAudio();
        }

        switch (action) {
            case 'UP':
                this.onUp();
                break;
            case 'DOWN':
                this.onDown();
                break;
            case 'LEFT':
                this.onLeft();
                break;
            case 'RIGHT':
                this.onRight();
                break;
            case 'SELECT':
            case 'OK':
            case 'ENTER':
                this.onSelect();
                break;
            case 'BACK':
                this.onBack();
                break;
            case 'MENU':
                this.onMenu();
                break;
            case 'GUIDE':
                this.onGuide();
                break;
            case 'CHANNEL_UP':
                this.app.previousChannel();
                this.app.showOsdBanner();
                break;
            case 'CHANNEL_DOWN':
                this.app.nextChannel();
                this.app.showOsdBanner();
                break;
            case 'INFO':
                this.app.showOsdBanner();
                break;
            case 'PLAY_PAUSE':
                if (this.app && this.app.player) this.app.player.togglePlayPause();
                break;
            case 'FAVORITE':
                if (this.app && typeof this.app.toggleFavorite === 'function') this.app.toggleFavorite();
                break;
            case 'QUALITY':
                if (this.app && typeof this.app.openQualityModal === 'function') this.app.openQualityModal();
                break;
            case 'ASPECT':
                if (this.app && typeof this.app.openAspectModal === 'function') this.app.openAspectModal();
                break;
            case 'AUDIO':
                if (this.app && typeof this.app.openAudioModal === 'function') this.app.openAudioModal();
                break;
            case 'SEARCH':
                if (this.app) {
                    this.app.openChannelListDrawer();
                    this.setDrawerZone('SEARCH');
                }
                break;
            case 'BACKSPACE':
                const activeInp = document.activeElement;
                if (activeInp && (activeInp.tagName === 'INPUT' || activeInp.tagName === 'TEXTAREA')) {
                    activeInp.value = activeInp.value.slice(0, -1);
                    activeInp.dispatchEvent(new Event('input', { bubbles: true }));
                    return;
                }
                break;
            default:
                if (/^[0-9]$/.test(action)) {
                    this.handleNumberInput(action);
                }
                break;
        }
    }

    setContext(newContext) {
        this.currentContext = newContext;
        console.log(`[D-Pad Nav] Context changed to: ${newContext}`);
        if (newContext === 'MODAL') {
            setTimeout(() => this.initModalFocus(), 60);
        } else if (newContext === 'CHANNEL_LIST') {
            this.drawerZone = 'CHANNELS';
        }
    }

    initKeyListeners() {
        window.addEventListener('keydown', (e) => this.handleKeyDown(e));
    }

    handleKeyDown(e) {
        // Ensure audio is unmuted on any remote key interaction
        if (this.app && this.app.player && typeof this.app.player.unmuteAudio === 'function') {
            this.app.player.unmuteAudio();
        }

        const key = e.key;

        // Allow natural typing in search and form inputs with zero D-Pad focus traps
        if (document.activeElement && (document.activeElement.tagName === 'INPUT' || document.activeElement.tagName === 'TEXTAREA')) {
            if (key === 'Escape' || (key === 'Backspace' && document.activeElement.value === '')) {
                document.activeElement.blur();
                this.onBack();
                e.preventDefault();
                return;
            } else if (key === 'ArrowDown' || key === 'ArrowUp') {
                document.activeElement.blur();
                if (this.currentContext === 'CHANNEL_LIST') {
                    if (key === 'ArrowDown') {
                        this.setDrawerZone('CATEGORIES');
                    } else if (key === 'ArrowUp') {
                        if (this.getVisibleBanner()) {
                            this.setDrawerZone('BANNER');
                        } else {
                            this.setDrawerZone('PROVIDERS');
                        }
                    }
                    e.preventDefault();
                    return;
                } else if (this.currentContext === 'MODAL') {
                    if (key === 'ArrowDown') this.moveModalFocus('DOWN');
                    else this.moveModalFocus('UP');
                    e.preventDefault();
                    return;
                }
            } else if (key === 'ArrowRight' && this.currentContext === 'CHANNEL_LIST') {
                const inp = document.activeElement;
                if (inp.selectionEnd === inp.value.length) {
                    inp.blur();
                    this.searchFocusIndex = 1;
                    this.setDrawerZone('SEARCH');
                    e.preventDefault();
                    return;
                }
            } else if (key === 'Enter') {
                if (this.currentContext === 'CHANNEL_LIST') {
                    document.activeElement.blur();
                    this.setDrawerZone('CHANNELS');
                    e.preventDefault();
                    return;
                }
            }
            return;
        }

        // Number keys for direct channel zapping
        if (/^[0-9]$/.test(key) && this.currentContext !== 'MODAL') {
            e.preventDefault();
            this.handleNumberInput(key);
            return;
        }

        // Low-budget TV CPU Throttle: Drop repeat key floods to keep navigation 60fps
        if (window.PerformanceManager && window.PerformanceManager.shouldThrottleNavigation()) {
            if (['ArrowUp', 'ArrowDown', 'ArrowLeft', 'ArrowRight'].includes(key)) {
                e.preventDefault();
                return;
            }
        }

        switch (key) {
            case 'ArrowUp':
                e.preventDefault();
                this.onUp();
                break;
            case 'ArrowDown':
                e.preventDefault();
                this.onDown();
                break;
            case 'ArrowLeft':
                e.preventDefault();
                this.onLeft();
                break;
            case 'ArrowRight':
                e.preventDefault();
                this.onRight();
                break;
            case 'Enter':
            case 'Select':
                e.preventDefault();
                this.onSelect();
                break;
            case 'Escape':
            case 'Backspace':
                e.preventDefault();
                this.onBack();
                break;
            case 'm':
            case 'M':
            case 'ContextMenu':
                e.preventDefault();
                this.onMenu();
                break;
            case 'g':
            case 'G':
            case 'Guide':
                e.preventDefault();
                this.onGuide();
                break;
            case 'c':
            case 'C':
                e.preventDefault();
                this.app.openClarityModal();
                break;
            case 'v':
            case 'V':
                e.preventDefault();
                this.app.openColorModal();
                break;
            case 'h':
            case 'H':
                e.preventDefault();
                this.app.openHdrModal();
                break;
            case 'q':
            case 'Q':
                e.preventDefault();
                this.app.openQualityModal();
                break;
            case 'r':
            case 'R':
                e.preventDefault();
                this.app.openAspectModal();
                break;
            case 'a':
            case 'A':
                e.preventDefault();
                this.app.openAudioModal();
                break;
            case 'p':
            case 'P':
                e.preventDefault();
                if (this.app.openPerformanceModal) this.app.openPerformanceModal();
                break;
            case ' ':
            case 'MediaPlayPause':
                e.preventDefault();
                this.app.player.togglePlayPause();
                break;
            case 'PageUp':
            case 'ChannelUp':
                e.preventDefault();
                this.app.previousChannel();
                this.app.showOsdBanner();
                break;
            case 'PageDown':
            case 'ChannelDown':
                e.preventDefault();
                this.app.nextChannel();
                this.app.showOsdBanner();
                break;
            case 'Info':
                e.preventDefault();
                this.app.showOsdBanner();
                break;
        }
    }

    handleNumberInput(numChar) {
        // 1. If an input is currently active or focused, type directly into it
        const activeEl = document.activeElement;
        if (activeEl && (activeEl.tagName === 'INPUT' || activeEl.tagName === 'TEXTAREA')) {
            const maxLen = activeEl.maxLength > 0 ? activeEl.maxLength : 50;
            if (activeEl.value.length < maxLen) {
                activeEl.value += numChar;
                activeEl.dispatchEvent(new Event('input', { bubbles: true }));
            }
            return;
        }

        // 3. Fast TV Channel Zapping by number in FULLSCREEN_VIDEO or CHANNEL_LIST
        if (this.currentContext === 'FULLSCREEN_VIDEO' || this.currentContext === 'CHANNEL_LIST') {
            this.channelNumberBuffer += numChar;
            this.app.showChannelNumberBadge(this.channelNumberBuffer);

            clearTimeout(this.channelNumberTimer);
            this.channelNumberTimer = setTimeout(() => {
                const chNum = parseInt(this.channelNumberBuffer, 10);
                this.app.zapToChannelNumber(chNum);
                this.channelNumberBuffer = '';
                this.app.hideChannelNumberBadge();
            }, 1200);
        }
    }

    // ==================== D-PAD DIRECTION ROUTING ====================

    onUp() {
        if (this.currentContext === 'FULLSCREEN_VIDEO') {
            this.app.previousChannel();
            this.app.showOsdBanner();
        } else if (this.currentContext === 'MODAL') {
            this.moveModalFocus('UP');
        } else if (this.currentContext === 'QUICK_MENU') {
            this.app.moveMenuFocus('UP');
        } else if (this.currentContext === 'EPG_GRID') {
            this.app.moveEpgFocus('UP');
        } else if (this.currentContext === 'CHANNEL_LIST') {
            this.handleChannelDrawerNav('UP');
        }
    }

    onDown() {
        if (this.currentContext === 'FULLSCREEN_VIDEO') {
            this.app.nextChannel();
            this.app.showOsdBanner();
        } else if (this.currentContext === 'MODAL') {
            this.moveModalFocus('DOWN');
        } else if (this.currentContext === 'QUICK_MENU') {
            this.app.moveMenuFocus('DOWN');
        } else if (this.currentContext === 'EPG_GRID') {
            this.app.moveEpgFocus('DOWN');
        } else if (this.currentContext === 'CHANNEL_LIST') {
            this.handleChannelDrawerNav('DOWN');
        }
    }

    onLeft() {
        if (this.currentContext === 'FULLSCREEN_VIDEO') {
            this.app.openChannelListDrawer();
        } else if (this.currentContext === 'MODAL') {
            this.moveModalFocus('LEFT');
        } else if (this.currentContext === 'QUICK_MENU') {
            this.app.closeQuickMenu();
        } else if (this.currentContext === 'EPG_GRID') {
            this.app.moveEpgFocus('LEFT');
        } else if (this.currentContext === 'CHANNEL_LIST') {
            this.handleChannelDrawerNav('LEFT');
        }
    }

    onRight() {
        if (this.currentContext === 'FULLSCREEN_VIDEO') {
            this.app.openQuickMenu();
        } else if (this.currentContext === 'MODAL') {
            this.moveModalFocus('RIGHT');
        } else if (this.currentContext === 'QUICK_MENU') {
            this.app.closeQuickMenu();
        } else if (this.currentContext === 'EPG_GRID') {
            this.app.moveEpgFocus('RIGHT');
        } else if (this.currentContext === 'CHANNEL_LIST') {
            this.handleChannelDrawerNav('RIGHT');
        }
    }

    onSelect() {
        if (this.currentContext === 'FULLSCREEN_VIDEO') {
            // Android TV standard: Pressing OK on fullscreen video opens the Channel List Drawer!
            this.app.openChannelListDrawer();
        } else if (this.currentContext === 'MODAL') {
            this.triggerFocusedModalItem();
        } else if (this.currentContext === 'QUICK_MENU') {
            this.app.triggerFocusedMenuItem();
        } else if (this.currentContext === 'EPG_GRID') {
            this.app.selectEpgFocusedItem();
        } else if (this.currentContext === 'CHANNEL_LIST') {
            this.handleChannelDrawerNav('SELECT');
        }
    }

    onBack() {
        if (this.currentContext === 'MODAL') {
            this.app.closeAllModals();
            return true;
        } else if (this.currentContext === 'QUICK_MENU') {
            this.app.closeQuickMenu();
            return true;
        } else if (this.currentContext === 'CHANNEL_LIST') {
            if (this.drawerZone === 'BANNER' || this.drawerZone === 'PROVIDERS' || this.drawerZone === 'CATEGORIES') {
                this.setDrawerZone('CHANNELS');
                return true;
            } else if (this.drawerZone === 'CHANNELS') {
                this.app.closeChannelListDrawer();
                return true;
            }
            this.app.closeChannelListDrawer();
            return true;
        } else if (this.currentContext === 'EPG_GRID') {
            this.app.hideEpg();
            return true;
        } else if (this.currentContext === 'FULLSCREEN_VIDEO') {
            const osd = document.getElementById('osd-channel-banner') || document.getElementById('osd-banner');
            if (osd && osd.classList.contains('visible')) {
                if (typeof this.app.hideOsdBanner === 'function') this.app.hideOsdBanner();
                else osd.classList.remove('visible');
                return true;
            }
            return false;
        }
        return false;
    }

    onMenu() {
        if (this.currentContext === 'QUICK_MENU') {
            this.app.closeQuickMenu();
        } else {
            this.app.openQuickMenu();
        }
    }

    onGuide() {
        if (this.currentContext === 'EPG_GRID') {
            this.app.hideEpg();
        } else {
            this.app.showEpg();
        }
    }



    // ==================== 2. CHANNEL LIST DRAWER 4-ZONE SPATIAL NAVIGATION ====================
    // Streamlined for Android TV remote: PROVIDERS <-> BANNER <-> CATEGORIES <-> CHANNELS

    getProviderPills() {
        return [
            document.getElementById('provider-btn-elitestreams'),
            document.getElementById('provider-btn-sonyzeestar'),
            document.getElementById('provider-btn-livebox'),
            document.getElementById('provider-btn-jioplus')
        ].filter(Boolean);
    }

    getVisibleBanner() {
        const eliteBanner = document.getElementById('drawer-elitestreams-banner');
        if (eliteBanner && eliteBanner.style.display !== 'none' && eliteBanner.offsetHeight > 0) {
            return eliteBanner;
        }
        const jioBanner = document.getElementById('drawer-jioplus-banner');
        if (jioBanner && jioBanner.style.display !== 'none' && jioBanner.offsetHeight > 0) {
            return jioBanner;
        }
        return null;
    }

    getVisibleBannerButton() {
        const banner = this.getVisibleBanner();
        if (!banner) return null;
        return banner.querySelector('button');
    }

    setDrawerZone(newZone) {
        this.drawerZone = newZone;
        this.clearDrawerFocuses();

        if (newZone === 'PROVIDERS') {
            const pills = this.getProviderPills();
            const activeIdx = pills.findIndex(p => p.classList.contains('active'));
            const initialIdx = (typeof this.providerFocusIndex === 'number' && !isNaN(this.providerFocusIndex))
                ? this.providerFocusIndex
                : (activeIdx !== -1 ? activeIdx : 0);
            this.highlightProviderPill(initialIdx);
        } else if (newZone === 'BANNER') {
            this.highlightBannerZone();
        } else if (newZone === 'CATEGORIES') {
            const tabs = Array.from(document.querySelectorAll('#channel-list-drawer .cat-tab'));
            const activeIdx = tabs.findIndex(t => t.classList.contains('active'));
            const initialIdx = (typeof this.categoryFocusIndex === 'number' && !isNaN(this.categoryFocusIndex))
                ? this.categoryFocusIndex
                : (activeIdx !== -1 ? activeIdx : 0);
            this.highlightCategoryTab(initialIdx);
        } else if (newZone === 'CHANNELS') {
            this.app.highlightChannelListItem(this.app.focusedChannelListIndex || 0);
        }
    }

    clearDrawerFocuses() {
        document.querySelectorAll('#channel-list-drawer .focused').forEach(el => el.classList.remove('focused'));
    }

    handleChannelDrawerNav(action) {
        switch (this.drawerZone) {
            case 'PROVIDERS':
                this.navigateProvidersZone(action);
                break;
            case 'BANNER':
                this.navigateBannerZone(action);
                break;
            case 'CATEGORIES':
                this.navigateCategoriesZone(action);
                break;
            case 'CHANNELS':
            default:
                this.navigateChannelsZone(action);
                break;
        }
    }

    // Zone 1: Providers 2x2 Grid (0: EliteStreams 💎, 1: SonyZeeStar, 2: Livebox, 3: JioPlus)
    navigateProvidersZone(action) {
        const pills = this.getProviderPills();
        if (pills.length === 0) return;
        const curIdx = (typeof this.providerFocusIndex === 'number' && !isNaN(this.providerFocusIndex)) ? this.providerFocusIndex : 0;

        if (action === 'LEFT') {
            if (curIdx === 1) this.highlightProviderPill(0);
            else if (curIdx === 3) this.highlightProviderPill(2);
            else this.highlightProviderPill(Math.max(0, curIdx - 1));
        } else if (action === 'RIGHT') {
            if (curIdx === 0 && pills.length > 1) this.highlightProviderPill(1);
            else if (curIdx === 2 && pills.length > 3) this.highlightProviderPill(3);
            else this.highlightProviderPill(Math.min(pills.length - 1, curIdx + 1));
        } else if (action === 'UP') {
            if (curIdx === 2 && pills.length > 0) this.highlightProviderPill(0);
            else if (curIdx === 3 && pills.length > 1) this.highlightProviderPill(1);
        } else if (action === 'DOWN') {
            if (curIdx === 0 && pills.length > 2) {
                this.highlightProviderPill(2);
            } else if (curIdx === 1 && pills.length > 3) {
                this.highlightProviderPill(3);
            } else {
                if (this.getVisibleBanner()) {
                    this.setDrawerZone('BANNER');
                } else {
                    this.setDrawerZone('CATEGORIES');
                }
            }
        } else if (action === 'SELECT') {
            if (pills[curIdx]) {
                pills[curIdx].click();
            }
        }
    }

    highlightProviderPill(index) {
        const pills = this.getProviderPills();
        if (pills.length === 0) return;
        const target = (typeof index === 'number' && !isNaN(index)) ? index : 0;
        this.providerFocusIndex = Math.max(0, Math.min(pills.length - 1, target));
        pills.forEach((p, idx) => {
            if (idx === this.providerFocusIndex) {
                p.classList.add('focused');
                p.scrollIntoView({ behavior: 'auto', block: 'nearest', inline: 'nearest' });
            } else {
                p.classList.remove('focused');
            }
        });
    }

    // Zone 2: Provider Sync Banner
    navigateBannerZone(action) {
        const refreshBtn = this.getVisibleBannerButton();
        if (action === 'UP') {
            this.setDrawerZone('PROVIDERS');
            const pills = this.getProviderPills();
            const activeIdx = pills.findIndex(p => p.classList.contains('active'));
            this.highlightProviderPill(activeIdx >= 2 ? activeIdx : (activeIdx === 1 ? 3 : 2));
        } else if (action === 'DOWN') {
            this.setDrawerZone('CATEGORIES');
        } else if (action === 'SELECT') {
            if (refreshBtn) refreshBtn.click();
        }
    }

    highlightBannerZone() {
        const refreshBtn = this.getVisibleBannerButton();
        if (refreshBtn) {
            refreshBtn.classList.add('focused');
            refreshBtn.scrollIntoView({ behavior: 'auto', block: 'nearest', inline: 'nearest' });
        }
    }

    // Zone 3: Categories Horizontal Ribbon
    navigateCategoriesZone(action) {
        const tabs = Array.from(document.querySelectorAll('#channel-list-drawer .cat-tab'));
        if (tabs.length === 0) {
            if (action === 'DOWN') this.setDrawerZone('CHANNELS');
            return;
        }

        if (action === 'LEFT') {
            this.categoryFocusIndex = (this.categoryFocusIndex - 1 + tabs.length) % tabs.length;
            this.highlightCategoryTab(this.categoryFocusIndex);
            tabs[this.categoryFocusIndex].click(); // Instant 0ms category switch!
        } else if (action === 'RIGHT') {
            this.categoryFocusIndex = (this.categoryFocusIndex + 1) % tabs.length;
            this.highlightCategoryTab(this.categoryFocusIndex);
            tabs[this.categoryFocusIndex].click(); // Instant 0ms category switch!
        } else if (action === 'UP') {
            if (this.getVisibleBanner()) {
                this.setDrawerZone('BANNER');
            } else {
                this.setDrawerZone('PROVIDERS');
                const pills = this.getProviderPills();
                const activeIdx = pills.findIndex(p => p.classList.contains('active'));
                this.highlightProviderPill(activeIdx >= 2 ? activeIdx : (activeIdx === 1 ? 3 : 2));
            }
        } else if (action === 'DOWN') {
            this.setDrawerZone('CHANNELS');
        } else if (action === 'SELECT') {
            tabs[this.categoryFocusIndex].click();
            this.setDrawerZone('CHANNELS');
        }
    }

    highlightCategoryTab(index) {
        const tabs = Array.from(document.querySelectorAll('#channel-list-drawer .cat-tab'));
        if (tabs.length === 0) return;
        this.categoryFocusIndex = Math.max(0, Math.min(tabs.length - 1, index));
        tabs.forEach((tab, idx) => {
            if (idx === this.categoryFocusIndex) {
                tab.classList.add('focused');
                tab.scrollIntoView({ behavior: 'auto', block: 'nearest', inline: 'center' });
            } else {
                tab.classList.remove('focused');
            }
        });
    }

    // Zone 4: Channel List Items
    navigateChannelsZone(action) {
        if (action === 'UP') {
            if (this.app.focusedChannelListIndex === 0) {
                this.setDrawerZone('CATEGORIES');
            } else {
                this.app.moveChannelListFocus('UP');
            }
        } else if (action === 'DOWN') {
            this.app.moveChannelListFocus('DOWN');
        } else if (action === 'LEFT') {
            this.setDrawerZone('CATEGORIES');
        } else if (action === 'RIGHT') {
            this.app.closeChannelListDrawer();
        } else if (action === 'SELECT') {
            this.app.selectFocusedChannelListItem();
        }
    }

    // ==================== MODAL SPATIAL & NUMPAD NAVIGATION ====================

    getActiveModal() {
        return document.querySelector('.modal-overlay.visible');
    }

    getModalFocusableItems() {
        const modal = this.getActiveModal();
        if (!modal) return [];
        // Support option cards, text inputs, buttons, numpad keys, and close buttons
        const candidates = Array.from(modal.querySelectorAll(
            '.option-select-card, input:not([type="hidden"]), textarea, button:not([disabled]), .tv-key-btn, .modal-close-btn, [tabindex="0"]'
        ));
        return candidates.filter(el => {
            if (el.closest('[style*="display: none"], [style*="display:none"]')) return false;
            const style = window.getComputedStyle(el);
            return style.display !== 'none' && style.visibility !== 'hidden' && el.offsetParent !== null;
        });
    }

    initModalFocus() {
        const modal = this.getActiveModal();
        if (!modal) return;
        modal.querySelectorAll('.focused').forEach(el => el.classList.remove('focused'));

        const items = this.getModalFocusableItems();
        if (items.length === 0) return;

        // PRIORITY 1: Currently active / selected option card (.option-select-card.active)
        let targetIdx = items.findIndex(el => el.classList.contains('option-select-card') && el.classList.contains('active'));

        // PRIORITY 2: First option card if none currently active
        if (targetIdx === -1) {
            targetIdx = items.findIndex(el => el.classList.contains('option-select-card'));
        }

        // PRIORITY 3: Active input field (for Xtream, M3U, or Server config modals)
        if (targetIdx === -1) {
            targetIdx = items.findIndex(el => el.tagName === 'INPUT');
        }

        // PRIORITY 4: Primary action button (never the top-right close button)
        if (targetIdx === -1) {
            targetIdx = items.findIndex(el => !el.classList.contains('modal-close-btn'));
        }

        if (targetIdx === -1) targetIdx = 0;
        this.modalFocusIndex = targetIdx;
        this.highlightModalItem(this.modalFocusIndex);
    }

    highlightModalItem(index) {
        const items = this.getModalFocusableItems();
        if (items.length === 0) return;
        this.modalFocusIndex = Math.max(0, Math.min(items.length - 1, index));
        items.forEach((item, idx) => {
            if (idx === this.modalFocusIndex) {
                item.classList.add('focused');
                item.scrollIntoView({ block: 'nearest', inline: 'nearest' });
                if (item.tagName === 'INPUT' || item.tagName === 'TEXTAREA') {
                    item.focus();
                    if (window.AndroidTVKeyboard && typeof window.AndroidTVKeyboard.show === 'function') {
                        window.AndroidTVKeyboard.show();
                    }
                }
            } else {
                item.classList.remove('focused');
            }
        });
    }

    moveModalFocus(direction) {
        const modal = this.getActiveModal();
        if (!modal) return;
        const items = this.getModalFocusableItems();
        if (items.length === 0) return;

        const currentEl = items[this.modalFocusIndex] || items[0];

        // 1. Spatial Grid Navigation on a 3-column Numpad key:
        if (currentEl && currentEl.classList.contains('tv-key-btn') && currentEl.closest('.tv-numpad-container')) {
            const numpad = currentEl.closest('.tv-numpad-container');
            const keys = Array.from(numpad.querySelectorAll('.tv-key-btn'));
            const keyIndex = keys.indexOf(currentEl);
            if (keyIndex !== -1) {
                if (direction === 'LEFT') {
                    if (keyIndex % 3 > 0) {
                        return this.highlightModalItem(items.indexOf(keys[keyIndex - 1]));
                    }
                } else if (direction === 'RIGHT') {
                    if (keyIndex % 3 < 2 && keyIndex + 1 < keys.length) {
                        return this.highlightModalItem(items.indexOf(keys[keyIndex + 1]));
                    }
                } else if (direction === 'UP') {
                    if (keyIndex >= 3) {
                        return this.highlightModalItem(items.indexOf(keys[keyIndex - 3]));
                    } else {
                        const inputAbove = items.find(el => el.tagName === 'INPUT');
                        if (inputAbove) return this.highlightModalItem(items.indexOf(inputAbove));
                    }
                } else if (direction === 'DOWN') {
                    if (keyIndex + 3 < keys.length) {
                        return this.highlightModalItem(items.indexOf(keys[keyIndex + 3]));
                    } else {
                        const actionBtn = items.slice(items.indexOf(currentEl) + 1).find(el => el.tagName === 'BUTTON' && !el.classList.contains('tv-key-btn'));
                        if (actionBtn) return this.highlightModalItem(items.indexOf(actionBtn));
                    }
                }
            }
        }

        // 2. Spatial 2-Column Grid Navigation for Quality, Aspect, HDR, Clarity, Color, Audio modals:
        const grid = currentEl.closest('.options-selection-grid');
        if (grid) {
            const allCards = Array.from(grid.querySelectorAll('.option-select-card'));
            const autoCard = grid.querySelector('.option-select-card.auto-card');
            const regularCards = allCards.filter(c => !c.classList.contains('auto-card'));
            const isAuto = currentEl.classList.contains('auto-card');
            const regIdx = regularCards.indexOf(currentEl);

            if (isAuto) {
                if (direction === 'DOWN') {
                    if (regularCards.length > 0) {
                        return this.highlightModalItem(items.indexOf(regularCards[0]));
                    }
                } else if (direction === 'UP') {
                    const topClose = modal.querySelector('.modal-card > .modal-close-btn');
                    if (topClose && items.includes(topClose)) {
                        return this.highlightModalItem(items.indexOf(topClose));
                    }
                }
                return; // Left / Right stay on hero
            }

            if (regIdx !== -1) {
                const row = Math.floor(regIdx / 2);
                const col = regIdx % 2;

                if (direction === 'LEFT') {
                    if (col === 1) {
                        return this.highlightModalItem(items.indexOf(regularCards[regIdx - 1]));
                    }
                } else if (direction === 'RIGHT') {
                    if (col === 0 && regIdx + 1 < regularCards.length) {
                        return this.highlightModalItem(items.indexOf(regularCards[regIdx + 1]));
                    }
                } else if (direction === 'UP') {
                    if (row > 0) {
                        return this.highlightModalItem(items.indexOf(regularCards[regIdx - 2]));
                    } else {
                        // At top row of regular cards: move up to Auto hero card if present
                        if (autoCard && items.includes(autoCard)) {
                            return this.highlightModalItem(items.indexOf(autoCard));
                        } else {
                            const topClose = modal.querySelector('.modal-card > .modal-close-btn');
                            if (topClose && items.includes(topClose)) {
                                return this.highlightModalItem(items.indexOf(topClose));
                            }
                        }
                    }
                } else if (direction === 'DOWN') {
                    if (regIdx + 2 < regularCards.length) {
                        return this.highlightModalItem(items.indexOf(regularCards[regIdx + 2]));
                    } else if (col === 0 && regIdx + 1 < regularCards.length) {
                        return this.highlightModalItem(items.indexOf(regularCards[regIdx + 1]));
                    } else {
                        // At bottom of grid: move down to action buttons
                        const nextBtn = items.slice(items.indexOf(currentEl) + 1).find(el => el.tagName === 'BUTTON' && !el.classList.contains('tv-key-btn') && !el.classList.contains('modal-close-btn'));
                        const closeBtn = items.slice(items.indexOf(currentEl) + 1).find(el => el.classList.contains('modal-close-btn') && el.closest('.modal-actions'));
                        const target = nextBtn || closeBtn;
                        if (target) return this.highlightModalItem(items.indexOf(target));
                    }
                }
                return;
            }
        }

        // 3. Navigation from Bottom Action Buttons (.modal-actions)
        if (currentEl && currentEl.closest('.modal-actions')) {
            if (direction === 'UP') {
                const optGrid = modal.querySelector('.options-selection-grid');
                if (optGrid) {
                    const allCards = Array.from(optGrid.querySelectorAll('.option-select-card'));
                    if (allCards.length > 0) {
                        return this.highlightModalItem(items.indexOf(allCards[allCards.length - 1]));
                    }
                }
                const inputs = items.filter(el => el.tagName === 'INPUT' || el.tagName === 'TEXTAREA');
                if (inputs.length > 0) {
                    return this.highlightModalItem(items.indexOf(inputs[inputs.length - 1]));
                }
            } else if (direction === 'LEFT') {
                const actionBtns = Array.from(currentEl.closest('.modal-actions').querySelectorAll('button'));
                const bIdx = actionBtns.indexOf(currentEl);
                if (bIdx > 0) return this.highlightModalItem(items.indexOf(actionBtns[bIdx - 1]));
            } else if (direction === 'RIGHT') {
                const actionBtns = Array.from(currentEl.closest('.modal-actions').querySelectorAll('button'));
                const bIdx = actionBtns.indexOf(currentEl);
                if (bIdx !== -1 && bIdx < actionBtns.length - 1) return this.highlightModalItem(items.indexOf(actionBtns[bIdx + 1]));
            }
            return;
        }

        // 4. Navigation from Top-Right Close Button
        if (currentEl && currentEl.classList.contains('modal-close-btn') && !currentEl.closest('.modal-actions')) {
            if (direction === 'DOWN') {
                const optGrid = modal.querySelector('.options-selection-grid');
                if (optGrid) {
                    const firstCard = optGrid.querySelector('.option-select-card');
                    if (firstCard) return this.highlightModalItem(items.indexOf(firstCard));
                }
                const firstInp = items.find(el => el.tagName === 'INPUT');
                if (firstInp) return this.highlightModalItem(items.indexOf(firstInp));
            }
        }

        // 5. General 2D Geometric Spatial Fallback
        const curRect = currentEl.getBoundingClientRect();
        const curX = curRect.left + curRect.width / 2;
        const curY = curRect.top + curRect.height / 2;

        let bestCandidate = null;
        let minDistance = Infinity;

        items.forEach(el => {
            if (el === currentEl) return;
            const r = el.getBoundingClientRect();
            const x = r.left + r.width / 2;
            const y = r.top + r.height / 2;
            const dx = x - curX;
            const dy = y - curY;

            let valid = false;
            let dist = Infinity;

            if (direction === 'RIGHT' && dx > 8) {
                dist = dx + Math.abs(dy) * 2;
                valid = true;
            } else if (direction === 'LEFT' && dx < -8) {
                dist = -dx + Math.abs(dy) * 2;
                valid = true;
            } else if (direction === 'DOWN' && dy > 8) {
                dist = dy + Math.abs(dx) * 1.5;
                valid = true;
            } else if (direction === 'UP' && dy < -8) {
                dist = -dy + Math.abs(dx) * 1.5;
                valid = true;
            }

            if (valid && dist < minDistance) {
                minDistance = dist;
                bestCandidate = el;
            }
        });

        if (bestCandidate) {
            return this.highlightModalItem(items.indexOf(bestCandidate));
        }

        // 6. Sequential Fallback
        if (direction === 'DOWN' || direction === 'RIGHT') {
            this.modalFocusIndex = (this.modalFocusIndex + 1) % items.length;
        } else if (direction === 'UP' || direction === 'LEFT') {
            this.modalFocusIndex = (this.modalFocusIndex - 1 + items.length) % items.length;
        }
        this.highlightModalItem(this.modalFocusIndex);
    }

    triggerFocusedModalItem() {
        const items = this.getModalFocusableItems();
        if (items.length === 0) return;
        const el = items[this.modalFocusIndex];
        if (!el) return;

        if (el.tagName === 'INPUT' || el.tagName === 'TEXTAREA') {
            el.focus();
            if (window.AndroidTVKeyboard && typeof window.AndroidTVKeyboard.show === 'function') {
                window.AndroidTVKeyboard.show();
            }
        } else {
            el.click();
        }
    }
}

if (typeof window !== "undefined") {
    window.DpadController = DpadController;
}
if (typeof globalThis !== "undefined") {
    globalThis.DpadController = DpadController;
}
if (typeof module !== "undefined" && module.exports) {
    module.exports = DpadController;
}

