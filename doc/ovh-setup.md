# Setting up OVHcloud storage

One-time setup in the OVHcloud Control Panel, done on a computer by the family's admin. The app never gets admin access: each phone gets its own key that can only read and write files in the family's bucket. Background: [sync.md](sync.md#storage) and [security.md](security.md#storage-access).

The Control Panel changes from time to time; if a label below doesn't match, the OVHcloud guides [Identity and access management](https://docs.ovhcloud.com/en/guides/storage-and-backup/object-storage/s3-identity-and-access-management) and [Lifecycle rules](https://docs.ovhcloud.com/en/guides/storage-and-backup/object-storage/s3-bucket-lifecycle) describe the same steps.

## 1. Account and project

1. Turn on two-step verification for the OVHcloud account (account menu → Security).
2. Open **Public Cloud** and create a project if there isn't one. It needs a payment method; the calendar costs a few grosze a month.

## 2. The bucket

1. In the project: **Storage → Object Storage → Create an Object Storage container**.
2. Choose the **Standard** offer with the **S3 API**, deployment **1-AZ**, region **Warsaw (WAW)**.
3. Name: `famcal-` plus a few random letters and digits, for example `famcal-x7q2m9`. Lowercase letters, digits and hyphens only; the name must be unique.
4. Turn **versioning on**. Server-side encryption isn't needed (the app encrypts everything before upload) but does no harm.
5. When asked for a user, create one called `famcal-admin`. This user owns the bucket and has full control over it whatever its policy says, so its key must **never** go into a phone. You don't need to keep its key at all; the Control Panel is enough for everything below.

## 3. Lifecycle rules (30 days of history)

Versioning keeps every overwritten or deleted file. These two rules remove that history after 30 days. In **Containers**, open the bucket, then the **Lifecycle** tab:

1. **Create a rule** named `expire-old-versions`, for the whole bucket (no filter). Under *Noncurrent version operations*, turn on **Expire noncurrent versions** after **30** days, keeping **0** newer versions.
2. **Create a rule** named `remove-delete-markers`, for the whole bucket. Under *Current version operations*, turn on **Remove expired object delete markers**. (It has to be a separate rule.)

Rules apply within about 24 hours. With the AWS CLI and the admin key, the same configuration is:

```json
{
  "Rules": [
    { "ID": "expire-old-versions", "Status": "Enabled", "Filter": {},
      "NoncurrentVersionExpiration": { "NoncurrentDays": 30 } },
    { "ID": "remove-delete-markers", "Status": "Enabled", "Filter": {},
      "Expiration": { "ExpiredObjectDeleteMarker": true } }
  ]
}
```

```bash
aws s3api put-bucket-lifecycle-configuration --endpoint-url https://s3.waw.io.cloud.ovh.net \
  --bucket famcal-x7q2m9 --lifecycle-configuration file://lifecycle.json
```

## 4. One user per phone

For each phone, in **Object Storage → Users**:

1. **Create a user**, named after the phone (`famcal-phone-piotr`, `famcal-phone-partner`). It gets the *Object Storage Operator* role and S3 credentials: an **access key** and a **secret key** (shown with the **…** menu).
2. Limit it to the family's bucket: **…** → **Import a policy**, with this file (use your bucket name). The imported policy replaces the user's default one.

```json
{
  "Statement": [{
    "Sid": "famcal-phone",
    "Effect": "Allow",
    "Action": ["s3:ListBucket", "s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
    "Resource": ["arn:aws:s3:::famcal-x7q2m9", "arn:aws:s3:::famcal-x7q2m9/*"]
  }]
}
```

The phones can't change bucket settings or remove old versions, so a stolen phone key can't destroy the 30-day history.

## 5. In the app

1. **First phone**: Family → **Set up sync**. Enter the bucket name and this phone's access key and secret key, then **Connect**. Write down the **recovery code** that appears (or save it in a password manager); it's shown only once in this version.
2. **Second phone**, on the first phone: Family → **Add phone**, enter the *second* phone's access key and secret key, then **Show code**. On the second phone, after installing: **Join your family** → **Scan code**, then choose who uses the phone.

Debug builds have **Copy code** and a paste field instead of scanning, for testing with two emulators. Release builds have neither.

## 6. When a phone is lost

1. In the Control Panel, delete that phone's user (Object Storage → Users). Its key stops working at once; the other phone isn't affected.
2. Removing it from Family → Phones in the app comes in a later version (with the recovery code screen and restore).
