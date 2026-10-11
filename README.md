# Essage

A fast, brutalist SMS/MMS app for Android, built to replace Google Messages and Samsung Messages.
Its signature feature is a popup that shows only the sender and the one-time code.

Status: **M0, skeleton and design system.** The app currently opens a showcase screen with every
design token and component, so the look and motion can be judged on a real phone.

## Try it on a phone

1. Open the latest green run under **Actions → Android** and download the `essage-debug-<n>` artifact.
2. Unzip it and open `app-debug.apk` on the phone (allow installs from your browser or file manager once).
3. Later builds install over the previous one, because every build is signed with the same debug key
   (`app/debug.keystore`, debug only) and the version code is the CI run number.

The debug app is called `com.essage.debug`, so it can live next to a future release build.

## Build locally

Requires JDK 17+ and the Android SDK (Android Studio sets both up).

```sh
./gradlew assembleDebug          # app/build/outputs/apk/debug/app-debug.apk
./gradlew testDebugUnitTest      # unit tests
./gradlew lintDebug              # Android lint
```

## Layout

| Module | What lives there |
| --- | --- |
| `app` | Entry point. For now, the design system showcase. |
| `core:designsystem` | Tokens (color, type, spacing, strokes, motion, haptics), `EssageTheme`, components. |

More modules (`core:telephony`, `core:data`, `core:otp`, `feature:*`) arrive with the milestones that need them.

## Design system

- **Color:** true black (dark) or paper `#F3F1EC` (light), one loud accent, Signal `#CCFF00`.
  The accent is a fill with ink on top; accent-colored text uses `accentText`, which is darker in light mode.
  Every text pairing is checked against WCAG AA in `ContrastTest`.
  Material You is an optional switch that only replaces the accent.
- **Type:** Space Grotesk for words, JetBrains Mono for codes, times, numbers and labels. Both are
  bundled variable fonts under the SIL Open Font License (see `third_party/fonts/`).
- **Shape:** no rounded corners. Structure comes from 1/2/4dp strokes and hard offset shadows, never blur.
- **Motion:** springs only (`EssageMotion.snappy/standard/expressive`), so every animation is
  interruptible. Compose scales them with the system animation setting, and `EssageTheme.reducedMotion`
  is there for anything decorative that should be skipped entirely.
- **Haptics:** `rememberEssageHaptics()` gives `press`, `tick` and `confirm`.

## Ground rules

- Written from scratch. Other open source SMS apps are fine to learn from, but no code is copied from
  GPL projects.
- Dependencies must be Apache-2.0, MIT or similar permissive licenses.
