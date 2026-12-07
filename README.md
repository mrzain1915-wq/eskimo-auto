# Eskimo Auto — Android

Automation app for the Eskimo eSIM signup loop. John starts it and leaves
it running: each loop creates a fresh temp-mail account in Eskimo with his
main account's referral code, reads the verification code from the temp
inbox, and clears Eskimo's app data so the next loop starts fresh.

- Package: `com.eskimo.auto`
- Version: 1.0.0 (versionCode 1)
- minSdk 26, targetSdk 34, Kotlin + Jetpack Compose
- Pinned debug signing key: `app/debug.keystore` (standard debug
  credentials), SHA-256
  `2E:EC:35:9D:05:5F:F2:9F:D1:7F:D4:37:04:9B:25:67:4F:02:0A:5F:79:57:0E:2C:ED:57:57:3C:14:B5:72:DA`
  — reuse this keystore for every future build of this app so updates
  install over it. Debug key only, never for a Play Store release.

## How the loop works

1. **TempMail.lol API v2** (`https://api.tempmail.lol/v2`): `POST /inbox/create`
   with `Authorization: Bearer <API_KEY>` returns `{address, token}`.
   `GET /inbox?token=...` returns the emails. Inboxes expire 30 min
   after the last check, hard limit 1 hour (free tier). Since 26 Nov 2026
   an account/API key is required even on the free tier. If TempMail
   demands a captcha, the app logs it explicitly instead of failing
   silently.
2. **AccessibilityService** (`EskimoAutoService`, bound only to
   `travel.eskimo.esim`) matches Eskimo's signup screens by visible
   text — email field, referral field, verification-code field, and
   Continue/Verify buttons. No view IDs are guessed.
3. **Root** (`su -c pm clear travel.eskimo.esim`) wipes Eskimo's app
   data between loops.

## What it does NOT do

- **It never deletes the Eskimo account.** Deleting an Eskimo account
  permanently bars that phone from signing up again with a referral/gift
  code — that would kill the loop. It only clears app data.
- No device-identity spoofing, no other apps, no hardcoded secrets, no
  paid-app unlocking. It only automates taps the user would make himself.

## Setup (on the phone)

1. Install the APK.
2. In the app's Settings, enter the **TempMail.lol API key** and your
   **main account's referral code**. Both are stored only in the app's
   SharedPreferences on the phone — never in the code.
3. Enable the Accessibility service: Settings > Accessibility >
   Eskimo Auto. (The app's checklist shows whether it is on.)
4. Press **Test TempMail** to check the API key creates an inbox.
5. Press **START LOOP** and leave the phone alone.

## If the loop stops

The exact Eskimo signup screens were not available when v1.0.0 was
built, so matching is by visible text. If a screen does not match, the
loop stops safely and logs the visible texts of that screen. Copy the
log (or the log file `eskimo-auto.log`) and send it — the screens can
then be matched exactly.

## Build

GitHub Actions (`.github/workflows/build-apk.yml`): runs the unit tests
(`TempMailClientTest`, `CodeExtractorTest` — MockWebServer, no real key),
builds the debug APK, verifies package/signature/version with
`apksigner`/`aapt`, and uploads the verified APK as an artifact.
A `workflow_dispatch` run (or a push with "Release Eskimo Auto v1.0.0"
in the message) also publishes a GitHub release.

## Known limits

- Eskimo's free trial is 500MB, new users only. The loop depends on
  Eskimo accepting fresh accounts; if Eskimo blocks the phone, no app
  change can fix that from this side.
- TempMail free inboxes live at most 1 hour; the code must arrive inside
  that window (the app polls every 10s and waits up to 120s).
- Accessibility automation is screen-based: if Eskimo redesigns its
  signup flow, the text matching needs updating from the log.
