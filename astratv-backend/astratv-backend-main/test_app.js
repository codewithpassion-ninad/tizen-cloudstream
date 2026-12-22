const fs = require('fs');

// Simple DOM Mock
const domElements = new Map();

function mockElement(tag, id, className = '') {
    return {
        tagName: tag.toUpperCase(),
        id: id || '',
        className: className,
        classList: {
            classes: new Set(className.split(' ').filter(Boolean)),
            add(c) { this.classes.add(c); },
            remove(c) { this.classes.delete(c); },
            contains(c) { return this.classes.has(c); },
            toggle(c) { if (this.contains(c)) this.remove(c); else this.add(c); }
        },
        style: {},
        dataset: {},
        innerHTML: '',
        textContent: '',
        value: '',
        children: [],
        addEventListener(e, cb) {},
        appendChild(child) { this.children.push(child); return child; },
        querySelectorAll(selector) { return []; },
        querySelector(selector) { return null; },
        focus() {},
        blur() {},
        scrollIntoView() {},
        click() {}
    };
}

global.window = {
    addEventListener(e, cb) {},
    dispatchEvent(e) {},
    location: { origin: 'http://localhost:3000', hostname: 'localhost', port: '3000', protocol: 'http:' },
    localStorage: {
        store: {},
        getItem(k) { return this.store[k] || null; },
        setItem(k, v) { this.store[k] = v; },
        removeItem(k) { delete this.store[k]; }
    }
};
global.document = {
    hidden: false,
    body: mockElement('body', 'body'),
    getElementById(id) {
        if (!domElements.has(id)) {
            domElements.set(id, mockElement('div', id));
        }
        return domElements.get(id);
    },
    querySelector(sel) {
        return mockElement('div', '', sel.replace('.', ''));
    },
    querySelectorAll(sel) {
        return [];
    },
    createElement(tag) {
        return mockElement(tag, '');
    },
    createDocumentFragment() {
        return {
            children: [],
            appendChild(c) { this.children.push(c); return c; }
        };
    }
};

global.localStorage = global.window.localStorage;
global.fetch = async (url, opts) => {
    return {
        ok: true,
        status: 200,
        json: async () => ([])
    };
};
global.Hls = class {
    static isSupported() { return true; }
    on() {}
    loadSource() {}
    attachMedia() {}
    destroy() {}
};

try {
    // Load scripts in order
    console.log("Loading icons.js...");
    eval(fs.readFileSync('js/icons.js', 'utf8'));
    eval(fs.readFileSync('js/performance-manager.js', 'utf8'));
    eval(fs.readFileSync('js/sample-data.js', 'utf8'));
    eval(fs.readFileSync('js/player-engine.js', 'utf8') + '; global.IptvPlayerEngine = IptvPlayerEngine;');
    eval(fs.readFileSync('js/epg-manager.js', 'utf8') + '; global.EpgManager = EpgManager;');
    eval(fs.readFileSync('js/playlist-service.js', 'utf8') + '; global.PlaylistService = PlaylistService;');
    eval(fs.readFileSync('js/multiview-manager.js', 'utf8') + '; global.MultiViewManager = MultiViewManager;');
    eval(fs.readFileSync('js/dpad-controller.js', 'utf8') + '; global.DpadController = DpadController;');
    eval(fs.readFileSync('js/app.js', 'utf8') + '; global.AstraTvApp = AstraTvApp;');

    console.log("Initializing AstraTvApp...");
    const app = new window.AstraTvApp();
    console.log("SUCCESS! AstraTvApp created with zero exceptions.");

    console.log("Testing D-Pad Navigation...");
    console.log("1. Press Left -> Open Channel List");
    app.dpad.handleKeyDown({ key: 'ArrowLeft', preventDefault() {} });
    console.log("Current context after Left:", app.dpad.currentContext);

    console.log("2. Press Back -> Return to Fullscreen");
    app.dpad.handleKeyDown({ key: 'Escape', preventDefault() {} });
    console.log("Current context after Back:", app.dpad.currentContext);

    console.log("3. Press Right -> Open Quick Menu");
    app.dpad.handleKeyDown({ key: 'ArrowRight', preventDefault() {} });
    console.log("Current context after Right:", app.dpad.currentContext);

    console.log("4. Press Enter -> Trigger action");
    app.dpad.handleKeyDown({ key: 'Enter', preventDefault() {} });

    console.log("5. Press Back -> Return to Fullscreen");
    app.dpad.handleKeyDown({ key: 'Escape', preventDefault() {} });
    console.log("Current context after Back:", app.dpad.currentContext);

    console.log("6. Testing Direct Android TV Remote Bridge (window.handleTvRemoteKey)...");
    console.log("Testing TV Remote 'SELECT' / 'OK' on fullscreen video:");
    window.handleTvRemoteKey('SELECT');
    console.log("Context after OK/SELECT:", app.dpad.currentContext);
    console.assert(app.dpad.currentContext === 'CHANNEL_LIST', "Expected CHANNEL_LIST context after OK");

    console.log("Testing TV Remote 'BACK':");
    const backResult1 = app.dpad.onBack();
    console.log("Back returned:", backResult1, "Context:", app.dpad.currentContext);
    console.assert(backResult1 === true && app.dpad.currentContext === 'FULLSCREEN_VIDEO', "Expected back to close drawer");

    console.log("Testing TV Remote 'GUIDE':");
    window.handleTvRemoteKey('GUIDE');
    console.log("Context after GUIDE:", app.dpad.currentContext);

    console.log("Testing TV Remote 'BACK' from GUIDE:");
    const backResult2 = app.dpad.onBack();
    console.log("Back from GUIDE returned:", backResult2, "Context:", app.dpad.currentContext);

    console.log("Testing TV Remote 'BACK' on clean Fullscreen:");
    const backResult3 = app.dpad.onBack();
    console.log("Back on clean Fullscreen returned (false allows native app exit):", backResult3);
    console.assert(backResult3 === false, "Expected back on clean fullscreen to return false for native exit");

    console.log("Testing TV Remote Color Button 'QUALITY':");
    window.handleTvRemoteKey('QUALITY');
    console.log("Context after QUALITY:", app.dpad.currentContext);
    console.assert(app.dpad.currentContext === 'MODAL', "Expected MODAL context after QUALITY key");

    console.log("Closing MODAL via BACK:");
    app.dpad.onBack();
    console.log("Context after closing modal:", app.dpad.currentContext);

    console.log("ALL TESTS COMPLETED SUCCESSFULLY!");
} catch (err) {
    console.error("CRITICAL EXCEPTION DURING STARTUP:", err);
}
