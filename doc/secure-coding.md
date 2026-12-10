# Secure coding rules

These rules follow the eight control groups of the OWASP Mobile Application Security Verification Standard (MASVS v2.1). Each rule has an ID to point at in reviews ("breaks SEC-STO-4").

What we protect and against whom is in [security.md](security.md). In short:

- **Assets**: the family secret, the phones' storage keys, calendar content, attachments.
- **Threats**: a lost or stolen phone; someone with access to the storage bucket; malicious files (`.ics`, PDFs, images, shared content); other apps on the phone; compromised dependencies; our own mistakes that leak data through logs, backups or Git.

## Storage (MASVS-STORAGE)

- **SEC-STO-1** All app data lives in app-private internal storage (`filesDir`, `noBackupFilesDir`, the Room database). Nothing is written to shared storage; the only way out is an export the user starts through the system file picker.
- **SEC-STO-2** Secrets (family secret, storage key) go only through `SecretStore`. It encrypts them with one non-exportable AES-256-GCM key in Android Keystore and keeps the result in `noBackupFilesDir`. Secrets never appear in plain DataStore or SharedPreferences, `BuildConfig`, resources, source code, intents or the Room database.
- **SEC-STO-3** Backups are off: `android:allowBackup="false"` and data extraction rules that exclude everything, for both cloud backup and device transfer ([architecture.md](architecture.md#key-decisions), D7).
- **SEC-STO-4** Logging goes through the project's `Logger` only. Never log secrets, keys, QR payloads, recovery codes, event titles, notes, locations, member names, file names or full request URLs. Release builds remove debug and verbose logs (R8 `-assumenosideeffects`) and keep only error codes.
- **SEC-STO-5** Screens that show or take secrets (pairing QR, recovery code, storage key entry) set `FLAG_SECURE`. The recovery code can't be copied. Secret input fields turn off autocorrect and suggestions (`KeyboardType.Password`). If a secret ever has to go to the clipboard, mark it sensitive (`ClipDescription.EXTRA_IS_SENSITIVE`) and clear it after 60 seconds.
- **SEC-STO-6** Database access uses Room DAOs with bound parameters. No SQL built by joining strings; `@RawQuery` only with `SimpleSQLiteQuery` and bind arguments.
- **SEC-STO-7** Attachment files are stored under generated names (`contentId`) in `filesDir/attachments`. Files handed to a viewer are shared through `FileProvider` only (SEC-PLT-5).
- **SEC-STO-8** At setup, warn if the phone has no screen lock (`KeyguardManager.isDeviceSecure`): on the first-launch screen, when joining and when setting up sync. Protection of data at rest depends on it.

## Cryptography (MASVS-CRYPTO)

- **SEC-CRY-1** All cryptography lives in the `crypto` package of `:data`. Other code calls only its high-level functions (encrypt file, decrypt file, derive content id).
- **SEC-CRY-2** Use Tink primitives with exactly the algorithms in [security.md](security.md#keys): AES-256-GCM, streaming AES-GCM-HKDF, HMAC-SHA256, HKDF-SHA256. No direct `Cipher`, `Mac` or `MessageDigest` for security outside the `crypto` package, and no home-made constructions.
- **SEC-CRY-3** Randomness for keys and secrets comes from `SecureRandom` only, never from `kotlin.random.Random` or `java.util.Random`. (UUID v4 is fine for IDs.)
- **SEC-CRY-4** Authenticate before parsing. Every mailbox file is first decrypted with its associated data, then decompressed, then parsed. Unauthenticated bytes are never parsed, except the fixed header and `familyId`, which are themselves bound into the associated data.
- **SEC-CRY-5** Compare MACs and content IDs in constant time (`MessageDigest.isEqual`).
- **SEC-CRY-6** Create a single Keystore wrapping key, never one key per item (Android 17 limits keys per app). The key doesn't require user authentication, because sync runs while the phone is locked ([security.md](security.md#where-the-secret-lives-on-the-phone)).
- **SEC-CRY-7** Keep secrets in `ByteArray`, not `String`, and overwrite arrays (`fill(0)`) when done. This is best effort on the JVM, but it shortens the time secrets stay in memory.
- **SEC-CRY-8** Changes to the `crypto` package need the test vectors, round-trip and tamper tests to pass ([coding-rules.md](coding-rules.md#testing-rules)).

## Authentication and authorization (MASVS-AUTH)

- **SEC-AUT-1** The app has no login; the phone's screen lock is the gate. Sensitive actions (show the recovery code, add or remove a phone, restore) require confirming the screen lock again through `BiometricPrompt` (`BIOMETRIC_STRONG` or `DEVICE_CREDENTIAL`), every time. The app uses Android's own `BiometricPrompt`, with no library. A phone with no screen lock has nothing to confirm, so the action goes ahead; SEC-STO-8 warns about such phones.
- **SEC-AUT-2** Each phone holds only its own least-privilege storage key ([security.md](security.md#storage-access)). The app never holds OVH admin credentials or OVH API keys.
- **SEC-AUT-3** Pairing data is accepted only from a QR code scanned inside the app, never from intents, links or other apps. The payload is checked strictly: prefix, number of fields, lengths, base64url alphabet.

## Network (MASVS-NETWORK)

- **SEC-NET-1** HTTPS only. `res/xml/network_security_config.xml` sets `cleartextTrafficPermitted="false"` and trusts system certificate authorities only. User-installed CAs are allowed in debug builds only (`debug-overrides`), for proxy debugging.
- **SEC-NET-2** No custom `TrustManager`, `HostnameVerifier` or socket factory, and certificate checks are never turned off, not even in debug.
- **SEC-NET-3** The app talks to one host: `s3.waw.io.cloud.ovh.net`. No analytics, ads, crash reporting or remote configuration SDKs. A new host needs a recorded decision in [architecture.md](architecture.md).
- **SEC-NET-4** No certificate pinning: OVH certificate renewals would break sync. System CAs plus end-to-end encryption are enough here (a documented deviation from MASVS-NETWORK-2).
- **SEC-NET-5** S3 client settings: endpoint above, region `waw`, Signature V4. Checksum calculation and validation are set to "when required", for compatibility with S3-compatible providers. Timeouts are set, and retries use exponential backoff.
- **SEC-NET-6** Downloads are size-checked before reading: bundles up to 1 MB, the family marker and device state files up to 64 KB, snapshots up to 50 MB, blobs up to 20 MB plus encryption overhead. Anything larger, or of unknown size, is rejected without being downloaded and counts as a file that can't be read ([sync.md](sync.md#failure-and-edge-cases)).

## Platform interaction (MASVS-PLATFORM)

- **SEC-PLT-1** Every component is `android:exported="false"` except the launcher activity and the one activity that receives shared or opened files (`.ics`, PDF, images). Receivers for system broadcasts (boot, time or time-zone change) check the intent action before doing anything.
- **SEC-PLT-2** Incoming intents are untrusted. Accept only expected MIME types (`text/calendar`, `application/pdf`, `image/*`), copy the content through `ContentResolver` into app storage with a size limit, then validate it (SEC-COD-4). Never use a name or path from the intent as a file path.
- **SEC-PLT-3** `PendingIntent`s use explicit intents and `FLAG_IMMUTABLE`.
- **SEC-PLT-4** Internal navigation uses Compose navigation or explicit intents, never implicit intents.
- **SEC-PLT-5** One `FileProvider`: not exported, `grantUriPermissions="true"`, paths limited to the attachments directory. Grant read-only access per intent (`FLAG_GRANT_READ_URI_PERMISSION`); never grant write access.
- **SEC-PLT-6** No WebView. If one is ever needed: JavaScript off, file access off, no JavaScript interfaces, bundled content only.
- **SEC-PLT-7** Permissions are the minimum, each requested when first needed with a short explanation:
  - `INTERNET`
  - `POST_NOTIFICATIONS`
  - `USE_EXACT_ALARM`
  - `RECEIVE_BOOT_COMPLETED`
  - `USE_BIOMETRIC`, to confirm the screen lock (SEC-AUT-1); Android grants it without asking
  - `READ_CALENDAR`, only when importing from phone calendars

  No camera (the Google code scanner doesn't need it), location, contacts or storage permissions.
- **SEC-PLT-8** Photos are picked with the system Photo Picker and PDFs with the "Open document" picker. No broad media or file permissions.
- **SEC-PLT-9** Reminder notifications use `VISIBILITY_PRIVATE` with a public version ("Event reminder"), so event titles don't appear on the lock screen unless the phone's settings allow it. Tapping one opens the main activity with the event's id; as that activity is exported, the id is checked and only chooses which event to show.
- **SEC-PLT-10** Opening a location in a map app is the one case where event content leaves the app in an intent. Only the location text goes, URL-encoded as a `geo:0,0?q=` search, only when the user taps the map button, and always through Android's app chooser, so the user picks the app each time. The title, people, notes and everything else stay in the app.

## Code quality and supply chain (MASVS-CODE)

- **SEC-COD-1** Dependencies come only from Google Maven and Maven Central (Gradle plugins may also come from the Gradle Plugin Portal). Versions are pinned in the version catalog, with no dynamic versions (`+`, `latest.release`). Gradle dependency verification is on (`gradle/verification-metadata.xml` with SHA-256 checksums). Source and javadoc jars and the Gradle source zip, which only the IDE downloads and nothing compiles or runs, are trusted without checksums.
- **SEC-COD-2** A new dependency needs a reason in its commit message: what it's for, whether it's maintained, its license and size. Prefer platform and Jetpack APIs.
- **SEC-COD-3** Check for updates monthly and apply security fixes promptly (dependencies, Gradle, Android Gradle Plugin, Kotlin).
- **SEC-COD-4** Validate all external input: mailbox content (after decryption: required fields, lengths, enums, dates), `.ics` files, QR payloads, shared files. Limits:
  - `.ics` files up to 5 MB and 5,000 events
  - text fields as in [data-model.md](data-model.md)
  - control characters stripped from text, except newline and tab
- **SEC-COD-5** Decompression has an output limit (16 MB for bundles, 100 MB for snapshots), so a small file can't expand into gigabytes.
- **SEC-COD-6** File names are generated by the app (`contentId`, UUID). Paths are never built from outside input. Any resolved path is checked to stay inside its intended directory.
- **SEC-COD-7** Attachments:
  - Detect the type from the file's first bytes (PDF `%PDF-`, JPEG, PNG, WebP signatures), not from the name or the declared MIME type. Reject anything else.
  - Decode images with a target size (`ImageDecoder`) so huge images can't exhaust memory.
  - Remove GPS data when re-encoding photos.
  - Open PDFs in the system viewer instead of rendering untrusted PDFs inside the app.
- **SEC-COD-8** Static analysis blocks the build:
  - Android Lint security checks are errors (`TrustAllX509TrustManager`, `SetJavaScriptEnabled`, `ExportedReceiver`, `UnsafeIntentLaunch`, `HardcodedDebugMode`, `AllowBackup` and others).
  - detekt runs with its potential-bugs rules.
  - Kotlin warnings are errors.
- **SEC-COD-9** Release builds aren't debuggable, are minified with R8, and contain no reachable debug code (debug menus only behind `BuildConfig.DEBUG`) and no test keys.
- **SEC-COD-10** Secret scanning (gitleaks) runs in the pre-commit hook. `.gitignore` covers keystores, `local.properties` and `*.env`.

## Resilience (MASVS-RESILIENCE)

- **SEC-RES-1** Out of scope: no root detection, anti-tampering or obfuscation beyond R8 shrinking. The data is protected by encryption, not by hiding code. This is a documented deviation, reasonable for a family app with no money or third-party accounts at stake.

## Privacy (MASVS-PRIVACY)

- **SEC-PRV-1** Nothing leaves the phones except encrypted mailbox files. No analytics, telemetry, advertising or crash reporting.
- **SEC-PRV-2** Collect only what's needed: no location or contacts. Phone calendar events are read only when the user starts an import, and only from the calendars and date range they choose.
- **SEC-PRV-3** Photos lose their GPS data before they're stored ([data-model.md](data-model.md#attachment)).
- **SEC-PRV-4** Event details stay off the lock screen by default (SEC-PLT-9).
- **SEC-PRV-5** Removing a phone from the family, or the app's "Reset" action, deletes that phone's local data and keys.

## Documented deviations from MASVS

| Control | Deviation | Reason |
|---|---|---|
| MASVS-NETWORK-2 (pinning) | No certificate pinning (SEC-NET-4) | Certificate renewals would break sync; content is end-to-end encrypted anyway |
| MASVS-RESILIENCE | No anti-tampering or root detection (SEC-RES-1) | Low value for this threat model |

## Review checklist

Run through this for every change:

- [ ] No secrets, personal data or event content in logs, error messages, intents (the location for a map app is the one exception, SEC-PLT-10) or the public version of notifications.
- [ ] New external input (file, intent, network) is size-limited and validated; mailbox content is authenticated before parsing.
- [ ] No new exported component, permission or network host, or it's recorded in [architecture.md](architecture.md).
- [ ] Crypto changes stay in the `crypto` package and come with tests.
- [ ] A database schema change has a migration and a migration test.
- [ ] A new dependency is justified, pinned and in the verification metadata.
- [ ] `./gradlew lint detekt test` passes.
