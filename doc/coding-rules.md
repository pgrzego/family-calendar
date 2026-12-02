# Coding rules

Rules for the Android app. Security rules are in [secure-coding.md](secure-coding.md); both apply to every change.

## Stack at a glance

Use the latest stable version of each item at project start, pin it in `gradle/libs.versions.toml`, and update deliberately.

| Area | Choice | What it is |
|---|---|---|
| Language | Kotlin only, no Java sources | Modern JVM language; Android's default since 2019 |
| Build | Gradle (Kotlin DSL) with a version catalog; JDK bundled with Android Studio | Build system; the catalog keeps all library versions in one file |
| SDK levels | `minSdk 33` (Android 13), `compileSdk`/`targetSdk 37` (Android 17) | Oldest supported Android / newest behaviour we opt into. Both phones run Android 16; Android 13 as the floor leaves room for a replacement or spare phone without extra code for older versions. |
| UI | Jetpack Compose + Material 3 | Declarative UI toolkit; Material 3 matches the design canvas |
| UI state | ViewModel + Kotlin coroutines and `Flow` | Keeps screen state across rotation; async code without callbacks |
| Local DB | Room (with KSP) | Typed layer over SQLite; queries checked at compile time |
| Background work | WorkManager | Runs sync jobs reliably, respecting battery rules |
| Preferences | DataStore | Non-secret settings (theme, filters). Default reminders are kept in Room, next to the reminders they apply to. |
| Serialization | kotlinx.serialization (JSON) | Bundle, snapshot and state file formats |
| Crypto | Tink (`tink-android`) | Google's misuse-resistant crypto library |
| Storage client | AWS SDK for Kotlin, S3 client, pointed at the OVH endpoint | Signs and sends S3 requests; supports custom endpoints |
| Time | `java.time` | Dates, times, zones |
| QR codes | ZXing core (generate); Google code scanner (scan) | The scanner needs no camera permission |
| Tests | JUnit, kotlinx-coroutines-test, Kotest property testing, Compose UI test | |
| Static analysis | Android Lint, detekt, ktlint | Bugs, security checks, formatting |

## Project structure

Three Gradle modules; dependencies point inward only (`app → data → core`):

| Module | Kind | Contents |
|---|---|---|
| `:core` | Pure Kotlin (JVM), no Android imports | Domain model, HLC, merge rules, bundle/snapshot codecs, recurrence expansion, validation, which reminders go off when |
| `:data` | Android library | Room DB and DAOs, repositories, `SecretStore`, crypto, `Mailbox` (S3), sync workers, importers |
| `:app` | Android application | Compose screens, navigation, ViewModels, theme, `AppContainer` (dependency wiring), reminder alarms and notifications (they need the app's texts), manifest |

Packages start with `pl.pandadev.calendar` (`.core`, `.data` for the libraries). Inside each module, organise packages by feature (`agenda`, `month`, `event`, `family`, `sync`, `importing`), not by technical type.

`:core` holds the logic that must be right (merging, clocks, formats). Being plain Kotlin, it's tested quickly on the computer without an emulator.

## Architecture rules

1. **One-way data flow.** Screens read state from their ViewModel as `StateFlow<UiState>` and report user actions by calling ViewModel functions. Screens never modify data themselves.
2. ViewModels talk to repositories only, never to DAOs, `Mailbox` or crypto directly.
3. Repositories are the only code that writes to the DB. Every user edit is one repository function that writes the entity change and its outbox op in one transaction ([sync.md](sync.md#push-uploading-own-changes)).
4. Sync runs only in WorkManager workers. The UI can request a sync ("Sync now"), but never makes network calls itself.
5. **Dependency injection by hand**: classes receive what they need through constructor parameters; one `AppContainer`, created in the `Application` class, builds the objects. No global singletons with hidden state. (Hilt can replace this later if the app grows.)
6. **Time and randomness are injected.** Use an injected `java.time.Clock` and ID generator; never call `System.currentTimeMillis()`, `Instant.now()` or `UUID.randomUUID()` directly outside them. HLC and merge tests depend on this.
7. **Coroutines are structured**: use `viewModelScope` and `CoroutineWorker`; inject dispatchers; never use `GlobalScope`.

## Kotlin style

- Follow the official Kotlin coding conventions; ktlint enforces formatting.
- `val` by default; data classes with `val` properties; expose read-only collections (`List`, not `MutableList`).
- No `!!` in production code. Handle `null` explicitly.
- Expected failures are values, not exceptions: return sealed types such as `SyncResult.Offline` or `ImportResult.TooLarge`. Exceptions are for programming errors.
- Never swallow exceptions. Catch specific types, log safely ([secure-coding.md](secure-coding.md#storage-masvs-storage)) and map them to a result. In coroutines, always rethrow `CancellationException`.
- `when` over a sealed type has no `else` branch, so adding a new case breaks the build where it must be handled.
- `:core` uses Kotlin's explicit API mode; everything not meant for other modules is `internal` or `private`.
- No `lateinit` for dependencies (use constructor parameters); no reflection.
- Compiler warnings are errors (`allWarningsAsErrors = true`).

## UI rules

- **Theme from design tokens.** Light and dark color schemes and the member colors are copied exactly from the Colors board on the design canvas (seed `#1B7F79`) into `ui/theme`. Screens never hard-code colors. Dynamic (wallpaper) color is off.
- **Font**: Roboto Flex, bundled in `res/font` (works offline; Open Font License).
- **Accessibility**: touch targets at least 48 dp; `contentDescription` on icon-only buttons; layouts tested at 200% font size and with TalkBack.
- **Text**: no user-visible strings in code. English in `res/values/strings.xml`, Polish in `res/values-pl/strings.xml`; use `<plurals>` for counts. Declare `res/xml/locales_config.xml` so Android 13+ offers a per-app language setting.
- **Dates and times**: weeks start on Monday and times use the 24-hour clock (`HH:mm`) in every language. Month and day names come from the current locale through `DateTimeFormatter`.
- **Edge-to-edge**: Android draws behind the system bars for apps targeting API 35+; handle insets with `Scaffold` and `WindowInsets`.

## Testing rules

- `:core`: unit tests for HLC, merge rules, codecs, recurrence and validation. One property-based test simulates two devices applying random ops in random orders and asserts both end in the same state.
- Crypto: published test vectors (RFC 5869 for HKDF), round trips, and tamper tests (flipped byte, wrong associated data, wrong key) that must fail ([secure-coding.md](secure-coding.md#cryptography-masvs-crypto)).
- `:data`: Room DAO and migration tests; sync scenarios against an in-memory fake `Mailbox`, including failures in the middle of a push, duplicate uploads, missing bundles and wrong keys.
- `:app`: Compose UI tests for the critical flows (create event, add attachment, pairing).
- Every bug fix comes with a test that fails without the fix.
- Before each commit that goes to the phones: `./gradlew lint detekt test` passes.

## Build and release

- **Release build**: `isMinifyEnabled = true`, `isShrinkResources = true`, not debuggable, signed with the release key.
- **Release signing key**: created once and stored outside the repository, in the password manager plus an offline backup. Without it, no update can be installed over the existing app. Uninstalling to recover deletes the phone's local data, so losing the key is costly.
  - Created 1 December 2026: `pandadev-release.jks` (PKCS12), alias `release`, 2048-bit RSA, valid until April 2054.
  - Certificate SHA-256 (public; registered with the package name): `58:67:4B:69:62:10:37:A1:D8:4C:78:33:A6:1D:AD:38:8B:30:EF:29:D3:9B:FE:A3:82:FB:4E:91:14:77:92:1A`
- **Release build**: `./gradlew :app:assembleRelease` writes `app/build/outputs/apk/release/app-release.apk`. Before installing it anywhere, check that `apksigner verify --print-certs` (in the SDK's `build-tools`) shows the SHA-256 above. Crash traces from release builds are obfuscated; `app/build/outputs/mapping/release/mapping.txt` of the same build turns them back into names (keep it with each APK you install).
- Key passwords are read from `~/.gradle/gradle.properties` or environment variables, never from files in the repo.
- `versionCode` is the build number: the number of commits on the branch (`git rev-list --count HEAD`), so it grows with every commit. `versionName` follows `major.minor.patch`.
- Family → App shows the version, build number, commit (marked when built with uncommitted changes) and when the build was installed, so it's clear which build a phone runs.
- **Database migrations**: every Room schema change ships a migration and a migration test (`MigrationTestHelper`). `fallbackToDestructiveMigration` is forbidden; it would wipe the phone's copy.
- **Sync format**: adding optional fields keeps `schema`; anything else bumps `schema`, and both phones must be updated ([sync.md](sync.md#pull-applying-others-changes)).

## Distribution

- Not published on Google Play. The signed release APK is installed on both phones (both run Android 16).
- **Decided: a free limited distribution account** in the Android Developer Console, Google's account type for hobbyists (up to 50 authorised devices, no fee, no government ID; it needs a payments profile with the legal name). Android requires apps from registered developers worldwide from January 2027; without registration, installing would need `adb` or Android's "advanced flow".
- Steps, in this order:
  1. Application ID: **`pl.pandadev.calendar`** (decided). It can't change later: it identifies the app, its data and its registration. Hyphens aren't allowed in application IDs, hence `pandadev`.
  2. Create the release signing key (see [Build and release](#build-and-release)). Registration ties the application ID to this key's certificate. *Done 1 December 2026.*
  3. Create the limited distribution account and register the application ID with the key's SHA-256. *Done 2 December 2026.*
  4. Authorise both phones on the console's Devices page: the console shows a QR code, the phone shows an authorisation code, which goes back into the console. Only authorised phones can install the app or its updates once verification applies (from January 2027 worldwide).
  5. Install the release APK on both phones, by `adb install` or by sending the file to the phone.
- Updates are installed over the existing app (same key, higher `versionCode`); local data is kept.
- Fallback: install with `adb` from the computer.

## Repository

- Initialise Git in `calendar-app` before the first commit (the project skeleton and its setup steps are in the [project README](../README.md)); use a private remote.
- `.gitignore` covers build outputs, `local.properties`, `*.jks`, `*.keystore` and `*.env`.
- Small commits with imperative messages ("Add HLC encoder").
- Pre-commit hook: ktlint, detekt and secret scanning ([secure-coding.md](secure-coding.md#code-quality-and-supply-chain-masvs-code)).
