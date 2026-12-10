# Troubleshooting

Problems met so far and how they were solved. Add new ones as they come up.

## App

- **Crash when entering storage credentials**
  - *Symptom:* `NetworkOnMainThreadException` from `S3Mailbox.close`.
  - *Fix:* all storage work runs on the IO dispatcher; `SyncEngine.locked { }` switches to it (commit `280fda6`). Any new S3 call must too.
- **First setup interrupted halfway**
  - *Fix:* setup stores the family secret before its first upload and recognises its own marker in the bucket, so running setup again continues instead of failing.
- **Release build crashes when the QR scanner opens**
  - *Cause:* R8 full mode removed the constructor of ML Kit's `VisionCommonRegistrar`.
  - *Fix:* the keep rule in `app/proguard-rules.pro`:
    `-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }`
  - *To decode other release-only crashes:* use `app/build/outputs/mapping/release/mapping.txt` from the same build.
- **New launcher icon doesn't show on the phone**
  - *Cause:* the installed APK predated the icon.
  - *Fix:* rebuild and reinstall. Launchers also cache icons for a while.
- **"Needs a newer app" sync error (`NEWER_APP_NEEDED`)**
  - *Cause:* another device writes a newer sync schema.
  - *Fix:* update this device. Builds older than schema 2 can't tell this apart from a corrupt file, so update both devices together.

## Emulator

- **QR scanning with the Mac's webcam is unreliable.** It has worked, though not every time. Things to try:
  - Set the AVD's back camera to the webcam (Device Manager → edit the device → camera settings).
  - Allow camera access for Android Studio and the emulator in macOS *Privacy & Security*.
  - Cold-boot the emulator.
  - Fill the screen with the QR code.

## OVHcloud CLI (`scripts/ovh-setup.sh`)

- **Command paths differ between CLI versions.** The script follows the CLI's source rather than older docs.
- **`s3-policy` right after creating a user returns 404 "user not found".** The new user isn't ready yet; the script waits and retries quietly.
- **Empty lists come back as `null` on older CLI versions.** The script accepts that.
- **Object commands reject `WAW_<bucket>`.** In the owner's CLI version they take the plain bucket name.
- **A phone's S3 secret key was lost.** OVH can't show it again. Create a new user for that device with the script, enter its keys in the app, then delete the old user.

## Release key and Developer Console

- **The console asks for the key.** It needs the certificate's SHA-256, not the key itself. The owner reads it with `keytool -list -v -keystore ~/keys/pandadev-release.jks -alias release`. That output is public and safe to share; never share the `.jks` file or its passwords.
- **Before installing a release APK:** check that `apksigner verify --print-certs` shows the SHA-256 recorded in [coding-rules.md](coding-rules.md#build-and-release).

## Building from the command line

- **`./gradlew` fails with "jlink executable … does not exist"**
  - *Cause:* the build runs on Java 25 (`gradle/gradle-daemon-jvm.properties`), and Gradle picked a Java 25 runtime bundled with a VS Code extension, which has no `jlink`.
  - *Fix:* let Gradle see only Android Studio's JDK, in a fresh process (a running daemon keeps the wrong one):
    `export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"`, then
    `./gradlew --no-daemon -Dorg.gradle.java.installations.auto-detect=false "-Dorg.gradle.java.installations.paths=$JAVA_HOME" test`.
    Export first: in `JAVA_HOME=… ./gradlew … "$JAVA_HOME"` the shell expands `$JAVA_HOME` before the new value applies.
  - `-Dorg.gradle.java.home=…` alone doesn't help: Gradle still reuses an idle daemon that VS Code started on its own Java 25. `--no-daemon` leaves that daemon alone.

## Agent mistakes to avoid

- **A rename by find-and-replace broke a test.** `YearMonth.` became `YearMonthGrid.`. Use word-bounded edits or GitNexus `rename`.
- **An import cleanup broke `by` delegates.** It removed `androidx.compose.runtime.getValue` / `setValue`, which they need.
- **`Modifier.reorderRow(...)` doesn't compile.** `reorderRow` is a `LazyItemScope` extension: call it as `reorderRow(...)` inside `items { }`.
