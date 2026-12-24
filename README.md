# Expense Tracker

An Android app that keeps a personal expense ledger on the phone itself. It reads bank SMS messages and photos of receipts, works out what each one was, puts it in a category, and records it. Everything lives in a local SQLite database. There is no server of its own and nothing is uploaded anywhere. Signing in with Google is optional and can be ignored completely; that sign-in is the only reason the app declares the internet permission.

This is my final year B.Tech (Data Science) team project, 2027.

**Screenshots.** Captures from build 32, taken on a phone.

| Dashboard, month | Dashboard, day |
| --- | --- |
| ![Dashboard for the month](docs/screenshots/dashboard-month.jpg) | ![Dashboard for a day](docs/screenshots/dashboard-day.jpg) |
| Spent and income, the spending jar and the category breakdown. | The same dashboard for a single day. |

| Every transaction | Bank SMS |
| --- | --- |
| ![Expense list](docs/screenshots/expenses.jpg) | ![Bank SMS screen](docs/screenshots/sms.jpg) |
| Search, category filters, edit and delete. | The amount, payee and category out of a message. |

| The maths behind a category | Receipt scanning |
| --- | --- |
| ![Naive Bayes breakdown](docs/screenshots/sms-math.jpg) | ![Receipt scanner](docs/screenshots/ocr.jpg) |
| The same message, with the probabilities the classifier worked out. | A sample receipt read on the device, line items and total extracted. |

| Insights | |
| --- | --- |
| ![Insights screen](docs/screenshots/insights.jpg) | |
| Where the money went, by merchant, by category and against budget. | |

There is a phone-only version of this page with the same screenshots and a download button at <https://gopinadh69.github.io/Expense-Tracker/>.

## What it does

- **Manual entries.** Add or edit a transaction in a bottom sheet. As you type the merchant name, the classifier suggests a category and pre-selects it, and you can override it.
- **Bank SMS.** Paste a bank message or receive one, and the app pulls out the amount, the merchant, the last four digits of the card or account, and whether it is money in or money out. It then predicts a category with a multinomial Naive Bayes classifier written in Kotlin, and shows the maths behind the prediction.
- **Receipt OCR.** Pick a photo of a receipt. Google's ML Kit reads the text on the device, and a parser pulls out merchant, date, total, tax and line items, then classifies the purchase.
- **Current balance.** The middle card of the summary row adds up the accounts that have a balance. Each account gets its figure from the last bank message that named it, matched on the last four digits the message carries, or from a number typed on the card, and then moves with every later message: a stated balance resets the figure, and a message that states none still moves it by its amount, credits up and debits down. A message that names no account is held in a "not sure which account" list instead of being guessed at, and assigning one sender there makes later messages from that sender map on their own. Tap the card for the breakdown: every account with its figure and when it was last seen, a rename and a remove action on each row, and an add button for an account set by hand, up to six accounts. The starting balance typed at first run is not a second account: the first real account takes that figure over, so the same money is never counted twice. An account with no balance does not count as zero, and with nothing known at all the card shows a dash.
- **Dashboard.** Totals for a day, week, month, year or all time, with previous and next period navigation, a category breakdown, and an interactive glass jar that fills with balls sized by category spend.
- **Optional account.** Sign in with Google on the Account screen, set a local passphrase, or neither. Nothing is gated behind it: the app opens straight into the dashboard, and "Continue Without an Account" is one tap away. Neither option encrypts the ledger.
- **Backup and restore.** JSON snapshots written to app storage, a "clear everything but back it up first" flow, export and import through the system file picker, and sharing a backup file through the share sheet.

## The five screens

**Dashboard.** Three summary cards (Spent, current balance, Income), a timeframe selector across the top, a category breakdown, the expense jar, and the transaction list for the selected period. A floating button opens the add sheet.

The jar is drawn entirely with Compose `Canvas`: a glass body, a falling-ball physics loop with gravity, bounce damping and wall collisions, and balls coloured and sized by category. Tapping a category in the legend boosts the balls of that category, and shaking the phone shakes the jar. It is a visualisation, not a chart, but the number of balls and their sizes are derived from the real category totals.

**Expenses.** The full list with search across merchant, category and notes, category filter chips, edit and delete, and the import and restore entry points.

**Bank SMS.** An SMS permission card, eight preset bank message templates, a free text box, an "Analyze with Naive Bayes" button, the result card (category, confidence, amount, merchant, type, account mask), an "Add to Expense Ledger" button, a collapsible maths panel, and the messages it has detected, newest first.

**Receipt OCR.** A camera capture button beside the photo picker, both going through the same extraction, four sample receipts that are drawn as bitmaps in code so the screen works on an emulator with no camera or gallery, the parsed fields, a toggle for the raw OCR text, and a save button. If the camera permission is refused, or no camera app answers, the screen says so and points at the picker instead.

**Account.** The optional sign-in. Sign in with Google through Credential Manager, which shows Google's own account picker; once signed in the card shows the name and address you picked, with a Sign out that returns to the signed-out state. A quiet "Use a local passphrase instead" link switches to the local passphrase, which can be set, checked or reset. "Continue Without an Account" sits at the bottom of the screen, and a line on the screen says plainly that none of this encrypts the expenses.

## Tech stack

| Area | What is used |
| --- | --- |
| Language | Kotlin 2.2.10, Java 11 source/target |
| UI | Jetpack Compose, Material 3 (Compose BOM 2024.09.00), Material icons extended |
| State | `AndroidViewModel` + `StateFlow` + `collectAsStateWithLifecycle` |
| Local storage | Room 2.7.0 (SQLite) with KSP, plus JSON files for backups |
| OCR | ML Kit Text Recognition 16.0.1 (Latin, on device) |
| Sign-in | Credential Manager 1.3.0 with the Google ID library 1.1.1 (optional, public client ID, no secret in the build) |
| Async | Kotlin coroutines |
| Build | Gradle 9.3.1 (wrapper), Android Gradle Plugin 9.1.1, Kotlin Compose plugin, KSP, Secrets plugin |
| SDK levels | minSdk 24, compileSdk 36, targetSdk 36 |
| Tests | JUnit 4, Robolectric 4.16.1, coroutines-test, Compose UI test (androidTest) |

The third-party runtime dependencies are ML Kit, Credential Manager and the Google ID library. There is no networking library, no analytics and no crash reporting.

## Architecture

Single module, one activity, four screens selected by a bottom navigation bar rather than a nav graph. State is held in one `ExpenseUiState` data class, so there is a single source of truth for the whole app.

```
app/src/main/java/com/example/
├── MainActivity.kt activity, scaffold, top bar, bottom nav, screen switching
├── model/
│ ├── Expense.kt Room entity: the ledger row
│ ├── ExpenseCategory.kt the ten categories: display name, colour, icon, seed keywords
│ ├── SmsMessageLog.kt Room entity: every SMS the app has looked at
│ └── Timeframe.kt DAILY / WEEKLY / MONTHLY / YEARLY / ALL_TIME
├── data/
│ ├── AppDatabase.kt Room database singleton (expense_tracker_local.db)
│ ├── ExpenseDao.kt observe, insert, update, delete, count
│ ├── SmsLogDao.kt observe, insert, mark processed
│ ├── ExpenseRepository.kt wraps the DAOs, returns Result, seeds first-run sample data
│ ├── BankAccount.kt one account and the figures it can carry
│ ├── AccountsResolver.kt each account's balance and the total the card shows
│ ├── AccountStore.kt accounts, sender assignments and waiting balances, in SharedPreferences
│ └── LocalBackupManager.kt JSON snapshots, export/import via SAF, share file
├── ml/
│ ├── NaiveBayesClassifier.kt tokeniser, seeded training data, classify() with full explanation
│ ├── BankSmsParser.kt regex layer for amount / merchant / account mask / income, plus templates
│ ├── SmsBalanceParser.kt the balance a message states, when it states one
│ └── ReceiptOcrParser.kt ML Kit wrapper, receipt text parser, sample receipt bitmaps
├── auth/ optional account: PBKDF2 passphrase, Google sign-in, account store
├── sms/SmsReceiver.kt BroadcastReceiver for incoming SMS
├── viewmodel/ExpenseViewModel.kt UI state, period filtering, totals, pie slices, all mutations
└── ui/
 ├── screens/ Dashboard, Expenses, SmsDetector, ReceiptScanner, LocalAccount
 ├── components/ add/edit sheet, expense card, jar, timeframe selector, backup dialogs
 └── theme/ colours, type, theme
```

**Data flow.** Room exposes `Flow `. The repository passes it through, the ViewModel collects it and recomputes everything that depends on the selected timeframe, the search text and the category filter in one function (`recalculateMetrics`), then publishes a new `ExpenseUiState`. Compose screens read from that state and call back into the ViewModel for changes. Nothing writes to the UI directly.

**Why one state object.** The dashboard, the list and the jar all show the same numbers filtered different ways, and recomputing them together keeps them consistent. The cost is that `recalculateMetrics` runs on every emission and every filter change, which is fine for a personal ledger (hundreds of rows) and would need to move to a background query if this ever handled tens of thousands.

**Database.** Two tables, version 1:

- `expenses` (`id` TEXT primary key, amount, category, merchant, type, paymentMethod, source, rawText, confidence, notes, dateMillis, createdAtMillis, updatedAtMillis)
- `sms_logs` (`id`, sender, body, parsedAmount, parsedMerchant, predictedCategory, confidence, isProcessed, receivedAtMillis, createdAtMillis)

`source` records where a row came from: `MANUAL`, `SMS_AUTO`, `OCR_RECEIPT`, or `SAMPLE` for the demo rows a fresh install seeds, which never count towards the balance. `rawText` keeps the original SMS or the OCR text so a row can always be traced back to what produced it.

**Backups.** `LocalBackupManager` writes two files into `filesDir/backups`: a timestamped snapshot and `latest_backup.json`. The format is a small JSON envelope:

```json
{
 "version": 1,
 "timestamp": 1766000000000,
 "formattedDate": "Dec 18, 2026 at 05:10 PM",
 "totalRecords": 7,
 "totalExpense": 6497.0,
 "totalIncome": 65000.0,
 "isAutoBackup": false,
 "records": [ { "id": "...", "amount": 450.0, "category": "Food & Dining", "...": "..." } ]
}
```

Export and import go through the Storage Access Framework, so the app never asks for storage permission, and sharing uses a `FileProvider` with a single `files-path` for `backups/`.

## How the SMS classification works

The parser is pinned by `BankSmsFormatsTest`: 26 message formats covering HDFC, SBI, ICICI, Axis, Kotak, IDFC First, PhonePe, Google Pay and Paytm, debit and credit, plus the shapes that used to break it, such as lakh grouping, a balance printed before the amount, a missing currency symbol, a DLT sender suffix like `-HDFCBK`, an OTP and a promo that carry no amount at all. Those cases are assertions rather than a demo, so a regression in any of them fails the build.

Detection needs the SMS permission granted. The Bank SMS screen says which of three states the permission is in (granted, never asked, or blocked by Android) and offers a Settings shortcut for the blocked case, because Android stops showing the dialog after a refusal.

There are two layers. A regex layer pulls out the fields that must be exact, and the Naive Bayes classifier decides the category from the words. Keeping them separate matters: a classifier should not be guessing amounts, and a regex should not be guessing meaning.

### 1. Tokenisation

`NaiveBayesClassifier.tokenize()` does five things, in order:

1. Lowercase the text.
2. Replace every character that is not a letter, digit or whitespace with a space. This drops currency symbols, punctuation and the `*` in masked card numbers.
3. Split on whitespace.
4. Drop tokens shorter than two characters, and drop stop words.
5. Drop tokens that are four or more digits in a row, which are account numbers, OTPs and reference numbers.

The stop word list is bank boilerplate rather than English: `acct`, `account`, `card`, `ending`, `ref`, `no`, `id`, `txn`, `txnid`, `transaction`, `dated`, `via`, `using`, `balance`, `avail`, `available`, `info`, `dear`, `customer`, `bank`, `alert`, `notification`, `otp`, `thank`, `you`, plus ordinary function words. The point is that every bank writes "debited from A/c ending 4012", and those words carry no category signal.

### 2. Seeded training data

The model has no labelled corpus to train on, so it starts from data written by hand in `seedTrainingData()`:

- Each category has a list of seed keywords in `ExpenseCategory.defaultKeywords` (13 to 24 per category). Each keyword phrase is trained **eight times**, which is a crude way of saying "a keyword is strong evidence".
- 59 hand-written example messages, in the phrasing Indian and US banks actually use, spread across nine categories. `Miscellaneous` has keywords only.

That gives 1,581 training documents over a vocabulary of 363 distinct tokens. All of it is in memory, in three maps: documents per category, word counts per category, and total words per category.

### 3. The maths

For a message tokenised into tokens `w1 … wn`, the classifier scores every category `C` and picks the highest:

```
score(C) = log P(C) + Σ log P(wi | C)
```

**Prior.** `P(C) = documents(C) / total documents`. With the seed data this ranges from 0.068 (Housing & Rent, Salary & Income) to 0.128 (Transportation). It is really a measure of how many seed examples a category got, not of how often people spend in it, so it is a weak prior.

**Likelihood, with Laplace smoothing.**

```
P(w | C) = (count(w, C) + 1) / (totalWords(C) + |V|)
```

The `+1` means an unseen word gets a small non-zero probability instead of zero, so one unknown token cannot wipe out a whole category. `|V|` is the size of the whole vocabulary (363), not just the words seen in that category, which keeps the probabilities normalised.

**Log space.** Multiplying a few dozen small probabilities underflows a double, so the implementation sums logarithms instead. Adding logs is the same as multiplying the probabilities, and it is numerically stable.

**Back to probabilities.** The scores are logarithms, so the code subtracts the largest score (for stability), exponentiates each one, and divides by the sum. That is a softmax, and the result is a probability per category that sums to 1. This is what the maths panel in the app draws as bars.

**Reported confidence.** The top probability, clamped into the range 45% to 99.5%. The floor exists so a weak prediction does not display as "12% confident" and look broken, but it does mean the number is not a true probability at the bottom end. It is a display value.

### 4. Worked example

Take the HDFC template from the app:

```
₹450.00 debited from HDFC Bank A/c **4102 on 24-OCT to SWIGGY. Avl bal: ₹42,100.
```

After tokenising, the bag of words is:

```
450, 00, debited, hdfc, 24, oct, swiggy, avl, bal, 42, 100
```

For Food & Dining, the prior is `log(0.1176) = -2.14`, and the tokens contribute:

| token | count in Food & Dining | P(token \| category) | log P |
| --- | --- | --- | --- |
| swiggy | 9 | 0.01667 | -4.094 |
| debited | 2 | 0.00500 | -5.298 |
| 450 | 1 | 0.00333 | -5.704 |
| 00 | 1 | 0.00333 | -5.704 |
| oct | 1 | 0.00333 | -5.704 |
| hdfc | 0 | 0.00167 | -6.397 |
| 24, avl, bal, 42, 100 | 0 | 0.00167 | -6.397 each |

Total `-67.03`. `swiggy` alone accounts for most of the evidence in favour of Food, because it appears in the keyword list and in one hand-written example, so its count is 9 against a smoothed baseline of 1. The final softmax over all ten categories gives Food & Dining 64.6%, Salary & Income 9.2% and Transportation 6.2%.

The same numbers, run over the app's eight demo templates, put seven in the expected category. The one that misses is the Kotak/Amazon message, which comes out as Housing & Rent (36.2%) with Shopping second (32.1%). The reason is in the table above: `₹2,499.00` tokenises to `499`, `00` and `85,000` to `85`, `000`, and those bare digit fragments are strong evidence in whichever category happens to have the smallest corpus. Housing & Rent has the fewest tokens, so its smoothed likelihoods are the least diluted. That is a real weakness of the tokeniser, not of Naive Bayes, and it is the first thing an evaluation set would surface.

### 5. The regex layer

`BankSmsParser` runs before the classifier and extracts what has to be exact:

- **Amount.** Three patterns, tried in order: a currency token followed by a number (`₹450.00`, `Rs. 1,299`, `INR 699`, `$45`), a debit or credit verb followed by a number (`debited ... 450`), and `amount of 450`. Commas in thousands are stripped and one or two decimal places are allowed. The first positive match wins.
- **Merchant.** `at`, `to`, `for` or `spent on` followed by 2 to 35 characters, ending at a terminator such as `on`, `via`, `using`, `ref`, `dated`, `balance` or a full stop. Falls back to a UPI handle after `VPA` or `UPI`, or to `purchase at`. The result is then trimmed of trailing clauses.
- **Account mask.** `ending`, `a/c`, `acct` or `card`, an optional `no.`, then four digits with any `x` or `*` prefix, and everything but the digits is stripped.
- **Direction.** If the text contains `credited`, `deposited`, `refund`, `salary` or `received from`, the transaction is `INCOME`. If the classifier then disagrees, `INCOME` wins, because a salary credit is never a food purchase.

The classifier only sees the full message text, including the parts the regex layer already used. That is deliberate: "to SWIGGY" is exactly the evidence the category needs, and stripping it out first would remove it.

## Receipt OCR

1. A photo arrives as a bitmap (from the picker) or a file `Uri` written by the camera app, wrapped in an ML Kit `InputImage`.
2. `TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)` runs on device and returns the raw text.
3. `parseExtractedText()` works line by line:
 - **Merchant**: the first plausible line in the top five that is 3 to 40 characters, not a header word (`receipt`, `tax invoice`, `welcome`, `thank you` and similar), and not purely digits and punctuation.
 - **Date**: three regexes (day/month/year, ISO, and `Mon dd, yyyy`) tried against every line, parsed against six formats.
 - **Total**: the largest amount on a line containing `total`, `grand total`, `amount due`, `balance`, `net amount` or `subtotal`. If no such line exists, the largest amount anywhere on the receipt.
 - **Tax**: the amount on a line containing `tax`, `vat` or `gst`, accepted only below 500 so a total is not mistaken for tax.
 - **Line items**: lines shaped like `name 123.45`.
4. Merchant name, item names and the full text are joined and passed to the same Naive Bayes classifier for a category.
5. Payment method is `Credit Card` if the text mentions visa, mastercard, amex or card, otherwise `Card`.

The four sample receipts are drawn into bitmaps at runtime (`createSampleReceiptBitmap`) with `Canvas.drawText`, so the whole screen can be demonstrated on an emulator with no photos on it.

## Download

**Latest build:** [app-debug.apk](https://github.com/GopiNadh69/Expense-Tracker/releases/latest/download/app-debug.apk), Android 7.0 or newer. That link always serves the newest release; [all builds](https://github.com/GopiNadh69/Expense-Tracker/releases) are on the releases page.

It is a debug build, signed with the debug key that is committed to this repository, so it installs over any earlier build of the same key. That key is not a secret and must not be used for a release.

## Build and run

**You need:** Android Studio recent enough for AGP 9.1 (the wrapper pins Gradle 9.3.1), a JDK 17 or newer (Studio's bundled one is fine), and Android SDK platform 36 with build tools installed.

**The keystore step.** `app/build.gradle.kts` wires both build types to keystores:

- `debug` uses `debug.keystore` at the project root. That file **is committed to the repository on purpose.** Every build, on a laptop or in CI, then signs with the same key, which means a new APK installs over an older one instead of demanding an uninstall, and anything that depends on the signing fingerprint (Google sign-in, for example) keeps working across builds. It is a debug-only key: alias `androiddebugkey`, store and key password `android`, self-signed `CN=Android Debug`. Never use it for a release, and never treat it as a secret, because it is not one.
- `release` uses `my-upload-key.jks` at the project root, with the passwords read from `STORE_PASSWORD` and `KEY_PASSWORD` environment variables. That file is not in the repository and should stay that way.

So a clean clone assembles with no keystore work at all. If you ever regenerate `debug.keystore`, every installed build signed by the old one has to be uninstalled once before the new key will install over it.

For a release build you also need a real upload keystore and the two environment variables:

```bash
export STORE_PASSWORD=...
export KEY_PASSWORD=...
./gradlew :app:assembleRelease
```

**Build and install.**

```bash
./gradlew :app:assembleDebug
./gradlew :app:installDebug
```

Or open the project in Android Studio and press Run. `minSdk` is 24, so any API 24 or newer emulator or device works; the tests are pinned to API 36.

**No secrets.** The Secrets plugin is applied and reads `.env`, falling back to `.env.example`, which is an empty template. Google sign-in uses a public client ID that ships in the source, which is how every app using Google sign-in works; there is no key or secret to fill in.

**Trying the SMS screen on an emulator.** Either paste a message into the text box on the Bank SMS screen, or push one in from the host:

```bash
adb emu sms send HDFCBK "Rs.450.00 debited from A/c XX4102 on 24-OCT to SWIGGY. Avl bal Rs.42,100."
```

The SMS permission must be granted for the receiver to fire.

## Tests

```bash
./gradlew :app:testDebugUnitTest # host tests, including the Robolectric ones
./gradlew :app:connectedDebugAndroidTest # one instrumented smoke test, needs a device
```

The first Robolectric run downloads its Android runtime jars, so it needs network access once.

Sixteen test classes, 98 tests:

| File | What it covers |
| --- | --- |
| `NaiveBayesClassifierTest.kt` | 10 tests: six classification cases and four parser cases (amount, merchant, account mask, income vs expense) |
| `LocalRoomRepositoryTest.kt` | 3 tests: insert/observe/backup/clear/restore round trip against an in-memory Room database, first-run seeding not repeating, SMS log insert |
| `LocalBackupManagerTest.kt` | 4 tests: backup and restore preserving every field, missing backup returning null, multiple snapshots sorted newest first, export/import round trip |
| `ExpenseJarTest.kt` | 2 tests: the jar's ball-generation maths (at least one ball per category, total count honoured, ordering by size) |
| `BankSmsFormatsTest.kt` | 2 tests: 26 real Indian bank and UPI message formats parsed end to end, and the DLT sender forms the receiver accepts |
| `LocalCredentialTest.kt` | 9 tests: the local passphrase record, its salt, its scheme and iteration count, and the ways a wrong or damaged record is refused |
| `GoogleSignInErrorTest.kt` | 9 tests: every Google sign-in failure mapped to a true sentence, including cancel, no credential, missing Play Services, network and code 10 |
| `ExampleUnitTest.kt` | smoke test, `2 + 2 = 4` |
| `ExampleRobolectricTest.kt` | smoke test, reads `app_name` from resources |
| `BankSmsClassifierEvalTest.kt` | 1 test: the held-out evaluation below, printing a confusion matrix and per-category precision and recall |
| `SmsAutoAddTest.kt` | 7 tests: the rule itself - a message with an amount is recorded as a spend or as income, one without an amount is dropped, and a low category confidence never holds a debit back |
| `SmsAutoAddPathTest.kt` | 5 tests: six debit formats and three credit formats go from message to ledger row with no approval step, a mixed month keeps Spent and Income apart, and a message with no amount writes nothing |
| `SmsHistoryEditTest.kt` | 6 tests: correcting an amount and direction moves the money between Spent and Income in one step, the history row shows the correction, deleting keeps the message and drops the ledger row, and a repeat delivery does not overwrite a correction |
| `BalanceTest.kt` | 5 tests: the balance formats read out of a message, a spending limit that is not a balance, a message with no balance, and a stated zero that is a real figure |
| `AccountsTest.kt` | 30 tests: two accounts adding up, an account with no balance not counting, the total being dated by its stalest account, a typed balance beating a message one, the single-account estimate ignoring the demo rows, a message matching on its last four, a message with a new last four getting its own account, a message naming no account being held rather than guessed, an assignment persisting to later messages, an older message never rolling a balance back, the first-run starting figure being taken over by the first real account instead of counted beside it, removing an account and its sender assignment, removing the last account leaving no total, renaming an account without touching its balance or the digits a message matches on, renaming again and again without duplicating it, a message arriving after a rename leaving the name alone, the list stopping at six accounts, and the running ledger: a credit or a debit with no balance moving the account and the total, several of them accumulating, a later stated balance replacing the carried figure instead of adding to it, and an older message arriving late changing nothing |
| `SmsReceiverPathTest.kt` | 3 tests: the receiver's own order for real bank messages - sender, verb, parse, decide, write, totals - the two checks that can drop a message silently, and a bank missing from the sender allowlist still getting in when the message is a transaction |

Most of these pin behaviour rather than measure quality: the classification cases are close paraphrases of the seeded sentences, and the parser cases are the app's own demo templates. `BankSmsClassifierEvalTest` is the one that measures accuracy on messages the model has not seen, and `BankSmsFormatsTest` is the one that fails if a real bank format stops parsing.

### Evaluation on held-out SMS

`app/src/test/resources/sms_eval.csv` holds 60 labelled messages written the way banks and payment apps actually word them, kept apart from the seeded training data so the model has never seen them. `BankSmsClassifierEvalTest` runs them through the classifier, prints the confusion matrix and the per-category precision and recall, and fails the build if the numbers drop below the floors it asserts.

```bash
./gradlew test --tests "com.example.BankSmsClassifierEvalTest" --info
```

Reference result on that set:

| Measure | Value |
| --- | --- |
| Accuracy | 51/60 (85.0%) |
| Macro recall | 0.85 |
| Weakest category | Entertainment, recall 0.50 |

| Category | Precision | Recall |
| --- | --- | --- |
| Food & Dining | 0.83 | 0.83 |
| Groceries | 1.00 | 0.67 |
| Shopping | 0.83 | 0.83 |
| Transportation | 1.00 | 1.00 |
| Utilities & Bills | 1.00 | 1.00 |
| Entertainment | 1.00 | 0.50 |
| Health & Fitness | 1.00 | 0.83 |
| Housing & Rent | 0.75 | 1.00 |
| Miscellaneous | 0.71 | 0.83 |
| Salary & Income | 0.67 | 1.00 |

Nine of the sixty go astray. Three of them land in Salary & Income, the strongest prior in the seeded data, which pulls in messages that carry credit-style wording; the rest are merchants the seeds have never seen, such as DMart, Croma, Practo, Cult.fit and PVR, where the only usable signal left is a generic token. Both are vocabulary problems rather than maths problems, so the fix is more seeded examples per category, not a different algorithm.

The labels are hand-written and the set is small, so read 85% as an indication rather than a precise figure.

## Known limitations

- **Accuracy on unseen messages is 85%.** Measured on the 60 hand-labelled messages described above, so it is an indication rather than a precise figure.
- **Digit fragments pollute the bag of words.** `₹2,499.00` becomes `499` and `00`, and those tokens can outvote the merchant name. This is the cause of the one failing demo case.
- **The reported confidence is clamped.** It never shows below 45%, so a genuinely uncertain prediction looks more certain than it is.
- **Incoming SMS are recorded without asking.** The receiver accepts only known bank sender IDs and only messages that carry a debit or credit verb. Any message with a readable amount goes straight into Spent or Income: the wording decides which, the verb nearest the amount wins when a message mentions both, and an expense is the fallback when it cannot be told. Messages with no amount - OTPs, promotions, balance alerts - are dropped and kept nowhere. A bank whose sender ID is missing from the allowlist in `SmsReceiver.kt` is skipped, so that list needs extending for a bank it does not know. Each row on the Bank SMS screen opens an editor for the amount, the category and whether it was a spend or income, and can remove the ledger entry while leaving the message in the history.
- **Corrections persist but are never pruned.** A category correction is added to `naive_bayes_state.json` in the app's files directory and replayed on top of the seeded data on the next launch. Changing the seeded training data does not clear that file, so a correction that has outlived its usefulness stays until the file is deleted.
- **If OCR fails, a placeholder receipt is parsed** (a synthetic `STORE PURCHASE ₹250`) instead of showing an error, which can look like a real result.
- **The database has no migrations.** It is version 1 with `exportSchema = false`, so any schema change needs a migration path or a wipe.
- **The first-run sample data is real rows.** Seven demo transactions are inserted on first launch (once, tracked in SharedPreferences) so the dashboard is not empty. They have to be deleted by hand.
- **Sign-in is not verified end to end.** The Google sign-in code compiles, its failure paths are unit tested, and the build is signed with the key registered in the Google Cloud project, but a real sign-in round trip has only been tried once and did not get as far as the account picker.
- **The optional login does not encrypt anything.** The ledger file is readable by anything that can read the app's files, with or without a passphrase or a Google account.
- **One screen at a time in memory.** Screen switching is a `when` on an enum, not a nav graph, so back-stack behaviour is a single BackHandler that returns to the dashboard.

## Team

| Name | Role |
| --- | --- |
| Aswini | SMS parsing and classification|
| Gopi Nadh | Android app|
| Tulasi Lakshmi | Receipt OCR |
| Syamala | Testing |
