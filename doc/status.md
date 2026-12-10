# Status and backlog

Where the project stands, for whoever picks it up next. Update it when a feature lands or an open item is settled. Last updated 11 December 2026.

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
| Shared lists in the data model and sync (schema 2) | `f11e378` |
| Lists tab: lists, items, Done section, drag to reorder, multi-line paste | `8777bb6` |
| Size limit on files downloaded from the bucket (SEC-NET-6) | `257624c` |
| Screen-lock prompt before the pairing code; no screen capture on Add phone and Set up sync; warning when the phone has no screen lock | `ab44955` |
| Reminders fixed on Android 13 | `7602c0e` |
| Agenda list of every day with events, in step with the calendar both ways (replaces the one-day list) | `a0f2bf9` |
| Past days faded in the Agenda list | `1da4c8c` |
| Map button on the event's location, opening a map app the user picks | `cd4a911` |

## Waiting on the owner

- **Run the tests for Lists**:
  - `./gradlew test` covers `OrderKeyTest`, `OrderingTest`, `ListTextTest`, and the list cases in the Validation, EntityCodec and SyncFiles tests.
  - `./gradlew :data:connectedAndroidTest` covers `LocalStoreTest.deletingAListDeletesItsItems`.

  Then try Lists on two devices:
  - create, add, tick, reorder;
  - Uncheck all, rename, Delete done items, Delete list (the list closes by itself on the other device).
- **Check the security fixes** (`257624c`, `ab44955`; pushed, not yet tried on a phone):
  - Download size limit (SEC-NET-6): `SyncEngineTest.oversizedFilesAreNotDownloaded` passes on the emulator. Still to do: sync two devices as usual. This shows that OVH reports each file's size: if it didn't, every download would be refused with "A file from another phone couldn't be read".
  - Screen lock before the pairing code (SEC-AUT-1): on a phone with a screen lock, Family → Add phone → "Show code" must ask for the fingerprint or PIN first; cancelling must show no code.
  - Screen capture (SEC-STO-5): a screenshot of the Add phone and Set up sync screens must be refused.
  - No screen lock (SEC-STO-8): on a device without one, the first-launch, Join and Set up sync screens show a red warning, and "Show code" works without asking.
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
- An Android Studio Pixel emulator acts as the second family device. It runs only the debug build (`pl.pandadev.calendar.debug`), so update it with `adb -e install -r app/build/outputs/apk/debug/app-debug.apk`. `./gradlew installDebug` would also install the debug app on the phone while both are connected.
- Both are paired on the test bucket. The second adult's phone isn't set up yet.
- When the owner pastes logs, check which device they come from; logs from the emulator have been mistaken for the phone's before.

## Decisions taken in chat (also in the docs)

- **Lists:** one kind of reusable checklist, all lists shared, no private lists (D12). Ticking keeps an item's place; *Uncheck all* reuses a packing list.
- **Agenda:** the week strip opens into the month by dragging it down; there's no separate Month tab. The list under it follows the selected day (agreed 10 December 2026; it replaces the one-day list from `d46c178`):
  - **Contents:** only days with events, today included, each under its date header; an event spanning several days appears on each. The list holds the selected day's calendar year and one either side, so at least a year either way, and reloads when the selection enters another year. With nothing in it, it shows "Nothing planned" in the middle.
  - **Calendar → list:** tapping a day (week or month), swiping a week or month, Today and the person filter scroll the list to that day, or to the next day with events. The scroll is animated, except the first view when the screen opens. The tapped day stays selected even when the list lands on a later day, so "New event" uses it.
  - **List → calendar:** only the user's own scrolling changes the selection. The top row's day becomes selected once the previous day's last event has scrolled off the top. The week strip and the month title follow; scrolling the list folds an open month back to its week. No pinned day header.
  - **End of the list:** it ends plainly, with no "nothing more" line. The last two or three days can't reach the top; tapping them still selects them.
  - **Past days** (agreed 11 December 2026): in the list, each day before today, its header and its events, is drawn at 60% opacity, so scrolling into the past shows at a glance. Today stays as it is all day, and the calendar keeps its look.
- **Location in a map app** (agreed 11 December 2026): on the event screen, a map button at the end of the Location field, shown when it isn't empty, opens Android's app chooser every time (Google Maps or any other app that opens `geo:` links) with the location as a search. Agenda rows stay as they are. Only the location leaves the app (SEC-PLT-10).
- **Reminders:** personal to each phone (D6). One exact alarm. Notification permission is asked once, after an explanation.
- **Distribution:** limited distribution account; application ID `pl.pandadev.calendar` (D11).
