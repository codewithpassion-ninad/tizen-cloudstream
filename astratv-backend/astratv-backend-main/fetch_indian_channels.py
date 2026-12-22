import requests
import os
import sys
import re
import time
import subprocess
import argparse
from datetime import datetime, timedelta, timezone
from html import unescape
from urllib.parse import quote
from concurrent.futures import ThreadPoolExecutor, as_completed

# 适配 Windows 控制台编码 / Set UTF-8 encoding for Windows terminals
if sys.platform.startswith("win"):
    try:
        sys.stdout.reconfigure(encoding="utf-8", errors="replace")
        sys.stderr.reconfigure(encoding="utf-8", errors="replace")
    except Exception:
        pass

try:
    from zoneinfo import ZoneInfo  # py3.9+
except Exception:  # pragma: no cover
    ZoneInfo = None

# ================= 配置区域 / Configuration =================
# 1. 基础数据源 / Primary IPTV Sources
IPTV_ORG_IN_URL = "https://iptv-org.github.io/iptv/countries/in.m3u"
IPTV_ORG_LANG_BASE = "https://iptv-org.github.io/iptv/languages/"
EPG_URL = "https://epgshare01.online/epgshare01/epg_ripper_IN1.xml.gz"
ALT_EPG_URL = "https://raw.githubusercontent.com/iptv-org/epg/master/sites/tvguide.com.epg.xml"
TVG_LOGO_BASE_URL = "https://raw.githubusercontent.com/iptv-org/epg/master/logos/"

USER_AGENT = (
    "Mozilla/5.0 (Windows NT 10.0; Win64; x64) "
    "AppleWebKit/537.36 (KHTML, like Gecko) "
    "Chrome/124.0.0.0 Safari/537.36"
)

# 2. GitHub 推送与发布配置 / GitHub Sync Configuration
GITHUB_COMMIT_PREFIX = "Auto update Indian IPTV channels"
README_FILE = "README.md"
DEFAULT_RAW_BASE_URL = "https://raw.githubusercontent.com/AvinashGawai/astratv-backend/main"
PROXY_PREFIX = "https://gh-proxy.org/"

# 3. 印度主要语言分类 / Indian Regional Languages & Codes
LANGUAGES = {
    "Hindi": "hin",
    "Tamil": "tam",
    "Telugu": "tel",
    "Malayalam": "mal",
    "Kannada": "kan",
    "Bengali": "ben",
    "Marathi": "mar",
    "Gujarati": "guj",
    "Punjabi": "pan",
    "Urdu": "urd",
    "Odia": "ori",
    "Assamese": "asm",
    "English": "eng"
}

# 4. 主要频道分类 / Genres & Categories
GENRES = [
    "Entertainment",
    "News",
    "Movies",
    "Sports",
    "Music",
    "Religious",
    "Kids",
    "Documentary",
    "Lifestyle",
    "General"
]

# ============================================================


def get_git_raw_base() -> str:
    """自动获取当前仓库的 raw.githubusercontent.com 基础地址"""
    try:
        remote = subprocess.check_output(
            ["git", "remote", "get-url", "origin"],
            stderr=subprocess.DEVNULL,
            text=True
        ).strip()
        m = re.search(r"github\.com[:/]([^/]+)/([^/\.]+)", remote)
        if m:
            owner, repo = m.group(1), m.group(2)
            return f"https://raw.githubusercontent.com/{owner}/{repo}/main"
    except Exception:
        pass
    return DEFAULT_RAW_BASE_URL


RAW_BASE_URL = get_git_raw_base()


def ist_now() -> datetime:
    """返回印度标准时间 IST (UTC+5:30)"""
    if ZoneInfo is not None:
        try:
            return datetime.now(ZoneInfo("Asia/Kolkata"))
        except Exception:
            pass
    return datetime.now(timezone(timedelta(hours=5, minutes=30)))


def _strip_html(raw: str) -> str:
    no_tags = re.sub(r"<[^>]+>", "", raw)
    return unescape(no_tags).replace("\xa0", " ").strip()


def clear_output_files(txt_output_dir: str, m3u_output_dir: str):
    """清理历史生成的文件，避免残留"""
    for out_dir, suffix in ((txt_output_dir, ".txt"), (m3u_output_dir, ".m3u")):
        if not os.path.exists(out_dir):
            continue
        for name in os.listdir(out_dir):
            if name.endswith(suffix):
                try:
                    os.remove(os.path.join(out_dir, name))
                except OSError:
                    pass


def clean_channel_name(raw_name: str) -> str:
    """清理频道名称中的无效符号和杂质"""
    name = re.sub(r"\s+", " ", raw_name).strip()
    name = re.sub(r"\[Geo-blocked\]", "", name, flags=re.IGNORECASE).strip()
    name = re.sub(r"\[Geo-block\]", "", name, flags=re.IGNORECASE).strip()
    name = re.sub(r"@[\w_]+", "", name).strip()
    name = name.strip(" -|,")
    return name or "Indian TV"


def parse_m3u_content(content: str, default_group: str = "General") -> list[dict]:
    """解析 m3u 文本并提取所有频道元数据"""
    channels = []
    lines = content.splitlines()
    cur = None

    for line in lines:
        line = line.strip()
        if not line:
            continue

        if line.startswith("#EXTINF:"):
            id_m = re.search(r'tvg-id="([^"]*)"', line, re.IGNORECASE)
            logo_m = re.search(r'tvg-logo="([^"]*)"', line, re.IGNORECASE)
            grp_m = re.search(r'group-title="([^"]*)"', line, re.IGNORECASE)

            comma_idx = line.rfind(',')
            raw_name = line[comma_idx + 1:].strip() if comma_idx != -1 else "Channel"
            clean_name = clean_channel_name(raw_name)

            group_title = grp_m.group(1).strip() if grp_m and grp_m.group(1).strip() else default_group
            # Normalize group
            if ";" in group_title:
                group_title = group_title.split(";")[0].strip()

            cur = {
                "name": clean_name,
                "id": id_m.group(1).strip() if id_m else "",
                "logo": logo_m.group(1).strip() if logo_m else "",
                "group": group_title,
                "url": ""
            }
        elif line.startswith("http") and cur is not None:
            cur["url"] = line
            # Ignore telegram spam or non-stream URLs
            if not any(k in cur["name"].lower() for k in ["telegram", "join us", "donation", "whatsapp"]):
                channels.append(cur)
            cur = None

    return channels


def fetch_country_channels(session: requests.Session) -> list[dict]:
    """抓取 IPTV-org 印度主列表 (700+ Channels)"""
    print(f"[*] 正在从 IPTV-org 抓取全量印度频道列表: {IPTV_ORG_IN_URL}")
    try:
        resp = session.get(IPTV_ORG_IN_URL, headers={"User-Agent": USER_AGENT}, timeout=25)
        resp.raise_for_status()
        channels = parse_m3u_content(resp.text, default_group="General")
        print(f"[+] 成功解析到 {len(channels)} 条全量印度频道。")
        return channels
    except Exception as e:
        print(f"[-] 抓取 IPTV-org 印度列表失败: {e}")
        return []


def fetch_language_channels(session: requests.Session, lang_name: str, lang_code: str) -> list[dict]:
    """按语言抓取专属频道列表"""
    url = f"{IPTV_ORG_LANG_BASE}{lang_code}.m3u"
    try:
        resp = session.get(url, headers={"User-Agent": USER_AGENT}, timeout=20)
        if resp.status_code == 200:
            channels = parse_m3u_content(resp.text, default_group=lang_name)
            # Filter specifically for Indian domain / context if needed, or keep all of that Indian language
            return channels
    except Exception as e:
        print(f"[-] 抓取语言 [{lang_name} - {lang_code}] 失败: {e}")
    return []


def load_local_enrichment_channels(repo_root: str) -> list[dict]:
    """从本地已有的 data/real_channels.json 或 data/jtv_raw.m3u8 载入高质量频道"""
    local_channels = []
    
    # 1. Check data/real_channels.json
    real_path = os.path.join(repo_root, "data", "real_channels.json")
    if os.path.exists(real_path):
        try:
            import json
            with open(real_path, "r", encoding="utf-8") as f:
                data = json.load(f)
                for item in data:
                    name = item.get("name")
                    url = item.get("directStreamUrl") or item.get("streamUrl")
                    if name and url:
                        cat = item.get("category", "Entertainment")
                        if "|" in cat:
                            cat = cat.split("|")[-1].strip().title()
                        local_channels.append({
                            "name": clean_channel_name(name),
                            "id": item.get("id", ""),
                            "logo": item.get("logo", ""),
                            "group": cat,
                            "url": url
                        })
            print(f"[+] 从 local real_channels.json 载入 {len(local_channels)} 条高质量频道补充。")
        except Exception as e:
            print(f"[-] 读取 local real_channels.json 出错: {e}")

    # 2. Check data/jtv_raw.m3u8
    jtv_path = os.path.join(repo_root, "data", "jtv_raw.m3u8")
    if os.path.exists(jtv_path) and len(local_channels) < 50:
        try:
            with open(jtv_path, "r", encoding="utf-8") as f:
                content = f.read()
                jtv_list = parse_m3u_content(content, default_group="General")
                local_channels.extend(jtv_list)
                print(f"[+] 从 local jtv_raw.m3u8 补充 {len(jtv_list)} 条频道。")
        except Exception as e:
            print(f"[-] 读取 local jtv_raw.m3u8 出错: {e}")

    return local_channels


def check_stream_alive(channel: dict, timeout: float = 3.5) -> bool:
    """快速轻量检测流连接可用性"""
    url = channel.get("url", "")
    if not url or not url.startswith("http"):
        return False
    try:
        # Some streams only accept GET, or require custom headers
        headers = {"User-Agent": USER_AGENT, "Range": "bytes=0-1024"}
        with requests.get(url, headers=headers, timeout=timeout, stream=True) as r:
            return r.status_code in (200, 206, 301, 302, 307)
    except Exception:
        return False


def validate_streams_concurrently(channels: list[dict], max_workers: int = 20) -> list[dict]:
    """多线程批量检测频道流可用性"""
    print(f"[*] 正在并发检测 {len(channels)} 条频道的连通性 (线程数: {max_workers})...")
    alive_channels = []
    with ThreadPoolExecutor(max_workers=max_workers) as executor:
        future_to_ch = {executor.submit(check_stream_alive, ch): ch for ch in channels}
        for future in as_completed(future_to_ch):
            ch = future_to_ch[future]
            try:
                if future.result():
                    alive_channels.append(ch)
            except Exception:
                pass
    print(f"[+] 测流完成: {len(alive_channels)} / {len(channels)} 条频道存活。")
    return alive_channels


def deduplicate_channels(channels: list[dict]) -> list[dict]:
    """去重逻辑：按 URL 和 频道名称规范化去重"""
    seen_urls = set()
    seen_names = set()
    unique = []
    for ch in channels:
        url = ch.get("url", "").strip()
        name = ch.get("name", "").strip().lower()
        if not url or url in seen_urls:
            continue
        if name in seen_names:
            continue
        seen_urls.add(url)
        seen_names.add(name)
        unique.append(ch)
    return unique


def build_m3u_entry(channel: dict, default_group: str) -> str:
    """生成单条规范的 M3U 条目"""
    name = channel.get("name", "Channel")
    ch_id = channel.get("id") or name
    logo = channel.get("logo") or f"{TVG_LOGO_BASE_URL}{quote(name)}.png"
    group = channel.get("group") or default_group
    url = channel.get("url", "")
    return (
        f'#EXTINF:-1 tvg-id="{ch_id}" tvg-name="{name}" tvg-logo="{logo}" group-title="{group}",{name}\n'
        f'{url}'
    )


def save_playlist_files(
    stem_name: str,
    channels: list[dict],
    txt_output_dir: str,
    m3u_output_dir: str,
    group_title: str
):
    """保存 .txt 和 .m3u 文件"""
    if not channels:
        return

    txt_file = os.path.join(txt_output_dir, f"{stem_name}.txt")
    m3u_file = os.path.join(m3u_output_dir, f"{stem_name}.m3u")

    # TXT format: ChannelName,URL
    txt_lines = [f"{c['name']},{c['url']}" for c in channels]
    with open(txt_file, "w", encoding="utf-8") as f:
        f.write("\n".join(txt_lines) + "\n")

    # M3U format
    m3u_entries = [build_m3u_entry(c, group_title) for c in channels]
    m3u_header = f'#EXTM3U x-tvg-url="{EPG_URL},{ALT_EPG_URL}"\n'
    with open(m3u_file, "w", encoding="utf-8") as f:
        f.write(m3u_header + "\n".join(m3u_entries) + "\n")


def _build_readme_table_rows(repo_root: str, subdir: str, ext: str, updated_at: str) -> str:
    target_dir = os.path.join(repo_root, subdir)
    if not os.path.exists(target_dir):
        return '<tr><td colspan="4">No files found</td></tr>'
    names = sorted([n for n in os.listdir(target_dir) if n.endswith(ext)])
    if not names:
        return '<tr><td colspan="4">No files found</td></tr>'

    rows = []
    for name in names:
        encoded_name = quote(name)
        raw_url = f"{RAW_BASE_URL}/{subdir}/{encoded_name}"
        proxy_url = f"{PROXY_PREFIX}{raw_url}"
        rows.append(
            "<tr>"
            f'<td style="white-space:nowrap;"><b>{name}</b></td>'
            f'<td style="white-space:nowrap;"><a href="{proxy_url}">Download / Stream</a></td>'
            f'<td style="white-space:nowrap;">{updated_at}</td>'
            f'<td><code>{proxy_url}</code></td>'
            "</tr>"
        )
    return "\n".join(rows)


def _build_readme_section_table(repo_root: str, subdir: str, ext: str, updated_at: str) -> str:
    rows = _build_readme_table_rows(repo_root, subdir, ext, updated_at)
    return (
        '<table style="width:100%; table-layout:auto;">\n'
        "<colgroup>\n"
        '<col style="width: 220px;" />\n'
        '<col style="width: 160px;" />\n'
        '<col style="width: 180px;" />\n'
        "<col />\n"
        "</colgroup>\n"
        "<thead>\n"
        "<tr>\n"
        '<th style="white-space:nowrap;">Playlist File</th>\n'
        '<th style="white-space:nowrap;">Fast CDN Link</th>\n'
        '<th style="white-space:nowrap;">Last Updated (IST)</th>\n'
        '<th style="white-space:nowrap;">Direct URL (Copy & Play)</th>\n'
        "</tr>\n"
        "</thead>\n"
        "<tbody>\n"
        f"{rows}\n"
        "</tbody>\n"
        "</table>"
    )


def update_readme_file_list(repo_root: str) -> None:
    """自动将生成的 M3U 和 TXT 文件列表注入或更新到 README.md 中"""
    readme_path = os.path.join(repo_root, README_FILE)
    if not os.path.exists(readme_path):
        print(f"[-] {README_FILE} 不存在，跳过列表更新。")
        return

    with open(readme_path, "r", encoding="utf-8") as f:
        content = f.read()

    updated_at = ist_now().strftime("%Y-%m-%d %H:%M:%S") + " IST"
    m3u_table = _build_readme_section_table(repo_root, "m3u", ".m3u", updated_at)
    txt_table = _build_readme_section_table(repo_root, "txt", ".txt", updated_at)

    m3u_block = f"## 📺 Indian IPTV M3U Playlists\n\n{m3u_table}\n"
    txt_block = f"## 📄 Indian IPTV TXT Playlists\n\n{txt_table}\n"

    section_regex = r"## 📺 Indian IPTV M3U Playlists[\s\S]*?(?=\r?\n## 📄 Indian IPTV TXT Playlists)[\s\S]*?(?=\r?\n---|\Z)"

    if re.search(r"## 📺 Indian IPTV M3U Playlists", content):
        content = re.sub(
            r"## 📺 Indian IPTV M3U Playlists[\s\S]*?(?=\r?\n## 📄 Indian IPTV TXT Playlists)",
            m3u_block.rstrip() + "\n\n",
            content,
            count=1
        )
        content = re.sub(
            r"## 📄 Indian IPTV TXT Playlists[\s\S]*?(?=\r?\n---|\Z)",
            txt_block.rstrip() + "\n",
            content,
            count=1
        )
    else:
        # Append to the bottom of the README
        content += f"\n\n---\n\n{m3u_block}\n{txt_block}\n"

    with open(readme_path, "w", encoding="utf-8") as f:
        f.write(content)
    print(f"[+] {README_FILE} 已成功更新 Indian IPTV 播放列表清单。")


def push_to_github(files: list[str]):
    """将生成的播放列表提交并推送到 GitHub 仓库"""
    existing_files = [f for f in files if os.path.exists(f)]
    if not existing_files:
        print("[-] 没有找到可提交的变更文件，跳过 GitHub 同步。")
        return

    print("\n[*] 正在同步生成的文件到 GitHub 远程仓库...")
    try:
        add_cmd = ["git", "add", "--"] + existing_files
        add_run = subprocess.run(add_cmd, capture_output=True, text=True, encoding="utf-8", errors="ignore")
        if add_run.returncode != 0:
            print(f"[-] git add 失败:\n{add_run.stderr.strip()}")
            return

        check_run = subprocess.run(
            ["git", "diff", "--cached", "--quiet"],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="ignore",
        )
        if check_run.returncode == 0:
            print("[*] 没有新增变更，无需提交。")
            return

        now_str = ist_now().strftime("%Y-%m-%d %H:%M:%S")
        commit_msg = f"{GITHUB_COMMIT_PREFIX} at {now_str} IST"
        commit_run = subprocess.run(
            ["git", "commit", "-m", commit_msg],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="ignore",
        )
        if commit_run.returncode != 0:
            print(f"[-] git commit 失败:\n{commit_run.stderr.strip()}")
            return
        print("[+] git commit 提交成功。")

        push_run = subprocess.run(
            ["git", "push"],
            capture_output=True,
            text=True,
            encoding="utf-8",
            errors="ignore",
        )
        if push_run.returncode != 0:
            print(f"[-] git push 失败:\n{push_run.stderr.strip()}")
            return
        print("[+] 成功推送到 GitHub 远程仓库！")
    except Exception as e:
        print(f"[!] GitHub 推送发生异常: {e}")


def parse_args():
    ap = argparse.ArgumentParser(description="自动抓取印度电视频道并生成分类 TXT / M3U 播放列表。")
    ap.add_argument(
        "--push",
        action="store_true",
        help="生成完成后自动执行 git add/commit/push 同步到 GitHub。"
    )
    ap.add_argument(
        "--check-alive",
        action="store_true",
        help="开启并发连通性测试，自动过滤失效或不可访问的直播流。"
    )
    ap.add_argument(
        "--only-language",
        default="",
        help="仅抓取并生成指定语言频道（例如：--only-language Hindi 或 --only-language Tamil）。"
    )
    ap.add_argument(
        "--only-category",
        default="",
        help="仅生成指定分类频道（例如：--only-category News 或 --only-category Sports）。"
    )
    ap.add_argument(
        "--test",
        action="store_true",
        help="测试模式：只抓取并统计频道信息，不写入本地文件。"
    )
    ap.add_argument(
        "--max-channels",
        type=int,
        default=0,
        help="限制每个分类输出的最大频道数量（默认 0 代表不限制）。"
    )
    return ap.parse_args()


def main():
    args = parse_args()
    script_dir = os.path.dirname(os.path.abspath(__file__))
    repo_root = script_dir  # Files reside in the current repository root
    txt_output_dir = os.path.join(repo_root, "txt")
    m3u_output_dir = os.path.join(repo_root, "m3u")

    session = requests.Session()

    print("=" * 60)
    print(" 🇮🇳 AstraTV - Indian IPTV Auto-Scraper & Playlist Generator")
    print("=" * 60)

    # 1. 抓取全量印度频道
    master_channels = fetch_country_channels(session)

    # 2. 载入本地高质量补全频道 (Star, Sony, Zee, etc.)
    local_enrich = load_local_enrichment_channels(repo_root)
    all_raw = local_enrich + master_channels
    all_unique = deduplicate_channels(all_raw)
    print(f"[+] 合并去重后共有 {len(all_unique)} 个印度频道。")

    # 3. 语言维度频道池
    lang_channel_map = {}
    for lang_name, lang_code in LANGUAGES.items():
        if args.only_language and args.only_language.lower() != lang_name.lower():
            continue
        print(f"[*] 正在获取语言专属源: [{lang_name}] ({lang_code})...")
        lang_chs = fetch_language_channels(session, lang_name, lang_code)
        
        # Combine with matching channels from master list
        matching_from_master = [
            c for c in all_unique 
            if lang_name.lower() in c["name"].lower() or lang_name.lower() in c["group"].lower()
        ]
        
        if lang_name == "English":
            # 过滤英语频道，只保留印度相关英语频道 / Keep Indian English channels only
            combined_lang = [
                c for c in lang_chs 
                if ".in" in c.get("id", "").lower() or any(k in c["name"].lower() for k in [
                    "times now", "india today", "republic", "ndtv", "wion", "dd india", 
                    "mirror now", "cnn-news18", "newsx", "et now", "cnbc", "zee business"
                ])
            ] + matching_from_master
        else:
            combined_lang = lang_chs + matching_from_master

        combined_lang = deduplicate_channels(combined_lang)
        lang_channel_map[lang_name] = combined_lang
        print(f"    -> [{lang_name}] 获得 {len(combined_lang)} 个频道")

    # 4. 分类维度频道池 (News, Sports, Entertainment, Movies, etc.)
    genre_channel_map = {}
    for genre in GENRES:
        if args.only_category and args.only_category.lower() != genre.lower():
            continue
        genre_chs = [
            c for c in all_unique
            if genre.lower() in c["group"].lower() or genre.lower() in c["name"].lower()
        ]
        genre_channel_map[genre] = genre_chs

    # 测试模式输出
    if args.test:
        print("\n[*] 测试统计结果:")
        print(f"  - 全量总计: {len(all_unique)} 条频道")
        print("  - 各语言分布:")
        for k, v in lang_channel_map.items():
            print(f"    * {k}: {len(v)} 频道")
        print("  - 各类型分布:")
        for k, v in genre_channel_map.items():
            print(f"    * {k}: {len(v)} 频道")
        return

    # 5. 准备输出目录
    os.makedirs(txt_output_dir, exist_ok=True)
    os.makedirs(m3u_output_dir, exist_ok=True)
    if not args.only_language and not args.only_category:
        clear_output_files(txt_output_dir, m3u_output_dir)

    # 6. 生成语言播放列表
    total_saved_files = 0
    for lang_name, channels in lang_channel_map.items():
        if not channels:
            continue
        if args.check_alive:
            channels = validate_streams_concurrently(channels)
        if args.max_channels > 0:
            channels = channels[:args.max_channels]
        save_playlist_files(
            stem_name=f"India_{lang_name}",
            channels=channels,
            txt_output_dir=txt_output_dir,
            m3u_output_dir=m3u_output_dir,
            group_title=f"India | {lang_name}"
        )
        total_saved_files += 2

    # 7. 生成分类播放列表
    for genre_name, channels in genre_channel_map.items():
        if not channels:
            continue
        if args.check_alive:
            channels = validate_streams_concurrently(channels)
        if args.max_channels > 0:
            channels = channels[:args.max_channels]
        save_playlist_files(
            stem_name=f"India_{genre_name}",
            channels=channels,
            txt_output_dir=txt_output_dir,
            m3u_output_dir=m3u_output_dir,
            group_title=f"India | {genre_name}"
        )
        total_saved_files += 2

    # 8. 生成全量主播放列表 (All India & Top India)
    if not args.only_language and not args.only_category:
        main_list = all_unique
        if args.check_alive:
            main_list = validate_streams_concurrently(main_list)
        save_playlist_files(
            stem_name="India_All",
            channels=main_list,
            txt_output_dir=txt_output_dir,
            m3u_output_dir=m3u_output_dir,
            group_title="India | All Channels"
        )
        # Top 100 Channels
        top_list = main_list[:100]
        save_playlist_files(
            stem_name="India_Top",
            channels=top_list,
            txt_output_dir=txt_output_dir,
            m3u_output_dir=m3u_output_dir,
            group_title="India | Top Channels"
        )
        total_saved_files += 4

    # 9. 更新 README 文件列表
    update_readme_file_list(repo_root)

    # 10. 收集生成文件列表以供 Git 提交
    generated_files = []
    generated_files.extend(
        [os.path.join("txt", f) for f in os.listdir(txt_output_dir) if f.endswith(".txt")]
    )
    generated_files.extend(
        [os.path.join("m3u", f) for f in os.listdir(m3u_output_dir) if f.endswith(".m3u")]
    )
    generated_files.append(README_FILE)

    print("\n" + "=" * 60)
    print(f"🎉 处理完成！共生成/更新 {len(generated_files) - 1} 个播放列表文件。")
    print(f"📁 TXT 目录: {txt_output_dir}")
    print(f"📁 M3U 目录: {m3u_output_dir}")
    print("=" * 60)

    # 11. Git 推送 (如果传入了 --push)
    if args.push:
        print("\n[*] 准备执行 GitHub 自动同步推送...")
        push_to_github(generated_files)
    else:
        print("\n[*] 提示: 本地文件已生成，如需自动推送到 GitHub，可附带 --push 参数。")


if __name__ == "__main__":
    main()
