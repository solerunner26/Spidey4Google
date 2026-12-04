Vertical Rescue 2.0 | Pixel 10 Pro and newer, Android 17

A battery-driven live wallpaper, charging screen saver and always-on outline for Google Pixel 10 Pro / 11 Pro on Android 17 (minimum Android 16, target API 37).

What's new in 2.0
- Sharper art: Spider-Man rebuilt at 3x resolution with the light halo removed; MJ made fully opaque. Both are pre-scaled to the exact screen size at runtime, with rim lighting and a specular sweep (tools/process_art.py regenerates the textures).
- Real Spider-Man web: a twisted multi-fibre silk cord with loose fibrils, a sticky web splat on MJ's wrist, the line Spider-Man hangs from running off the top of the screen, frayed ends when it snaps, and a giant orb web in the background.
- Battery distance: 100% = hands clasped, draining = they drift apart (and recede). Charging sends energy pulses down the web; at 15% or less while unplugged the web snaps.
- Lock / unlock rescues: waking to the lock screen plays the dive catch (spider-sense, afterimage dive, catch burst). Unlocking plays the web rescue (web snaps, MJ falls, Spider-Man fires a new web and yanks her up). Both run at full display refresh rate.
- Battery % shows on the lock screen and screen saver only, never on the home screen, so it never sits under app icons.
- Dark, light or follow-system theme; the wallpaper tells the launcher which text colour to use.
- Always-on outline: white line art on pure black, drawn when the system shows the wallpaper while dozing, and available as the charging screen saver style.

Install the included build
1. Copy app-debug.apk to your Pixel and open it using Files.
2. If Android prompts, allow Files to install this package and confirm Install.
3. Open Vertical Rescue. Drag Preview battery and switch Charging / Unplugged to explore the animation. Preview changes simulate power only inside the app.
4. Tap Set wallpaper. Confirm in the Android preview and choose the home screen or home and lock screens from the destinations the Pixel offers.
5. Tap Screen saver setup. Enable the screen saver, choose Vertical Rescue, and select charging or docked in the system activation settings. Use the system preview to test it.
6. Tap Dark theme or Light theme to switch appearance. Your selection applies to all three surfaces. Before your first selection, the app follows the system theme.

Build on GitHub and download the APK
1. Extract the project ZIP. Place its contents at the root of your GitHub repository, including the hidden .github folder, gradlew, gradlew.bat, and gradle/wrapper.
2. Open Actions and select Build Android APK. Pushes trigger a build. To start one manually, choose Run workflow on your default branch.
3. Open the successful run. Under Artifacts, download app-debug.
4. Extract the downloaded artifact ZIP. The installable file inside is app-debug.apk. Debug builds signed on different machines or fresh runners can have different signing keys.

Build locally
1. Open the extracted project folder in Android Studio. Use JDK 17 or 21 with Android SDK platform 36 and build-tools 36.0.0.
2. On Windows, run gradlew.bat :app:assembleDebug. On macOS or Linux, run chmod +x gradlew and then ./gradlew :app:assembleDebug.
3. Find the APK in app/build/outputs/apk/debug/app-debug.apk.

Artwork and motion
The original PNGs are in app/src/main/res/drawable-nodpi. The matching relief GLBs are in app/src/main/assets. Prelit texture variants use the front relief depth to shade the original cutouts. The app composites these textures with soft, diagonal shadows, radial auras, and masked moving highlights. It uses a 2.5D renderer designed for the reference angle.
The fingertip gap tracks battery percentage in both directions. Charging energizes the web. Above 55%, a violet fusion core fades in. At 15% or below while unplugged, the web separates into two crimson ends. The sandbox uses simulated readings. Both Android services use the device battery broadcast.
The wallpaper schedules up to 30 frames per second while visible. The sandbox and dream synchronize drawing with the display. Micro-drift moves the HUD and artwork. Actual frame rate and power use depend on the device.

Lock and unlock motion (1.1)
Choose Home screen and lock screen in the Android wallpaper picker. Wake the locked screen to see the web pull MJ toward Spider-Man. Unlock to the home screen to reverse their motion. When the display is off, Android cannot show the animation. If unlocking returns to another app, the home wallpaper becomes visible when you return home. The wallpaper has no percentage or status text. The screen saver and test sandbox retain the battery HUD.

Artwork prompts used with the built-in image generator
MJ was accepted. The Spider-Man generation was rejected. Version 1.1 renders Spider-Man using the original texture with an Android suit material.

Edit the supplied spider_man image into a high-resolution cinematic photorealistic standalone character sprite for a Pixel phone wallpaper. Match the EXACT orientation, silhouette, foreshortened overhead camera angle and pose. Fill a tall portrait canvas with the entire figure. Transparent background, clean alpha, no web line, no cast shadow, no floor or glow. Preserve Spider-Man's inverted diving pose, red/navy suit and downward reaching fist. Refine the suit with fine woven panels, raised black web seams, clean black eye frames and silver eye lenses. Render authentic new fine detail, realistic proportions and polished studio lighting, crisp antialiased silhouette. No text.

Edit the supplied mj image into a high-resolution cinematic photorealistic standalone character sprite for a Pixel phone wallpaper. Match the EXACT orientation, silhouette, foreshortened overhead camera angle and pose. Fill a tall portrait canvas with the entire figure. Transparent background, clean alpha, no web line, no cast shadow, no floor or glow. Preserve adult blonde MJ's teal coat, reaching hand at the top, windblown individual hair strands, expressive natural face, detailed fingers and boots. Render authentic new fine detail, realistic proportions and polished studio lighting, crisp antialiased silhouette. No text.
