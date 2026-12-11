# Ark SMS changelog

Every version of the app, newest first. The version number is set in `version.properties`.
Ark SMS has no database; settings only.

## 0.1.1 (build 2), 2026-12-11
Phase 2 (plan: `claude/docs/future_projects/ark_sms-plan.md`).
- Back up texts: pick a backup folder once (Android's folder picker), tick what to include
  (Texts for now), Start.
- The backup runs in the background with a progress notification; the progress screen shows a
  ring, a bar per category, time so far and time left, and Cancel (deletes the half-made file).
- Backup file `ArkSMS_backup_YYYY-MM-DD_HHmm.zip`: `manifest.json` (format version 1) and
  `sms.jsonl`.
- Home shows the backup folder, the last backup and the backup files in the folder.
- New permissions: read texts, notifications, foreground service (data sync).

## 0.1.0 (build 1), 2026-12-11
Phase 1 (plan: `claude/docs/future_projects/ark_sms-plan.md`).
- New app from StarterApp (Ionicons template), package `com.ironveil.arksms`, Green accent.
- Home shows Back up and Restore cards (coming soon).
- Settings › Keep screen on (on by default): the screen stays on while Ark SMS is open.
- No internet permission; Android's automatic Google backup is off.
