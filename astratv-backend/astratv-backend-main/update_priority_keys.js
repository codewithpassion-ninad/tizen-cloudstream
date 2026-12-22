const https = require('https');
const fs = require('fs');
const path = require('path');

const CHANNELS_PATH = path.join(__dirname, 'data', 'elitestreams_channels.json');
const CLEARKEYS_PATH = path.join(__dirname, 'data', 'cached_clearkeys.json');

function base64UrlToHex(b64url) {
    if (!b64url) return null;
    try {
        let normalized = b64url.replace(/-/g, '+').replace(/_/g, '/');
        while (normalized.length % 4 !== 0) normalized += '=';
        return Buffer.from(normalized, 'base64').toString('hex').toLowerCase();
    } catch (_) {
        return null;
    }
}

function fetchKeys(chId) {
    return new Promise((resolve) => {
        const url = `https://allinonereborn2.online/jtv-fetch/keyid.php?id=${chId}`;
        https.get(url, { headers: { 'User-Agent': '@allinone_reborn' } }, (res) => {
            let body = '';
            res.on('data', d => body += d);
            res.on('end', () => {
                try {
                    const parsed = JSON.parse(body);
                    if (parsed && Array.isArray(parsed.keys) && parsed.keys.length > 0) {
                        const hexKeys = {};
                        parsed.keys.forEach(k => {
                            if (k.kid && k.k) {
                                const kidHex = base64UrlToHex(k.kid);
                                const kHex = base64UrlToHex(k.k);
                                if (kidHex && kHex) {
                                    hexKeys[kidHex] = kHex;
                                    hexKeys[kHex] = kidHex; // Dual mapping
                                }
                            }
                        });
                        return resolve({ keys: parsed.keys, hexKeys });
                    }
                } catch (_) {}
                resolve(null);
            });
        }).on('error', () => resolve(null));
    });
}

async function run() {
    console.log('Loading channels and cached keys...');
    const channels = JSON.parse(fs.readFileSync(CHANNELS_PATH, 'utf8'));
    let cachedKeys = {};
    if (fs.existsSync(CLEARKEYS_PATH)) {
        cachedKeys = JSON.parse(fs.readFileSync(CLEARKEYS_PATH, 'utf8'));
    }

    // Top curated priority channels to guarantee 100% working audio+video keys
    const priorityIds = ['1108', '1106', '362', '1142', '1109', '1141', '460', '1123', '461', '1114',
                         '3277', '1124', '3278', '1651', '1650', '162', '3373', '3374', '3399',
                         '1132', '144', '291', '471', '167', '931', '472', '474', '279',
                         '156', '165', '476', '482', '483', '484', '487', '488', '185', '1104', '151',
                         '173', '177', '235', '258', '255', '383', '412', '1499', '504', '1403',
                         '463', '286', '479', '146', '248', '440', '183', '250',
                         '1373', '1391', '1392', '872', '336', '1360', '896', '894', '368', '897', '1112', '443', '317', '1362'];

    console.log(`Fetching audio+video keys for ${priorityIds.length} top priority channels...`);
    let updatedCount = 0;
    for (const id of priorityIds) {
        const keyData = await fetchKeys(id);
        if (keyData && Object.keys(keyData.hexKeys).length > 0) {
            cachedKeys[id] = keyData;
            updatedCount++;
            // Update channel in array
            const ch = channels.find(c => String(c.channelId) === id || c.id === `elite-${id}`);
            if (ch) {
                ch.hexKeys = keyData.hexKeys;
                ch.clearKeys = keyData.hexKeys;
            }
        }
    }

    console.log(`Updated keys for ${updatedCount} priority channels.`);
    fs.writeFileSync(CLEARKEYS_PATH, JSON.stringify(cachedKeys, null, 2));
    fs.writeFileSync(CHANNELS_PATH, JSON.stringify(channels, null, 2));
    console.log('Saved to cached_clearkeys.json and elitestreams_channels.json.');
}

run();
