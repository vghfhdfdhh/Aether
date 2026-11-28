# Aether for Android

A native Android Studio project for **two separate app editions**:

- **Aether Free** — package `com.presssix.aether.free`, maximum 50 saved audio files.
- **Aether Pro** — package `com.presssix.aether.pro`, unlimited saved audio files.

The editions are built from one codebase using Gradle product flavors. They install side-by-side. Pro is a separate unlocked APK intended for people who have purchased the $5 lifetime edition through the PressSix Telegram community.

## Features in this source project

- Android Sharesheet receiver for `text/plain`, `audio/*`, and `video/*` from other apps, including TikTok where Android exposes a share target.
- Imports audio files the user shares or selects.
- Extracts an audio track from a video file the user explicitly shares or selects, then saves it as an M4A file.
- Stores imported audio in the app library and publishes a copy to `Music/Aether` using Android MediaStore.
- Saves TikTok URLs as bookmarks when TikTok shares a link rather than the actual media file.
- Four sections: Library, Effects, Settings, Support.
- Dark and white themes.
- Custom photo and looping muted-video backgrounds.
- Rain and snow overlays with speed and intensity sliders.
- Translucent frosted-glass style bottom navigation and spring/fade transitions.
- Telegram support/purchase link: https://t.me/presssix

## Important limitation: TikTok link sharing

TikTok commonly shares a URL, not a raw audio/video file. When Aether receives only a URL, it saves the link as a bookmark; it **does not scrape TikTok, bypass platform restrictions, or download protected audio from a link**. To save audio, share an actual audio/video file that Android makes available, or use Import to select a media file you own or are permitted to extract audio from. Some video codecs cannot be remuxed by Android's `MediaMuxer`; those imports will show an error instead of producing a broken file.

Aether does not copy TikTok's proprietary music catalogue, effects, or AR filters.

## Build both apps

1. Install the latest stable Android Studio and its Android SDK Platform 35.
2. Open this folder (`AetherAndroid`) in Android Studio.
3. Allow Gradle sync to download the Android Gradle Plugin and Compose dependencies.
4. In Android Studio, open **Build → Select Build Variant**.
5. Select `freeDebug` and choose **Build → Build APK(s)**. The APK is normally created at:
   `app/build/outputs/apk/free/debug/app-free-debug.apk`
6. Repeat with `proDebug`. The APK is normally created at:
   `app/build/outputs/apk/pro/debug/app-pro-debug.apk`
7. Install the Free or Pro APK on the phone. Because the package IDs differ, both editions can be installed at once.

You can also build from a terminal after Gradle is configured on your computer:

```powershell
gradle assembleFreeDebug
gradle assembleProDebug
```

## Android compatibility

- Minimum Android version: Android 10 (API 29).
- Compile/target SDK: 35.
- Java/Kotlin target: 17.
- Uses Android MediaStore, MediaExtractor and MediaMuxer APIs.

## Product and support notes

The $5 lifetime offer and the Telegram destination are shown in the app. No payment processor, entitlement server, receipt verification, or 24/7 support operation is included in this source code. The Pro variant is a separately built unlocked APK; distribute it only to customers who have purchased it. Configure the actual payment and support process with PressSix before advertising those services as available.

## Verification status

This is a source project, not a prebuilt APK. It has not been compiled or tested on a physical Samsung Galaxy A56 5G in this environment. Test incoming share intents with both a TikTok URL and an actual local media file before public release.
