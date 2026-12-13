# Releasing on Google Play

## Already done in the code

- **Targets:** `targetSdk` 36, `minSdk` 29, arm64 only.
- **16 KB pages:** native libraries are 16 KB aligned (NDK r28) and stored
  uncompressed. Checked with `zipalign -c -P 16` and `llvm-readelf`
  (LOAD align 0x4000).
- **Shrinking:** R8 shrinking and resource shrinking are on. The JNI class is
  kept. Release builds drop `Log.v/d/i`, so no search words or timings reach
  logcat.
- **Crash symbols:** native symbols (`SYMBOL_TABLE`) go into the bundle, so
  Play Console shows readable native crashes.
- **Signing:** from `keystore.properties` (git-ignored; see
  `keystore.properties.example`) or `JUSMS_STORE_FILE`,
  `JUSMS_STORE_PASSWORD`, `JUSMS_KEY_ALIAS` and `JUSMS_KEY_PASSWORD`.
  `bundleRelease` fails without a release key. Other release builds fall back
  to the debug key, for testing on a phone.
- **Version:** `-Pjusms.versionCode=N -Pjusms.versionName=X.Y.Z`
  (defaults 1 / 1.0.0). Raise `versionCode` for every upload.
- **Privacy policy:** set `jusms.privacyUrl` in `gradle.properties` to show
  the link in Settings > Privacy.
- **Licences:** Settings > Privacy > Open-source licences lists llama.cpp
  (MIT), Inter (OFL 1.1) and AndroidX (Apache 2.0).
- **Backups:** `allowBackup="false"`. Messages and categories are never
  backed up to the cloud.

## Build the bundle

```sh
keytool -genkeypair -v -keystore ~/keys/jusms-upload.jks -keyalg RSA -keysize 4096 -validity 10000 -alias upload
cp keystore.properties.example keystore.properties   # fill in the paths and passwords
./gradlew bundleRelease -Pjusms.versionCode=1 -Pjusms.versionName=1.0.0
# jusms/build/outputs/bundle/release/app-release.aab
```

Use Play App Signing, so this key is only the upload key. Back up the `.jks`
file and its passwords.

## Play Console answers this app needs

- **SMS permissions declaration:** core use is *Default SMS handler*. The app
  asks for the SMS role at setup. READ_SMS, SEND_SMS, RECEIVE_SMS,
  RECEIVE_MMS and RECEIVE_WAP_PUSH are used only as the default SMS app.
- **Other permissions:**
  - READ_PHONE_STATE: choosing the SIM on dual-SIM phones.
  - READ_CONTACTS: names in conversations.
  - POST_NOTIFICATIONS: new messages.
  - SCHEDULE_EXACT_ALARM: scheduled send, which the user turns on.
  - RECEIVE_BOOT_COMPLETED: re-arming scheduled messages.
  - FOREGROUND_SERVICE_DATA_SYNC: the model download, which the user starts.
  The foreground service declaration needs a short video of the download.
- **Data safety:** no data collected or shared. Messages, contacts and model
  output are processed on the phone only. Network use: model downloads the
  user picks, and link previews for links people send (a plain web request
  to that link, with nothing from the user attached).
- **Content rating:** communication app; users can exchange messages.

## What's still needed to publish (checked December 2026)

1. **Developer account:** Play Console, one-time US$25 fee, identity
   verification. A *personal* account made after 13 Nov 2023 must run a
   **closed test with at least 12 testers, opted in for 14 days in a row**,
   before it can apply for production. An *organisation* account (needs a
   D-U-N-S number) skips this.
2. **Upload key:** create it (see "Build the bundle"), fill in
   `keystore.properties`, run `bundleRelease`. Turn on Play App Signing.
3. **Privacy policy URL:** host `docs/privacy-policy.md` on a public page and
   set `jusms.privacyUrl`.
4. **Store listing:** text and graphics in `docs/store-listing.md` and
   `docs/brand/`; plus 2 to 8 phone screenshots made with demo messages.
5. **Declarations in Play Console:**
   - SMS permissions form (default SMS handler), with a short video of
     setting Jusms as the default app and using it.
   - Foreground service (data sync): video of the model download.
   - Data safety, content rating (IARC), target audience (not for children),
     ads (none), app access (no login needed).
6. **Target API:** new apps must target API 36 from 31 Aug 2026. Already done.
