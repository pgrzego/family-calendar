# Architecture

## Goals

- One shared calendar for the family on two (later possibly more) Android phones from different manufacturers.
- Events with members, reminders, notes and attachments (ticket PDFs, photos).
- Import from phone calendars and `.ics` files.
- Works offline. Tickets open at the venue without signal.
- Running cost: zero. No server to maintain.
- Only the family's phones can read the data. The cloud provider stores encrypted files only.
- UI in English and Polish.

## Non-goals (for now)

- iOS, web or desktop clients.
- More than one family per installation, or sharing with people outside the family (except exporting `.ics` in v2).
- Real-time sync measured in seconds. Minutes are fine.
- Two-way sync with Google Calendar or other calendar services.

## Overview

```
┌─────────────── Phone A ───────────────┐      ┌─────────────── Phone B ───────────────┐
│ UI → local DB (full copy) → outbox    │      │ UI → local DB (full copy) → outbox    │
│ Reminders scheduled on this phone     │      │ Reminders scheduled on this phone     │
│ Attachment files cached on this phone │      │ Attachment files cached on this phone │
└──────────────────┬────────────────────┘      └───────────────────┬───────────────────┘
                   │   push / pull encrypted files over HTTPS      │
                   ▼                                               ▼
        ┌────────────────────────────────────────────────────────────────────┐
        │ OVHcloud Object Storage · Warsaw · private bucket (S3 API)         │
        │ bundles from A · bundles from B · blobs · snapshots · device state │
        └────────────────────────────────────────────────────────────────────┘
```

The local DB is the source of truth on each phone, and the UI reads only the local DB. The mailbox is a relay and a backup; the UI never queries it directly.

## Components inside the app

| Component | Responsibility |
|---|---|
| UI | Compose screens following the design canvas. Observes the local DB. |
| Local store | Room DB with entities, per-field versions, outbox and sync state. Attachments as files in app-private storage. |
| Sync engine | Builds, encrypts and uploads bundles; downloads and applies other devices' bundles; writes snapshots; cleans up. Runs in WorkManager workers. |
| Mailbox client | Minimal S3 client (AWS Signature V4) for one private bucket in OVHcloud Object Storage, Warsaw region. Hidden behind a `Mailbox` interface so another storage (for example Koofr over WebDAV) can be added later. |
| Storage access | One S3 access key per phone, stored wrapped by the Android Keystore. No personal account on the phone. |
| Crypto | AES-256-GCM (Tink) with keys derived from the family secret. The secret is stored wrapped by an Android Keystore key. |
| Reminders | Each phone's own reminders (not synced). Schedules local notifications; reschedules after sync, reboot and time-zone change. |
| Importers | Phone calendars (CalendarContract) and `.ics` files turned into ops. |

## Key decisions

| # | Decision | Why | Alternatives considered |
|---|---|---|---|
| D1 | No backend server, local-first | Zero cost, nothing to maintain, privacy | OVH VPS + PocketBase (~€4/month), AWS serverless, Firebase |
| D2 | Sync through a cloud folder used as a mailbox | Phones don't need to be online at the same time; works from anywhere; robust against manufacturers' background limits | Same-Wi-Fi phone-to-phone, Nearby Connections, share-as-file |
| D3 | One private bucket in OVHcloud Object Storage, Warsaw region (S3 API), with one access key per phone | Data stays in Poland; no personal account on the phones; a lost phone can be cut off on its own; versioning protects against deletion. Downsides: a few grosze a month and an OVH account with a payment method; keys are entered by hand when adding a phone. | Free Microsoft account with an OneDrive app folder (can't sign out one phone only); Koofr over WebDAV (free, but a small company); Google Drive hidden folder (account must be added to Android settings); anonymous OneDrive edit link (not possible through the API) |
| D4 | End-to-end encryption with one family secret | The provider sees only ciphertext | None; this is a requirement |
| D5 | Per-field last-writer-wins with HLC timestamps; deletes are sticky | Two editors, rare conflicts, simple and predictable | CRDT library such as Automerge (more than needed) |
| D6 | Reminders are personal: set, stored and fired on each phone; not synced or backed up | Each adult wants different reminders; no push infrastructure needed | Shared reminders on the event; server push via FCM (needs a server) |
| D7 | Android Auto Backup disabled | Restoring an old device identity would break bundle numbering; snapshots already cover backup | Auto Backup for the database |
| D8 | Sync data is transport-agnostic (self-contained encrypted files) | A Wi-Fi or Nearby transport can be added later without changing data or merge rules | — |
| D9 | Weeks start on Monday; 24-hour clock in every language | Family preference | Follow the phone's locale |
| D10 | English and Polish; the app follows the system language (and the Android 13+ per-app language setting) | Family preference | English only |
| D11 | Distribution as a signed APK, registered through a free limited distribution account (Android developer verification) | Normal installs and updates on our phones once verification applies worldwide (January 2027); no public store listing | Google Play (public listing and review); installing with `adb` every time |
| D12 | Lists (shopping, to-dos, packing) are one kind of shared checklist, synced like events, with items as separate entities | Replaces Google Keep with our own encrypted copy; one model covers all three uses; items edited on two phones at once merge per field | Keep on Google Keep; separate list types with their own features from the start; private lists (not possible: every phone receives all data) |

## Platform constraints we design around

- **Background work.** Periodic WorkManager jobs run at most every 15 minutes, and Doze, App Standby buckets and manufacturer battery savers can delay them further. So the app syncs when opened, after each local change and periodically, and never depends on exact background timing.
- **Reminders** use one exact alarm (calendar apps may declare `USE_EXACT_ALARM`), set for the next reminder. When it goes off, the app shows what's due and sets the alarm for the next one. It's set again after every change to the events (made here or synced), this phone's reminders or its defaults, and after a reboot, an app update, or a clock, time-zone or language change. A reminder missed while the phone was off is shown late if its event hasn't ended, up to 7 days late. The plan is computed in `:core` (`ReminderPlanner`), so it's tested without a phone.
- **Local network.** Not used in v1. Apps targeting Android 17 need the `ACCESS_LOCAL_NETWORK` runtime permission for LAN traffic, which matters only if a Wi-Fi transport is added later.
- **Storage bucket.** Versioning keeps deleted or overwritten objects for 30 days, and the phones can re-seed the bucket from their local copies (see [sync.md](sync.md#failure-and-edge-cases)).
- **Clock.** S3 request signing fails if the phone's clock is more than 15 minutes off; the client corrects for this using the server's `Date` header.

## Phases

- **v1**: family setup and pairing; members; one-off and repeating events; personal reminders, notes, attachments; agenda whose week strip opens into the month; shared checklists (shopping, to-dos, packing) in a Lists tab; light and dark theme; English and Polish; storage mailbox sync; daily snapshots; one-time import from phone calendars and `.ics` files.
- **v2**: `.ics` link subscriptions (school, club), refreshed by the device that added them; share an event as `.ics`; manual encrypted backup export to any location through the system file picker; "Recently deleted" with restore; family key rotation.
- **Later, if needed**: phone-to-phone sync on home Wi-Fi or via Nearby; read-only mirroring of a phone calendar (for example a work calendar); other storage behind the same `Mailbox` interface (Koofr over WebDAV, OneDrive).

## Decided in review (29 November 2026)

- Reminders are personal to each phone and not part of sync or backup (D6).
- Storage is a private OVHcloud Object Storage bucket in Warsaw, with one access key per phone (D3).
- Attachments up to 20 MB per file.
- Weeks start on Monday; 24-hour clock (D9).
- English and Polish, following the system language (D10).
- Both phones run Android 16; the app supports Android 13 and later.
- Distribution through a free limited distribution account (D11).
- Application ID: `pl.pandadev.calendar`.

## Open questions

None at the moment.
