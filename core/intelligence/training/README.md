# The message purpose model

Essage hides ads with a small text classifier that runs on the phone. It reads what a text is for,
one of seven purposes: `personal`, `otp`, `transaction`, `account`, `delivery`, `notice` and
`marketing`. The "Ads" setting under Spam filters then decides which marketing to hide. This folder
holds what you need to rebuild the classifier.

- **The model** is a linear classifier (multinomial logistic regression) over hashed letter
  patterns of two to five characters, words, pairs of neighbouring words, and facts about what the
  text holds (an amount, a percentage, a date, a phone number, a long number, links, emoji), never
  their values (`PurposeFeatures`). It is stored sparsely with 8-bit weights in
  `src/main/resources/com/essage/core/intelligence/purpose.model`, about 1.3 MB. It loads in a few
  tens of milliseconds and labels a text in well under a millisecond.
- The trainer can add a small network on top (`--set dim=24,hidden=48`). It was tried: it caught a
  few more ads but was far too sure of itself, so texts people need scored 0.99 too and no
  threshold kept them all. The shipped model is linear.
- **The personal layer** is what each phone learns from its owner's "Spam" and "Not spam". It is a
  second set of weights on the same features. It is trained on the phone from that owner's feedback
  only, and never leaves the phone (`PersonalLayer`).
- **Hard rules come first** (`AdsJudge`). Neither the model nor the personal layer can hide:
  - a saved contact's text;
  - a text in a thread the user has written in;
  - a one-time code;
  - a text about the user's own bill, debt or balance (not when it comes with a prize or a
    percentage: "deposit 2,000,000 and get up to 70%" is an ad);
  - a text that quotes the user's national ID number;
  - a text the model has mostly not seen before, such as another language.

## Data

`seed.tsv` holds made-up example texts, one per line:

```
purpose<TAB>sender<TAB>count<TAB>text
```

In the text, a line break is written `\n`, a tab `\t` and a backslash `\\`. `count` is how many
times the text was received; a template sent many times counts a little more.

The shipped model was also trained on two private sets that are **not** in this repository:

- about 900 real message templates that one user labelled;
- about 5,400 made-up texts written for training by language-model agents, from a brief that lists
  the purposes and the hard cases (a bill with a promotion line, a code inside an ad, government
  notices, bank promotions next to bank alerts). The writing agents were told to read only that
  brief. The brief itself was drafted with the labelled set's hard cases in mind, so it describes
  kinds of text found there. No made-up text is a near copy of a real ad; the closest pairs are
  bank and code texts in the fixed layouts banks use, with other numbers.

Made-up texts are passed with `--made-up` (the seed set is one too). They are always trained on and
never checked on, and they count half as much as a real text.

To keep the real texts out of the model:

- A feature of real texts is kept only when at least three different senders used it, so nothing
  one sender alone wrote can end up in it (`--min-senders`). A feature can also be kept when at
  least two made-up texts have it: those hold nobody's data.
- Digits are reduced to `0` before features are made.
- Texts from saved contacts, and from threads the user wrote in, were left out.
- The owner's name was scrubbed from the texts. The trainer refuses to run if a word listed with
  `--forbid` is still in the data, and fails if the finished model has a feature for one.

## Training

```
./gradlew :core:intelligence:trainPurposeModel \
  -PtrainArgs="--made-up training/seed.tsv --made-up /path/to/synthetic.tsv --data /path/to/private.tsv --forbid /path/to/names.txt --eval --out src/main/resources/com/essage/core/intelligence/purpose.model"
```

`--set key=value,...` changes a training setting (`PurposeTraining.Settings`, plus `madeUpWeight`).

`--eval` first checks the model on senders it has not seen (5 folds by sender). It prints:

- a confusion table;
- for each threshold, how many texts people need would be hidden, and how many ads would be caught.

The thresholds in `AdsJudge` were chosen from that table: 0.67 for "All ads", 0.8 for "From
strangers". The rule is to hide nothing people need first, and only then to catch as many ads as
possible.

On the 885 real templates (561 ads, 324 texts people need), each judged by a model that never saw
its sender, with every protection on:

| Model | Needed texts hidden | Ads caught |
| --- | --- | --- |
| First model (130 KB, real templates only, threshold 0.8) | 10 | 87% |
| This model, "All ads" (0.67) | 0 | 92.5% (91% of messages) |
| This model, "From strangers" (0.8) | 0 | 88% |

These numbers are on the same texts the settings were chosen on: the thresholds, the
regularisation and two protections were picked while looking at their mistakes. Expect the
occasional needed text to be hidden on other phones; "Not spam" teaches the phone otherwise.

Most ads it still misses are concerts and events, charity appeals, religious or political
gatherings, and short business-card texts (a trade and a phone number). Several of those sit right
on the line between an ad and a public notice.

Without private data, the seed set alone trains a weak but working model (the default
`-PtrainArgs` does that). It is useful as a smoke test.
