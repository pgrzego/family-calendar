# Family Calendar

Shared family calendar for Android. Local-first: each phone keeps all data and syncs encrypted files through a private OVHcloud Object Storage bucket in Warsaw. Application ID: `pl.pandadev.calendar`.

Design and rules live in [`doc/`](doc/README.md). Read [coding-rules.md](doc/coding-rules.md) and [secure-coding.md](doc/secure-coding.md) before changing code.

## Modules

| Module | What's in it now |
|---|---|
| `core` | Pure Kotlin. Model, hybrid logical clock, per-field merge, bundle codecs, validation, recurrence, reminder planning, list order keys. |
| `data` | Android library. Room database (`LocalStore`), `SecretStore` (Android Keystore), Tink encryption, `S3Mailbox`, `SyncEngine` and its worker. |
| `app` | Compose screens (setup, Agenda, event editor, Lists, Family), navigation, reminders and notifications, English and Polish strings. |

Where things stand: [doc/status.md](doc/status.md). Notes for coding agents: [AGENTS.md](AGENTS.md).

## First time in Android Studio

1. Install the latest stable Android Studio and open this folder.
2. If asked, let Android Studio use the Gradle version from `gradle/wrapper/gradle-wrapper.properties` and its bundled JDK.
3. Generate the Gradle wrapper scripts once, from the Gradle tool window (*Tasks → build setup → wrapper*) or with `gradle wrapper` in the terminal. This creates `gradlew`, `gradlew.bat` and `gradle/wrapper/gradle-wrapper.jar`; commit them.
4. Add the Gradle distribution checksum to `gradle-wrapper.properties` (`distributionSha256Sum=...`, from gradle.org's release checksums).
5. Library versions in `gradle/libs.versions.toml` were current in November 2026. If Android Studio suggests newer stable versions, update them in the catalog.
6. Turn on dependency verification (SEC-COD-1): `./gradlew --write-verification-metadata sha256 help`, then commit `gradle/verification-metadata.xml`.
7. Initialise Git and commit (`git init`; `.gitignore` is ready).

## Everyday commands

```
./gradlew test                  # JVM unit tests (core, app)
./gradlew connectedAndroidTest  # on-device tests (data), with a phone or emulator connected
./gradlew lint                  # Android Lint with the security checks in config/lint.xml
./gradlew installDebug          # debug build: separate app ID (.debug), never touches real data
```

detekt and ktlint (doc/coding-rules.md) aren't wired in yet: add them once versions supporting Kotlin 2.4 are confirmed.

## Release signing

The release key exists (created 1 December 2026, registered with the application ID): `~/keys/pandadev-release.jks`, alias `release`, kept outside the repository (back it up: losing it means no more updates). Its certificate's SHA-256 is in [coding-rules.md](doc/coding-rules.md#build-and-release). Never commit the key or its passwords.

Gradle reads the signing settings from `~/.gradle/gradle.properties` (not the project's):

```
famcal.release.storeFile=/Users/<you>/keys/pandadev-release.jks
famcal.release.storePassword=...
famcal.release.keyAlias=release
famcal.release.keyPassword=...
```

`./gradlew :app:assembleRelease` then produces a signed, minified APK.
