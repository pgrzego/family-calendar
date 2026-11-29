# Backup and restore

## Copies of the data

1. Phone A: full local copy.
2. Phone B: full local copy.
3. The OVH bucket: daily snapshots from each phone, recent bundles and all attachment blobs, all encrypted. Versioning keeps deleted or overwritten objects for another 30 days.
4. Optional (v2): a manual export file saved anywhere (for example a USB drive or another cloud drive) through the Android file picker.

## Snapshots

- **When**: each phone writes one snapshot per day, as a WorkManager job that runs once every 24 hours while the phone is charging and on an unmetered network.
- **Content**: all synced entities, including deleted ones, with their field versions (HLCs), plus a `vector` that maps every `deviceId` (own included) to the last bundle `seq` included. Attachments aren't copied in; the snapshot refers to blobs by `contentId`.
- **Format**: gzip-compressed JSON, encrypted as described in [security.md](security.md#file-encryption). File name: `n_<deviceId>_<yyyymmdd>.bin`.
- **Retention**: each phone keeps its own last 14 snapshots. Blobs are kept for 30 days after their last reference is deleted, so every kept snapshot's attachments still exist.
- **Uses**: starting point for a newly paired phone, recovery after losing a phone, filling gaps in bundle numbering (see [sync.md](sync.md#pull-applying-others-changes)).

## Why Android Auto Backup is disabled

Auto Backup (and device-to-device transfer when setting up a new phone) would copy the device identity and `seq` counter onto another phone. Two installations with the same `deviceId` would then write conflicting bundles with the same numbers.

So the app sets `android:allowBackup="false"` and data extraction rules that exclude everything, for both cloud backup and device transfer. A new phone always gets its data by pairing or with the recovery code.

## Restore scenarios

| Scenario | What to do |
|---|---|
| New or replacement phone; the other phone works | Create an access key for the new phone in OVH, enter it on the working phone under Family → Devices → "Add phone", and scan the QR code with the new phone. Data comes from the newest snapshot plus newer bundles. Remove the old phone under Family → Devices and delete its key in OVH. |
| Both phones lost; OVH account still accessible | In OVH, delete the lost phones' keys and create one for the new phone. Install the app, choose "Restore with recovery code" and enter the bucket name, the new key and the code. The app loads the newest snapshot from any device, applies newer bundles, and continues as the family's first device with a new `deviceId`. |
| Recovery code lost; at least one phone works | Show the code again on that phone (Family → Recovery code, after confirming the screen lock) and store it again. |
| Objects deleted from the bucket; phones work | Restore the earlier versions within 30 days, or let the first phone that notices re-seed the bucket from its local copy (see [sync.md](sync.md#failure-and-edge-cases)). |
| OVH account lost or closed; phones work | v2: Family → Storage → "Move to another storage" uploads everything to a new bucket (at OVH or another S3 provider); the other phone gets its new key through "Add phone". |
| Both phones and the recovery code lost | The data can't be recovered. That's the price of end-to-end encryption: nobody, including OVHcloud, can decrypt the bucket. |
| An event deleted by mistake | v1: no restore in the UI. v2: "Recently deleted" shows tombstones from the last 30 days with a restore action. |

## Manual export (v2)

- "Export backup" writes one encrypted file containing a snapshot and all attachments, through the system "Create document" picker. The user can pick Downloads, a USB drive, another cloud drive and so on.
- "Import backup" opens such a file and asks for the recovery code. Imported data is merged with the per-field rules, so importing never overwrites newer changes.

## Checking that backups work (v2)

Settings → "Check backup" downloads the newest snapshot, decrypts it and compares entity counts and content hashes with the local DB. The result is shown with the snapshot's date.
