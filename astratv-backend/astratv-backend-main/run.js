#!/usr/bin/env node

/**
 * AstraTV - Unified Runner
 * Runs the backend server and automatically opens the frontend in the default browser.
 * 
 * Usage:
 *   node run.js              Launch server & open frontend
 *   node run.js --no-browser Launch server without opening browser
 *   npm start                (Configured in package.json)
 */

const http = require('http');
const { exec } = require('child_process');
const path = require('path');

const PORT = parseInt(process.env.PORT, 10) || 3000;
const URL = `http://localhost:${PORT}`;
const autoOpen = !process.argv.includes('--no-browser') && !process.argv.includes('-n');

console.log('='.repeat(65));
console.log('   📺 AstraTV - TiviMate Style IPTV Player');
console.log('   🚀 Starting Backend Server & Frontend Web Player...');
console.log('='.repeat(65));

// 1. Start the backend server
const server = require('./server.js');

// 2. Cross-platform browser launcher
function openBrowser(targetUrl) {
    const platform = process.platform;
    let command = '';

    if (platform === 'win32') {
        command = `start "" "${targetUrl}"`;
    } else if (platform === 'darwin') {
        command = `open "${targetUrl}"`;
    } else {
        command = `xdg-open "${targetUrl}"`;
    }

    exec(command, (err) => {
        if (err) {
            console.log(`\n⚠️  Could not automatically open your browser.`);
            console.log(`👉 Please open manually: ${targetUrl}\n`);
        } else {
            console.log(`\n✨ Frontend launched in your default web browser!`);
        }
    });
}

// 3. Poll until server is responding, then launch the frontend
function waitForServerAndLaunch(retries = 30) {
    const req = http.get(`${URL}/api/xtream/status`, (res) => {
        if (res.statusCode === 200 || res.statusCode === 503) {
            printReadyBanner();
            if (autoOpen) {
                setTimeout(() => openBrowser(URL), 400);
            }
        } else if (retries > 0) {
            setTimeout(() => waitForServerAndLaunch(retries - 1), 250);
        }
    });

    req.on('error', () => {
        if (retries > 0) {
            setTimeout(() => waitForServerAndLaunch(retries - 1), 250);
        } else {
            console.warn(`[Runner] Server took longer than expected to bind to port ${PORT}.`);
            printReadyBanner();
            if (autoOpen) openBrowser(URL);
        }
    });
}

function printReadyBanner() {
    console.log('\n' + '='.repeat(65));
    console.log(`   ✅ BACKEND RUNNING:  ${URL}/api/...`);
    console.log(`   🌐 FRONTEND RUNNING: ${URL}`);
    console.log('='.repeat(65));
    console.log('   🎮 Shortcuts:');
    console.log('      • Arrow Keys / D-Pad: Navigate Channels & EPG Guide');
    console.log('      • Enter: Confirm Selection / Show Channel Info');
    console.log('      • G: Toggle 2D EPG TV Guide Grid');
    console.log('      • M: Quick Menu (Aspect Ratio, Multi-View, Playlists)');
    console.log('      • Q: Video Quality | R: Aspect Ratio | A: Audio');
    console.log('='.repeat(65));
    console.log('   Press Ctrl+C to stop backend & close server.\n');
}

// Start polling for readiness
waitForServerAndLaunch();

// Clean graceful shutdown
function handleShutdown(signal) {
    console.log(`\n🛑 Received ${signal}. Shutting down AstraTV server...`);
    if (server && server.close) {
        server.close(() => {
            console.log('👋 Server stopped cleanly. Goodbye!');
            process.exit(0);
        });
        setTimeout(() => process.exit(0), 1500).unref();
    } else {
        process.exit(0);
    }
}

process.on('SIGINT', () => handleShutdown('SIGINT'));
process.on('SIGTERM', () => handleShutdown('SIGTERM'));
