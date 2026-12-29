<div align="center">

# Essage

**Quiet, fast, black-and-white messaging for Android.**<br>
SMS and MMS with a one-time-code popup, cards for bank texts, your spending by month, an inbox that sorts itself,
and an ad filter that reads Persian, all on your phone.

[![License: GPL v3](https://img.shields.io/badge/license-GPL--3.0-black.svg)](LICENSE)
![Android 10+](https://img.shields.io/badge/Android-10%2B-black.svg)
![Kotlin](https://img.shields.io/badge/Kotlin-2.4-black.svg)
![Jetpack Compose](https://img.shields.io/badge/UI-Jetpack%20Compose-black.svg)
![No trackers](https://img.shields.io/badge/trackers-none-black.svg)
[![Support on Reymit](https://img.shields.io/badge/support-Reymit-black.svg)](https://reymit.ir/sneyes)

**English** · [فارسی](README.fa.md)

</div>

---

## A code is one tap away

<div align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/code-popup-animated-dark.webp">
  <img src="docs/images/code-popup-animated-light.webp" width="560" alt="The code popup slides in, the digits roll into place, and one tap on Copy turns it into Copied">
</picture>
</div>

When a one-time code arrives, a small card slides over whatever app you're in. It shows who sent it and
the code, with a Copy button. You don't have to pull down the notification, open the thread and select
six digits while the timer runs.

- **Copy it for you**, if you like, and **clear the clipboard** a minute later.
- **Keep it private:** codes can be hidden on the lock screen, and kept out of the inbox altogether.
- **Few false alarms:** call-center numbers, ringtone short codes and "no code needed" offers don't
  set it off. When a text holds more than one number, you pick the code once and Essage remembers it
  for that sender.

## Bank texts you can read at a glance

<div align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/bank-cards-animated-dark.webp">
  <img src="docs/images/bank-cards-animated-light.webp" width="560" alt="A payment code from a made-up bank, with the shop and the amount, turns into its receipt: 1.24M Tomans paid to Barg Bookstore, balance from 18.6M to 17.3M">
</picture>
</div>

A bank's text about your money comes up as a card too, with the amount in short: **20M Tomans**, not
200,000,000 rials.

- **A payment's code says what it pays for:** the shop and the amount, next to the code. When the bank
  says how long the code lasts, the card counts down to it.
- **Then it becomes the receipt.** When the withdrawal text arrives, the same card shows what was paid and
  your balance before and after.
- **Every withdrawal and deposit** gets a card for a few seconds. Tap it for the exact amount.
- **Moving money between your own accounts** is one card, not two texts from two banks.
- **Quiet at night.** Deposits that arrive between midnight and 7:00 on a locked phone make no sound.
  They wait for you in one card when you unlock it.

Everything happens on the phone, and the amounts stay off the lock screen. Turn it off, or set the smallest
withdrawal that pops up, in **Settings → One-time codes → Bank texts**.

### Supported banks

| Bank | In Persian | Withdrawals and deposits | Payment codes and receipts |
| --- | --- | :---: | :---: |
| Saman | سامان | ✓ | ✓ |
| Mellat | ملت | ✓ | ✓ |
| Pasargad | پاسارگاد | ✓ | ✓ |
| Tejarat | تجارت | ✓ | ✓ |
| Maskan | مسکن | ✓ | ✓ |
| Melli | ملی | ✓ |  |
| Sepah | سپه | ✓ |  |
| Saderat | صادرات | ✓ |  |
| Refah | رفاه | ✓ |  |
| Blu | بلو | ✓ |  |
| Resalat | رسالت | ✓ |  |
| Eghtesad Novin (EN Bank) | اقتصاد نوین | ✓ |  |
| Khavarmianeh (Middle East Bank) | خاورمیانه | ✓ |  |

Only the banks' own senders are read, so a look-alike never gets a card. At a bank without a tick in the last
column, a payment code still comes up in the [code popup](#a-code-is-one-tap-away), without the shop and the
amount.

Is your bank missing, or does one of its texts get no card?
[Open an issue](https://github.com/bardia-sneyes/Essage/issues) with the text, and change the names and
numbers in it first.

## An ad filter that reads Persian

<div align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/ad-filter-en-dark.webp">
  <img src="docs/images/ad-filter-en-light.webp" width="860" alt="Four made-up Persian ads that the model hides, with ad scores from 0.90 to 1.00, next to a code, a bank withdrawal, an electricity bill and a power-cut notice that it keeps, with ad scores of 0.01 or less">
</picture>
</div>

Iranian phones get bulk ads from numbers that keep changing, so blocking senders hardly helps.
Essage reads what each text is *for* instead: a code, a payment, a bill, a parcel, a notice, a friend, or
an ad. The model was trained on about **15,000 Persian texts**: some 900 real message templates labelled by
hand, 8,700 from [MahdiyarGHD](https://github.com/MahdiyarGHD)'s open
[Persian SMS spam dataset](https://github.com/MahdiyarGHD/sms-spam-dataset), and 5,400 more written for
training around the hard cases, such as a bill with a promotion attached, or a bank ad next to a bank
alert.

- **It runs on the phone.** A 1.8 MB model reads a text in well under a millisecond. Nothing is uploaded.
- **What you need is never hidden:** codes, your own bills and balances, saved contacts, and any
  conversation you've written in are protected by rules the model can't override.
- **If unsure, it keeps the text.** A text in a style it hasn't seen is left alone.
- **It learns from you.** "Report spam" and "Not spam" train a small personal layer on your phone.
- **It can make ads stop.** When an ad ends in "لغو11", **Stop these ads** in the conversation menu texts 11
  back for you. Essage asks first, and never offers it for a contact, an ordinary mobile number or a text that
  looks like a scam. To stop bulk ads from every sender, it opens the dialer with your operator's code, `*800#`.
- **It catches Persian scams.** Fake court notices, aid payments, parcel fees and "suspicious login" warnings
  with a link go to Spam.

[How the ad filter works](#how-the-ad-filter-works) has the details and what it scored in testing.

## Financials: your money, by month

<div align="center">
<picture>
  <source media="(prefers-color-scheme: dark)" srcset="docs/images/financials-en-dark.webp">
  <img src="docs/images/financials-en-light.webp" width="860" alt="Financials with made-up payments: this month’s spending next to the last one, six months side by side, and the label editor">
</picture>
</div>

Essage adds up your bank texts and shows what you spent, what came in and where it went. Once a
bank has texted you, it sits next to your messages at the bottom of the first screen.

- **One tap labels a payment:** the card for a payment offers the likeliest categories. Next time you pay the
  same shop online, or send to the same card, the label is filled in.
- **Labels go further when you need them to:** make your own categories with their own pictures, split a payment
  over several, name who it went to, or add a note. The label is also on each payment in the bank's conversation.
- **A shop's or person's settings** say how payments to them are labelled: like last time, always the same, or ask
  every time. Their cards and shops can be linked there.
- **This month next to the last one**, day by day, and six months or a year side by side.
- **Paid with the phone locked?** You are asked at the next unlock, and **Review** lists whatever is left,
  so you can label several at once.
- **Not every deposit is income.** It counts once you label it, as salary or sales for example. Only card sales
  settled early most mornings and bank interest are filled in for you, and you can change them. Moves between your
  own accounts are left out.
- **Personal and business accounts** are kept apart.

**Settings → Financials** turns it off and sets when it asks. Your accounts, categories, rules and monthly limits are
there too, along with the day your month starts on and an export for Excel.

## Discount codes, without the ads

Essage can hide an ad and still keep the part you may want. It collects the discount codes from your texts,
hidden ads included, in one list. While any may still work, a **%** button next to Settings counts them and opens it. You can
also press and hold the app's icon and choose **Discounts**.

- **Grouped by shop**, with the codes that end soonest at the top.
- **What each code gives**, when the text says so: the amount or percentage, the smallest order, the end date.
- **One tap copies a code.** Swipe it away once you've used it.
- **It tidies itself.** Expired codes leave the list, and a code without an end date leaves after 30 days.
  Texts that look like scams are left out.

## More of Essage

<div align="center">

<img src="docs/images/inbox.webp" width="200" alt="The inbox, sorted into categories, with a code chip and a spam label">&nbsp;
<img src="docs/images/code-popup.webp" width="200" alt="The one-time code popup over the inbox, in dark mode">&nbsp;
<img src="docs/images/persian.webp" width="200" alt="A conversation in Persian and English, laid out right to left">&nbsp;
<img src="docs/images/spam-filters.webp" width="200" alt="Spam filters, with the on-device ad filter">

<sub>Inbox · Code popup · Persian, right to left · Spam and ad filters</sub>

</div>

Essage replaces Google Messages or Samsung Messages as your phone's default SMS app. It is built around
three ideas:

- **Get out of the way.** No accent colors, no badges shouting for attention, no feeds. Black, white and
  one muted red for errors. Spring motion and glass where they help you read, nowhere else.
- **Codes first.** When a one-time code arrives, a small card shows the sender and the code, with a
  Copy button. You don't have to open the notification, find the thread and select six digits.
- **Your messages stay yours.** Sorting, spam rules, fact extraction and the ad model all run on the
  phone. There is no account, no analytics, no crash reporting and no Google Play services.

## Features

### Messaging
- **SMS and MMS:** texts, pictures, video, group messages, delivery reports and dual-SIM choice,
  with optional auto-download of incoming MMS.
- **Attachments:** gallery, camera, files, contact cards, voice notes and your location as a map link.
- **Reactions, replies, drafts and scheduled messages**, with drafts kept per conversation and
  scheduled texts sent at the exact minute.
- **Multi-select:** copy, forward, delete or star several messages at once. Starred messages are
  collected in one list.
- **Search** across every conversation, including messages the spam filters hid.
- **Notifications** that are real Android conversations, each with its own shortcut, channel and
  mute. They can open as bubbles, and you can reply or mark as read from the notification.
- **Business names and logos**, if you turn them on: banks, shops and services show their name and logo
  instead of a number, from [a list anyone can read](https://github.com/bardia-sneyes/Essage-brands).
  The number stays in sight, and a listed sender is checked for spam like any other.
- **Home screen widget** with your latest code.

### One-time codes
- A **popup card** over whatever you're doing, with the sender, the code and a Copy button.
- Options to **auto-copy**, **hide codes on the lock screen**, **clear the clipboard** after a
  minute, **delete old codes** and **keep codes out of the inbox**.
- **Per-sender rules:** "this number never sends codes", or "pick this number".
- A detector tuned against real-world false positives, such as call-center numbers, ringtone
  short codes and "no code needed" offers.

### Bank cards
- **Payment codes** with the shop and the amount, **receipts** with your balance before and after, and cards
  for **withdrawals, deposits and moves between your own accounts**.
- **Short amounts in Tomans**, such as 1.24M, and the exact one with a tap.
- **Night deposits** kept silent and shown together at the first unlock.
- Works with [13 banks](#supported-banks). **One switch** turns it all off, and you choose the
  smallest withdrawal that pops up.

### Financials
- **Spending, income and what is left**, by month, by category and next to the months before.
- **Labels with one tap** on a payment's card, and an editor with your own categories, split payments and notes.
- **Review** for whatever has no label yet, several at a time.
- **Rules** for a shop, a person or an amount, **monthly limits**, and **personal and business accounts** apart.
- **Export for Excel**, and one switch that turns it all off. See [Financials](#financials-your-money-by-month).

### An inbox that sorts itself
- Conversations fall into **All, Codes, Transactions, Promotions and Spam**, on the phone.
- **Key facts are lifted into chips:** links, amounts, dates, parcels. Tap a date to add it to
  your calendar. Bank timestamps and balances are recognised and get no chip.
- **Archive, pin, mute and block.** An archived conversation only comes back for a message that
  isn't hidden spam.

### Spam and ads
- **Your own lists:** words and phrases, spam senders (exact or "starts with"), and a never-spam
  list. Persian and Arabic letter forms and any spacing match the same word.
- **Hide ads** with an on-device text classifier, at two levels: **From strangers** or **All ads**.
  See [How the ad filter works](#how-the-ad-filter-works).
- **Stop these ads** replies 11 to a bulk sender whose ad ends in "لغو11", or opens the dialer with `*800#` to
  turn off ads at your operator.
- **Persian scams are spam:** fake court notices, aid payments, parcel fees and login warnings, by what the
  text says and where its link goes.
- **Discount codes** from your texts, hidden ads included, in [one list by shop](#discount-codes-without-the-ads).
- **It learns from you.** "Spam" and "Not spam" train a small personal layer on your phone.
- **Nothing is deleted.** Hidden texts wait one tap away, and spam goes quietly to its own tab.

### Look and feel
- **Light, dark or system** theme, and five text sizes on top of the phone's font size.
- **Persian and right-to-left throughout:** Estedad for Persian and Arabic text, Inter for Latin,
  and mixed-script lines that each run their own way.
- **App lock** with fingerprint, face or screen lock.

### Your data
- **Backup and restore** to a file you keep: messages, settings, spam lists and what the filter
  learned, with media optional. Restoring skips duplicates.
- **Clean up** old messages and old codes automatically.

**Not supported: RCS.** Google offers no public API for it, so no third-party app can send or receive
RCS chats.

## Privacy

Essage has no servers. Everything it knows about your messages it works out on the phone.

| What | Where it goes |
| --- | --- |
| Messages, contacts, spam lists, learned feedback | Stay on the phone, in Android's message store and Essage's own database. |
| Bank texts | Read on the phone by fixed rules, one for each bank. Essage never copies your payments or balances out of the texts. With Financials on, it keeps only what a label needs: your labels and notes, named by account, amount, balance and time, the shop or card paid, your own categories, rules and limits, whose shop or card it is, and what you call your accounts and which are for business. They are in your backups too. |
| Discount codes | Read on the phone, from the texts themselves each time. Delete a text and its code is gone. Essage only remembers which codes you marked as used, and how many codes there were. |
| Ad and spam decisions | Made on the phone by rules and a bundled model; nothing is sent anywhere to classify. |
| Link previews | Essage fetches the page behind a link to show its title and picture. Previews are never loaded for spam, can be set to Wi-Fi only, and can be turned off. |
| Business names and logos | Off unless you turn it on. Downloads one list from GitHub, the same for everyone, and looks senders up on the phone, so nobody learns who texts you. Checks for a newer list about once a week. |
| Updates | Asks GitHub for the newest release and downloads it when you say so. The automatic check can be turned off. |
| Backups | A file written where you choose. Essage never uploads it. |

Essage turns off Android's app backup for its own data (`allowBackup="false"`), so your spam lists,
settings and what the filter learned are not copied to a cloud backup. Your texts themselves live in
Android's shared message store, which your phone's own backup (Google or Samsung) may include,
whichever messages app you use.

### Permissions

| Permission | Why |
| --- | --- |
| SMS and MMS (send, receive, read) | To be your messages app. Android grants these with the default SMS role. |
| Contacts | To show names instead of numbers, and to never filter a saved contact. |
| Phone state and numbers | To tell your SIMs apart on dual-SIM phones. |
| Notifications | To tell you about new messages. |
| Display over other apps | Only for the code popup and bank cards. |
| Microphone | Only when you record a voice note. |
| Location | Only when you share where you are. |
| Alarms and reminders | Only for scheduled messages, so they go out on the minute. |
| Ignore battery optimizations | Only if you ask for it, so some phones never delay a code. |
| Internet | Link previews, updates and, if you turn it on, the list of business names. |

## Install

Signed releases will be published on the [Releases](../../releases) page. Until then, build it yourself
(see below).

**Installing an APK by hand on Android 13 or later:** Android blocks some sensitive settings for apps
that weren't installed from an app store. If making Essage your SMS app is greyed out or shows
"Restricted setting", open **Settings → Apps → Essage → ⋮ → Allow restricted settings**, then try again.

## Building from source

You need **JDK 17 or newer** and the **Android SDK** (Android Studio installs both). If your environment
doesn't set the SDK path, put it in `local.properties` as `sdk.dir=...`.

```sh
./gradlew assembleDebug          # debug APK: app/build/outputs/apk/debug/
./gradlew :app:assemblePreview   # optimized build that installs over the debug app
./gradlew testDebugUnitTest      # unit and screenshot tests
./gradlew lintDebug              # Android lint
```

| Build type | Package | Signed with | Use it for |
| --- | --- | --- | --- |
| `debug` | `com.essage.debug` | the shared debug key in `app/debug.keystore` | development |
| `preview` | `com.essage.debug` | the same debug key | judging speed: R8, not debuggable, baseline profile |
| `release` | `com.essage` | your own key, see below | distribution |

Each APK build takes its `versionCode` from `version.properties` and then raises the number in that file,
so every build installs over the last one. Setting `ESSAGE_VERSION_CODE` overrides it and leaves the file
alone. CI uses this.

### Signing a release

Release keys never go in the repository. The build reads them from Gradle properties, for example in
`~/.gradle/gradle.properties`:

```properties
essage.release.storeFile=/absolute/path/to/your-release.jks
essage.release.storePassword=...
essage.release.keyAlias=...
essage.release.keyPassword=...
```

or from the environment variables `ESSAGE_RELEASE_STORE_FILE`, `ESSAGE_RELEASE_STORE_PASSWORD`,
`ESSAGE_RELEASE_KEY_ALIAS` and `ESSAGE_RELEASE_KEY_PASSWORD`. To make a key:

```sh
keytool -genkeypair -keystore your-release.jks -storetype PKCS12 \
  -alias essage -keyalg RSA -keysize 4096 -validity 10950
```

Without a key, `./gradlew :app:assembleRelease` still builds, but the APK is unsigned.

## Architecture

Essage is a single-activity Jetpack Compose app over a set of plain Kotlin and Android library modules.
The intelligence lives in modules with no Android UI, so it is fast to test on the JVM.

```mermaid
graph TD
  app[":app<br/>screens, navigation, notifications, popup, widget"]
  ds[":core:designsystem<br/>theme, type, motion, components"]
  tel[":core:telephony<br/>SMS/MMS provider, sending, SIMs, contacts"]
  mms[":core:mms<br/>MMS PDU encode/decode"]
  otp[":core:otp<br/>code detection, sender rules"]
  intel[":core:intelligence<br/>categories, facts, spam rules, ad model"]
  data[":core:data<br/>SQLite: spam lists, drafts, stars, schedules, backup"]
  app --> ds & data & tel & intel & otp
  data --> tel & intel & otp & mms
  tel --> mms
  intel --> otp
```

| Module | What lives there |
| --- | --- |
| `app` | Activities, navigation, screens (inbox, conversation, search, settings, onboarding), Financials, notifications, the code popup, bank cards and the widget. |
| `core:designsystem` | `EssageTheme`: color, type, motion, haptics and the shared components. |
| `core:telephony` | SMS and MMS through the system provider, sending, SIM selection and contact lookup. |
| `core:mms` | MMS PDU encoding and decoding. |
| `core:otp` | One-time code detection and per-sender rules. |
| `core:intelligence` | Categories, extraction of key facts, bank texts and the monthly sums made of them, spam rules and the message purpose model. |
| `core:data` | Essage's own SQLite storage: spam lists, learned feedback, drafts, stars, schedules, per-thread settings, payment labels and backup. |

### Tests

Every screen is rendered on the JVM with [Roborazzi](https://github.com/takahirom/roborazzi) and
Robolectric, in light and dark, Persian and English:

```sh
./gradlew :app:recordRoborazziDebug   # PNGs in app/build/outputs/roborazzi/
```

All test data is made up.

## How the ad filter works

Hiding ads without ever hiding a text you need is the hard part, so the filter is built in layers:

1. **Hard rules come first.** Nothing from a saved contact, nothing in a conversation you've written
   in, no one-time code, nothing about your own bill, debt or balance, and nothing that quotes your
   national ID number is ever hidden by the model.
2. **A purpose model** reads what a text is for: personal, code, transaction, account, delivery,
   notice or marketing. It is a linear classifier over hashed letter patterns, words, word pairs and
   facts about the text (an amount, a link, a percentage), never their values. It is about 1.8 MB,
   loads in tens of milliseconds and reads a text in well under a millisecond.
3. **If unsure, keep it.** A text the model mostly hasn't seen before, such as another language,
   is never hidden.
4. **Your feedback** trains a personal layer on the phone, on top of the shared model.

The model stores feature hashes, not text. Real training texts only count where at least three
different senders used a feature, digits are collapsed and the trainer refuses to ship a model that
knows any listed name or number. On the developer's own labelled messages, judged by senders the model
had not seen, "All ads" hid none of the texts that were needed and caught about nine ads in ten. That
set is small and the thresholds were tuned on it, so expect less on your phone. On 8,500 texts of the
public set it had not seen, with rougher labels, it hid 2.8% of the needed ones and caught 91% of the ads.
"Not spam" fixes a miss and teaches the filter.

Training data, the trainer and the full details are in
[`core/intelligence/training`](core/intelligence/training/README.md).

## Thanks

- [MahdiyarGHD](https://github.com/MahdiyarGHD), for letting Essage train on the
  [Persian SMS spam dataset](https://github.com/MahdiyarGHD/sms-spam-dataset), and for
  [Gheychi](https://github.com/MahdiyarGHD/GheychiApp), whose release check for its own model inspired
  ours.
- [bank-sms-ir](https://github.com/Abolfazlrwm/bank-sms-ir) and
  [Zheton](https://github.com/PouyaRN/Zheton), whose open examples showed how more banks write their
  texts.

## Support Essage

Essage is free, with no ads, no tracking and nothing to unlock. If it saves you time, you can support its
development on [Reymit](https://reymit.ir/sneyes). A star on the repository, a good bug report or a
translation helps too.

## Contributing

Issues and pull requests are welcome. Read [CONTRIBUTING.md](CONTRIBUTING.md) first. To report a
security problem, see [SECURITY.md](SECURITY.md).

## License

Essage is free software: you can redistribute it and modify it under the terms of the
[GNU General Public License v3.0](LICENSE) or, at your option, any later version.

Copyright © 2026 Bardia Hamedmohseni.

The bundled fonts, [Inter](third_party/fonts/inter/OFL.txt) and
[Estedad](third_party/fonts/estedad/OFL.txt), are under the SIL Open Font License 1.1.
