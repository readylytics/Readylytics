---
layout: default
title: Settings Export & Data Management
permalink: /backup-and-data/
---

# Your data, your control

Readylytics stores everything locally on your device—no cloud account, no data leaving your phone. Health Connect keeps your original health data, so Readylytics can import it again at any time. Your settings exist only in the app, and you can save them to a file.

---

## Export and import settings

Changing phones or reinstalling the app? Take your settings with you.

**Find it:** Settings → Export & import settings

**What is in the file:**
- Your profile: birth date, gender, height and physiology profile
- Heart rate zones, thresholds, baselines you set yourself, sleep and training settings
- Theme, units, and the card and chart layouts of every screen
- Sync and retention settings, and the devices you selected

**What is not:** your health data, scores and workouts. Readylytics imports your history from Health Connect again and recalculates the scores. The scoring time zone is not in the file either; a new phone uses its own.

**The file is not encrypted.** It is a readable text file (JSON). It contains no health measurements, but it does contain your birth date, gender, height and device names, so store it somewhere safe.

### Export

Tap **Export settings** and choose where to save the file.

### Import

- **On a new phone:** tap **Import settings from a file** on the welcome screen.
- **Later:** tap **Import settings**, choose the file and confirm. This replaces your current settings. Readylytics then syncs your history and recalculates all scores, which can take a while.

If the file contains a value the app cannot use, your current setting stays. Files from a newer app version may be rejected; update the app first.

### Backups made by earlier versions

Earlier versions could create encrypted backups of your health data. That feature is gone: Health Connect already keeps the data, and a resync brings it back. Backup files in a folder you chose stay there, but Readylytics can no longer read them. You can delete them. Backups the app kept in its own private storage are removed after the update.

### If the database cannot be opened

Android can lose the key that protects the local database. Readylytics then offers a **reset**. It asks for confirmation, deletes the local database, keeps your settings, and imports what Health Connect still holds after a restart.

---

## Data retention

The app can store unlimited historical health data, but if you're concerned about device storage, you can set an automatic data retention window.

**Find it:** Settings → Data Sources & Sync → Data Retention

**Retention window** (180–1095 days, default 365):
- Dates older than this window are automatically deleted from the app's local database. State retention applies to every imported health-record table.
- Does **not** affect Health Connect—your original data stays in Health Connect unless you delete it there.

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

If you enable retention after years of data, the oldest entries will be pruned. This is irreversible for data that Health Connect no longer holds.

---

## Health Connect sync

Readylytics pulls sleep, heart rate, HRV, and workout data from Health Connect (Android's native health data hub). You control *when* and *how often* this sync happens.

**Find it:** Settings → Data Sources & Sync → Health Connect Sync

### Sync on app open

Controls whether the app syncs with Health Connect automatically when you launch it.

- **Always** — Every time you open the app, it pulls the latest data. (Best for staying current; uses more battery.)
- **Never** — No automatic sync; you manually trigger syncs only. (Best for limiting Health Connect requests.)
- **By time** (default) — Syncs only once per hour, even if you open the app multiple times. (Balanced approach.)

### Background sync

For continuous health monitoring, enable background syncing.

**Find it:** Settings → Data Sources & Sync → Background Sync

- **Enabled** — The app periodically syncs in the background, even when closed.
- **Sync interval** — How often (15 minutes, 1 hour, 4 hours, 12 hours, or daily).
- **Note:** Background sync uses more battery. Daily or 12-hour intervals are usually sufficient.

### Manually resync Health Connect data

Missed data? Reconnected a device? Force a full resync.

**Find it:** Settings → Data Sources & Sync → Resync Health Connect Button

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

## Time zone for daily scores

Your days start and end at midnight in one fixed time zone, so a trip doesn't shift or split them. Readylytics takes it from your device the first time you open the app.

**Find it:** Settings → Data Sources & Sync → Time zone for daily scores

Change it when you move for good. All your scores are then recalculated from Health Connect, which can take several minutes. An exported settings file does not contain it.

---

## Full historical resync

Every Health Connect has a data history. By default, Readylytics pulls recent data. But if you change how data is filtered, enable a data type you previously disabled, or suspect data loss, you can trigger a full historical resync.

**Find it:** Settings → Data Sources & Sync → Resync All Historical Data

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

To safeguard your sensitive health information and ensure the cryptographic security of the local database (which uses Android Keystore keys that cannot be transferred off the device), **Readylytics explicitly excludes all database files, preferences, and encryption keys from Android Auto Backup and OEM device-to-device transfers.**

### Manual Release Verification Checklist

During release validation, the following checks should be performed:
1. **Bmgr Verification:** Run `adb shell bmgr backupnow app.readylytics.health` followed by inspecting the backup sets to confirm that no databases, DataStores, or Tink keysets are included in the backup data.
2. **OEM D2D Transfer:** Manually verify that local app data is not transferred during a device migration, and that a fresh install starts with the welcome screen, where an exported settings file can be imported.

---

## Privacy at a glance

- **No account required** — No sign-up, no email verification.
- **No cloud processing** — All calculations happen on your device.
- **No data sharing** — Your health data never leaves your phone (except to Health Connect, which is controlled by you).
- **Open source** — Every calculation and security practice is auditable on GitHub.
- **You own the export** — A settings file is written only when you ask for it, to a place you choose.

For full details, see our [Privacy Policy](/privacy/).

---

<a href="{{ '/' | relative_url }}" class="back-link">← Back to home</a>
