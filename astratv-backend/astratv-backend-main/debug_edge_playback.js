const { spawn } = require('child_process');
const http = require('http');

// Make sure server is running on 3000
const server = require('./server.js');

setTimeout(async () => {
    console.log('Launching Edge headless with remote debugging...');
    const edge = spawn('C:\\Program Files (x86)\\Microsoft\\Edge\\Application\\msedge.exe', [
        '--remote-debugging-port=9222',
        '--headless=new',
        '--disable-gpu',
        '--no-first-run',
        '--no-default-browser-check',
        'http://localhost:3000'
    ]);

    await new Promise(r => setTimeout(r, 2000));

    // Get CDP endpoints
    http.get('http://127.0.0.1:9222/json', (res) => {
        let d = '';
        res.on('data', c => d += c);
        res.on('end', () => {
            const pages = JSON.parse(d);
            console.log('Open Edge pages:', pages.map(p => ({ title: p.title, url: p.url })));
            const page = pages.find(p => p.url.includes('3000'));
            if (!page) {
                console.log('Page not found');
                edge.kill();
                process.exit(1);
            }

            console.log('Connecting to WebSocket:', page.webSocketDebuggerUrl);
            const WebSocket = require('https'); // Let's use simple ws client or inspect
        });
    });
}, 1000);
