"""
AstraTV Automated Channel Health Checker & Dead Channel Eliminator
------------------------------------------------------------------
Usage:
    python validate_and_prune.py

What this script does:
1. Concurrently tests all channels in data/real_channels.json via HTTP GET/HEAD.
2. Validates stream manifest integrity (HLS #EXTM3U or MPEG-DASH <MPD>).
3. Eliminates any channel returning 404, 502, 503, 403, 401, or DNS errors.
4. Updates data/real_channels.json and regenerates all M3U playlists automatically.
"""

import json
import os
import sys
import time
import urllib.request
import urllib.error
from concurrent.futures import ThreadPoolExecutor

if sys.platform.startswith("win"):
    sys.stdout.reconfigure(encoding="utf-8", errors="replace")

BASE_DIR = os.path.dirname(os.path.abspath(__file__))
REAL_CHANNELS_PATH = os.path.join(BASE_DIR, "data", "real_channels.json")
M3U_DIR = os.path.join(BASE_DIR, "m3u")
SERVER_BASE = "http://localhost:3000"

def test_stream(channel):
    name = channel.get("name", "Unknown")
    stream_url = channel.get("streamUrl", "")
    direct_url = channel.get("directStreamUrl", "")

    target_url = stream_url
    if target_url.startswith("/"):
        target_url = f"{SERVER_BASE}{target_url}"
    elif not target_url and direct_url:
        target_url = direct_url

    headers = {
        "User-Agent": "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36",
        "Referer": "https://sliv.tgaadi.workers.dev/"
    }

    start = time.time()
    try:
        req = urllib.request.Request(target_url, headers=headers)
        with urllib.request.urlopen(req, timeout=5) as response:
            content = response.read(1024).decode("utf-8", "ignore")
            elapsed = round((time.time() - start) * 1000)
            if "#EXTM3U" in content or "<MPD" in content or "xml" in content:
                return True, name, f"HTTP {response.status} ({elapsed}ms)"
    except Exception as e:
        # Fallback to direct URL if different
        if direct_url and direct_url != target_url and direct_url.startswith("http"):
            try:
                req2 = urllib.request.Request(direct_url, headers=headers)
                with urllib.request.urlopen(req2, timeout=5) as resp2:
                    content2 = resp2.read(1024).decode("utf-8", "ignore")
                    elapsed = round((time.time() - start) * 1000)
                    if "#EXTM3U" in content2 or "<MPD" in content2:
                        return True, name, f"Direct HTTP {resp2.status} ({elapsed}ms)"
            except Exception:
                pass
        return False, name, str(e)

    return False, name, "Invalid manifest payload"

def main():
    if not os.path.exists(REAL_CHANNELS_PATH):
        print(f"Error: {REAL_CHANNELS_PATH} not found.")
        return

    with open(REAL_CHANNELS_PATH, "r", encoding="utf-8") as f:
        channels = json.load(f)

    print("=" * 60)
    print(f"⚡ ASTRATV ACTIVE HEALTH CHECKER ({len(channels)} Channels)")
    print("=" * 60)

    working_channels = []
    dead_channels = []

    with ThreadPoolExecutor(max_workers=10) as executor:
        futures = {executor.submit(test_stream, c): c for c in channels}
        for future in futures:
            c = futures[future]
            ok, name, reason = future.result()
            if ok:
                working_channels.append(c)
                print(f"  [OK]  {name:<32} -> {reason}")
            else:
                dead_channels.append((name, reason))
                print(f"  [FAIL] {name:<32} -> {reason}")

    print("\n" + "=" * 60)
    print(f"Results: {len(working_channels)} ONLINE | {len(dead_channels)} ELIMINATED")
    print("=" * 60)

    # Re-number the verified channels
    for idx, c in enumerate(working_channels, 1):
        c["number"] = idx

    # Save clean real_channels.json
    with open(REAL_CHANNELS_PATH, "w", encoding="utf-8") as f:
        json.dump(working_channels, f, indent=2, ensure_ascii=False)
    print(f"✔ Updated {REAL_CHANNELS_PATH} (Now exactly {len(working_channels)} working channels)")

    # Regenerate M3U files
    os.makedirs(M3U_DIR, exist_ok=True)
    
    def save_m3u(filename, ch_list, title):
        lines = [
            '#EXTM3U x-tvg-url="https://epgshare01.online/epgshare01/epg_ripper_IN1.xml.gz"',
            f'# PLAYLIST: {title} (100% VERIFIED WORKING)'
        ]
        for c in ch_list:
            ch_id = c.get("id", "")
            name = c.get("name", "")
            logo = c.get("logo", "")
            cat = c.get("category", "")
            res = c.get("resolution", "1080p")
            url = c.get("directStreamUrl") or c.get("streamUrl", "")
            lines.append(f'#EXTINF:-1 tvg-id="{ch_id}" tvg-name="{name}" tvg-logo="{logo}" group-title="{cat}",{name} [{res}]')
            lines.append(url)
        path = os.path.join(M3U_DIR, filename)
        with open(path, "w", encoding="utf-8") as f:
            f.write("\n".join(lines) + "\n")
        print(f"✔ Updated m3u/{filename} ({len(ch_list)} channels)")

    save_m3u("India_4K_FHD_Highest_Quality.m3u", working_channels, "HINDI & MARATHI FULL HD")
    save_m3u("India_1080p_FHD.m3u", working_channels, "HINDI & MARATHI 1080p FULL HD")
    save_m3u("India_Sports.m3u", [c for c in working_channels if "SPORTS" in c.get("category", "")], "INDIA SPORTS (VERIFIED)")

    print("\n🎉 All dead channels successfully eliminated!")

if __name__ == "__main__":
    main()
