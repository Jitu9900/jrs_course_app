# JRS Course App v2 (Complete Flutter Source Code)

`dl.py` ke exact API headers aur `edge-cache-token` logic ke saath updated.

## Kya Fix Kiya Gaya Hai (403/404 Prevention)
1. **Local HLS Proxy (`LocalHlsProxy`)**: Video player (`mpv` / `media_kit`) har `.ts` segment par aksar `Referer`, `User-Agent`, `Accept-Encoding: identity`, ya `?edge-cache-token=` drop kar deta hai. Ab app me built-in loopback proxy laga hai jo `.m3u8` aur har ek `.ts` segment ko exact headers aur token ke saath fetch karta hai.
2. **TokenPool Fallback**: Bilkul `dl.py` ki tarah `pool[base]` aur `pool["*"]` fallback add kiya gaya hai.
3. **Exact Headers**:
   - `Referer: https://player.akamai.net.in/`
   - `User-Agent: Dalvik/2.1.0 (Linux; U; Android 16; RMX5110 Build/BP2A.250605.015)`
   - `Accept-Encoding: identity`
4. **Playlist Retry**: Agar original playlist URL 200 na de, to automatically `base_url?edge-cache-token=<tok>` par retry karta hai.

## Build APK (GitHub Actions)
1. ZIP extract karke saari files (`.github/workflows/build_apk.yml` samet) GitHub repo me push karein.
2. **Actions** tab me `Build Android APK` workflow run hoga.
3. **Artifacts** se `jrs-course-app-v2-release` download karke APK install karein.
