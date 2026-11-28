# GuardLock

An Android app that locks apps on **your own phone**. There is no guardian and no server.
Nothing leaves the phone: the app has no INTERNET permission.

**Easy to lock, hard to unlock.**

- Locking an app is instant.
- Opening a locked app needs a **wait** and a **typing task**. Then you get **5 minutes**. Then it locks again.
- The phone is kept in **grayscale**.
- You cannot hop into another Android user, and you cannot turn GuardLock off from Settings.

## How an unlock works

1. Tap *Open for 5 min* on the lock screen (or in the app).
2. **Wait.** 3 minutes for an app. You can leave the screen.
3. **Task.** A random 40-character code appears. Type it exactly. You have 4 minutes. A wrong
   answer gives a new code.
4. The app opens for 5 minutes. Then it locks again.

| Request | Wait |
|---|---|
| Open an app for 5 min | 3 min |
| Colour for 5 min (pause grayscale) | 5 min |
| Open GuardLock's own Settings pages for 5 min | 30 min |
| Remove a lock for good / turn grayscale off for good | 30 min |

A phone restart cancels every request and ends every open window (fail-closed).
Waits use the phone's monotonic clock, so changing the date does not skip them.
The wait times are constants in `Unlock.kt` if you want them longer.

## One-time setup (about 5 minutes)

1. Install the APK. Open GuardLock.
2. **Setup card**, tap *Fix* on each line: Accessibility, Usage access, Battery, Uninstall protection.
   On Android 13+ first do *Settings, Apps, GuardLock, ⋮, Allow restricted settings*.
3. **USB command** for grayscale and the user-switch block. Android does not let an app switch
   these on by itself. Turn on *USB debugging*, connect the phone to a computer, run once:

   ```
   adb shell pm grant com.selfapps.guardlock android.permission.WRITE_SECURE_SETTINGS
   ```
   The grant survives app updates. It does not survive an uninstall. On Xiaomi/Redmi/POCO also
   turn on *USB debugging (Security settings)*.

After step 3 the phone turns grayscale, and the multi-user switcher turns off. If anything
changes those settings, GuardLock puts them back within milliseconds.

## Why "I could switch user" happened, and what changed

A lock screen is drawn *after* the other screen opens. That leaves a gap of a few
milliseconds. Fixes in this version:

- A locked app is sent **Home first**, then the lock screen is drawn. The app is hidden before the lock is visible.
- While Settings or System UI is in front, GuardLock listens to content changes and scans at once. There is no delay.
- With the USB command, `user_switcher_enabled` is forced to **0**. The switcher does not exist, so there is no button to press.
  A settings observer reverts any change in milliseconds, and it does not depend on what is on screen.
- The "add user / guest / profile" Settings screens are closed.

**Only Strong mode removes the gap completely.** Optional, see below.

## Strong mode (optional, recommended)

Make GuardLock the phone's *device owner* once. Then Android itself refuses: adding users,
switching users, work/clone profiles, **safe mode**, and uninstalling GuardLock.

```
adb shell dpm set-device-owner com.selfapps.guardlock/.service.GuardDeviceAdmin
```
Needs: no Google/Samsung account signed in while you run it (remove, run, add back) and no extra users.
**To undo it you must factory-reset the phone.** There is no guardian to release it.

## Limits (honest list)

- With no guardian, *you* can still beat it: turn off Accessibility from a path GuardLock does not
  see, boot into safe mode, or wait out the timers. The goal is friction, not a vault.
  Strong mode closes most of these.
- Settings screen blocking depends on screen text, so it can differ between phone brands.
- Grayscale uses Android's colour correction. If you use real colour correction, GuardLock overrides it.
- Locked apps cannot include Settings, Phone, SMS, the launcher, or GuardLock itself.

## Screen time
*Screen time* tab: today, last 7 days, top apps. It needs *Usage access*. Computed on the phone when you open the tab.

## Battery and memory
- No foreground service, no notification, no network, no WorkManager.
- The accessibility service reacts only to window changes, to lock-list changes, and to one timer when a 5-minute window ends.
- Content-change events are turned on only while Settings/System UI is in front.
- Native Kotlin and Compose. Release minification is off until it can be tested on real phones.

## Build and CI/CD

`.github/workflows/guardlock.yml` runs on every push to the `guardlock` branch.

| Job | Needs secrets | Does |
|---|---|---|
| `build` | no | builds the debug APK |
| `deploy` | yes (environment `guardlock`) | builds a **signed release APK** and sends it to testers via **Firebase App Distribution** |

Secrets in the `guardlock` environment: `KEYSTORE_BASE64`, `KEYSTORE_PASSWORD`, `KEY_ALIAS`,
`KEY_PASSWORD`, `FIREBASE_APP_ID`, `FIREBASE_SERVICE_ACCOUNT_JSON`.
Optional variable: `TESTER_GROUPS` (default `testers`).
`GOOGLE_SERVICES_JSON_BASE64` and `FIREBASE_PROJECT_ID` are **no longer used**. You can delete them.
Firebase is used only to hand out the APK.
