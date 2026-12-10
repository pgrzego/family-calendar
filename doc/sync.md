# Sync: the storage mailbox

## The idea

Each phone keeps all data in its local DB. Every local change is recorded as an **op** in an outbox. Ops are packed into numbered, encrypted **bundle** files and uploaded to a private storage bucket. The other phone downloads the bundles it hasn't applied yet, decrypts them and applies the ops.

Each phone only ever writes its own files, so the drive never has two writers on one file. Conflicting edits are resolved field by field: the later change wins.

## Storage

- Provider: OVHcloud Object Storage, region Warsaw (`waw`), Standard class. S3-compatible API, AWS Signature V4, endpoint `https://s3.waw.io.cloud.ovh.net`.
- One private bucket for the family, for example `famcal-<random suffix>`.
- Versioning is on. A lifecycle rule removes old (noncurrent) versions and leftover delete markers after 30 days, so anything deleted or overwritten by mistake can be restored for 30 days.
- Access: one S3 user per phone, limited by policy to this bucket. The bucket and the phone keys are created with the owner's admin access, outside the app. See [security.md](security.md#storage-access).
- No personal account (Microsoft, Google) is involved, and nothing is added to Android settings.
- Cost: about 0.0355 PLN net per GB per month, with no charges for downloads or requests. Expected use is under 1 GB, so a few grosze a month.

### Files

The bucket is flat. Object keys carry everything a reader needs (kind, device, seq). Numbers are zero-padded, so a prefix listing returns one device's bundles in order.

| Kind | File name | Written by | Content |
|---|---|---|---|
| Family marker | `family.bin` | First device, once | `familyId` (also readable in plaintext), schema version, key epoch. Decrypting it proves a device has the right key. |
| Bundle | `b_<deviceId>_<seq>.bin` (seq zero-padded to 10 digits) | Its device, once; never modified | A batch of ops |
| Blob | `f_<contentId>.bin` | The device that adds the attachment | Attachment bytes, streaming encryption |
| Device state | `s_<deviceId>.bin` | Its device; overwritten on each sync | Sync cursor and health info |
| Snapshot | `n_<deviceId>_<yyyymmdd>.bin` | Each device, daily | Full state; see [backup-and-restore.md](backup-and-restore.md#snapshots) |

Every file starts with a small plaintext header (magic, format version, key epoch) followed by ciphertext; see [security.md](security.md#file-encryption).

Bundles, blobs and snapshots never change after upload; a retry sends the same bytes under the same key, which is harmless. Device state files are overwritten on each sync. Every file, attachments included (max 20 MB), is sent with a single PUT and retried as a whole if it fails.

### Bundle content

Before encryption, a bundle is gzip-compressed UTF-8 JSON:

```json
{
  "format": 1,
  "schema": 1,
  "family": "6f1c2a0e-…",
  "device": "K3J5Q7…",
  "seq": 42,
  "createdAt": "2026-12-03T16:31:07Z",
  "ops": [
    {
      "hlc": "0001796311867123-0000-K3J5Q7…",
      "type": "event",
      "id": "0b8d…",
      "set": {
        "title": "Swimming lesson",
        "when": { "allDay": false, "start": "2026-12-03T17:30", "end": "2026-12-03T18:30", "timeZone": "Europe/Warsaw" },
        "audience": { "everyone": false, "memberIds": ["5e21…"] },
        "recurrence": { "rrule": "FREQ=WEEKLY;BYDAY=TH", "exDates": [] }
      }
    },
    { "hlc": "0001796311901456-0000-K3J5Q7…", "type": "attachment", "id": "a91c…", "set": { "deleted": true } }
  ]
}
```

- One op = one entity, any number of fields or field groups, one HLC.
- A new entity is an op that sets all its fields plus `createdAt` and `createdBy`, but not `deleted`. Only a delete op (or a v2 restore) sets `deleted`, which is what makes it sticky.
- Bundles are capped at 500 ops or 1 MB; a large import is split into several bundles.

### Device state content

```json
{
  "format": 1, "schema": 1, "device": "K3J5Q7…", "appVersion": "1.0.0",
  "updatedAt": "2026-12-03T16:31:09Z",
  "lastSeq": 42,
  "applied": { "M8PW2D…": 17 }
}
```

Used for cleanup (what every device has applied), for "Partner's phone synced 10 min ago", and for noticing that the other phone runs a newer schema.

## Clocks and merge rules

### Hybrid logical clock (HLC)

Every op carries an HLC made of wall-clock milliseconds, a counter and the deviceId. It's encoded as a fixed-width string, so plain string comparison gives the right order:

```
<wallMillis, 16 digits>-<counter, 4 digits>-<deviceId>
```

- **New local op**: `wall = max(now, last.wall)`. If `wall` equals `last.wall`, the counter goes up by one; otherwise it resets to 0.
- **Remote op received**: `last = max(last, remote)`, so the local clock never falls behind anything it has seen.
- Ties are impossible because the deviceId is part of the value.
- A remote HLC more than 1 hour ahead of the local clock is logged as a warning (a phone with a wrong date). Ordering stays consistent anyway.

### Per-field last-writer-wins

Each synced row stores, for every field or field group, the HLC of the op that last set it (`fieldVersions`). When an op with HLC `h` sets field `f`:

- if `h` is greater than `fieldVersions[f]` (or there is none), the value is replaced and `fieldVersions[f] = h`;
- otherwise that field of the op is ignored.

Applying an op twice changes nothing, and ops from different devices can be applied in any order with the same result.

Field rules:

- Scalar fields (`title`, `location`, `notes`, …) use the rule above.
- Field groups (`when`, `audience`, `recurrence`; see [data-model.md](data-model.md#event)) are versioned and replaced as one unit.
- Lists and sets inside a group (`memberIds`, `exDates`) are replaced together with their group.
- Attachments are separate entities, so files added on two phones at the same time are both kept.
- `deleted` is sticky: once true, it stays true unless a later explicit restore sets it back to false (v2 "Recently deleted"). Edits to a deleted entity are stored but never shown.

| Phone A | Phone B (same time, before syncing) | Result |
|---|---|---|
| Changes the title | Changes the location | Both changes kept |
| Moves the event to 18:00 | Moves it to 19:00 | The later edit wins |
| Deletes the event | Edits its notes | Stays deleted; B shows "Partner deleted …" |
| Adds a ticket PDF | Adds a photo | Both attachments kept |

## Push (uploading own changes)

1. A local edit writes the entity change and its op to the outbox **in one DB transaction**.
2. The app schedules a unique one-time push job (network required, about 10 s delay to batch quick edits).
3. The push job:
   1. If a prepared bundle exists from an earlier failed attempt, upload that first, unchanged.
   2. Otherwise take all outbox ops, assign `seq = lastSeq + 1`, build and encrypt the bundle, store its bytes and `seq` as *prepared*, and remove the ops from the outbox, all in one transaction.
   3. Upload any blobs the bundle refers to that aren't on the drive yet. Blobs go first, so no reader sees an attachment whose file is missing.
   4. Upload the bundle. On success, delete the prepared copy and set `lastSeq`. On failure, retry with backoff using the same bytes and the same `seq`.
4. Once a `seq` is assigned, its bundle is never rebuilt or renumbered.

## Pull (applying others' changes)

Triggers: the app comes to the foreground; after each push; a periodic job every 15 minutes (network required); pull-to-refresh.

1. For every other device D, list keys with prefix `b_<D>_` starting after `b_<D>_<applied[D]>` (ListObjectsV2 with `start-after`). The result contains only bundles this phone hasn't applied yet, already in order. Other devices are discovered by listing the `s_` prefix.
2. Download the other devices' state files when they have changed (needed for cleanup and for "last synced" status).
3. Apply them strictly in order (`applied[D] + 1`, `+ 2`, …): download, decrypt, check that `family`, `device` and `seq` match the file, then apply all ops and set `applied[D] = seq` in one transaction. At the first missing number, stop for that device and try again on the next pull (see the gap rule below).
4. Download blobs for new attachments: right away if the event is within the next 14 days or the file is up to 5 MB, otherwise on an unmetered network.
5. Apply this phone's default reminders to new events, reschedule reminders for changed events, and optionally notify: "Partner added The Nutcracker".
6. Upload the device state file.

If a bundle's `schema` is newer than the app understands, the app stops applying that device's bundles and shows "Update the app to keep syncing". Nothing is lost; the bundles wait on the drive.

Schema versions:

- **1**: family, members, devices, calendars, events, attachments.
- **2**: adds lists and list items ([data-model.md](data-model.md#list)). A phone on schema 1 pauses the other phone's bundles until it's updated, so both phones should be updated together.

**Gap rule.** Bundle numbers below what a device still needs can be missing because they were cleaned up or the folder was wiped. If the needed bundle is missing and the author's newest snapshot covers it (its `vector` entry for that device is at least the needed `seq`), merge that snapshot using the normal per-field rules and continue from its `vector`. Snapshots carry field versions, so merging them is safe.

## Cleanup

- **Bundles**: a device deletes its own bundles once every other active device's state file shows they're applied and they're older than 7 days. Only the author deletes its files.
- **New devices** never need old bundles; they start from a snapshot.
- **Blobs**: a blob is deleted when no attachment that isn't deleted refers to it and the last referring attachment was deleted more than 30 days ago. To avoid races, only the active device with the smallest `deviceId` deletes blobs.
- **Snapshots**: each device keeps its own last 14 and deletes older ones. Blob grace (30 days) is longer than snapshot retention (14 days), so every kept snapshot's attachments still exist.
- **Retired devices**: the device with the smallest `deviceId` deletes a retired device's state file and snapshots, and its bundles once they're applied everywhere.

## Pairing and first sync

Security details are in [security.md](security.md#pairing).

- **First phone**: enter the bucket name and this phone's access key → `family.bin` doesn't exist → create the family, secret and members → upload `family.bin` and a first snapshot → show the recovery code. The secret is kept on the phone before the upload, so if the upload reaches the bucket but its answer is lost, trying again recognises the phone's own `family.bin` (it opens with that secret) and carries on.
- **Joining phone**: the owner creates an access key for it in OVH → on a paired phone, "Add phone" takes that key and shows a QR code → the joining phone scans it → decrypts `family.bin` to verify the family secret → downloads the newest snapshot (from any device) → applies bundles newer than the snapshot's `vector` → uploads its own state file. It gets a new `deviceId` and starts at `seq = 1`.

## Failure and edge cases

| Situation | Behaviour |
|---|---|
| No network | Everything works locally; the outbox grows; push resumes when online |
| Upload timed out but actually succeeded | The retry uploads the same file again; readers ignore the duplicate |
| Next bundle not visible yet | Stop for that device and retry on the next pull, or apply the gap rule |
| A bundle is larger than its limit (SEC-NET-6), fails decryption or doesn't match its name | It isn't applied, and an oversized one isn't even downloaded. That device's bundles wait, the other devices' are still applied, and the app shows "A file from another phone couldn't be read". Restoring the file's earlier version in OVH (kept for 30 days) lets sync continue. |
| Objects deleted by mistake, or bucket emptied | Restore the earlier versions (kept for 30 days). Otherwise a phone that finds `family.bin` missing while it has local data re-seeds the bucket: it uploads `family.bin` and a fresh snapshot and keeps its `seq` numbering. The other phone continues through the gap rule. |
| App reinstalled or data cleared | Treated as a new device: pair again. The old `deviceId` is retired from the other phone. |
| Phone clock wrong | HLC keeps the order consistent; a warning is logged |
| Both phones offline for days, both edited | Merged with the rules above when they reconnect |
| OVH outage, or account suspended (for example an expired payment card) | Uploads fail and are retried with backoff; after 24 hours the app shows a banner. Local work continues. |
| Access key deleted or wrong (HTTP 403) | The app shows "Storage access denied" and asks for a new key; nothing is lost |
| Phone clock more than 15 minutes off | Requests fail with `RequestTimeTooSkewed`; the client retries using the time from the server's `Date` header |

## Timing expectations

- A change made on phone A appears on phone B within seconds when B opens the app, or within about 15 minutes in the background.
- Battery savers can delay background sync further. Onboarding should suggest excluding the app from battery optimization on brands known to stop background work.

## Implementation status (v1, step 1)

- Done: family marker, bundles, device state files, push with prepared bundles, pull in order per device, first-phone setup, pairing by QR code, background jobs (after edits with a 10 s delay, when the app opens, every 15 minutes).
- Not yet: snapshots (a joining phone applies every bundle from the start, which works because nothing is cleaned up yet), the gap rule's snapshot fallback (a missing bundle makes that device wait and shows "Waiting for changes"), cleanup, recovery-code restore, removing a phone, attachments and blobs.
- Bundles are capped at 500 ops; a bundle over 1 MB compressed is rebuilt with half as many ops.
- The S3 client sends no optional checksums (`WHEN_REQUIRED`), which S3-compatible services don't all accept.
- All storage work runs off the main thread, including closing the client: that shuts down TLS connections, which writes to the network.

## Future transports

Bundles, blobs and snapshots are self-contained encrypted files. A same-Wi-Fi or Nearby transport would exchange exactly the same files and the same `applied` cursors; the merge rules don't change.
