# Security and encryption

## What this protects against

- **OVHcloud, or anyone who gets into the bucket, reading the calendar.** Everything in the mailbox is end-to-end encrypted with keys that exist only on the family's phones (and in the recovery code).
- **Tampering.** A file that was changed, swapped, renamed or replayed fails decryption, because its identity is bound into the authenticated encryption.
- **A lost or stolen locked phone.** Android file-based encryption protects local data, and the family secret is wrapped by a hardware-backed Keystore key.

## What it doesn't protect against

- An unlocked phone in someone else's hands. They see the calendar, as with any app.
- Metadata visible to OVHcloud: the bucket name, the number, sizes and timing of files, the random IDs and counters in object keys, and the phones' IP addresses.
- Someone with a phone's access key deleting files. The phones keep full copies, versioning keeps deleted files for 30 days, and phone keys can't remove old versions.
- A compromised phone (malware with root access).

## Keys

The **family secret** is 32 random bytes from `SecureRandom`, created on the first phone. All keys are derived from it with HKDF-SHA256, using the `familyId` (16 bytes) as salt:

| Key | HKDF info | Used for |
|---|---|---|
| Data key | `famcal/v1/data` | AES-256-GCM for the family marker, bundles, device state files and snapshots |
| File key | `famcal/v1/blob` | Streaming AES-256-GCM-HKDF (1 MB segments) for attachment blobs |
| Content-id key | `famcal/v1/content-id` | HMAC-SHA256 of the attachment's plaintext, hex-encoded, giving its `contentId` |

- Encryption uses Tink's AEAD and Streaming AEAD primitives, built from the derived key bytes.
- `contentId` is a keyed hash rather than a plain SHA-256, so OVHcloud can't tell whether a stored file matches a known public file. It still removes duplicates within the family.
- `keyEpoch` identifies which secret encrypted a file. It starts at 1 and goes up when the key is rotated (v2).

## File encryption

Every mailbox file is an 8-byte plaintext header followed by ciphertext.

| Bytes | Field |
|---|---|
| 0–3 | Magic `FCAL` |
| 4 | Format version (1) |
| 5 | Kind: `M` family marker, `B` bundle, `F` blob, `S` device state, `N` snapshot |
| 6–7 | `keyEpoch`, big-endian |

The associated data for encryption is the header plus an identity string rebuilt from the file name:

| Kind | Identity |
|---|---|
| Family marker | `family/<familyId>` |
| Bundle | `b/<familyId>/<deviceId>/<seq>` |
| Blob | `f/<familyId>/<contentId>` |
| Device state | `s/<familyId>/<deviceId>` |
| Snapshot | `n/<familyId>/<deviceId>/<yyyymmdd>` |

After decrypting a blob, the reader also recomputes its `contentId` and compares it with the name.

`familyId` is a random UUID and isn't secret. In `family.bin` it follows the header in plaintext (16 bytes), so a phone restoring from the recovery code can read it. Those bytes are part of the associated data, so changing them makes decryption fail.

## Where the secret lives on the phone

- The secret is encrypted with an AES-256-GCM key in Android Keystore (hardware-backed where available, never exportable) and stored in an app-private file.
- The Keystore key doesn't require user authentication, because sync runs in the background while the phone is locked. Data at rest is protected by Android's file-based encryption and the Keystore.
- `EncryptedSharedPreferences` and `EncryptedFile` (`androidx.security:security-crypto`) are deprecated and not used.
- The secret is never backed up. Auto Backup is disabled, and Keystore keys can't be restored on another phone anyway.

## Pairing

- Pairing happens in person only. The owner first creates an access key for the new phone in OVH. On a paired phone, Family → Devices → "Add phone" asks for that key, confirms the phone's screen lock and then shows a QR code. The screen uses `FLAG_SECURE` (no screenshots or screen recording) and hides the code after 2 minutes.
- QR payload: `famcal:1:<familyId>:<keyEpoch>:<secret>:<bucket>:<accessKeyId>:<secretAccessKey>`, with the secrets base64url-encoded. The storage key is the new phone's own key; the paired phone uses it only to build the QR code and doesn't keep it.
- The new phone scans the code and checks it by decrypting `family.bin`. It then stores the family secret and its storage key wrapped in its Keystore and asks which adult member it belongs to.

## Recovery code

- The recovery code is the family secret written for humans: 52 Crockford base32 characters plus a 4-character checksum, in groups of 4 (`K7QF-2M9D-…`).
- It's shown when the family is created. It can be shown again on any paired phone after confirming the phone's screen lock (BiometricPrompt with device credential).
- Anyone with the code and a working access key for the bucket can read all the data. Keep it in a password manager, or print it and keep it at home.
- Recovery flow: [backup-and-restore.md](backup-and-restore.md#restore-scenarios).

## Storage access

- Storage is one private bucket in OVHcloud Object Storage (Warsaw), used through the S3 API over HTTPS with AWS Signature V4.
- **Admin access** is the owner's OVH account (with 2-step verification), used in the OVH Control Panel or from a computer. It creates the bucket, turns on versioning and the 30-day lifecycle rule, and creates or deletes phone keys. It never goes into the app.
- **One S3 user per phone**, with a policy that allows only listing, reading, writing and deleting objects in this bucket. Phones can't change bucket settings or delete old versions, so a stolen key can't destroy the history.
- The app stores its key wrapped by the Keystore, like the family secret. The access key ID (not the secret) is saved in the phone's `Device` row, so the owner can see which OVH user belongs to which phone.
- No personal account (Microsoft, Google) is involved and nothing is added to Android settings.

Example policy for a phone's S3 user:

```json
{
  "Statement": [{
    "Sid": "famcal-phone",
    "Effect": "Allow",
    "Action": ["s3:ListBucket", "s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
    "Resource": ["arn:aws:s3:::famcal-xxxx", "arn:aws:s3:::famcal-xxxx/*"]
  }]
}
```

## Lost or stolen phone

1. On the remaining phone: Family → Devices → remove the lost phone. It becomes retired.
2. In the OVH Control Panel, delete the lost phone's S3 user. Its access key ID is shown under Family → Devices. The lost phone loses storage access at once; other phones aren't affected.
3. If the lost phone was unlocked or may be compromised, rotate the family key (v2). The remaining phone creates a new secret (`keyEpoch + 1`), re-uploads `family.bin`, a snapshot and all blobs encrypted with it, and deletes the old files. Other phones are paired again, and a new recovery code is shown.

Steps 1 and 2 cover the usual case of a locked phone.

## Local data

- The Room DB and attachment files live in app-private storage. Nothing goes to shared storage.
- Attachments are opened in other apps (PDF viewer, gallery) through a `FileProvider` with temporary read permission only.
- Logs never contain event content, names, the secret, the recovery code or tokens.
- Network traffic is HTTPS only (cleartext disabled).
