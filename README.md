# CAUCE

[Español](docs/README.es.md) · [Engineering notes](docs/engineering.md) · [Run the tests](#verification)

![CAUCE. A €90 prepaid top-up has two entries and zero net expense.](docs/cauce.svg)

CAUCE is a personal finance app for Android and the iPhone home screen. It reads bank statements on the device, reconciles transfers and separates spending from savings. It works without a bank login, a remote classifier or a user account.

**Why reconciliation matters.** Sending €90 to a prepaid card produces two entries. The card issuer may post the credit days later. CAUCE keeps both entries for the individual balances and counts neither as spending. It matches identified top-ups across accounts by amount, sign and date, consuming each match once.

## Shared accounts · 0.5.2

The home screen separates personal funds from shared balances. Pick an entire household or a single account or card. The same selection follows you into activity, analysis, categories and planning. Each household has its own category tree, icons, budgets and recurring expense targets. Personal savings and trips stay private.

For example, start with €500 in a personal account and €60 in a household. Contribute €100 from that account. The personal balance becomes €400 and the household balance becomes €160. When another member spends €20 on groceries, only the household balance changes, to €140. Both users can review the expense without counting it twice in their personal spending.

**Optional sync.** This public build starts without a service URL. The [Worker and setup guide](server/README.md) show how to connect two installations to your own service. Invitations require administrator approval. Editors can change shared data and viewers can read it.

## What you can try

- Import CSV, TSV, TXT, XLSX or text-based PDF statements. Review the column mapping and assign each file to an account.
- Detect overlapping statements, classify purchases locally and review uncertain matches. Remember corrections for future transactions.
- Explore monthly income, net expenses and savings. Filter by account, add notes and group purchases by trip.
- Switch between eleven interface languages, including right-to-left Arabic. Financial records keep their original values.
- Create a password-protected backup for recovery. An Excel export is unencrypted and only contains the transaction list.

## Run locally

### Web app

With Python 3, run this from the repository root.

```sh
python -m http.server 8000 --bind 127.0.0.1 --directory web
```

Open [localhost](http://127.0.0.1:8000/) on the same computer. The compiled browser dependencies are included. For an iPhone, serve **only** `web/` over HTTPS, then use Safari → Share → Add to Home Screen. Launch from the icon. The service worker needs one successful online load before offline use.

### Android

Open `android/` in Android Studio with JDK 17, Android SDK 35 and an Android 11+ device with a screen lock. Allow Gradle to download its dependencies. Run the app or build a debug APK.

```sh
cd android
sh ./gradlew :app:assembleDebug
```

On Windows use `.\gradlew.bat :app:assembleDebug`. Use an emulator or a separate test device if another build with a different signature is installed. Back up your records before changing installations.

## Reproduce the example

Create a bank account and a prepaid card, each starting at €0. Set the previous savings balance to €1,000. Import [the account CSV](android/ejemplos/Ejemplo_cuenta.csv) and [the card PDF](android/ejemplos/Ejemplo_prepago.pdf) using **+**. Select December 2026 and all accounts.

| Check | Expected result |
| --- | ---: |
| Imported transactions | 8 |
| Matched top-ups | 1 pair |
| Income / net spending | €1,600 / €67.50 |
| Savings deposits / withdrawals | €300 / €50 |
| Available across both accounts | €1,282.50 |
| Total savings | €1,250 |
| Rows to review | 1 Bizum |

Import the two [XLSX equivalents](android/ejemplos/) into the same accounts. The preview should report eight duplicates and zero new rows.

## Verification

Run the browser test from the root in a Python virtual environment. It uses a temporary Chromium profile and a loopback server.

```sh
python -m pip install -r tests/requirements.txt
python -m playwright install chromium
python tests/smoke.py
```

The test covers all four fixtures, matching, totals, duplicate detection, language changes and offline reopening. See [engineering notes](docs/engineering.md) for the Android checks and browser build process.

## Scope and privacy

This is a portfolio build based on version 0.5.2, with synthetic fixtures and an empty preference profile. It is designed for EUR statements and primarily Spanish banking descriptions. Eleven interface languages do not imply support for every bank layout. Check ambiguous matches before relying on summaries.

Personal records stay on the device. When sharing is enabled, encrypted household records and membership metadata are stored by the configured service. There is no automatic cloud recovery. Keep an encrypted `.cauce` backup outside the device. Never commit statements, backups, profile files or signing keys. Use synthetic data when reporting a problem.

Third-party notices are listed in [engineering notes](docs/engineering.md).
