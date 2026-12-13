# README screenshots

The screenshots in `docs/screenshots/` come from an Android emulator filled
with made-up texts. Never take them on a real phone.

1. Create and start an emulator (Android 14, x86_64 with Google APIs; arm64
   apps run on it). 1.5 GB of RAM is enough; `-no-window` saves memory.
2. Install the release APK, grant its permissions, and make Jusms the
   default SMS app:
   ```bash
   E="adb -s emulator-5554"
   $E root
   $E install -r jusms/build/outputs/apk/release/jusms-release.apk
   $E shell cmd role add-role-holder android.app.role.SMS org.jusapps.jusms
   $E shell cmd uimode night yes
   ```
3. Let the shell write SMS, load the demo texts and contacts, and give each
   conversation the date of its last text (Android stamps conversations
   with the time of insertion):
   ```bash
   $E shell appops set com.android.shell WRITE_SMS allow
   python3 tools/screenshots/demo_sms.py emulator-5554
   $E shell "sqlite3 /data/data/com.android.providers.telephony/databases/mmssms.db \
     'UPDATE threads SET date=(SELECT MAX(date) FROM sms WHERE sms.thread_id=threads._id) WHERE _id IN (SELECT thread_id FROM sms)'"
   ```
   Reloading reuses message IDs: run `pm clear org.jusapps.jusms` (then
   grant permissions and the SMS role again) so Jusms sorts the new set.
4. Clean status bar: `settings put global sysui_demo_allowed 1`, then
   `am broadcast -a com.android.systemui.demo -e command enter` and
   `-e command clock -e hhmm 1041` (also `battery`, `network`, `notifications`).
5. Take `adb exec-out screencap -p`, then shrink to 540×1200 for the repo.
