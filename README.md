# Family Calendar

Shared family calendar for Android. Local-first: each phone keeps all data and syncs encrypted files through a private OVHcloud Object Storage bucket in Warsaw. Application ID: `pl.pandadev.calendar`.

Design and rules live in [`doc/`](doc/README.md). Read [coding-rules.md](doc/coding-rules.md) and [secure-coding.md](doc/secure-coding.md) before changing code.

## Modules

| Module | What's in it now |
|---|---|
| `core` | Pure Kotlin. Hybrid logical clock (`Hlc`, `HlcClock`) with unit tests. |
| `data` | Android library. `SecretStore`: secrets wrapped by an Android Keystore key, with on-device tests. |
| `app` | Compose app shell with the Material 3 theme from the design, bottom navigation and English/Polish strings. Manifest, backup rules and network config follow the security rules. |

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
./gradlew test                  # JVM unit tests (core)
./gradlew connectedAndroidTest  # on-device tests (data), with a phone connected
./gradlew lint                  # Android Lint with the security checks in config/lint.xml
./gradlew installDebug          # debug build: separate app ID (.debug), never touches real data
```

detekt and ktlint (doc/coding-rules.md) aren't wired in yet: add them once versions supporting Kotlin 2.4 are confirmed.

## Release signing

Create the release key once, outside this folder, and back it up (password manager plus offline copy):

```
keytool -genkeypair -v -keystore ~/keys/famcal-release.jks -alias famcal -keyalg RSA -keysize 4096 -validity 10000
```

Then add to `~/.gradle/gradle.properties` (not the project's):

```
famcal.release.storeFile=/Users/<you>/keys/famcal-release.jks
famcal.release.storePassword=...
famcal.release.keyAlias=famcal
famcal.release.keyPassword=...
```

`./gradlew assembleRelease` then produces a signed, minified APK. Register the application ID with this key in the Android Developer Console (limited distribution account) before installing it on the phones.
