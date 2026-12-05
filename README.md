# Essage

Essage is an SMS and MMS app for Android, built to replace Google Messages and Samsung Messages. It is quiet,
fast and strictly black and white. Its signature feature is a popup that shows only the sender and the
one-time code, the moment a code arrives.

Essage is **closed source for now**. This repository is private, and nothing in it is licensed for reuse yet.

## Features

- **SMS and MMS:** send and receive texts, pictures, video and group messages, with delivery reports,
  dual-SIM choice and an optional auto-download of incoming MMS.
- **Attachments:** pictures, camera, files, contact cards, voice messages and location, next to the usual
  gallery picker.
- **Reactions** on messages.
- **OTP popup and code options:** a small overlay with the code and a Copy button. Options: auto-copy, hide
  codes on the lock screen, clear the clipboard after a minute, delete old codes, keep codes out of the inbox,
  and per-sender rules ("this number never sends codes", "pick this number").
- **Smart inbox:** threads are sorted into All, Codes, Transactions, Promotions and Spam on the phone, with
  key facts (links, amounts, dates, parcels) lifted into chips. Nothing leaves the device.
- **Spam filters:** a curated word and phrase list, spam senders (exact or "starts with"), and a never-spam list,
  all stored on the phone. Spam goes quietly to its own tab and is never deleted. It can optionally notify.
- **Drafts:** unsent text is saved per conversation and restored.
- **Multi-select, forward and star:** select several messages to copy, forward or delete; star the ones you
  want to keep and find them in one list.
- **Notifications:** every thread is a system conversation with its own shortcut, channel and mute, and can
  open as a bubble. Replies and "mark as read" work from the notification.
- **Scheduled messages:** send a text later, at an exact time.
- **Backup and restore:** export messages and settings to a file, import them on another phone, skipping
  duplicates. Media is optional.
- **Persian and RTL:** the whole app lays out right to left, Vazirmatn covers Persian and Arabic letters, and
  spam words match across Persian and Arabic letter forms.
- **Black and white design:** light, dark or follow the system, five text sizes on top of the phone's font
  size, Framer-style glass and spring motion, and no accent colors except a muted red for errors.

Not supported: **RCS**. Google offers no public API for it, so Essage cannot send or receive RCS chats.

## Modules

| Module | What lives there |
| --- | --- |
| `app` | Activities, navigation, screens (inbox, conversation, settings, onboarding), notifications, OTP overlay. |
| `core:designsystem` | `EssageTheme`, color, type, motion, haptics and the shared components. |
| `core:telephony` | SMS and MMS through the system provider, sending, SIM selection, contact lookup. |
| `core:mms` | MMS PDU encoding and decoding. |
| `core:otp` | One-time code detection and per-sender rules. |
| `core:intelligence` | Categories, spam rules, extraction of key facts, smart replies and summaries. |
| `core:data` | The app's own SQLite storage: spam lists, drafts, stars, schedules, per-thread settings, backup. |

## Build

You need JDK 17 or newer and the Android SDK (Android Studio installs both). Put the SDK path in
`local.properties` as `sdk.dir=...` if your environment does not set it.

```sh
./gradlew assembleDebug        # app/build/outputs/apk/debug/app-debug.apk
./gradlew test                 # unit tests, and the screenshot tests compose every screen
./gradlew lintDebug            # Android lint
```

Screenshots are rendered on the JVM with Roborazzi and Robolectric, in light and dark:

```sh
./gradlew :app:recordRoborazziDebug   # PNGs in app/build/outputs/roborazzi/
```

Each APK build takes its `versionCode` from `version.properties` and then raises the number there by one, so
every build installs over the previous one. Setting `ESSAGE_VERSION_CODE` overrides it and leaves the file alone.

Debug builds are signed with the committed debug key (`app/debug.keystore`) and install as
`com.essage.debug`, so they can sit next to a release build and update in place.
