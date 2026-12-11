# NIGHT TUNER — Luxury Edition

An offline-first Android guitar tuner, metronome and practice timer with a black-and-gold luxury design.

## Features
- Chromatic pitch detection (YIN algorithm — stable on low guitar strings)
- Note, frequency, cents deviation, tighten/loosen guidance, and a highlighted standard-string row (E2 A2 D3 G3 B3 E4)
- Metronome 30–250 BPM with tempo names (Largo … Presto), ± buttons, 2/4 · 3/4 · 4/4 · 6/4
- Practice timer with a golden progress ring; metronome and timer keep running when you switch tabs
- Three luxury themes: Noir & Gold, Midnight Sapphire, Champagne Ivory (choice is remembered)
- Custom gold tuning-fork launcher icon, edge-to-edge display
- No internet permission — only the microphone

## Get the APK

### Option A — GitHub (no installation needed)
1. Create a new repository on github.com and upload this whole folder.
2. Open the **Actions** tab → **Build Android APK** → **Run workflow**.
3. When it finishes (about 5 minutes) download `NightTuner-debug-apk` from the run page, unzip it, and install `app-debug.apk` on your phone.

### Option B — Android Studio
Open the folder in Android Studio (Ladybug or newer), let Gradle sync, then **Build ▸ Build APK(s)**.
The APK appears in `app/build/outputs/apk/debug/`.

### Option C — Command line
```
./gradlew assembleDebug
```

Requirements: JDK 17, Android SDK 35. Minimum Android version: 8.0 (API 26).
