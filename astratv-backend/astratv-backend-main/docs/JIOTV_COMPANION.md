# JioTV Provider & Companion Architecture

AstraTV implements the standard dual-mode JioTV provider architecture inspired by [JioTV Go](https://github.com/JioTV-Go/jiotv_go) and [JioTV-AndroidTV](https://github.com/F-e-n-y-x/JioTV-AndroidTV-).

---

## 1. Native Dynamic Jio Provider (Built-in)

AstraTV includes an integrated **Dynamic Jio Provider Adapter** (`jio_provider.js`):

- **Dynamic Channel Catalogue:** Automatically fetches all **1,050+ official live channels** directly from Jio CDN (`apis/v3.1/getMobileChannelList`) with categories (Entertainment, Movies, Sports, News, Music, Kids, etc.), languages (Hindi, English, regional), HD flags, and channel logos.
- **Disk Cache & Fast Boot:** Caches the catalogue in `data/jio_dynamic_channels.json` for 0ms startup times, with automatic background stale-while-revalidate every 12 hours.
- **SMS OTP Authentication:** Clean 2-step OTP flow (`/api/jio/send-otp` & `/api/jio/verify-otp`) using your 10-digit Jio number.
- **Session & Token Auto-Refresh:** Implements `/tokenservice/apis/v1/refreshtoken` to automatically renew session tokens when streams expire or credentials become stale.
- **Dynamic EPG:** Real-time program schedules (`/api/jio/epg/:channelId`) fetched from Jio CDN (`apis/v1.3/getepg/get`) with poster thumbnails, descriptions, and start/end time markers.
- **Zero Token Leakage:** All tokens remain strictly inside local `data/jio_auth.json` on your device. Tokens are never proxied to third parties.

---

## 2. External JioTV Go Companion Bridge (Optional)

If you prefer to run a standalone [JioTV Go](https://github.com/JioTV-Go/jiotv_go) instance as a companion service, AstraTV supports it out of the box.

Edit `data/jiotv_companion_config.json`:

```json
{
  "enabled": true,
  "baseUrl": "http://127.0.0.1:5001",
  "requestTimeoutMs": 8000,
  "cacheTtlMs": 120000
}
```

When enabled and reachable:
- AstraTV bridges catalogue and stream requests through the companion service.
- If disabled or unreachable, AstraTV seamlessly defaults to its native Dynamic Jio Provider.

---

## 3. Provider Distinction: JioTV vs. Jio TV Plus

| Feature | JioTV (Official Dynamic Provider) | Jio TV Plus (Community Scraper) |
| :--- | :--- | :--- |
| **Catalog** | 1,050+ Live Channels (Direct Jio CDN) | 1,200+ Scraped Clearkey channels |
| **Authentication** | Official Jio OTP SMS (`+91` number) | None (Uses community keys) |
| **EPG** | Official Live Program Schedules (v1.3) | Synthetic / None |
| **Stability** | High (Direct Jio CDN authorized streams) | Variable (Depends on external scrapers) |
| **Security** | Zero third-party relay token leakage | Relies on community Clearkey relays |
