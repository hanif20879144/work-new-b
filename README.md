# Game Builder (free Android APK + AAB with AdMob, Push Notifications & Custom Tabs)

Turn a web app or game made in Google AI Studio into an Android app with **AdMob**, **Firebase Cloud Messaging (push notifications)**, and **Chrome Custom Tabs**. No Android Studio, no PC setup: GitHub Actions builds it for free.

## Files for you (folder `prompts`)
- `1_AI_Studio_Prompt_Color_Sort.txt`: copy and paste into Google AI Studio (Build) to make the Color Sort game.
- `File_For_Claude_-_Game_Maker_Helper.md`: attach to Claude (claude.ai) to make ANY other game prompt and to get help with every step and problem.

## Setup Steps
1. **Use this template** > Create a new repository (**Private**).
2. Upload the ZIP from AI Studio (Code > Export > Download as .zip) into the `game` folder. No need to extract it.
3. Edit `app.json`: app name, package id (`com.yourname.appname` — never change it later), version.
4. **Firebase Push Notifications**:
   - Create an Android app in Firebase Console using the **exact same `packageId`** from `app.json`.
   - Download `google-services.json` and commit it to the **root** of this private repository.
   - The GitHub Actions build checks for `google-services.json`, fails with a clear message if it is missing, and copies it into `app/android/app/google-services.json` before building.
5. Edit `admob.json`: your AdMob **App ID**, **Banner ID**, **Rewarded ID** (Interstitial optional). `"testAds": true` shows only test ads (testing); set it to `false` for real ads.
6. Optional: upload your own `icon.png` (1024x1024).
7. Actions > **Build App** > Run workflow. After about 10 minutes download:
   - `app-release-apk` for your phone
   - `app-release-aab` for Google Play
   - `signing-key-backup` (first build only): save it in Google Drive. Keep this repository **Private**.

## What is included in `window.GameBridge`

### Ads & App Lifecycle (existing)
- `showBanner()`, `hideBanner()`, `showInterstitial()`, `showRewarded()`, `exitApp()`, `config`
- Events: `gamebridge:banner`, `gamebridge:back`, `gamebridge:pause`, `gamebridge:resume`

### Push Notifications (Firebase Cloud Messaging)
- `requestNotificationPermission(): Promise<boolean>` — requests `POST_NOTIFICATIONS` on Android 13+; returns `true` on older versions.
- `getNotificationPermission(): Promise<"granted" | "denied" | "default">`
- `getFcmToken(): Promise<string | null>` — returns the current (or saved) FCM token.
- `openNotificationSettings(): void` — opens the app's Android notification settings screen.
- Events:
  - `gamebridge:token` (`detail: { token }`) — fired when Firebase issues or refreshes a token.
  - `gamebridge:push-open` (`detail: { screen, ref, link }`) — fired once the WebView is ready when a user taps a notification (foreground, background, or cold start).
- Defaults: channel ID `"default"` (**DailyDrop alerts**), monochrome bell icon (`ic_stat_notification`), accent color `#6C3CF0`. Optional notification images download safely with a 5-second timeout and size limit.
- Privacy/security: FCM tokens are logged only in **debug** builds (`BuildConfig.DEBUG`), never in release builds. ProGuard/R8 keep rules for Firebase, Custom Tabs, and the native bridge are included automatically.

### Chrome Custom Tabs
- `openLink(url: string): void` — opens `http://` or `https://` links inside the app using Chrome Custom Tabs (`#6C3CF0` toolbar, title shown, read-only URL bar). Falls back to the system browser if Custom Tabs are unavailable. Non-HTTP(S) URLs are ignored.

## Local Status Preview
Run `npm run dev` (no extra packages needed) to view the builder readiness page on port `3000`.

## Update the app
Change the game files, increase `versionCode` in `app.json` (1 > 2 > 3...), and run **Build App** again.

## Quick Push Test Checklist
1. Build the APK and install it on an Android phone.
2. Call `window.GameBridge.requestNotificationPermission()` and accept it.
3. Verify `window.GameBridge.getFcmToken()` returns a token (in debug builds, it also prints to Logcat under `DailyDropFCM` / `GameBridgeNative`; release builds do not log it).
4. In Firebase Console > Messaging, send a test message with custom data keys `screen`, `ref`, and `link` to that token.
5. Test tapping the notification with the app in the **foreground**, **background**, and **killed** (swiped away) — confirm `gamebridge:push-open` fires with the right extras.
6. Test `window.GameBridge.openLink("https://example.com")` opens in a `#6C3CF0` Custom Tab.
7. Clear app data (or reinstall) to test `gamebridge:token` refresh, and confirm logging out clears the token on your backend.

## Ads go live
For real players set `"testAds": false` and build a new version. Real ads show even without Google Play; after the app is on Google Play and linked in AdMob, the fill rate is much higher.
Never click your own real ads.
