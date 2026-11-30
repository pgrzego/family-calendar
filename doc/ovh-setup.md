# Setting up OVHcloud storage

A one-time setup: the bucket in the Control Panel, the phone keys with the OVHcloud CLI. The app never gets admin access: each phone gets its own key, which can only read and write files in the family's bucket. Background: [sync.md](sync.md#storage) and [security.md](security.md#storage-access).

## 1. Account and project (Control Panel, once)

1. Turn on two-step verification for the OVHcloud account.
2. Open **Public Cloud** and create a project if there isn't one yet. It needs a payment method; the calendar costs a few grosze a month.

## 2. The bucket (Control Panel)

In **Public Cloud → Storage → Object Storage**, create the bucket: **Standard** offer (S3 API), deployment **1-AZ**, region **Warsaw (WAW)**, **Versioning** on, named for example `famcal-test-x7q2m9`.

The user linked when the bucket is created owns it and is always allowed everything in it, whatever its policy says. **Never put that user's key on a phone**; the phones get their own users in the next step.

If versioning isn't on yet: open the bucket, **Overview** tab, **Security** section, **Activate versioning**, then confirm.

## 3. Phone keys (CLI)

Install the OVHcloud CLI and `jq`, sign in, and pick the project:

```bash
brew install --cask ovh/tap/ovhcloud-cli
brew install jq
ovhcloud login
ovhcloud cloud project list
export OVH_CLOUD_PROJECT_SERVICE=<project id from the list>
```

Check the bucket's exact name and region:

```bash
ovhcloud cloud storage object bucket list
```

Then, from the project folder, give the bucket name and a name for each phone:

```bash
scripts/ovh-setup.sh famcal-test-x7q2m9 emulator pixel
```

[`scripts/ovh-setup.sh`](../scripts/ovh-setup.sh) first checks that the bucket exists and is in Warsaw. For each phone it then creates a user with the *Object Storage Operator* role, or reuses the one named `<bucket>-<phone>` from an earlier run. It replaces the user's policy with one that allows only listing, reading, writing and deleting files in this bucket, and only then creates a new S3 key. It prints each phone's access key and secret key. They're shown only there: enter them in the apps, then clear the terminal. If a reused user has older keys, the script prints the commands that delete them.

The phone policy is:

```json
{
  "Statement": [{
    "Sid": "famcal-phone",
    "Effect": "Allow",
    "Action": ["s3:ListBucket", "s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
    "Resource": ["arn:aws:s3:::<bucket>", "arn:aws:s3:::<bucket>/*"]
  }]
}
```

The `arn:aws:s3:::` prefix is how OVHcloud's S3-compatible policies name a bucket; its own guides use the same form. No AWS account is involved. With this policy a phone can't change bucket settings or remove old versions, so a stolen phone key can't destroy the 30-day history.

If a command isn't recognised, the CLI may be older or newer than the one the script was written for (OVHcloud's guides of 2025–2026): run `brew upgrade ovhcloud-cli` and `ovhcloud cloud --help`.

## 4. Lifecycle rules (Control Panel, once per bucket)

Versioning keeps every overwritten or deleted file. Two rules remove that history after 30 days. In **Public Cloud → Storage → Object Storage → Containers**, open the bucket, then the **Lifecycle** tab:

1. **Create a rule** named `expire-old-versions`, scope **Apply to all objects in the bucket**. Under *Noncurrent version operations*, turn on **Expire noncurrent versions after a number of days**: **Expire after (days)** `30`, **Newer versions to keep** `0`. **Create**.
2. **Create a rule** named `remove-delete-markers`, scope **Apply to all objects in the bucket**. Under *Current version operations*, turn on **Remove expired object delete markers**. **Create**. (OVHcloud requires a separate rule for this.)

Rules take effect within about 24 hours. For a short-lived test bucket they can be skipped.

## 5. In the app

1. **First phone**: Family → **Set up sync**. Enter the bucket name and this phone's access key and secret key, then **Connect**. Write down the **recovery code** that appears, or keep it in a password manager. In this version it's shown only once.
2. **Second phone**: on the first phone, Family → **Add phone**. Enter the *second* phone's access key and secret key and tap **Show code**. On the second phone, after installing the app: **Join your family** → **Scan code**, then choose who uses the phone.

Debug builds also have **Copy code** and a paste field, for testing with two emulators that can't scan each other. Release builds have neither.

## 6. When a phone is lost

Delete that phone's user: find its ID with `ovhcloud cloud user list`, then `ovhcloud cloud user delete <id>` (or Control Panel → Object Storage → **Users** → **…** on its row). Its key stops working at once; the other phone isn't affected. Removing the phone from Family → Phones in the app comes in a later version, together with showing the recovery code again and restoring from it.

OVHcloud's guides for the same steps: [Identity and access management](https://docs.ovhcloud.com/en/guides/storage-and-backup/object-storage/s3-identity-and-access-management), [Lifecycle rules](https://docs.ovhcloud.com/en/guides/storage-and-backup/object-storage/s3-bucket-lifecycle).
