# Engineering notes

[Project overview](../README.md) · [Guía en español](README.es.md)

## Two runtimes

| Responsibility | Android | iPhone web app |
| --- | --- | --- |
| Entry point | [MainActivity.java](../android/app/src/main/java/es/cauce/finanzas/MainActivity.java) and Gate | [index.html](../web/index.html) and [local.js](../web/local.js) |
| Files | [StatementFiles.java](../android/app/src/main/java/es/cauce/finanzas/StatementFiles.java) and Workbook | [io.js](../web/io.js), fflate and PDF.js |
| Presentation and finance | [cauce.html](../android/app/src/main/assets/cauce.html) inside WebView | [index.html](../web/index.html) |
| Local state | [Vault.java](../android/app/src/main/java/es/cauce/finanzas/Vault.java), Android Keystore and AtomicFile | Web Crypto and IndexedDB |
| Offline resources | Packaged assets, INTERNET permission for the optional native sync bridge | [sw.js](../web/sw.js) and Cache Storage |

Both HTML entry points implement the same finance pipeline. They are separate copies. A change to one does not automatically update the other. The Android JavaScript bridge exposes a narrow set of operations through `window.Native`. The web adapter implements corresponding browser operations. Android supports system biometrics where available. The PWA uses a PIN or password.

## From statement to totals

1. `cabecera_` proposes a column mapping. `decodeRows` parses dates, signed EUR amounts, references and descriptions. The user can correct columns and file destinations.
2. `buildPlan` works on a temporary list. It counts repeated occurrences per account. Two identical purchases in the same statement can both be legitimate. Changed descriptions or references can prevent a match.
3. `classify` applies special movement rules, stored choices and merchant patterns. A local model compares weighted words and character trigrams with example descriptions. The app flags ambiguous cases. A score is a ranking signal, not a calibrated probability.
4. `matchCards` queues identified outgoing top-ups by absolute cents. A credit can consume an earlier debit on another account up to four days later. The same-day tie-breaker uses row IDs. A credit sorted before its debit can remain unmatched. Transfers stay outside income and expenses even when the other side is missing.
5. `importNow` applies the reviewed plan. `snapshot` serializes state and `persist` asks the platform to save changes. The browser queues writes. Wait for the save to finish before closing.
6. `stats` calculates totals for the active period. `savingsTotal` uses the opening savings balance plus all deposits minus withdrawals. A transfer to savings does not count as consumption. Investment gains and market valuation are outside the model.

## Privacy and portability

The portfolio edition contains no historical transaction fingerprints. Personal corrections and user-imported profiles must remain out of source control. The original source documents stay under the user's control. The application schedules cleanup of internal temporary copies after seven days. The actual deletion time depends on when the device or browser can run the cleanup.

A portable `.cauce` file uses a separate password and contains encrypted application state. Restoring replaces the destination data. Test recovery in an empty installation. Only linked shared spaces synchronize across installations. An alias cannot restore a lost device. Clearing site data, changing origins or removing the app may make the local records unavailable. Use synthetic data for evaluation. This project has not undergone an independent security audit.

## Shared data flow

The shared module (HH) uses its own list of households. It never includes these accounts in the personal balance calculation. Filtering by a shared card uses the card ID within its space. The shared category catalog belongs to the space. Budget targets can also specify a card or account. The catalog upgrade preserves existing detail IDs for historical entries.

The client sends encrypted configuration and ledger documents over HTTPS. The Worker maintains membership, pending requests, permissions and revisions in one Durable Object per household. Updates carry the previous revision. A stale write returns HTTP 409 so the client can refresh. The service can observe metadata including member identifiers, roles, request timing and document sizes.

The personal dashboard reads a cached balance. Opening a linked space triggers a refresh and polling while visible. After a failed refresh the cached data is available for viewing. The [deployment guide](../server/README.md) covers the optional backend.

## Languages

The `LX` module stores labels separately from the transaction model. English is the default. Spanish, Portuguese, French, German, Russian, Arabic, Hindi, Simplified Chinese, Japanese and Korean are also available. Native Android text is handled by [Lang.java](../android/app/src/main/java/es/cauce/finanzas/Lang.java). Keep the language order consistent in all three files. User notes and bank descriptions retain their original wording.

## Rebuild the browser dependencies

The web folder is ready to serve. To rebuild the two bundled scripts, use a current Node.js LTS installation and npm from the repository root.

```sh
cd tooling
npm ci
npm run build
```

The entry modules are `bundle.mjs` and `pdf.mjs`. npm uses the locked dependencies in this directory. If you change a cached resource, update the cache version in `web/sw.js` before deployment. Only serve `web/`. Test online installation and offline relaunch with a fresh browser profile.

## Verification scope

[tests/smoke.py](../tests/smoke.py) runs the full web import against the synthetic fixtures. It uses a fresh browser context, checks offline reopening and rejects unexpected external requests. See [the test commands](../README.md#verification).

The [Android checks](../android/tests/) are standalone Java programs with a main method. CoreTest checks XLSX round-trips and encrypted backups. FormatsTest covers input encodings and invalid files. BankTest checks PDF row extraction and preference identifiers. They require a Java classpath with Android and PDFBox dependencies and are separate from Gradle's default test discovery. The browser test does not verify physical devices, biometrics, Safari compatibility or the linguistic accuracy of translations.

## Third-party components

- [Gradle Wrapper](../android/LICENCIA_GRADLE.txt)
- [PDFBox Android license](../android/app/src/main/assets/pdfbox/LICENSE) and [notice](../android/app/src/main/assets/pdfbox/NOTICE)
- [Web library notices](../web/Licencias.txt) for fflate, PDF.js and @noble/hashes
- Inter and icon notices are retained at the end of both HTML entry points.
