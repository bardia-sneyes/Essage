# The message purpose model

Essage hides ads with a small text classifier that runs on the phone. It reads what a text is for,
one of seven purposes: `personal`, `otp`, `transaction`, `account`, `delivery`, `notice` and
`marketing`. The "Ads" setting under Spam filters then decides which marketing to hide. This folder
holds what you need to rebuild the classifier.

- **The model** is a linear classifier (multinomial logistic regression) over hashed letter
  patterns and words (`PurposeFeatures`). It is stored sparsely with 8-bit weights in
  `src/main/resources/com/essage/core/intelligence/purpose.model`, about 130 KB. It labels a text in
  well under a millisecond.
- **The personal layer** is what each phone learns from its owner's "Spam" and "Not spam". It is a
  second set of weights on the same features. It is trained on the phone from that owner's feedback
  only, and never leaves the phone (`PersonalLayer`).
- **Hard rules come first** (`AdsJudge`). Neither the model nor the personal layer can hide:
  - a saved contact's text;
  - a text in a thread the user has written in;
  - a one-time code;
  - a text about the user's own bill, debt or balance;
  - a text the model has mostly not seen before, such as another language.

## Data

`seed.tsv` holds made-up example texts, one per line:

```
purpose<TAB>sender<TAB>count<TAB>text
```

In the text, a line break is written `\n`, a tab `\t` and a backslash `\\`. `count` is how many
times the text was received; a template sent many times counts a little more.

The shipped model was also trained on about 900 real message templates that one user labelled.
Those are private and are **not** in this repository. To keep them out of the model:

- A feature is kept only when at least three different senders used it, so nothing one sender alone
  wrote can end up in it (`--min-senders`).
- Digits are reduced to `0` before features are made.
- Texts from saved contacts, and from threads the user wrote in, were left out.
- The owner's name was scrubbed from the texts. The trainer refuses to run if a word listed with
  `--forbid` is still in the data, and fails if the finished model has a feature for one.

## Training

```
./gradlew :core:intelligence:trainPurposeModel \
  -PtrainArgs="--data training/seed.tsv --data /path/to/private.tsv --forbid /path/to/names.txt --eval --out src/main/resources/com/essage/core/intelligence/purpose.model"
```

`--eval` first checks the model on senders it has not seen (5 folds by sender). It prints:

- a confusion table;
- for each threshold, how many texts people need would be hidden, and how many ads would be caught.

The thresholds in `AdsJudge` were chosen from that table: 0.8 for "Hide all ads", 0.9 for
"Balanced". The rule is to hide almost nothing people need first, and only then to catch as many ads
as possible.

Without private data, the seed set alone trains a weak but working model (the default
`-PtrainArgs` does that). It is useful as a smoke test.
