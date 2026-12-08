# Contributing to Essage

Thanks for helping. Bug reports, fixes, translations and ideas are all welcome.

## Reporting a bug

Open an issue with:

- your phone, Android version and Essage version (Settings, at the bottom);
- what you did, what you expected and what happened;
- a screenshot if it's visual. **Blur or crop real messages, names and numbers first.**

Never paste real messages, phone numbers or codes into an issue. Write a made-up text that shows the
same problem instead.

Security problems go through [SECURITY.md](SECURITY.md), not public issues.

## Making a change

1. Fork the repository and create a branch from `main`.
2. Build and test:

   ```sh
   ./gradlew assembleDebug testDebugUnitTest lintDebug
   ```

3. Open a pull request that says what changed and why. For anything visual, attach before and
   after screenshots. `./gradlew :app:recordRoborazziDebug` renders every screen.

For a larger change, such as a new feature or a new dependency, open an issue first so we can agree on
the approach before you spend time on it.

### Guidelines

- **Kotlin and Jetpack Compose**, following the style of the code around your change. `.editorconfig`
  sets the basics: four spaces and a final newline.
- **Keep work on the phone.** Essage sends nothing about your messages anywhere. A change that adds
  network access, analytics or a tracking library will not be merged.
- **Add tests** for logic. Most of the code that decides things (codes, spam, facts, categories) is
  plain Kotlin and tests run on the JVM.
- **All test data is made up.** Use invented texts and numbers such as `+989121230001` or
  `+15555550100`, never real ones.
- **Every user-facing string** goes in `res/values` with its Persian translation in `res/values-fa`.
  Layouts must work right to left.
- **Leave `version.properties` out of your pull request.** Each local APK build raises the number in
  it. Run `git checkout version.properties` before committing, or build with `ESSAGE_VERSION_CODE` set.

## Translations

Essage is in English and Persian. To add a language, copy the `strings*.xml` files from
`app/src/main/res/values` into `values-<language code>` and translate them. Then add the language to
`app/src/main/res/xml/locales_config.xml`.

## License

By contributing you agree that your work is released under the [GPL-3.0](LICENSE), like the rest of
Essage.
