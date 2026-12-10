# Data model

Every phone holds all entities in its local DB. After sync, the entities are identical on all phones. Field versions and merge rules are described in [sync.md](sync.md#clocks-and-merge-rules).

## Conventions

- **IDs** are random UUIDs (version 4), created on the device that creates the entity, and never reused.
- **Common fields** on every synced entity: `id`, `createdAt` (UTC instant), `createdBy` (deviceId), `deleted` (tombstone flag). The phone stamps `createdAt` and `createdBy` when the entity is first saved; edits never change them. `deleted` is set only by a delete op. Deleted entities stay in the DB so the deletion reaches every phone.
- **Field groups.** Some fields always change together and are versioned as one unit, so two phones can't produce an inconsistent mix (for example an end before the start). Groups are marked below.
- **Instants** (`createdAt` and similar) are stored in UTC.
- **Event times** are stored as local date-time plus an IANA time zone (for example `Europe/Warsaw`). A swimming lesson at 17:30 must stay at 17:30 across daylight-saving changes. All-day events store dates only, with an exclusive end date as in iCalendar.
- **Member labels.** Members are stored with real names. The UI shows "Me" for the member linked to the current device.

## Entities

### Family (one row)

| Field | Type | Notes |
|---|---|---|
| id | UUID | `familyId`; also present in every mailbox file |
| name | text | For example "Our family". Required, max 60 chars |

### Member

| Field | Type | Notes |
|---|---|---|
| id | UUID | |
| name | text | Required, max 40 chars |
| kind | enum | `ADULT`, `CHILD` |
| colorSlot | int | Index into the member palette (blue, orange, magenta, …). "Everyone" uses the primary color. |
| sortOrder | int | Order in chips and lists |

The avatar initial is derived from `name`, not stored.

### Device

| Field | Type | Notes |
|---|---|---|
| id | text | `deviceId`: 128 random bits, base32 (26 chars) |
| memberId | UUID | The adult using this phone |
| label | text | For example "Pixel 9" (from `Build.MODEL`). Required, max 60 chars |
| retired | bool | Set when the phone is removed. A retired id is never reused. |
| storageKeyId | text | Access key ID (not the secret) of this phone's OVH S3 user, so the owner knows which key to delete if the phone is lost |

The common `createdAt` field records when the phone was paired. Device rows are synced, so each phone knows the others (needed for cleanup and for "Partner's phone synced 10 min ago").

### Calendar

| Field | Type | Notes |
|---|---|---|
| id | UUID | |
| name | text | "Family", "School 2026/27". Required, max 60 chars |
| kind | enum | `FAMILY` (v1), `ICS_SUBSCRIPTION` (v2) |
| colorSlot | int? | Optional |
| sourceUrl | text? | v2 subscriptions only |
| ownerDeviceId | text? | v2: the device that refreshes the subscription |

v1 has a single `FAMILY` calendar. Imported events go into it, with their origin kept in `Event.source`. Showing or hiding a calendar is a per-device preference and is not synced.

### Event

| Field | Type | Group | Notes |
|---|---|---|---|
| id | UUID | | |
| calendarId | UUID | | |
| title | text | | Required, max 200 chars |
| allDay | bool | `when` | |
| start | local date-time or date | `when` | `2026-12-03T17:30`, or `2026-12-05` when all-day. Years 1800–2400. |
| end | local date-time or date | `when` | After `start`. Exclusive date for all-day events. |
| timeZone | IANA id? | `when` | Null for all-day events. Defaults to the phone's zone. |
| everyone | bool | `audience` | True = the whole family, including members added later |
| memberIds | set of UUID | `audience` | Used when `everyone` is false. At least one member. |
| location | text? | | Free text, max 500 chars |
| notes | text? | | Plain text, max 10,000 chars |
| rrule | text? | `recurrence` | RFC 5545 RRULE, for example `FREQ=WEEKLY;BYDAY=TH;UNTIL=20270225T235959Z`. Max 500 chars. The whole group is null for a single event. |
| exDates | list of local date-time | `recurrence` | Cancelled occurrences, by original start (00:00 for all-day series). Max 1,000. |
| seriesId | UUID? | | Set on a changed single occurrence: the id of its series |
| originalStart | local date-time? | | Set on a changed single occurrence: which occurrence it replaces |
| source | object | | `{type, uid?, importedAt?}`. `type` is `MANUAL`, `PHONE_CALENDAR`, `ICS_FILE` or `ICS_SUBSCRIPTION`. `uid` is used to skip duplicates when importing again. |

**Reminders** are personal and stored only on each phone; see [Local-only data](#local-only-data-never-synced).

**Recurrence (v1 subset).** `FREQ` DAILY, WEEKLY (with `BYDAY`), MONTHLY (`BYMONTHDAY`, or `BYDAY` with an ordinal such as `2SA`), YEARLY (optionally with `BYMONTH`); `INTERVAL`; `COUNT` or `UNTIL` (a date for all-day series, a UTC date-time for timed ones); `WKST`. Any other rule part makes the rule unreadable: the event is then shown once, at its start, and can't be saved from this app. Occurrences are expanded locally for the visible range, in the event's own time, so 17:30 stays 17:30 across daylight-saving changes. `DTSTART` counts as the first occurrence, as in RFC 5545.

The editor offers daily, weekly (on one or more weekdays), monthly (on the day of the month, or on the nth weekday such as the second Saturday) and yearly, every N periods, ending never, on a date or after N times. Weekdays, days of the month and dates follow the start date unless chosen otherwise, so moving a weekly event from Thursday to Friday moves the series to Fridays. A rule the editor can't show is kept as written unless another option is chosen.

Changing an occurrence asks which occurrences the change applies to:

- *This event*: create an override Event with `seriesId` and `originalStart`. It replaces that occurrence. Not offered when the repeat itself changes.
- *This and following*: set `UNTIL` on the old series (just before the occurrence, replacing `COUNT`) and create a new series from the chosen occurrence, with the rest of the count. From the first occurrence this is the same as *All events*.
- *All events*: change the series; a new time moves the whole series by the same amount.
- If the time changes in the last two cases, the affected cancelled dates and overrides are dropped, because their dates no longer match (the dialog says so). Otherwise they move to the new series.
- *Delete one occurrence*: add its original start to `exDates` (and delete its override, if any). *Delete this and following*: end the series before it. *Delete all*: delete the series.
- *Delete an event*: also deletes its attachments (each with its own delete op, so their blobs can be cleaned up), the overrides of a series, and this phone's reminders for them.
- Editing an override changes only that occurrence; deleting it also cancels the occurrence in its series.

### Attachment

| Field | Type | Notes |
|---|---|---|
| id | UUID | |
| eventId | UUID | |
| fileName | text | As shown to the user; max 255 chars, no `/`, `\` or control characters. Never used to build a path. |
| mimeType | text | `application/pdf`, `image/jpeg`, `image/webp`, `image/png` |
| sizeBytes | long | Plaintext size |
| contentId | text | Keyed hash of the content, 64 lowercase hex chars (see [security.md](security.md#keys)); also the blob's name in the mailbox |

Attachments are separate entities, not a list on the event, so two people can add files at the same time without overwriting each other. The same file attached twice is stored once (same `contentId`).

Limits and processing:

- Max 20 MB per file.
- Photos are downscaled to 2560 px on the long edge and re-encoded (JPEG or WebP, quality ~85). GPS location is removed from photo metadata.
- PDFs are stored unchanged.

### List

Shared checklists for shopping, to-dos and packing (schema 2). There is one kind of list: a name and items to tick. Every list belongs to the whole family.

| Field | Type | Notes |
|---|---|---|
| id | UUID | |
| name | text | "Shopping", "Weekend trip". Required, max 60 chars |
| position | order key | Place among the lists (see [Ordering](#ordering)) |

### List item

| Field | Type | Notes |
|---|---|---|
| id | UUID | |
| listId | UUID | |
| text | text | Required, max 500 chars, one line |
| checked | bool | Ticked |
| position | order key | Place in its list; unchanged by ticking |

Items are separate entities, not a list inside the List, for the same reason as attachments: two people can add, tick or edit different items at the same time and nothing is overwritten. Each field follows the normal per-field rules, so if one phone ticks "Milk" while the other renames it to "Oat milk", both changes are kept. If both tick and untick it, the later change wins.

#### Ordering

`position` is an order key: a short string of the characters `0–9`, `A–Z`, `a–z`, compared as plain text. A new or moved entry gets a key between its new neighbours (for example `aV` between `a` and `b`; a key never ends in `0`, so there is always room before it), so moving it changes only its own `position`, and the keys never run out. Two phones that put an entry in the same spot at the same time may produce the same key; ties are broken by `id`, so every phone shows the same order.

#### Behaviour

- New items go to the end of the open items. Pasting several lines adds one item per line.
- Ticked items move to a *Done* section under the open ones, keeping their order; unticking puts an item back where it was, because its `position` didn't change.
- *Uncheck all* unticks every item, to reuse a list (packing). It is one op per ticked item.
- *Delete done items* deletes the ticked items, each with its own delete op.
- Open items and lists are reordered by dragging their handle (TalkBack: *Move up* / *Move down*). Done items keep their place.
- Deleting a list also deletes its items (each with its own delete op), as deleting an event deletes its attachments.
- Limits: 100 lists, 1,000 items per list. Lists aren't part of reminders or of the calendar's person filter.

## Local-only data (never synced)

- **Reminders**, per event and per phone. Each item is `{"minutesBefore": 120}` (timed events) or `{"daysBefore": 1, "at": "18:00"}` (all-day events), max 5 per event. For a repeating event they apply to every occurrence; a changed occurrence without its own set uses its series' set. Switching an event between timed and all-day drops its own set, so the defaults apply again.
- **Default reminders**, per phone: one default for timed events, one for all-day events, and which members' events get them (for example "events with me or Kid"; an event for everyone counts for each member). They apply to every event without its own set on this phone: events from the other phone or an import, and new events whose reminders were left as offered. Changing the defaults changes all those events. Until changed: 30 minutes before, and the day before at 18:00, for events with the phone's own member.
- Reminders aren't synced, aren't in snapshots and aren't restored on a new phone; the defaults apply there again.
- Per-device preferences: visible calendars, member filter, notification settings, theme.
- Sync state: own `seq` counter, last applied `seq` per device, prepared bundles (see [sync.md](sync.md#push-uploading-own-changes)).
- Attachment cache state (downloaded or not).
- The wrapped family secret and this phone's storage access key (see [security.md](security.md#where-the-secret-lives-on-the-phone)).

## Local storage

Each phone keeps its copy in a Room database in app-private storage (`:data`, package `local`). All code goes through `LocalStore`; nothing else touches the tables.

| Table | Contents |
|---|---|
| `synced_entity` | One row per synced entity, keyed by `(type, id)`. `fields` (JSON of every field and field group, unknown keys from newer versions included) and `versions` (JSON: field name → HLC) are the source of truth. The other columns are derived on every write, for queries only: `deleted`; `decodable` (false while the fields don't form a valid entity, for example an edit that arrived before the create op); `parent_id` (an attachment's event, an override's series, or a list item's list); for events `range_start`/`range_end` (epoch millis, widened by a day for all-day events so the filter works in every time zone) and `recurring`. |
| `outbox` | Local ops waiting for the next bundle, in order |
| `local_value` | Small local values: `device.id`, `hlc.last` (the clock survives restarts), `member.me` (the member who uses this phone, shown as "Me"; set at family setup), the sync cursors, `reminders.defaults` (JSON), `reminders.shownUntil` (until when reminders have been shown) and `notifications.asked`. Never secrets. |
| `reminder_set` | This phone's reminders per event (JSON list). A missing row means the defaults apply. |

- **First launch**: the family, its `FAMILY` calendar and the members are saved together in one transaction (`saveAll`), with `member.me`.
- **Local edit**: validate, then in one transaction: load the row, compute the changed fields, take a new HLC, store the merged row, append the op to `outbox`, store `hlc.last`. Writes are serialised, so HLC order and outbox order always agree.
- **Remote ops** (bundles, snapshots): the same per-field merge, in one transaction per bundle. The clock moves past every HLC it sees.
- **Range queries** return single events whose stored range overlaps, plus every series that starts before the range ends. Series are expanded and exact overlap is checked in memory, in the phone's current zone.
- Schema changes ship with a migration and a migration test; exported schemas are committed in `data/schemas`.

## Rules when applying ops

- Unknown fields are ignored (forward compatibility within the same schema version).
- Ops can arrive before the entity they refer to (for example an attachment before its event when there are three or more devices). They're applied anyway; the UI hides entities whose parent is missing or deleted.
- Input validation (lengths, `end` after `start`, at least one member) happens in the UI before the op is created. Ops from other devices that break validation are still stored but shown as "needs attention" rather than dropped.
