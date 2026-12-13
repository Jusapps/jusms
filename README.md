<p align="center">
  <img src="docs/brand/feature-graphic-1024x500.png" alt="Jusms: your texts, sorted for you. Private, on-device AI." width="760">
</p>

<p align="center">
  <a href="https://github.com/Jusapps/jusms/releases/latest"><img src="https://img.shields.io/badge/release-v1.0.5-3b49c0" alt="Latest release: v1.0.5"></a>
  <img src="https://img.shields.io/badge/Android-10%2B-3ddc84?logo=android&logoColor=white" alt="Android 10 or newer">
  <img src="https://img.shields.io/badge/ABI-arm64--v8a-555" alt="arm64-v8a">
  <a href="LICENSE"><img src="https://img.shields.io/badge/licence-GPL--3.0-blue" alt="Licence: GPL-3.0"></a>
  <img src="https://img.shields.io/badge/AI-on%20device-7b5cd6" alt="AI runs on the device">
</p>

<p align="center">
  <b>An SMS app that keeps your texts in order without sending them anywhere.</b><br>
  Bank alerts, bills, deliveries, codes, promotions and personal chats each land in their own place
  the moment they arrive, sorted by rules and a small AI model that runs on your phone.
</p>

<p align="center">
  <a href="https://github.com/Jusapps/jusms/releases/latest"><b>Download the latest APK</b></a> ·
  <a href="#features">Features</a> ·
  <a href="#privacy">Privacy</a> ·
  <a href="#build-from-source">Build from source</a>
</p>

---

## Screenshots

<table>
  <tr>
    <td align="center"><img src="docs/screenshots/1-inbox.png" width="200" alt="Inbox sorted into categories"><br><sub><b>Inbox</b><br>sorted into categories</sub></td>
    <td align="center"><img src="docs/screenshots/2-chat.png" width="200" alt="A bank chat with its key facts on top"><br><sub><b>Business chats</b><br>key facts on top</sub></td>
    <td align="center"><img src="docs/screenshots/3-due.png" width="200" alt="Due: bills and reminders"><br><sub><b>Due</b><br>bills and reminders</sub></td>
  </tr>
  <tr>
    <td align="center"><img src="docs/screenshots/4-money.png" width="200" alt="Money: spending worked out from texts"><br><sub><b>Money</b><br>spending, from your texts</sub></td>
    <td align="center"><img src="docs/screenshots/5-search.png" width="200" alt="Search that understands what you mean"><br><sub><b>Search</b><br>finds what you mean</sub></td>
    <td align="center"><img src="docs/screenshots/6-ai.png" width="200" alt="Choosing an on-device AI model"><br><sub><b>On-device AI</b><br>pick a model, or none</sub></td>
  </tr>
</table>

<sub>Screenshots use made-up demo messages.</sub>

## Features

### Sorted for you
- **Categories that fill themselves:** Personal, Transactions, Bills, Deliveries, OTP, Promotions, Updates, Spam, and any you add. Rules catch the obvious ones instantly; the on-device model handles the rest.
- **One conversation per sender:** banks and services that text from many sender IDs (`AX-ICICIT-S`, `JD-ICICIT-S`…) are grouped together.
- **Filters:** All, Unread, Sent, Drafts, Starred and Pinned, combined with any category. Colour-code categories and choose which ones show a label.

### Know what matters
- **Key facts on top:** a business chat shows its balance, amount debited, due date or delivery status above the messages; tap one to jump to the text it came from.
- **Due:** bills found in your texts (overdue, this week, later) next to your own reminders, with a heads-up before each due date.
- **Money:** the month's spending and income, a six-month trend, where it went by category and merchant, every account and card, and a full ledger you can filter.
- **Reminders on any message:** tap the bell on a bubble, or *Remind me* on a notification; Jusms suggests the time from the text. A text that names a time ("at 4:30 pm") sets a reminder by itself, as early before as you choose; remove it from the notification or the bell.

### Find anything
- **Search that understands you:** "money I sent my landlord" finds the rent transfer, even when those words aren't in it. It uses the model already on your phone; nothing extra to download or index.
- **Pin and star:** pin chats to the top, pin a message inside a chat, star texts to find them later.

### Safer
- **Link check** before a link opens, with scam warning signs flagged.
- **One-tap codes:** OTPs copy from the notification, and old ones can be cleared automatically.
- **Block senders:** their texts go quietly to Spam.
- **Recycle bin:** deleted texts wait there before they're gone for good.

### And also
Smart replies, translation, *Add to calendar* for dates in texts, scheduled sending, dual SIM, MMS, chat bubbles, encrypted backups, light and dark themes with your wallpaper's colours.

## Privacy

- **No account, no ads, no analytics, no servers.** Your messages, contacts, categories, search index and everything the AI works out stay on your phone.
- **The internet is used for three things only:**
  - downloading a model you choose (from Hugging Face), once;
  - link previews: loading the page of a link someone sent you, to show its title and picture. Links from businesses and spam are never loaded, and previews can be turned off in Settings;
  - checking for updates: reading one small file (`https://libreda.cc/check-updates/org.jusapps.jusms.json`, or the copy attached to the latest GitHub release) when you tap **Check for updates**, and once a day if automatic checks are on (Settings → Updates; on by default). The request carries nothing about you or your phone, and an update is only offered: you download it yourself.
- Full policy: [docs/privacy-policy.md](docs/privacy-policy.md).

## On-device AI

The model runs on the phone with [llama.cpp](https://github.com/ggml-org/llama.cpp). It is optional: without one, rules still sort most texts. Any GGUF model you put in the model folder works; the list below is what the app offers to download.

You decide when its answers are used. **Settings → On-device AI → Read new messages with AI**: *Automatic*, *When I tap ✨ AI* (the default: notifications with a date or time get a ✨ AI button), or *Off*. When the model reads a date or time, it must quote the words it read it from; a quote that isn't in the text is thrown away, and the rules re-read the quote, so a small model's slips (am/pm, weekdays) don't reach your reminders.

| Model | Download | Notes |
|---|---|---|
| Qwen3.5 0.8B (Q4_K_M) | 533 MB | Recommended. Fast, multilingual, fine on budget phones. |
| Qwen3.5 0.8B (Q8_0) | 870 MB | Same model, less compressed: a little more accurate, slower. |
| Qwen3.5 2B (Q4_K_M) | 1.3 GB | Most accurate. Needs 6 GB of RAM or more. |
| Qwen2.5 1.5B Instruct (Q6_K) | 1.46 GB | Older Qwen generation. |
| Llama 3.2 1B Instruct (Q6_K) | 1.02 GB | English-first. |
| SmolLM2 1.7B Instruct (Q6_K) | 1.4 GB | English only. |

Each model has its own licence, shown on its Hugging Face page. Models are kept in a **shared folder** you pick once (suggested: `Documents/AI Models`), so other apps that use the same folder don't download them again. The folder format is in [docs/shared-models.md](docs/shared-models.md).

## Install

1. Download `Jusms_<version>-arm64-v8a-release.apk` from [Releases](https://github.com/Jusapps/jusms/releases/latest) and open it. Your phone may ask you to allow installs from your browser or file manager.
2. Open Jusms and make it your **default SMS app** when asked. Android only lets the default app send texts, show failed ones and keep the message store up to date.
3. Optional: in **Settings → On-device AI**, pick a model folder and download a model.

Updates install over the previous version and keep your data.

**Check the APK is genuine.** Every release is signed with the same key. Its SHA-256 certificate fingerprint is:

```
9E:69:D5:50:E8:F3:D2:3A:92:18:C3:0B:07:D8:8A:42:91:63:2F:CC:C9:2C:6B:65:EB:59:84:DC:C6:26:B9:C7
```

```bash
apksigner verify --print-certs Jusms_1.0.5-arm64-v8a-release.apk   # from Android SDK build-tools
```

### Permissions

| Permission | Why |
|---|---|
| SMS and MMS (read, send, receive) | It's your SMS app. |
| Contacts | To show names instead of numbers. |
| Phone state | To choose the SIM to send from. |
| Notifications | To tell you about new messages and reminders. |
| Alarms, start at boot | To send scheduled texts and ring reminders on time. |
| Internet | Model downloads, link previews and the update check only. |
| Foreground service | To finish a model download while the app is closed. |

## Backups

**Settings → Backup** writes an encrypted `.smsbak` file to a folder you choose, by hand or on a schedule. It holds your messages and everything Jusms adds to them: categories, groups, sender rules, pins, stars, reminders, bills, the recycle bin and your settings.

Backups are encrypted with your password (PBKDF2-SHA256, 600,000 rounds, then AES-GCM). Without the password nobody can read them, including you, so keep it somewhere safe. Restoring brings back missing messages and everything else, on the same phone or a new one.

## Build from source

You need JDK 17 or newer and the Android SDK with **NDK 28.2.13676358** and **CMake 3.22.1**.

```bash
git clone --recurse-submodules https://github.com/Jusapps/jusms.git
cd jusms
./gradlew assembleRelease
# → jusms/build/outputs/apk/release/jusms-release.apk
```

- llama.cpp is a git submodule in `third_party/llama.cpp`. If you cloned without `--recurse-submodules`, run `git submodule update --init`.
- **Signing:** copy `keystore.properties.example` to `keystore.properties` and fill it in, or set `JUSMS_STORE_FILE`, `JUSMS_STORE_PASSWORD`, `JUSMS_KEY_ALIAS` and `JUSMS_KEY_PASSWORD`. Without either, the release build is signed with the debug key; it runs, but it can't update an official release.
- **Version:** `-Pjusms.versionCode=N -Pjusms.versionName=X.Y.Z`.
- **Release:** `tools/release.sh <versionCode> <versionName>` builds the signed APK and the update file (`org.jusapps.jusms.json`) the app checks, in `jusms/build/release/`.
- **Tests:** `./gradlew testDebugUnitTest`.
- **Low on RAM?** The defaults in `gradle.properties` already keep the build small; add `--max-workers=1` to go further.

### Project layout

```
jusms/src/main/java/org/jusapps/jusms/
├── sms/        receiving, sending, notifications
├── data/       the SMS store and the app's own database
├── classify/   rules and the AI that sort texts into categories
├── llm/        model downloads, the shared model folder, prompts
├── search/     search, smart replies, link previews
├── finance/    bills, reminders and the money ledger
├── backup/     encrypted backup and restore
└── ui/         Compose screens; Theme.kt and Surfaces.kt hold the design tokens
jusms/src/main/cpp/   JNI bridge to llama.cpp
tools/screenshots/    how the screenshots here are made (emulator + made-up texts)
```

## Credits

- [llama.cpp](https://github.com/ggml-org/llama.cpp) by ggml-org: MIT
- [Haze](https://github.com/chrisbanes/haze) by Chris Banes: Apache 2.0
- [AndroidX and Jetpack Compose](https://developer.android.com/jetpack): Apache 2.0
- [Inter](https://rsms.me/inter/) by Rasmus Andersson: SIL Open Font License 1.1

The app shows these licences in full under Settings.

## Licence

Copyright © 2026 Jusapps

Jusms is free software: you can redistribute it and/or modify it under the terms of the **GNU General Public License version 3**, as published by the Free Software Foundation. It comes with no warranty. See [LICENSE](LICENSE).
