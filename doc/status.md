# Status and backlog

Where the project stands, for whoever picks it up next. Update it when a feature lands or an open item is settled. Last updated 10 December 2026.

## Built

| Feature | Commit |
|---|---|
| Project docs and Android skeleton | `3bbd27d` |
| Domain model, merge rules, local database | `ed1f708` |
| Family setup, agenda and event editor screens | `52e6d55` |
| Repeating events | `eb97848` |
| Sync between phones through OVH storage (encryption, push and pull, pairing by QR code, recovery code) | `aa3dace` |
| OVHcloud setup guide and phone-key script | `d08a3cc` |
| Storage work off the main thread; recovery from an interrupted first setup | `280fda6` |
| Version, build number and commit on Family → App | `fc985cf` |
| Personal reminders: per event plus defaults, notifications that open the event | `f236262` |
| QR scanner fixed in release builds (R8 keep rule); release key documented | `c5b12eb` |
| Panda launcher icon | `56167ed` |
| Coloured dots per person in the Agenda's week strip | `6f3a635` |
| Week strip that opens into the month; the day list shows only the selected day; Month tab removed | `d46c178` |
| Shared lists in the data model and sync (schema 2) | `cbe5aa7` |
| Lists tab: lists, items, Done section, drag to reorder, multi-line paste | `7702339` |

## Waiting on the owner

- **Push** `cbe5aa7` and `7702339` from the Mac.
- **Run the tests for Lists**:
  - `./gradlew test` covers `OrderKeyTest`, `OrderingTest`, `ListTextTest`, and the list cases in the Validation, EntityCodec and SyncFiles tests.
  - `./gradlew :data:connectedAndroidTest` covers `LocalStoreTest.deletingAListDeletesItsItems`.

  Then try Lists on two devices:
  - create, add, tick, reorder;
  - Uncheck all, rename, Delete done items, Delete list (the list closes by itself on the other device).
- **Check multi-line paste**: pasting several lines into "Add item" should add one item per line. A single-line Compose field may join the lines instead.
- **Update both devices together**: schema 2 bundles can't be read by older builds.
- **Authorise the phones** on the Developer Console's Devices page before January 2027.
- **OVHcloud**:
  - Set up the production bucket; the devices still use the test bucket.
  - Delete phone users that are no longer used: the emulator's first user, whose secret key was lost, and the user made for the emulator's release build once testing on it ends.
- **GitNexus files**: decide whether to commit `AGENTS.md`, `CLAUDE.md` and `.claude/skills/`. Never commit `.claude/settings.local.json`.

## Not built yet

From the v1 list in [architecture.md](architecture.md#phases):

- Attachments: the model and storage exist; there's no UI.
- Daily snapshots. Until they exist, a device with a missing bundle waits for a later pull.
- One-time import from phone calendars and `.ics` files.

Other open work:

- Import from Google Keep: agreed as "later, if needed".
- detekt and ktlint aren't wired into the build yet; there's no pre-commit hook.

## Test setup

- The owner's phone (Android 16) runs the release build.
- An Android Studio Pixel emulator acts as the second family device, with debug and release builds.
- Both are paired on the test bucket. The second adult's phone isn't set up yet.
- When the owner pastes logs, check which device they come from; logs from the emulator have been mistaken for the phone's before.

## Decisions taken in chat (also in the docs)

- **Lists:** one kind of reusable checklist, all lists shared, no private lists (D12). Ticking keeps an item's place; *Uncheck all* reuses a packing list.
- **Agenda:** the week strip opens into the month by dragging it down; there's no separate Month tab. The list under it shows only the selected day.
- **Reminders:** personal to each phone (D6). One exact alarm. Notification permission is asked once, after an explanation.
- **Distribution:** limited distribution account; application ID `pl.pandadev.calendar` (D11).
