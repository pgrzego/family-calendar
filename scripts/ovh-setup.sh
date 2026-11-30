#!/usr/bin/env bash
# Phone keys for Family Calendar (doc/ovh-setup.md), with the OVHcloud CLI.
#
# For an existing bucket in Warsaw: creates one user per phone (described as <bucket>-<phone>), limits it to
# that bucket and prints a new access key and secret key for it. Users that already exist with that
# description are reused, so the script can be run again after an error.
#
# Usage:
#   export OVH_CLOUD_PROJECT_SERVICE=<project id>     # from: ovhcloud cloud project list
#   scripts/ovh-setup.sh <bucket> [phone-name ...]
# Example:
#   scripts/ovh-setup.sh famcal-test emulator pixel
set -euo pipefail

if [ $# -lt 1 ]; then
  echo "Usage: $0 <bucket> [phone-name ...]" >&2
  exit 1
fi
bucket="$1"
shift
phones=("$@")
if [ ${#phones[@]} -eq 0 ]; then phones=(phone-1 phone-2); fi

fail() {
  echo "$*" >&2
  exit 1
}

command -v ovhcloud >/dev/null || fail "Install the OVHcloud CLI: brew install --cask ovh/tap/ovhcloud-cli"
command -v jq >/dev/null || fail "Install jq: brew install jq"
: "${OVH_CLOUD_PROJECT_SERVICE:?Run 'ovhcloud cloud project list', then export OVH_CLOUD_PROJECT_SERVICE=<project id>}"

# --- Check the CLI before changing anything: its commands and flags differ between versions. ---

# True if "ovhcloud <parent> --help" lists the subcommand <child>.
has_command() {
  # shellcheck disable=SC2086
  ovhcloud $1 --help 2>&1 | grep -Eq "^[[:space:]]+$2([[:space:]]|$)"
}

if ovhcloud --help 2>&1 | grep -q -- '--output'; then
  json=(--output json)
else
  json=(--json)
fi

if has_command "cloud storage" object; then
  storage="cloud storage object"
elif has_command cloud storage-s3; then
  storage="cloud storage-s3"
else
  fail "This OVHcloud CLI has no S3 storage commands. Update it (brew upgrade ovhcloud-cli); 'ovhcloud cloud --help' lists what it has."
fi
# Newer CLIs keep the bucket list and the credentials under "bucket".
if has_command "$storage" bucket; then
  buckets="$storage bucket"
else
  buckets="$storage"
fi
has_command "$buckets" list || fail "This OVHcloud CLI has no '$buckets list'. Update it (brew upgrade ovhcloud-cli)."
has_command "$buckets" credentials || fail "This OVHcloud CLI has no '$buckets credentials'. Update it (brew upgrade ovhcloud-cli)."
has_command "cloud user" create || fail "This OVHcloud CLI has no 'cloud user create'. Update it (brew upgrade ovhcloud-cli)."
has_command "cloud user" get || fail "This OVHcloud CLI has no 'cloud user get'. Update it (brew upgrade ovhcloud-cli)."
has_command "cloud user" s3-policy || fail "This OVHcloud CLI has no 'cloud user s3-policy'. Update it (brew upgrade ovhcloud-cli)."

# --- Helpers ---

# Hides passwords and secret keys in output shown after an error.
redact() {
  sed -E 's/("?([Pp]assword|[Ss]ecret[A-Za-z]*)"?[[:space:]]*[:=][[:space:]]*)"?[^",[:space:]]+"?/\1"<hidden>"/g'
}

# Runs a CLI command with JSON output and prints the JSON. Skips any status lines before it.
# On failure, shows what the CLI said (secrets hidden) and fails.
# Stdin is /dev/null: the CLI reads its parameters from stdin when that is a pipe or a file.
run_json() {
  local out doc
  if ! out=$("$@" "${json[@]}" </dev/null 2>&1); then
    { echo "Failed: ovhcloud ${*:2}"; redact <<<"$out"; } >&2
    return 1
  fi
  # Older CLIs print an empty list as "null".
  doc=$(sed -En '/^[[:space:]]*([{[]|null[[:space:]]*$)/,$p' <<<"$out")
  if [ -z "$doc" ] || ! jq empty >/dev/null 2>&1 <<<"$doc"; then
    { echo "No JSON from: ovhcloud ${*:2}"; redact <<<"$out"; } >&2
    return 1
  fi
  printf '%s\n' "$doc"
}

# New users take a few seconds before every part of OVHcloud knows them. Tries a command up to
# 10 times, 3 s apart, and shows its error only if the last try fails too.
retry() {
  local attempt errors
  for attempt in 1 2 3 4 5 6 7 8 9 10; do
    # The command's output goes to the caller; its errors are kept in $errors.
    if { errors=$("$@" 2>&1 1>&3 3>&-); } 3>&1; then return 0; fi
    if [ "$attempt" -lt 10 ]; then sleep 3; fi
  done
  printf '%s\n' "$errors" >&2
  return 1
}

# Waits until a new user's status is "ok" (it is "creating" at first), up to about a minute.
wait_until_ready() {
  local attempt status
  for attempt in $(seq 1 20); do
    status=$(run_json ovhcloud cloud user get "$1" 2>/dev/null | jq -r '.status // empty') || status=""
    if [ "$status" = ok ]; then return 0; fi
    sleep 3
  done
  fail "User $1 is still '${status:-unknown}' after a minute. Run this script again in a while: it reuses the user."
}

# --- Check the bucket before creating users for it. The app connects to Warsaw only. ---

# shellcheck disable=SC2086
bucket_list=$(run_json ovhcloud $buckets list) || fail "Couldn't list the buckets of project ${OVH_CLOUD_PROJECT_SERVICE}."
bucket_region=$(jq -r --arg b "$bucket" '
  first(.[]? | select((.targetSpec.name // .currentState.name // .name) == $b)
    | (.targetSpec.location.region // .currentState.location.region // .region // "unknown")) // empty' <<<"$bucket_list")
if [ -z "$bucket_region" ]; then
  {
    echo "Project ${OVH_CLOUD_PROJECT_SERVICE} has no bucket called '${bucket}'. Its buckets:"
    jq -r 'if length == 0 then "  (none)" else .[]? |
      "  \(.targetSpec.name // .currentState.name // .name // .id)  (\(.targetSpec.location.region // .currentState.location.region // .region // "region unknown"))"
      end' <<<"$bucket_list"
  } >&2
  exit 1
fi
case "$bucket_region" in
  *[Ww][Aa][Ww]* | unknown) ;;
  *) fail "Bucket '${bucket}' is in ${bucket_region}. The app connects to Warsaw (WAW) only: use a bucket created in Warsaw." ;;
esac

policy=$(jq -cn --arg bucket "$bucket" '{
  Statement: [{
    Sid: "famcal-phone",
    Effect: "Allow",
    Action: ["s3:ListBucket", "s3:GetObject", "s3:PutObject", "s3:DeleteObject"],
    Resource: ["arn:aws:s3:::\($bucket)", "arn:aws:s3:::\($bucket)/*"]
  }]
}')

# --- Create the phone users ---

summary=""
for phone in "${phones[@]}"; do
  name="${bucket}-${phone}"
  # Reuse a user with this description, for example from an earlier run that stopped halfway.
  user_id=$(run_json ovhcloud cloud user list \
    | jq -r --arg name "$name" 'first(.. | objects | select(.description? == $name) | .id // empty) // empty')
  if [ -n "$user_id" ]; then
    echo "Using the existing user ${name} (${user_id}), limiting it to ${bucket}…"
  else
    echo "Creating user ${name}, limited to ${bucket}…"
    user_id=$(run_json ovhcloud cloud user create --description "$name" --roles objectstore_operator \
      | jq -r '.details.id // .id // empty')
    [ -n "$user_id" ] || fail "Couldn't read the new user's ID. Run this script again: it reuses '${name}' if it was created."
    echo "  Waiting until OVHcloud has set up user ${user_id}…"
  fi
  wait_until_ready "$user_id"

  # The limit first, so the new key never works outside the bucket.
  retry run_json ovhcloud cloud user s3-policy create "$user_id" --policy "$policy" >/dev/null

  # A reused user may have keys from before. The limit applies to them too; list them for removal.
  # shellcheck disable=SC2086
  old_keys=$(run_json ovhcloud $buckets credentials list "$user_id" | jq -r '.[]?.access // empty')

  # shellcheck disable=SC2086
  credentials=$(retry run_json ovhcloud $buckets credentials create "$user_id")

  if [ -n "$old_keys" ]; then
    echo "  ${name} also has older keys. They're limited to ${bucket} now, but the app doesn't need them:"
    while read -r key; do
      echo "    ovhcloud ${buckets} credentials delete ${user_id} ${key}"
    done <<<"$old_keys"
  fi

  access=$(jq -r '.details.access // .access // empty' <<<"$credentials")
  secret=$(jq -r '.details.secret // .secret // empty' <<<"$credentials")
  [ -n "$access" ] && [ -n "$secret" ] || fail "Couldn't read the keys of '${name}'. The Control Panel shows them under Object Storage → Users."
  summary+="
  ${phone}
    Access key ID: ${access}
    Secret key:    ${secret}"
done

cat <<SUMMARY

Done. Enter these in the app (Family → Set up sync, and Family → Add phone):

  Bucket name: ${bucket}
${summary}

The secret keys are shown only here. Once they're in the apps, clear this terminal (Cmd+K).
SUMMARY
