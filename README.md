# PulseLog Android Alarm Wrapper

Offline-first native Android (Kotlin) wrapper for the single-file **PulseLog** `index.html` app, built completely in the cloud using **GitHub Actions** — no local Android Studio or ~20 GB Android SDK required.

## What This Wrapper Does
- **100% Offline WebView (`MainActivity`)**: Loads `app/src/main/assets/index.html` (`file:///android_asset/index.html`) with JavaScript and `localStorage` enabled — zero GitHub Pages 404 risk.
- **Seamless `.txt` Export & Import**: Intercepts `blob:` / `data:` anchor downloads (including Unicode/emojis) and routes them through Android's native file picker (`CreateDocument`), plus supports `<input type="file">` for importing `.txt` files.
- **Exact Alarms (`AlarmManager`)**: Uses `setAlarmClock()` (with `RTC_WAKEUP` and graceful `setAndAllowWhileIdle()` fallback) for daily fixed times, repeating intervals, and one-shot test alarms.
- **Reboot Persistence (`BootReceiver`)**: Automatically reschedules saved alarms after device reboot, app update, or time/timezone changes.
- **Persistent 30-Second Lock-Screen Alarm (`AlarmService` + `AlarmActivity`)**:
  - Runs as a `mediaPlayback` Foreground Service with a wake lock.
  - Loops the device alarm sound on `AudioAttributes.USAGE_ALARM` (respects Alarm volume, not Notification volume) + alarm vibration for **30 seconds**, then auto-stops and posts a quiet missed-checkin notification.
  - Displays a lock-screen alert notification (and full-screen alarm UI when allowed) with **Open PulseLog** and **Dismiss**.
- **Optional JS Bridge (`window.PulseLogNative`)**: Your `index.html` works untouched, and can optionally call:
  - `openAlarmsDialog()`
  - `scheduleTestAlarm(delayMinutes)`
  - `scheduleDailyAlarm(hour, minute, label)`
  - `scheduleIntervalAlarm(intervalMinutes, label)`
  - `getAlarmsJson()`
  - `canScheduleExactAlarms()`
  - `saveTextFile(filename, content)`
  - `showToast(message)`

> **Note:** A placeholder `app/src/main/assets/index.html` is currently in place so you can verify the cloud build immediately. Replace it with your real PulseLog `index.html` before your final build.

---

## 1. Put Your `index.html` in Place
Replace this file with your existing single-file PulseLog web app:
```text
app/src/main/assets/index.html
```
(If your app uses extra local CSS/JS/image files, place them in `app/src/main/assets/` alongside `index.html`.)

---

## 2. Build the `.apk` in the Cloud (Zero Local Android SDK)
No `gradle-wrapper.jar` binary is committed; `.github/workflows/build.yml` installs **JDK 17** and **Gradle 8.10.2** on GitHub's Ubuntu runners automatically (and uses `./gradlew` if you ever generate one later).

1. Create a new GitHub repository (private or public).
2. From this folder, initialize git and push:
   ```bash
   git init
   git add .
   git commit -m "Initial PulseLog Android wrapper"
   git branch -M main
   git remote add origin https://github.com/YOUR_USERNAME/YOUR_REPO.git
   git push -u origin main
   ```
3. Open your repository on GitHub → **Actions** tab → click the **Build PulseLog APK** run.
4. Once it finishes (usually ~2–4 minutes), scroll to **Artifacts** and download **PulseLog-debug-apk**.
5. Unzip it on your phone (or PC) to get `app-debug.apk`, then install it (allow "Install unknown apps" when Android prompts).

You can also trigger a manual build anytime from **Actions → Build PulseLog APK → Run workflow**.

---

## 3. Migrate Old Entries from Chrome (`.txt` Export)
Chrome's `localStorage` is isolated from an Android APK's `WebView` storage — they cannot directly read each other's data.
1. Open your old PulseLog page in Chrome and **export your entries to `.txt`** once.
2. Install and open the PulseLog APK.
3. Import that `.txt` file inside PulseLog (or keep it backed up on your device). From then on, all new entries live inside the app's offline `WebView` `localStorage`.

---

## 4. Test a 2-Minute Lock-Screen Alarm, Reboot Persistence & OEM Settings
1. Open PulseLog on your phone.
2. Tap the **floating purple alarm button** in the top-right corner (you can drag it anywhere if it overlaps a button in your HTML).
3. Review the **Reliability & Permissions** section:
   - **Notifications** → Allowed
   - **Exact Alarms (Alarms & reminders)** → Allowed
   - **Full-Screen Lock Alerts** → Allowed (needed on Android 14+ to pop open over the lock screen)
   - **Battery Optimization** → **Unrestricted**
4. **OEM battery killer settings (critical for sideloaded apps):**
   - **Xiaomi / Redmi / Poco (MIUI / HyperOS):** App Info → Battery saver → *No restrictions*, and enable **Autostart** + *Show on Lock screen* + *Display pop-up windows while running in the background*.
   - **Samsung (One UI):** App Info → Battery → *Unrestricted*, and make sure PulseLog is NOT in *Sleeping / Deep sleeping apps*.
   - **Oppo / Realme / OnePlus (ColorOS / OxygenOS):** Battery → *Allow background activity* / *No restrictions* + enable **Auto-launch**.
   - **Vivo (Funtouch OS):** Battery → *High background power consumption* + enable **Autostart**.
5. **Run the 2-minute lock-screen test:**
   - Tap **Test 2-Minute Lock-Screen Alarm**.
   - Check that your phone's **Alarm volume** slider is turned up (not just Media/Ring volume).
   - Press the power button to **lock your screen** and leave the phone untouched.
   - After 2 minutes, the alarm should wake the screen, ring loudly for up to **30 seconds**, and show **Open PulseLog** and **Dismiss**.
   - Test letting it ring once to confirm it auto-stops at 30 seconds and shows a quiet *"Missed PulseLog Check-in"* notification.
6. **Verify reboot persistence:**
   - Add a **Daily Time** alarm 3–5 minutes in the future.
   - **Restart your phone** and leave it locked after unlocking once (Android Direct Boot requires first unlock after reboot for `BOOT_COMPLETED` to run).
   - Confirm the alarm still fires on time.

---

## Troubleshooting Note: `USE_EXACT_ALARM`
This wrapper declares both `SCHEDULE_EXACT_ALARM` and `USE_EXACT_ALARM` so exact alarms work reliably right after sideloading on Android 13+. If you ever decide to publish to Google Play, check Play policy requirements regarding `USE_EXACT_ALARM` (or remove it and rely solely on `SCHEDULE_EXACT_ALARM`).
