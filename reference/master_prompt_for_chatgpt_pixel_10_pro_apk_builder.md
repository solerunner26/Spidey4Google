# Master Prompt: Build Complete Pixel 10 Pro Android APK ("Vertical Rescue — Gemini Neon")

Copy and paste the prompt below directly into ChatGPT (attach your `Vertical Rescue - Gemini Neon.zip` and reference `.mp4` clip alongside it):

---

### 📋 COPY THIS PROMPT TO CHATGPT:

> **Role:** Act as a Senior Android Graphics Engineer & Technical Artist. Build a complete, ready-to-compile Android Studio project (with a GitHub Actions workflow `.github/workflows/build-apk.yml` that outputs a downloadable `app-debug.apk`) targeting **Google Pixel 10 Pro (Android 15/16, 20:9 OLED display)**.
>
> **Important Constraint on Artwork:** Do **NOT** draw naive, flat, or procedural stick-figure/geometric characters. Use the high-detail character assets I have attached (`Characters/Spider-Man.png`, `Characters/MJ.png`, `Characters/Spider-Man relief.glb`, and `Characters/MJ relief.glb`) and match the exact dramatic aerial composition, anatomy, and diagonal cast drop-shadow style from my attached reference `.mp4` video (hero diving headfirst from the top reaching down; heroine falling below reaching up).
>
> **Core App Architecture (3-in-1):**
> 1. **`DreamService` (Android Screen Saver):** Runs automatically when the Pixel 10 Pro is charging or docked.
> 2. **`WallpaperService` (Live Wallpaper):** Runs on the Lock Screen and Home Screen when unplugged so I can see the battery drain behavior live.
> 3. **`MainActivity` (Interactive Test Sandbox & Setup Launcher):** Includes a live preview canvas with a `0%–100%` battery slider, Charging/Unplugged toggle, Dark/Light theme toggle, and one-tap buttons to open Pixel Wallpaper & Screen Saver settings.
>
> **Visual, Shading & Animation Requirements:**
> 1. **Glowing Red & Blue Modern Neon Aura:**
>    - Volumetric Crimson Red (`#FF1744`) radial neon glow behind the top diving hero.
>    - Volumetric Electric Cobalt Blue (`#00B0FF`) radial neon glow behind the bottom falling heroine.
>    - When battery exceeds `55%`, blend a Violet-Magenta (`#D946EF`) fusion core glow between their reaching hands.
> 2. **3D Relief, Embossing, Cast Shadow & Metallic Shine:**
>    - Render a soft diagonal cast drop-shadow behind both characters onto the background plane to preserve the floating aerial depth from the reference video.
>    - Apply an embossed rim-highlight and a smooth, continuous metallic specular shine sweep (`SRC_ATOP` animated gradient pass) across the characters and the battery HUD.
> 3. **Dynamic Battery Physics & Web Tether:**
>    - **While Charging (`0% → 100%`):** Smoothly pull both characters closer together until their fingertips nearly touch at `100%`. Draw a glowing neon web strand connecting their hands with animated cyan-white energy pulses traveling along the web.
>    - **While Unplugged / Discharging (`100% → 0%`):** Gradually drift both characters apart with subtle aerodynamic sway. At **`≤ 15%` unplugged**, snap the web into two swaying crimson strands.
> 4. **Adaptive Dark & Light Modes + OLED Protection:**
>    - **Dark Mode:** True AMOLED Obsidian Black (`#020206`) with high-intensity neon auras and subtle micro-drift burn-in protection.
>    - **Light Mode:** Clean Studio Pearl White (`#F8FAFC`) matching the crisp look of the reference video with realistic soft shadows.
> 5. **Embossed Battery `%` & Creative Marvel Status HUD:**
>    - Large embossed battery percentage at the bottom with an animated red-to-white-to-blue metallic shine sweep.
>    - Dynamic status subtitle:
>      - Charging: `"WEB LOCKED"` (`<40%`), `"THWIP! HANG ON"` (`40–79%`), `"REELING IN"` (`80–98%`), `"GOTCHA, TIGER"` (`99–100%`).
>      - Unplugged: `"SWINGING FREE"` (`50–100%`), `"LOSING TENSION"` (`16–49%`), `"WEB SNAPPED!"` (`0–15%`).
>
> **Deliverable:** Generate all project files (`build.gradle.kts`, `AndroidManifest.xml`, `SpideyNeonRenderer.kt`, `SpideyDreamService.kt`, `SpideyWallpaperService.kt`, `MainActivity.kt`, and `.github/workflows/build-apk.yml`) packaged in a single downloadable `.zip` with my attached character assets placed in `app/src/main/res/drawable-nodpi/` (`spider_man.png` and `mj.png`) and `app/src/main/assets/`, plus step-by-step instructions to download the compiled `app-debug.apk`.