const fs = require('fs');
const path = require('path');

const rawPath = path.join(__dirname, 'data', 'jtv_raw.m3u8');
const content = fs.readFileSync(rawPath, 'utf8');
const lines = content.split(/\r?\n/);

const channels = [];
let cur = null;
let chNum = 1;

for (let i = 0; i < lines.length; i++) {
    const line = lines[i].trim();
    if (!line) continue;

    if (line.startsWith('#EXTINF:')) {
        const idMatch = line.match(/tvg-id="([^"]*)"/i);
        const logoMatch = line.match(/tvg-logo="([^"]*)"/i);
        const groupMatch = line.match(/group-title="([^"]*)"/i);

        const commaIdx = line.lastIndexOf(',');
        const rawName = commaIdx !== -1 ? line.substring(commaIdx + 1).trim() : `Channel ${chNum}`;
        const cleanName = rawName.replace(/\s+/g, ' ').trim();
        const chId = idMatch ? idMatch[1].trim() : String(chNum);
        const grp = groupMatch ? groupMatch[1].trim() : 'General';

        cur = {
            id: `jioplus-${chId}`,
            number: chNum,
            streamId: chId,
            channelId: chId,
            name: cleanName,
            category: grp,
            categoryId: grp.toLowerCase().replace(/[^a-z0-9]/g, '-'),
            logo: logoMatch ? logoMatch[1].trim() : '',
            licenseKeyUrl: `https://allinonereborn2.online/jtv-fetch/keyid.php?id=${chId}`,
            streamUrl: `/api/jioplus/live/${chId}.mpd`,
            directStreamUrl: `https://allinonereborn2.online/jiotv-m3u/jtv.mpd?id=${chId}`,
            resolution: cleanName.toUpperCase().includes('4K') ? '4K UHD' : (cleanName.toUpperCase().includes('HD') ? '1080p FHD' : 'HD 720p'),
            audio: 'Stereo AAC',
            isFavorite: chNum <= 10,
            provider: 'jioplus'
        };
    } else if (line.startsWith('#KODIPROP:inputstream.adaptive.license_key=')) {
        if (cur) {
            const keyVal = line.substring(line.indexOf('=') + 1).trim();
            if (keyVal) cur.licenseKeyUrl = keyVal;
        }
    } else if (line.startsWith('#EXTHTTP:')) {
        if (cur) {
            try {
                const jsonStr = line.replace('#EXTHTTP:', '').trim();
                const parsed = JSON.parse(jsonStr);
                if (parsed.cookie) cur.cookie = parsed.cookie;
            } catch (e) {}
        }
    } else if (line.startsWith('http')) {
        if (cur) {
            cur.directStreamUrl = line;
            // Clean up unwanted / join telegram promotional items if any
            if (!cur.name.includes('@allinone_reborn') && !cur.name.toLowerCase().includes('join')) {
                channels.push(cur);
                chNum++;
            }
            cur = null;
        }
    }
}

// Renumber channels cleanly 1..N
channels.forEach((c, idx) => {
    c.number = idx + 1;
});

console.log(`Parsed ${channels.length} valid channels for Jio TV Plus.`);

// Write to data/jiotv_plus_channels.json and www/data/jiotv_plus_channels.json
const dest1 = path.join(__dirname, 'data', 'jiotv_plus_channels.json');
const dest2 = path.join(__dirname, 'www', 'data', 'jiotv_plus_channels.json');

fs.writeFileSync(dest1, JSON.stringify(channels, null, 2), 'utf8');
fs.writeFileSync(dest2, JSON.stringify(channels, null, 2), 'utf8');
console.log('Saved channels to:', dest1, 'and', dest2);

// Calculate Category counts
const catCounts = {};
channels.forEach(c => {
    catCounts[c.category] = (catCounts[c.category] || 0) + 1;
});
console.log('Top categories:', Object.entries(catCounts).sort((a, b) => b[1] - a[1]).slice(0, 15));
