# OppoCam Wear (Pixel Watch 5 ↔ Oppo Find X9 Pro)

A Wear OS camera remote built from scratch for **Pixel Watch 5** and **Oppo Find X9 Pro**, designed with **Material 3 Expressive** (both Wear OS & Android) and a minimal, gesture-first live viewfinder.

## Architecture (Hybrid Mode)

| Module | Package / Role |
| :--- | :--- |
| `:wear` | Pixel Watch 5 app — Wear Compose Material 3 Expressive (`1.5.6`), full-bleed circular live viewfinder, rotary crown zoom with haptics, gestures, morphing shutter button & countdown ring. |
| `:mobile` | Oppo Find X9 Pro companion app — Material 3 Expressive (`1.5.0`, Dynamic Color, `MotionScheme.expressive()`), Stock Oppo Camera bridge (`AccessibilityService` + `Shizuku` + `MediaProjection`), and Instant `CameraX 1.5` fallback engine. |
| `:shared` | Shared Wearable Data Layer protocol, state models, commands, and length-prefixed JPEG viewfinder framing. |

### Two Camera Engines
1. **Stock Oppo Mode (Default):** Controls `com.oplus.camera` directly so you keep 100% of the Find X9 Pro's Hasselblad color science, HDR, and telephoto processing.
   - **Shizuku active:** Zero-popup live viewfinder (`screencap`), reliable background camera launch, and Volume-Down shutter fallback.
   - **12 FPS Cast (`MediaProjection`):** Optional higher-framerate live stream (Shizuku automatically grants `PROJECT_MEDIA` appop).
   - **Post-shot preview:** Automatically watches `MediaStore` and pushes newly captured photos to your watch.
2. **Instant CameraX Mode:** Direct CameraX 1.5 engine with ~13 FPS zero-popup live viewfinder, smooth multi-lens zoom (`0.6x`–`10x`), photo & 1080p video recording, and front/back flip.

## Pixel Watch 5 Gesture & Crown Controls
- **Rotate Crown:** Smooth zoom (`0.6x` ↔ `10x`) with haptic ticks & auto-fading zoom pill
- **Double-tap viewfinder:** Flip Front ↔ Back camera
- **Swipe Left / Right:** Toggle Photo ↔ Video
- **Swipe Up:** Open Material 3 Expressive Quick Controls drawer (Timer `Off / 3s / 10s`, Engine Mode, Live Viewfinder toggle)
- **Single tap viewfinder:** Show / hide minimal HUD pills
- **Bottom Left thumbnail:** Open full-screen last captured photo preview

## Build & Install

> Both APKs share the same `applicationId` (`com.oppocam.wear`) and must be signed with the same keystore so Google Play Services Wearable Data Layer can pair them.

```bash
./gradlew :mobile:assembleDebug :wear:assembleDebug
```

Install on your Oppo Find X9 Pro and Pixel Watch 5:
```bash
# Phone (via USB / wireless ADB)
adb -s <PHONE_SERIAL> install -r mobile/build/outputs/apk/debug/mobile-debug.apk

# Pixel Watch 5 (via Wireless Debugging ADB)
adb -s <WATCH_SERIAL> install -r wear/build/outputs/apk/debug/wear-debug.apk
```

### One-Time Oppo Find X9 Pro Setup
1. Open **OppoCam Wear** on your Find X9 Pro.
2. **Shizuku (Recommended):** Start Shizuku and tap **Authorize** in OppoCam Wear.
3. **Accessibility:** Tap **Open Settings** → enable **OppoCam Stock Camera Bridge** *(for sideloaded APKs on Android 13+, first tap App Info → `⋮` → Allow restricted settings)*.
4. **Permissions:** Grant Camera, Microphone, Notifications, and Photos.
5. **ColorOS Battery:** Tap **App Info** → Battery Usage → **Allow background activity**.
