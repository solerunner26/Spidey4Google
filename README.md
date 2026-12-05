# Spidey4Google — Vertical Rescue 3.1.0 (Pixel 10 Pro · Android 14–18 Beta 1)

A **4K 3D-relief normal-mapped** Live Wallpaper, Smart Hybrid Screen Saver, **True Black Charging AOD**, and **In-App GitHub Self-Updater** built for **Google Pixel 10 Pro** (`1280 × 2856` 20:9 Super Actua LTPO OLED, verified for **Android 14–18 Beta 1 / DP2.261120.006**).

### Highlights in 3.0
- **4K-Class Character Remaster & 3D GLB Relief Shading:** Zero-halo `1168 × 2776` Spider-Man (raised gunmetal web seams, 3D ballistic hex weave, silver micro-mesh lenses) + `1301 × 2203` Nano Banana color-fused MJ, paired with real 3D surface normal maps (`hero_norm`, `mj_norm`) extracted from the sculpted `.glb` relief meshes.
- **Zero-Banding AGSL Volumetric Atmosphere:** Continuous floating-point Crimson, Electric Cobalt, and Violet-Gold Fusion shaders with sub-LSB triangular dithering (`±1/255`) — zero 8-bit Mach banding on Pixel 10 Pro OLED.
- **Pixel 10 Pro Safe-Zone Framing:** Lock Screen rescue action (`21.2%–73.8%` height) clears the top camera punch-hole, Pixel Dynamic Lock Clock, and **Ultrasonic Fingerprint Sensor (`76%–84%`)**, placing the sleek battery capsule cleanly at `91.6%` between bottom lock shortcuts.
- **3-in-1 Surfaces & Choreographies:**
  1. **Lock & Home Live Wallpaper (`SpideyWallpaperService`):** Per-engine timelines play **Dive Catch** on wake to Lock Screen, **Braided Silk Web-Shot** on unlock to Home Screen, and **Plasma Charge Surge** the instant USB-C / Qi2 wireless power connects.
  2. **Smart Hybrid Screen Saver & Charging AOD (`SpideyDreamService`):** Plays a 20s vibrant Gemini Neon showcase when plugged in, then cross-dissolves smoothly into **True Black Bi-Chromatic Charging AOD** (`>94%` pure `#000000` off pixels, rose-silver & ice-cyan neon line art, Pixel Ambient Clock & Date, and Lissajous anti-burn-in pixel shift).
  3. **Interactive Pixel 10 Pro Studio (`MainActivity`):** Live 4-surface switcher (`Lock`, `Charge AOD`, `Saver`, `Home`), Pixel 10 Pro hardware safe-zone blueprint overlay, tactile choreography triggers, battery physics simulator, 3D tilt parallax toggle, and one-tap system setup buttons.

### Quick Links
- [Installable Debug APK](downloads/app-debug.apk)
- [Setup & Build Guide](README.txt)
- [Kotlin Source](app/src/main/java/studio/verticalrescue)
- [4K Asset & 3D Normal Pipeline](tools/process_art.py)
- [GitHub Actions APK Build](.github/workflows/build-apk.yml)
