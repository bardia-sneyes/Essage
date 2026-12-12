# The message purpose model

Essage hides ads with a small text classifier that runs on the phone. It reads what a text is for,
one of seven purposes: `personal`, `otp`, `transaction`, `account`, `delivery`, `notice` and
`marketing`. The "Ads" setting under Spam filters then decides which marketing to hide. This folder
holds what you need to rebuild the classifier.

- **The model** is a linear classifier (multinomial logistic regression) over hashed letter
  patterns of two to five characters, words, pairs of neighbouring words, and facts about what the
  text holds (an amount, a percentage, a date, a phone number, a long number, links, emoji), never
  their values (`PurposeFeatures`). It is stored sparsely with 8-bit weights in
  `src/main/resources/com/essage/core/intelligence/purpose.model`, about 1.8 MB. It loads in a few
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

The shipped model was also trained on a public set: the
[Persian SMS spam dataset](https://github.com/MahdiyarGHD/sms-spam-dataset) by
[MahdiyarGHD](https://github.com/MahdiyarGHD), used with permission. It has about 9,000 messages,
with numbers, links and names masked. Its texts are not copied here; only the trained weights are.

- The set says spam or not spam. Essage needs a purpose, so every text the first model wasn't sure
  was an ad (5,335 of 8,966) was labelled again by language-model agents from a written guide. The
  rest were taken as ads: the agents also labelled 200 of those without being told, and called
  all 200 ads.
- Scams and unreadable texts were left out (scams are the scam rules' job), and so were ads
  the agents weren't sure about. 8,668 texts were used.
- The masks were filled with neutral stand-ins. Who sent a text and how long its numbers were are
  lost, so the trainer leaves those features out instead of guessing (`--masked`).

It was trained on two private sets too, which are **not** in this repository:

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
  -PtrainArgs="--made-up training/seed.tsv --made-up /path/to/synthetic.tsv --data /path/to/private.tsv --masked /path/to/masked.tsv --forbid /path/to/names.txt --probes training/probes.tsv --eval --out src/main/resources/com/essage/core/intelligence/purpose.model"
```

## A bad model can't be shipped

The trainer writes no file, and says why, when:

- **a probe is wrong.** `probes.tsv` holds made-up texts with the one right answer for each: chats that
  share a card number or a price, bills, codes, notices and parcels that must stay, and ads that
  must go. A unit test (`ProbesTest`) checks the shipped model against the same list, so swapping the
  file by hand fails the build too. When someone reports a wrongly hidden kind of text, write a
  made-up one like it and add it here;
- **it does worse on texts it has not seen** (`--eval`, "All ads"). On real texts it may hide 0.5%
  of those people need and must catch 90% of ads; on the public set, 3.5% and 88%.

The idea comes from the release check of [Gheychi](https://github.com/MahdiyarGHD/GheychiApp), an
open-source SMS app by the author of the public set.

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
| Second model, "All ads" (0.67) | 0 | 92.5% (91% of messages) |
| This model, "All ads" (0.67) | 0 | 92.5% (91% of messages) |
| This model, "From strangers" (0.8) | 0 | 89% |

One phone's texts hardly changed. On other people's they did. These are the 8,547 texts of the public
set that aren't near copies of the private ones, each judged by a model that never saw it or its near
copies (the second model had never seen any of them):

| Model, "All ads" | Needed texts hidden (of 2,918) | of these, chats (of 1,484) | Ads caught (of 5,629) |
| --- | --- | --- | --- |
| Second model | 148 (5.1%) | 57 | 87% |
| This model | 82 (2.8%) | 9 | 91% |

Both rows are rough: the labels come from language-model agents, the numbers and links are stand-ins,
and every chat was judged as if from a mobile number and everything else as if from a bulk line.

The first table is on the same texts the settings were chosen on: the thresholds, the
regularisation and two protections were picked while looking at their mistakes. Expect the
occasional needed text to be hidden on other phones; "Not spam" teaches the phone otherwise.

Most ads it still misses are concerts and events, charity appeals, religious or political
gatherings, and short business-card texts (a trade and a phone number). Several of those sit right
on the line between an ad and a public notice.

Without private data, the seed set alone trains a weak but working model (the default
`-PtrainArgs` does that). It is useful as a smoke test.
