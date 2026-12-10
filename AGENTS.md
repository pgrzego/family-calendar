# Agent guide: Family Calendar

Read this first. It sums up the project and how we work on it; details live in [`doc/`](doc/README.md) and in the notes linked below. Keep it current: when you learn something a later session would need, add it here or to the notes.

- Where things stand and what's next: [doc/status.md](doc/status.md)
- Problems already met and how they were fixed: [doc/troubleshooting.md](doc/troubleshooting.md)

## The project

- Android family calendar for two adults and one child (a profile without an account). Kotlin, Jetpack Compose, Material 3, English and Polish, minSdk 33. Application ID `pl.pandadev.calendar`; debug builds use `pl.pandadev.calendar.debug` and show "(debug)", so they never touch real data.
- Local-first, no backend. Phones exchange end-to-end encrypted files through one private OVHcloud S3 bucket in Warsaw, the "storage mailbox" ([sync.md](doc/sync.md), [security.md](doc/security.md)).
- Modules, dependencies pointing inward (`app → data → core`):
  - `:core`: pure Kotlin. Model, HLC, per-field merge, bundle codecs, validation, recurrence, reminder planning, list order keys. Explicit API mode.
  - `:data`: Room (`LocalStore`), Tink, `S3Mailbox`, `SyncEngine`, WorkManager.
  - `:app`: Compose screens and ViewModels, navigation, reminders (alarms, notifications), `AppContainer`.
- UI design: the canvas linked from [doc/README.md](doc/README.md). Comments like `(design: "Agenda")` name its screens.
- [coding-rules.md](doc/coding-rules.md) and [secure-coding.md](doc/secure-coding.md) apply to every change; `SEC-…` ids in comments refer to the latter.

## How we work

- Piotr (the owner) decides; the agent writes code and docs; the owner builds and tests in Android Studio, on his phone and on the emulator.
- For anything new:
  1. Propose options with a recommended one first (AskUserQuestion).
  2. Once agreed, update the doc in `doc/` first.
  3. Build `:core`, then `:data`, then `:app`, with tests.
  4. Give the owner test steps.
  5. Commit when he says so.
- Explain in plain language, with step-by-step instructions for anything the owner has to do (Android Studio, Developer Console, OVH Control Panel, a CLI) and why it's needed.
- Commit or push only when asked. Small commits, imperative subject, a short body saying what and why.
- Commit author, passed on every commit, never set in git config:
  `git -c user.name="Piotr Grzegorzewski" -c user.email="p.grzegorzewski@live.com" commit …`
  Don't rely on the repository's own git config. End the message with the attribution trailers the session asks for.
- Never commit `Claude outputs/` (ignored), `.claude/settings.local.json`, keys or anything secret.
- Before committing, run GitNexus `detect_changes` (see the block at the end). It rates `Validation.problems`, `LocalStore.deleteLocked`, `problemText` and `MainNavigation` as high risk because everything calls them. Check that the diff only adds cases there.
- Work isn't done until the owner confirms the build and the tests pass on his side.

## Security commitments

- Never read, copy or print the release keystore (`~/keys/pandadev-release.jks`, alias `release`) and never ask for its passwords. The owner runs `keytool` / `apksigner` himself and pastes the public output. The certificate SHA-256 is public and recorded in coding-rules.md.
- The family secret, S3 secret keys, pairing and recovery codes are never logged, shown in errors or written to the repo. Log only through `Logger`, without data (SEC-STO-4).
- The bucket owner's key never goes on a phone. Each phone gets its own S3 user that can only use the family bucket ([ovh-setup.md](doc/ovh-setup.md), `scripts/ovh-setup.sh`).
- Keep personal data out of committed files: real bucket and S3 user names, phone serials, and email addresses other than the commit address above.

## Working from Cowork (a cloud session linked to the Mac)

- The repo is `~/Projects/calendar-app` on the Mac; the linked shell sees it at `$HOME/mnt/calendar-app`. Edit there in place; don't copy files to the cloud workspace.
- That shell has no Android SDK or Gradle cache, so nothing can be built or tested there. Ask the owner, then check what ran:
  - class files under `app/build/intermediates/built_in_kotlinc/debug/compileDebugKotlin/classes`;
  - test reports under `*/build/test-results`;
  - APKs under `app/build/outputs/apk`.
  Their timestamps show what ran.
- `git push` is blocked from Cowork; the owner pushes from the Mac.
- git deletes its own lock files, and the shell may not delete until the owner allows it. Before the first commit of a session, request delete permission for the repo folder. Otherwise `git commit` leaves `.git/HEAD.lock` behind and git fails on the Mac too. Remove only locks your own command left.
- The 120-character line limit isn't checked for you: `awk 'length > 120 {print FILENAME": "FNR}' <files>`.

## Build, test, release

| Task | Command (on the Mac) |
| --- | --- |
| Unit tests (`:core`, `:app`) | `./gradlew test` |
| Device tests (`:data`; emulator or phone connected) | `./gradlew connectedAndroidTest` |
| Lint | `./gradlew lint` |
| Debug build on a device | `./gradlew installDebug` |
| Release APK | `./gradlew :app:assembleRelease` → `app/build/outputs/apk/release/app-release.apk` |

- `allWarningsAsErrors` is on, plus explicit API mode in `:core`: an unused variable, a missing visibility modifier or a missing opt-in fails the build.
- The build uses Gradle dependency verification (`gradle/verification-metadata.xml`): a new library needs its checksums added.
- `versionCode` is the commit count (`git rev-list --count HEAD`). Family → App shows the version, build, commit (marked when built with uncommitted changes) and install time; use it to check which build a device runs.
- Release builds use R8 full mode. Check anything that relies on reflection or service loading (ML Kit's QR scanner, serialization) on a release build.
- Sync schema is 2 (lists added). Anything beyond adding optional fields bumps it, and then both phones must be updated together ([sync.md](doc/sync.md)).
- Distribution: a signed APK through a limited distribution account in the Android Developer Console (up to 50 authorised devices; registration enforced from January 2027). See coding-rules.md → Distribution.

## Code conventions worth remembering

- **ViewModels:** each screen builds its ViewModel with `containerViewModel { … }` from `AppContainer`. State is a `StateFlow`, collected with `collectAsStateWithLifecycle`. Time and ids are injected (`clock`, `ids`).
- **Writes:** screens never write. ViewModels call `LocalStore`, which validates (`Validation.problems`) and writes the entity and its outbox op in one transaction. A failed check comes back as `SaveResult.Invalid`, and `problemText` maps it to a message.
- **Strings:** every visible text goes in `res/values/strings.xml` and `res/values-pl/strings.xml`. Polish plurals need one/few/many/other.
- **Icons:** hand-written 24 dp vector drawables in `res/drawable` (stroke 2, round caps, black, tinted by Compose). No icon library.
- **Navigation:** type-safe `@Serializable` routes in `ui/MainNavigation.kt`. The tabs are Agenda, Lists and Family. Full-screen routes (event editor, one list) have no bottom bar. Wrap a "leave this screen" callback that state can trigger in `dropUnlessResumed { navController.popBackStack() }`, so it can't pop twice.
- **Compose:**
  - Request focus for a dialog's text field from an effect inside the dialog's own content.
  - `reorderRow` (ui/lists/Reorder.kt) is a `LazyItemScope` extension, not a `Modifier` one.
- **Order keys:** lists and items are ordered by base-62 `OrderKey`s from `:core`, ties broken by id; a move changes only the moved entry ([data-model.md](doc/data-model.md#ordering)).
- **Renames:** don't rename with find-and-replace. Once it turned `YearMonth.` into `YearMonthGrid.`. Use GitNexus `rename` or word-bounded edits.
- **Imports:** after cleaning them up, check that `getValue` / `setValue` are still there; `by` delegates need them.

<!-- gitnexus:start -->
# GitNexus — Code Intelligence

This project is indexed by GitNexus as **family-calendar** (4196 symbols, 8510 relationships, 365 execution flows).

> Index stale? Run `node .gitnexus/run.cjs analyze --index-only` from the project root — it auto-selects an available runner. No `.gitnexus/run.cjs` yet? Bootstrap with `npx`, `bunx`, or `pnpm dlx` — e.g. `bunx gitnexus@latest analyze` (npm 11 npx crash; #1939).

## Always Do

- **MUST run impact before editing.** Use `impact({target: "symbolName", direction: "upstream"})` or `node .gitnexus/run.cjs impact "symbolName" --direction upstream --repo .`; report callers, processes, and risk. Never substitute grep for graph analysis.
- **MUST analyze graph changes before committing.** Use `detect_changes({scope: "all"})` (MCP) or `node .gitnexus/run.cjs detect-changes --scope all --repo .` (CLI fallback). `partial: true` or `truncated: true` is not a clean check — a zero means unseen, not unaffected; re-run it. For regression review: `detect_changes({scope: "compare", base_ref: "main"})` or `node .gitnexus/run.cjs detect-changes --scope compare --base-ref "main" --repo .`.
- MUST warn on HIGH/CRITICAL `risk` pre-edit; never use `riskSharedAxes` to waive a HIGH/CRITICAL `risk` warning. Compare File/symbol: MCP File omits axes; Graph-RAG expands File.
- **MUST treat `risk: UNKNOWN` as unresolved, not as low.** An empty caller set is not evidence the symbol is unused — it can also mean the callers are not resolvable by the index (plain-object property access, dynamic dispatch, cross-language calls). `impact` pairs `UNKNOWN` with a `riskNote` saying so. Confirm with a text search before treating the symbol as safe to change or delete; do not proceed on the strength of a zero.
- **MUST use `query({search_query: "concept"})` for concepts/flows, `context({name: "symbolName"})` for a named symbol, or `impact` for blast radius, on read-only callers, dependencies, imports, or execution flow.** Graph first; text search only for empty/`UNKNOWN`/literals.
- For security review, `explain({target: "fileOrSymbol"})` lists taint findings (source→sink flows; needs `analyze --pdg`).

## Never Do

- NEVER edit a function, class, or method before MCP/CLI impact analysis.
- NEVER ignore HIGH or CRITICAL risk warnings from impact analysis, and never read `UNKNOWN` as an all-clear — it means the walk could not answer, which is the one verdict that requires confirming by other means.
- NEVER rename symbols with find-and-replace — use `rename` which understands the call graph.
- NEVER commit before MCP/CLI graph change analysis.

## Resources

| Resource | Use for |
| --- | --- |
| `gitnexus://repo/family-calendar/context` | Codebase overview, check index freshness |
| `gitnexus://repo/family-calendar/clusters` | All functional areas |
| `gitnexus://repo/family-calendar/processes` | All execution flows |
| `gitnexus://repo/family-calendar/process/{name}` | Step-by-step execution trace |

## CLI

| Task | Read this skill file |
| --- | --- |
| Understand architecture / "How does X work?" | `.claude/skills/gitnexus-exploring/SKILL.md` |
| Blast radius / "What breaks if I change X?" | `.claude/skills/gitnexus-impact-analysis/SKILL.md` |
| Trace bugs / "Why is X failing?" | `.claude/skills/gitnexus-debugging/SKILL.md` |
| Rename / extract / split / refactor | `.claude/skills/gitnexus-refactoring/SKILL.md` |
| Tools, resources, schema reference | `.claude/skills/gitnexus-guide/SKILL.md` |
| Index, status, clean, wiki CLI commands | `.claude/skills/gitnexus-cli/SKILL.md` |

<!-- gitnexus:end -->
