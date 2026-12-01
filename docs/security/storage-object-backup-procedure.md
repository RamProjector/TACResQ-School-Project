# Storage object backup manifest procedure

This procedure applies to the private `incident-chat-attachments` bucket. It documents offline object-manifest verification and a disabled-by-default scheduled off-site backup runner; no backup is considered active until its required credentials, destination, encryption-key recovery, and schedule are independently configured and verified.

## 0. Scheduled off-site backup implementation

The repository now includes `.github/workflows/supabase-storage-backup.yml` and `tools/backup_supabase_storage.sh`. The workflow runs daily at 02:30 Philippines time and can also be dispatched manually, but it is deliberately disabled unless the repository variable `STORAGE_BACKUP_ENABLED` is exactly `true`.

Before enabling it, configure all of the following in the repository's protected Actions settings:

- Secrets: `SUPABASE_ACCESS_TOKEN` (the Supabase CLI personal access token), `BACKUP_AGE_RECIPIENT` (the offline recovery public recipient), `S3_ACCESS_KEY_ID`, and `S3_SECRET_ACCESS_KEY`.
- **Important credential boundary:** a Supabase CLI personal access token is not a bucket-scoped credential and may grant broad access to the account's projects. Do not describe it as least-privilege. Use a dedicated, tightly controlled service identity/account with access only to the TACResQ project where the provider supports that boundary; otherwise do not enable this workflow until a project-scoped read-only Storage export mechanism replaces the PAT. Protect the token as a high-impact secret and rotate it through the provider's supported process.
- Variables: `S3_ENDPOINT_URL` (HTTPS endpoint), `S3_BUCKET` (off-site destination bucket), `S3_REGION`, and optionally `S3_STORAGE_PREFIX` (defaults to `tacresq/storage`).
- Set `STORAGE_BACKUP_ENABLED=true` only after verifying destination ownership, encryption-key recovery, least-privilege bucket permissions, retention, and alert ownership.

The runner pins Supabase CLI 3.3.0 and explicitly targets project `kttguamhznoflzagfutr` and bucket `incident-chat-attachments`. It downloads the private bucket with the CLI's experimental recursive copy command, creates and re-verifies the object manifest, encrypts the archive with age before transfer, uploads to the off-site S3-compatible destination, verifies remote size and metadata, then downloads the encrypted object and compares SHA-256. CLI output is kept in a private temporary log and is not printed on failure.
The configured object-key prefix is normalized and validated before any Storage download: it is bounded, restricted to a conservative character set, and rejects empty, `.` or `..` path segments. The workflow run ID and attempt are also validated before they are incorporated into the remote key.

The workflow does not create credentials or destination buckets, configure lifecycle retention, test private-key recovery, or prove a restore. Its successful run is evidence of a verified encrypted off-site copy of the bucket bytes only. Keep the workflow disabled until all required repository secrets and variables have been independently provisioned and reviewed.

### Runner regression coverage

The required TACResQ CI source-check job also runs `tools/test_backup_supabase_storage_runner.py`. It launches the real shell runner with isolated fake `supabase`, `age`, and `aws` executables and a temporary local object-store directory. The harness exercises a successful upload/metadata/size/hash round trip, a Supabase download failure with secret-bearing diagnostic output, remote-download tampering, and an unexpected CLI version. It verifies temporary workspace cleanup and that secret-bearing diagnostics are not echoed. The fake `age` executable copies bytes and is **not cryptography**; this harness proves orchestration and failure handling only. It does not prove provider credentials, real age encryption, S3 compatibility, remote permissions, retention, alerting, or a production restore.

## 1. Download a point-in-time object copy

Use a trusted operator workstation or a protected runner. Authenticate with the Supabase CLI using an appropriately scoped operator account, confirm the linked project is TACResQ, and download the bucket to a new empty local directory:

```sh
supabase link --project-ref kttguamhznoflzagfutr
supabase storage ls ss:///incident-chat-attachments --recursive --experimental --remote=kttguamhznoflzagfutr
supabase storage cp ss:///incident-chat-attachments ./backup/incident-chat-attachments --recursive --experimental --remote=kttguamhznoflzagfutr
```

The current CLI requires `--experimental` for Storage list/copy and uses `--remote=<project-ref>` for an explicit hosted target. CLI v3 defaults Storage commands to local unless `--remote` is supplied. Confirm the CLI version and command help before production use; recursive copy remains experimental. Do not use `storage mv` or `storage rm` for backups.

## 2. Create and verify a manifest

Run from the repository root:

```sh
python3 tools/create_storage_backup_manifest.py \
  --directory ./backup/incident-chat-attachments \
  --bucket incident-chat-attachments \
  --output ./backup/incident-chat-attachments.manifest.json

python3 tools/create_storage_backup_manifest.py \
  --directory ./backup/incident-chat-attachments \
  --bucket incident-chat-attachments \
  --verify ./backup/incident-chat-attachments.manifest.json
```

The manifest records relative object paths, byte sizes, and SHA-256 checksums. Verification fails for missing, unexpected, or changed files. Symlinks are rejected. Keep the manifest with the encrypted backup, but treat it as sensitive because object paths may contain identifiers.

## 3. Encrypt and transfer off-site

Before off-site transfer, encrypt both the object archive and manifest with an approved encryption tool and a key held separately from the backup destination. Do not commit either files or manifests to Git, upload them as ordinary CI artifacts, or write credentials into logs. The destination must be independent of the Supabase project and Render service. Confirm destination ownership, access controls, retention, and recovery of the decryption key before calling the backup complete.

## 4. Restore drill

Restore into an isolated test bucket/project, never over production. First decrypt the downloaded archive using the offline age identity file; never place the private key in GitHub, shell history, or workflow logs:

```sh
age --decrypt --identity "$AGE_IDENTITY_FILE" --output "$DECRYPTED_ARCHIVE" "$ENCRYPTED_ARCHIVE"
python3 tools/verify_storage_backup_archive.py \
  --archive "$DECRYPTED_ARCHIVE" \
  --destination "$RECOVERY_DIRECTORY" \
  --bucket incident-chat-attachments
```

The verifier rejects path traversal, duplicate entries, symlinks, hardlinks, special files, unexpected archive members, and manifest/object hash mismatches. It unpacks only regular object files under a private recovery directory and verifies the embedded manifest before reporting success.

After confirming the isolated recovery bucket exists with the intended private visibility and restrictions, restore the verified local objects with the pinned CLI and the explicit recovery project reference:

```sh
supabase storage cp "$RECOVERY_DIRECTORY/objects" ss:///incident-chat-attachments \
  --recursive --experimental --remote="$RECOVERY_PROJECT_REF"
```

Then independently enumerate or re-download the restored objects and verify their manifest. Confirm bucket privacy, MIME restrictions, object access policies, and representative attachment retrieval through the application before marking the drill successful. Do not use the production project reference as the recovery target.

## Current TACResQ baseline

The read-only inventory recorded one private bucket, `incident-chat-attachments`, with one object (79,547 metadata bytes) at the inspection time on 2026-11-19. This count is not a backup and may change. Repeat the inventory at backup time; do not hardcode this count as an expected future total.

## Limitations

- The repository contains a scheduled backup workflow, but it remains disabled by default until its protected repository configuration and credential boundary are approved. The restore procedure remains operator-run.
- It does not back up database rows, Auth users, project configuration, or Storage policies.
- A successful copy/manifest check is not a restore drill.
- Do not store object bytes, signed URLs, access tokens, service-role keys, or database passwords in Git.
Use [the isolated restore-drill checklist](isolated-restore-drill-checklist.md) for the full cross-component recovery gates and evidence record.
