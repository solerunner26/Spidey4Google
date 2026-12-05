Vertical Rescue 3.1.0 — Gemini Neon (Google Pixel 10 Pro · Android 14–18 Beta 1)

A battery-reactive 4K 3D-lit Live Wallpaper, Smart Hybrid Screen Saver, True Black Charging AOD, and In-App GitHub Self-Updater engineered for Google Pixel 10 Pro (1280 x 2856 20:9 Super Actua OLED, Android 14 / 15 / 16 / 17 / 18 Beta 1 DP2.261120.006).

Pixel 10 Pro Setup (Lock Screen Wallpaper + Screen Saver + Charging AOD)
1. Copy downloads/app-debug.apk to your Pixel 10 Pro and install it via Files.
2. Open Vertical Rescue Studio:
   - Preview all 4 surfaces (Lock, Charge AOD, Saver, Home) and tap "Safe Zones" to verify alignment with Pixel 10 Pro's camera cutout, Lock Clock, and Ultrasonic Fingerprint Sensor.
   - Tap the stage or the three choreography buttons (Dive Catch, Web Shot, Charge Surge) to preview every rescue animation.
3. Tap "Set Live Wallpaper" -> tap "Set wallpaper" -> choose "Home and lock screens" (or "Lock screen" if you want Lock Screen only).
   - Waking to Lock Screen triggers Spider-Sense + headfirst Dive Catch.
   - Unlocking triggers the braided silk Web-Shot rescue.
   - Plugging in USB-C or Qi2 / Pixel Stand triggers an instant Plasma Charge Surge.
4. Tap "Charging AOD / Saver" -> enable "Use screen saver" -> select "Vertical Rescue" -> set When to start: "While charging" (or "While docked or charging").
   - Default "Hybrid -> AOD" mode plays 20 seconds of full-color Gemini Neon when charging starts, then cross-dissolves into True Black Bi-Chromatic Charging AOD (>94% pure black off pixels + Pixel Ambient Clock + Lissajous anti-burn-in orbit), and celebrates at 100% ("GOTCHA, TIGER").
   - Switch anytime between "Hybrid -> AOD", "AOD Always", and "Full Neon" right inside Vertical Rescue Studio or via the gear icon in Pixel Screen Saver settings.

Local Build & Test
- JDK 17 or 21, Android SDK Platform 36, Build-Tools 36.0.0:
  ./gradlew testDebugUnitTest lintDebug assembleDebug
- Rebuild 4K character textures, 3D GLB normal maps & AOD line art from tools/source/:
  python tools/process_art.py
