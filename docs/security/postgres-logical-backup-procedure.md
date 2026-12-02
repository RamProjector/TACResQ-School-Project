# TACResQ PostgreSQL database backup

**Scope:** PostgreSQL database only. This workflow does not copy Supabase Storage object bytes, Render files, APKs, or application uploads.

**Automation status:** Workflow and backup script are committed. A successful backup is **not active yet**: the required GitHub Actions secrets and S3-compatible destination variables have not been configured, and no backup run has been performed.

## What is included

The scheduled workflow exports three Supabase CLI components from TACResQ project `kttguamhznoflzagfutr`:

- `schema.sql`: user-managed database schema definitions.
- `data.sql`: user-managed database rows.
- `roles.sql`: custom PostgreSQL roles.

It creates a SHA-256 manifest, archives the four files, encrypts the archive with age, uploads it to an independent S3-compatible bucket, then downloads the uploaded ciphertext and verifies its byte count and SHA-256 digest.

Supabase CLI deliberately excludes Supabase-managed schemas, including `auth`, `storage`, and extension schemas. Therefore this is a backup of the user-managed PostgreSQL schema/data and custom roles; it is **not** an export of Supabase Auth identities/MFA factors or Storage metadata/object bytes. Do not describe those managed components as covered by this job.

## Schedule and workflow

Workflow: `.github/workflows/postgres-database-backup.yml`

- Runs daily at 18:00 UTC (02:00 Philippines time).
- Can also be started manually using GitHub Actions `workflow_dispatch`.
- Uses Supabase CLI `3.3.0`, pinned through `supabase/setup-cli`.
- Uses a GitHub-hosted Ubuntu 24.04 runner with Docker available, because Supabase CLI runs its database dump container through Docker.
- Does not run on pull requests.
- Does not upload plaintext SQL or ordinary GitHub Actions artifacts.
- Never deletes or overwrites older backup objects. Every run writes a timestamped, run-specific key.
- The backup job is gated by the Actions variable `POSTGRES_BACKUP_ENABLED`; it remains skipped until the destination, encryption recipient, and secrets have been configured and the owner explicitly sets this variable to `true`. The workflow does not generate daily failing runs while setup is incomplete.
- Once enabled, it fails closed if required credentials/configuration are missing, the target database URL does not identify the TACResQ Session pooler, a dump component is empty, encryption fails, upload fails, or remote verification differs.

## Required GitHub repository configuration

Configure these under **Repository Settings → Secrets and variables → Actions**.

### Secrets

| Name | Value |
|---|---|
| `SUPABASE_DB_URL` | TACResQ PostgreSQL **Session pooler** connection string from Supabase Connect. Use username `postgres.kttguamhznoflzagfutr`, port `5432`, database `postgres`. URL must be for the TACResQ project and include `sslmode=require` (or stronger `verify-ca` / `verify-full`) so the backup connection cannot silently fall back to plaintext. |
| `BACKUP_AGE_RECIPIENT` | Public age recipient (`age1...`) generated from the offline backup decryption key. This is the encryption recipient, not the private key. |
| `S3_ACCESS_KEY_ID` | Dedicated write/read credential for the backup bucket only. |
| `S3_SECRET_ACCESS_KEY` | Secret key paired with the bucket credential. |

### Variables

| Name | Value |
|---|---|
| `S3_ENDPOINT_URL` | HTTPS S3-compatible endpoint, without credentials or path. |
| `S3_BUCKET` | Existing private bucket dedicated to TACResQ database backups. |
| `S3_REGION` | Provider region or required S3-compatible region value. |
| `S3_PREFIX` | Optional object prefix; defaults to `tacresq/postgres`. |
| `POSTGRES_BACKUP_ENABLED` | Set to the exact string `true` only after all required secrets/variables and offline age-key custody are ready. Until then, the scheduled/manual backup job is skipped. |

Use a dedicated bucket and least-privilege credential. The credential needs object upload, read-back, and metadata/head access for this bucket/prefix only. It does not need bucket administration or delete permission. Configure bucket lifecycle/retention separately after the owner approves the retention period. The workflow itself never purges backups.

### Encryption key custody

Generate the age key pair in a trusted offline environment with `age-keygen`. Store the private key offline in at least one independently protected recovery location. Put only its public recipient in `BACKUP_AGE_RECIPIENT`. Losing the private key makes every encrypted backup unrecoverable. Never put the private key in GitHub Actions, the repository, Supabase, Render, or the backup bucket.

## Manual backup execution

After all secrets and variables are configured, verify the age private key is stored offline, then set `POSTGRES_BACKUP_ENABLED=true` in Actions variables to enable the job:

1. Open GitHub Actions → **TACResQ PostgreSQL database backup**.
2. Choose **Run workflow** on the protected default branch.
3. Wait for the encrypted upload and remote read-back SHA-256 verification step to finish successfully.
4. Record the run URL, backup object key, encrypted size, SHA-256, and UTC timestamp in the restricted recovery register.
5. Do not call the process operational until the first scheduled run also succeeds and an isolated restore has been reviewed.

The backup script is `tools/backup_supabase_postgres.sh`. The restore-side verifier is `tools/verify_database_backup_archive.py`; it avoids generic `tar -x` extraction and checks every component against the embedded manifest. It verifies the Docker daemon is available, validates the project-specific Session pooler URL and TLS mode, suppresses secret-bearing Supabase CLI output, requires non-empty role/schema/data exports, rejects an empty encrypted result, and removes temporary plaintext files when the job exits.

## Offline verification and restore

The uploaded object is encrypted. Download it from the configured bucket in a trusted recovery environment, then decrypt with the offline private key. The helper below accepts only the four expected regular files, rejects duplicate/nested paths and links, writes into a new or empty recovery directory, and verifies the SHA-256 manifest before reporting success:

```sh
age --decrypt --identity /secure/offline/tacresq-backup-key.txt \
  --output tacresq-postgres.tar.gz \
  tacresq-postgres-YYYYMMDDTHHMMSSZ.tar.gz.age

python3 tools/verify_database_backup_archive.py \
  --archive tacresq-postgres.tar.gz \
  --destination restore-work \
  --project-ref kttguamhznoflzagfutr
```

Restore only into a newly provisioned, isolated recovery project. Review custom roles, extensions, ownership, grants, default privileges, RLS, policies, and migration compatibility before importing. Follow the isolated restore-drill checklist. Never replay these files over production without explicit owner approval and a separate rollback plan.

## What success means—and does not mean

A successful workflow run means the three CLI dump components were generated, packaged, age-encrypted, uploaded to the configured bucket, downloaded again, and matched by encrypted byte count and SHA-256.

It does **not** prove that SQL can be restored, that managed Auth identities or Storage are backed up, that a restore drill passed, or that the destination has a particular retention/immutability policy. Record restore evidence only after an isolated restore has actually been completed and reviewed.

## References

- [Supabase CLI `db dump` reference](https://supabase.com/docs/reference/cli/supabase-db-dump)
- [Supabase automated database backups with GitHub Actions](https://supabase.com/docs/guides/deployment/ci/backups)
- [TACResQ isolated restore-drill checklist](isolated-restore-drill-checklist.md)


## 2026-12-01 runner implementation update

The repository now contains `tools/backup_supabase_postgres.sh` as a database-only operator/runner entry point. Before it exports anything, it validates the exact TACResQ Session-pooler URL shape (project-specific database username, pooler host, port, database name, and TLS mode) and pins the Supabase CLI version. All three dump commands pass that exact URL with the documented `--remote=<postgres-url>` target, avoiding any linked-project or local-stack fallback. The runner creates and re-verifies the component manifest; encrypts the archive with age; uploads to an HTTPS S3-compatible destination; verifies object size and required metadata (SHA-256, project reference, format); then downloads the encrypted object and compares its SHA-256 to the local ciphertext.

CI includes offline tests for the exact explicit remote URL on all three dump commands, project/pooler/TLS validation, manifest-before-archive ordering, remote metadata checks, database-only scope, and shell syntax. These tests do not connect to Supabase or an S3 provider.

The required CI source-check job also runs `tools/test_backup_supabase_postgres_runner.py`. This subprocess harness invokes the real backup runner with synthetic Supabase CLI, Docker, age, and S3-compatible executables. It checks all three dump components and their flags, archive contents and manifest, remote metadata/size/hash round-trip, failures in each dump phase with connection-string redaction, invalid pooler/TLS/recipient/endpoint/prefix settings failing before database export, CLI-version rejection, upload failure, ciphertext tampering, and private temporary-workspace cleanup. The fake age command copies bytes and is **not cryptography**; the harness validates orchestration only. It does not prove a live database connection, actual encryption, real S3 compatibility, credentials, retention, or restoreability.

**Operational status remains unverified:** no database export, encryption, upload, provider HEAD/download verification, decryption, or restore drill has been run. The runner requires owner-provisioned database, age recipient, and S3 destination configuration. It excludes Supabase-managed Auth and Storage schemas and does not back up Storage object bytes. No production state was changed.


### Offline archive verification before any restore

After an authorized operator decrypts the age-encrypted archive with the separately held recovery identity, verify and safely unpack it into a new, private, empty recovery directory:

```bash
python3 tools/verify_database_backup_archive.py \
  --archive /secure/offline/tacresq-postgres.tar.gz \
  --destination /secure/offline/tacresq-recovery-check \
  --project-ref kttguamhznoflzagfutr
```

The verifier accepts only `schema.sql`, `data.sql`, `roles.sql`, and `manifest.json`; rejects duplicate, extra, nested, link, device, FIFO, and sparse members; checks available space; writes the directory/files with owner-only permissions; pins the manifest to the TACResQ project; and removes extracted files if integrity validation fails. CI exercises these behaviors with synthetic archives.

This is an offline decryption-result and archive-integrity preflight. It does **not** connect to PostgreSQL, execute SQL, restore Supabase Auth or Storage, or replace a timed isolated restore drill. Do not point it at a production data directory.
