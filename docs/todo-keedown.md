# Jusms: next and pending

## Play Store
- [ ] Create the upload key and keystore.properties (see docs/play-release.md); back up the .jks file and its passwords
- [ ] Fill in and host docs/privacy-policy.md; set jusms.privacyUrl in gradle.properties
- [ ] Play Console: SMS permissions declaration, Data safety, video for the foreground-service declaration
- [ ] Build bundleRelease with versionCode 1 and upload to internal testing

## Test on a phone (test number or second phone)
- [ ] Scheduled send: long-press the send button; restart the phone; send now, edit, delete
- [ ] Smart replies: quality in English and Hindi
- [ ] Link previews and the link check on risky links (look-alike letters, an @ in the address, .apk)
- [ ] Starred view, drafts, pinch zoom
- [ ] Unblock the Jio group from ⋮ > Blocked and check its old messages leave Spam
- [ ] Swipe actions on message cards (Star, Copy, Delete) and each conversation swipe choice
- [ ] Hard press on a message card: tune the threshold on a real finger (contact-area ratio 1.45 in MessageText.kt)
- [ ] Smart-reply chips in notifications from a person (needs a real incoming SMS)
- [ ] Link check: on-device AI hint on a scam-like message
- [ ] Translate on a Hindi or other non-English message
- [ ] New floating toolbar and dialogs in light and dark theme
- [ ] Settings > Appearance: Pure black and Colours from wallpaper
- [ ] A text from a person: notification in Conversations, mark priority, open as bubble
- [ ] ⋮ > Add to home screen on a person's chat; Pin to top
- [ ] Add to calendar on a message with a date (e.g. a pickup or appointment)
- [ ] Catch up on a person's chat with 5+ unread
- [ ] Quick facts on other banks and on bill senders (check the due-date chip)
- [ ] Move data from the old app (com.devgear.smartsms): back up there, restore in Jusms, set as default, re-pick the model folder
- [ ] Category colours: pick one in Settings > Categories; pill colour, inbox row outline and chat bubble border under All only
- [ ] Filter drop-down (All / Unread / Sent / Drafts); category lists one row per sender (group: per sender ID) with counts; tap opens at the right message
- [ ] Pin a message in a chat: banner at the top; tap cycles through pins; Pinned in the inbox drop-down; Unpin
- [ ] New launcher icon: circle, squircle and themed (monochrome) icons; notification icon
- [ ] Unread filter lists unread messages; tapping one opens at it and marks only it read; count drops by one
- [ ] Settings > Categories > a category: Label and Coloured border checkboxes, seen under All only
- [ ] Recycle bin: delete a chat, restore it, delete forever, shorter keep days
- [ ] Group chat: tap a message → Reply sends to that contact
- [ ] Automatic backups: turn on, pick a folder, check a file appears and old ones are pruned

## Product
- [ ] Translate the app's text (strings.xml); check right-to-left layouts
- [ ] Better smart replies: try a larger model
- [ ] Unit tests for Searcher and SmartReplies filters
