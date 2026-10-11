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

- **Color:** dark-first near-black canvas `#0A0A0B` (light: cool off-white `#F5F5F8`), quiet neutrals and one
  brand gradient: Electric `#3A5BFF` -> Violet `#6C3BFF` -> Magenta `#B02FD9` (outgoing bubbles, primary
  buttons, counters, glows). Brighter glow tints of the same hues drive the drifting aurora behind hero screens.
  White text passes WCAG AA on every gradient stop; every text pairing is checked in `ContrastTest`.
  Material You is an optional switch that swaps the accent and gradient for wallpaper colors.
- **Type:** Inter (variable) for UI text, its display optical size for headlines (tight negative tracking),
  tabular figures for times, counts and codes. Persian/Arabic falls back glyph by glyph to Vazirmatn.
  Both are bundled variable fonts under the SIL Open Font License (see `third_party/fonts/`).
- **Shape and depth:** soft radii (8-28dp), pills and circles for anything tappable. Frosted glass surfaces
  (translucent fill, 1px hairline, top highlight) with real backdrop blur on Android 12+ and a denser tint
  before that; soft blurred shadows and colored glows instead of hard offsets.
- **Motion:** springs only (`EssageMotion.snappy/standard/expressive/bouncy/entrance`), so every animation is
  interruptible: scale-on-press for every tappable, staggered list entrances, a collapsing large title, a
  morphing send button, slot-machine digit rolls for codes, sweeping gradient rings on focus. Compose scales
  them with the system animation setting, and `EssageTheme.reducedMotion` freezes the decorative loops.
- **Haptics:** `rememberEssageHaptics()` gives `press`, `tick` and `confirm`.

## Ground rules

- Written from scratch. Other open source SMS apps are fine to learn from, but no code is copied from
  GPL projects.
- Dependencies must be Apache-2.0, MIT or similar permissive licenses.
