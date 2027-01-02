---
layout: default
title: Backup & Data Management
permalink: /backup-and-data/
---

# Your data, your control

Readylytics stores everything locally on your device—no cloud account, no data leaving your phone. But that also means *you're* responsible for backing up your data. The app makes this easy with encrypted, password-protected backups, flexible retention settings, and full control over what syncs from Health Connect.

---

## Local encrypted backup

Your supported local records, calculated summaries, and preferences can be backed up to a local folder on your device, encrypted with AES-256 (bank-grade security).

**Find it:** Settings → Data & Backup → Local Backup

**What gets backed up:**
- Sleep-session aggregates, including the stored session span and stage totals
- Heart-rate and HRV records, health source records, and heart-rate minute buckets
- Workout records and workout GPS route points
- Calculated daily summaries, including frozen baselines
- Body measurements and vitals (weight, body fat, blood pressure, oxygen saturation, body temperature, step records, and VO2 Max records)
- Preferences, including scoring, readiness, UI, backup schedule, and custom card/chart layout configurations across dashboard, sleep, workouts, and vitals

**Not included:** Raw sleep-stage rows (which are aggregated from Health Connect) and transient device-local logs/insight dismissals. A backup does not modify or replace the original data managed by Health Connect.

**Cache and diagnostics are never backed up.** The app's internal cache — including temporary backup staging, diagnostic logs, crash reports, and logcat captures — is excluded from both Android auto-backup and device-to-device transfer (`data_extraction_rules.xml` / `full_backup_content.xml`). Transient plaintext staging files and exports are pruned on startup and never included in a Readylytics backup.

### Create a backup

1. **Set a backup directory** — Choose a folder where the app can store backups (e.g., Documents/Readylytics Backups).
2. **Set a password** (optional but recommended) — Encrypts the backup file. Without a password, the file is stored unencrypted.
3. **Tap "Create Backup Now"** — The app creates a timestamped backup file. Existing backups are retained until the newly published archive is verified (read-back and schema inventory check), protecting recovery points against creation or publication failure.

### Automate backups

Don't want to remember to back up manually?

**Find it:** Settings → Data & Backup → Backup Schedule

- **Manual** (default) — You tap "Create Backup Now" when you want.
- **Daily** — A new backup is created every 24 hours.
- **Weekly** — A new backup every 7 days.

The app will create backups in the background. Each backup is timestamped, so you can keep multiple versions.

### Restore from backup

Lost your settings after reinstalling the app? Restore them in seconds.

1. **Go to:** Settings → Data & Backup → Available Backups
2. **Select the backup** you want to restore.
3. **Enter the backup password** (if you set one).
4. **Tap "Restore"** — Readylytics validates the complete schema inventory, declared record counts, and data integrity before replacing local data. The supported local records, summaries, and preferences are restored in an atomic transaction; the app may restart to apply changes.

Backup manifests from version 5 through current version 19 all restore into current entities. When restoring legacy v5 or v6 backups, Readylytics normalizes legacy heart-rate and HRV composite IDs to `(sourceRecordId, timestampMs)` so records retain their current stable identity. All table replacements execute in child-before-parent order with transaction rollback protection if validation or foreign-key checks fail.

### If the database cannot be opened

Android can lose the key that protects the local database. Readylytics then offers two ways on. **Restore from backup file** checks the whole backup first and asks for its password if needed; the unreadable database is replaced only after that check. **Reset** asks for confirmation, deletes the local database, and imports what Health Connect still holds. Both end with an app restart. If the saved backup password was lost as well, set one again in Settings; until then no new backups are made.

### Changing your backup password

If you want to change the backup password, the app will automatically re-encrypt all existing backups with the new password the next time it backs up. No manual steps needed.

---

## Data retention

The app can store unlimited historical health data, but if you're concerned about device storage, you can set an automatic data retention window.

**Find it:** Settings → Data & Backup → Data Retention

**Retention window** (180–1095 days, default 365):
- Dates older than this window are automatically deleted from the app's local database. State retention applies to every imported health-record table.
- Does **not** affect Health Connect—your original data stays in Health Connect unless you delete it there.
- Backups contain only supported exported records present in the local database at backup time (archived backups created before pruning may contain older supported records).

**Retention disabled:**
- Turn off "Enable Data Retention" to keep all historical data indefinitely.

**Why use retention:**
- Save device storage space.
- Protect older, less relevant data from accidental view.
- Meet privacy preferences (e.g., "only keep recent data").

**Why keep it off:**
- Historical baselines (HRV, RHR) improve with more data.
- Long-term trends become more meaningful with years of history.
- Readiness comparisons across seasons require historical context.

If you enable retention after years of data, the oldest entries will be pruned. This is irreversible, so consider a backup first.

---

## Health Connect sync

Readylytics pulls sleep, heart rate, HRV, and workout data from Health Connect (Android's native health data hub). You control *when* and *how often* this sync happens.

**Find it:** Settings → Data & Backup → Health Connect Sync

### Sync on app open

Controls whether the app syncs with Health Connect automatically when you launch it.

- **Always** — Every time you open the app, it pulls the latest data. (Best for staying current; uses more battery.)
- **Never** — No automatic sync; you manually trigger syncs only. (Best for limiting Health Connect requests.)
- **By time** (default) — Syncs only once per hour, even if you open the app multiple times. (Balanced approach.)

### Background sync

For continuous health monitoring, enable background syncing.

**Find it:** Settings → Data & Backup → Background Sync

- **Enabled** — The app periodically syncs in the background, even when closed.
- **Sync interval** — How often (15 minutes, 1 hour, 4 hours, 12 hours, or daily).
- **Note:** Background sync uses more battery. Daily or 12-hour intervals are usually sufficient.

### Manually resync Health Connect data

Missed data? Reconnected a device? Force a full resync.

**Find it:** Settings → Data & Backup → Resync Health Connect Button

Tap to trigger a fresh sync from Health Connect. This pulls the latest data across all connected devices.

---

## Device filtering

If you own multiple health trackers or watches (e.g., Apple Watch, Oura Ring, Garmin), they might all sync to Health Connect. You can filter which device feeds each data type.

**Find it:** Settings → Data Sources → Device Selection

**Data categories:**
- **Activity** — Exercise sessions, step counts
- **Body Measurements** — Weight, body fat percentage
- **Sleep** — Sleep sessions, stage data
- **Vitals** — Heart rate, HRV, blood pressure, oxygen saturation

For each category, choose:
- All devices (default)
- A specific device

**Example use case:** Your smartwatch's HRV is noisy, but your fitness tracker's is clean. Filter sleep vitals to use the fitness tracker only.

---

## Full historical resync

Every Health Connect has a data history. By default, Readylytics pulls recent data. But if you change how data is filtered, enable a data type you previously disabled, or suspect data loss, you can trigger a full historical resync.

**Find it:** Settings → Data & Backup → Resync All Historical Data

**What it does:**
- Pulls all available health data from Health Connect, back to your retention window limit (or 10 years if retention is off).
- Re-processes all workouts, sleep sessions, and vital signs.
- Recalculates all scores (Sleep, Readiness, Load) from the beginning.

**Why use it:**
- You enabled a data type (e.g., Heart Rate Variability) that you previously had disabled.
- You changed device filtering and want old data from the newly-selected device.
- You suspect synced data was corrupted or incomplete.
- You want to ensure consistency after a major app update.

**When it runs:**
- Runs in the foreground (you see a progress banner).
- Can take a few minutes to an hour, depending on data volume.
- Survives backgrounding — the app will complete even if you switch away.
- Survives interruptions (e.g., network dropout) — retries with exponential backoff.

**Impact:**
- All previously calculated scores are recomputed. Results should be nearly identical (may differ by <1 point due to rounding).
- Baselines (HRV, RHR) may shift slightly as they're recalculated from the full history.

---

## Health Connect permissions

Readylytics asks for permission to read specific data types. You grant or revoke permissions in Android's Health Connect app, not in Readylytics.

**Requested permissions:**
- **Sleep** — Sleep sessions, stage data (deep/REM/light)
- **Heart Rate** — During sleep and workouts
- **Heart Rate Variability (RMSSD)** — Overnight HRV for recovery metrics
- **Exercise** — Logged workouts

**Permission revocation:**
If you revoke access:
1. Open **Health Connect** (Android system app)
2. Tap **Apps** → **Readylytics** → **Manage permissions**
3. Toggle off any data type

Readylytics will detect missing permissions and show a recovery flow directing you back to Health Connect.

---

## What about my raw data?

**Health Connect is your single source of truth.** Readylytics only *reads* from it; it never writes. Your original data is always safe in Health Connect, even if something goes wrong in Readylytics.

**To see or export your raw data:**
1. Open the **Health Connect** app.
2. Browse each data category (Sleep, Heart Rate, Workouts, etc.).
3. Tap any entry to see raw values.
4. Use Health Connect's export features to download CSV or other formats.

Readylytics adds interpretive layers (scores, baselines, trends), but the raw numbers come straight from your devices via Health Connect.

---

## Cloud backup and device transfer exclusions

To safeguard your sensitive health information and ensure the cryptographic security of the local database (which uses Android Keystore keys that cannot be transferred off the device), **Readylytics explicitly excludes all database files, preferences, encryption keys, and local backup files from Android Auto Backup and OEM device-to-device transfers.**

### Manual Release Verification Checklist

During release validation, the following checks should be performed:
1. **Bmgr Verification:** Run `adb shell bmgr backupnow app.readylytics.health` followed by inspecting the backup sets to confirm that no databases, DataStores, Tink keysets, or backup ZIPs are included in the backup data.
2. **OEM D2D Transfer:** Manually verify that local app data is not transferred during a device migration, and that a fresh install correctly prompts the user to restore from their manually-exported local backup file.

---

## Privacy at a glance

- **No account required** — No sign-up, no email verification.
- **No cloud processing** — All calculations happen on your device.
- **No data sharing** — Your health data never leaves your phone (except to Health Connect, which is controlled by you).
- **Open source** — Every calculation and security practice is auditable on GitHub.
- **You own the backups** — Encrypted locally, you control the encryption key.

For full details, see our [Privacy Policy](/privacy/).

---

<a href="{{ '/' | relative_url }}" class="back-link">← Back to home</a>
