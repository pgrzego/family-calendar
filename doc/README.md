# Family Calendar: technical documentation

A shared calendar for one family (two adults and one child) on Android phones from different manufacturers. Only the adults use the app; the child is a profile without an account.

There is no backend. Each phone keeps the full data set, and the phones exchange encrypted change files through a private storage bucket at OVHcloud in Warsaw: the **storage mailbox**.

| Document | Contents |
|---|---|
| [architecture.md](architecture.md) | Goals, non-goals, components, key decisions, phases, open questions |
| [data-model.md](data-model.md) | Entities, fields, IDs, time and recurrence rules |
| [sync.md](sync.md) | The storage mailbox: storage layout, file formats, merge rules, push and pull |
| [security.md](security.md) | Threat model, keys, encryption, pairing, recovery, lost phone |
| [backup-and-restore.md](backup-and-restore.md) | Snapshots, retention, restore scenarios |
| [ovh-setup.md](ovh-setup.md) | One-time OVHcloud setup: bucket, versioning, lifecycle rules, one key per phone |
| [coding-rules.md](coding-rules.md) | Kotlin stack, project structure, architecture and style rules, testing, release, distribution |
| [secure-coding.md](secure-coding.md) | Secure coding rules by OWASP MASVS group, documented deviations, review checklist |
| [status.md](status.md) | What is built, what waits on the owner, what is not built yet |
| [troubleshooting.md](troubleshooting.md) | Problems met so far (app, emulator, OVH CLI, release key) and their fixes |

UI design: [Family Calendar App canvas](https://claude.ai/artifact/JdZZ8XLTcNty9NBv7xRKuU) (Material 3, seed color `#1B7F79`).

## Glossary

- **Family**: the group sharing one calendar. One family per installation.
- **Member**: a person shown in the calendar. Adults may have a device; children don't.
- **Device**: one paired installation of the app, identified by a random `deviceId`.
- **Storage**: one private bucket in OVHcloud Object Storage (Warsaw region), used through the S3 protocol. Each phone has its own access key.
- **Mailbox**: that bucket, where devices drop encrypted files.
- **Op**: one change to one entity, for example "set the title of event X" or "delete attachment Y".
- **Bundle**: an encrypted file with a batch of ops from one device, numbered by `seq`.
- **Blob**: an encrypted attachment file (PDF or image), named by a keyed hash of its content.
- **Snapshot**: an encrypted full copy of the family's data. It doubles as the daily backup.
- **HLC**: hybrid logical clock, the timestamp that decides which of two conflicting changes wins.
- **Family secret**: 32 random bytes that every device holds. All mailbox encryption keys are derived from it.

## Status

Draft 1.0, 10 December 2026: family setup and pairing, events (one-off and repeating), personal reminders, sync through OVH storage, an agenda whose week strip opens into the month, and shared lists. Details and open items: [status.md](status.md). Working name in identifiers: `famcal`.
