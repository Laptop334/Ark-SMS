# Ark SMS changelog

Every version of the app, newest first. The version number is set in `version.properties`.
Ark SMS has no database; settings only.

## 1.0.0 (build 11) - 2026-12-12

First release. Everything in 0.1.0 to 0.1.9, in one place:

- **Back up** texts, picture messages (MMS, with their pictures, videos and audio, and group
  chats), the call log, contacts (with photos) and blocked numbers into one zip file, saved
  only in the folder you pick. A progress ring and a bar per category, time left, Cancel (a
  cancelled backup leaves no half-made file), and a done summary. Blocked numbers need Ark SMS
  to be the texting app for a moment; "Back up without blocked numbers" skips that.
- **Restore** from a backup in the folder or any file you pick. Only what's missing is added:
  nothing on the phone is changed or deleted, and restoring twice adds nothing. Contacts go to
  the account you pick (asked only when some would be added). Texts, picture messages and
  blocked numbers need Ark SMS to be the texting app for a moment; Switch back afterwards.
- **While Ark SMS is the texting app**, every text and picture message that arrives is saved
  and notified. Ark SMS never sends a message.
- **Home:** Back up now, Restore, backup folder, last backup and the backup files. **Settings:**
  theme, accent, AMOLED, Keep screen on (on by default). **About** shows the version and
  Credits: Ionicons (Ionic, MIT License) and the Apache License 2.0 libraries inside the app
  (AndroidX and Jetpack Compose, Compose Multiplatform, Kotlin and kotlinx, Guava
  ListenableFuture, JSpecify), with both licence texts.
- **Private:** no internet permission, no analytics, Android's automatic Google backup off.
- **Known:** in testing, deleting a message in Google Messages also deleted the text or picture
  message with the same number in Android's message store. The restore done screen says to keep
  the backup: restoring it again brings back what went missing.

## 0.1.9 (build 10) - 2026-12-12

Fixes from the Phase 8 emulator test.

- Restore done screen: a "Keep this backup" note after texts or picture messages are added.
  In testing, deleting a message in Google Messages also deleted the text or picture message
  that has the same number in Android's message store (Google Messages does this itself; adding
  message ids didn't change it). Restoring the same file again brings it back.
- Backup: "Back up without blocked numbers" now shows on the "needs to be your texting app"
  screen straight away, not only after Android refused.
- Backup: the permission notes name only what's still needed ("texts, call log and contacts").
- Restore: "Where should contacts go?" is skipped when every contact in the backup is already on
  the phone.
- Ark SMS's own launcher icon: a white boat on the green accent.
- About shows the version and build.

## 0.1.6 (build 7) - 2026-12-12

- Back up picture messages (MMS): `mms.jsonl` (every message with its addresses, text and who
  was in the conversation) followed by `mms/parts/<id>_<n>` (the pictures, videos and audio).
  The backup done screen shows how many files were saved.
- Restore picture messages: only messages not on the phone yet are added (same box, time to the
  second, addresses, text and attachment kinds). Group messages come back into the same group
  chat. Messages still waiting to be sent aren't restored (Ark SMS never sends). Needs the
  default texting app, like texts.
- Home's Back up now card no longer says picture messages come later.

## 0.1.5 (build 6) - 2026-12-11

- Back up blocked numbers into `blocked.jsonl`. Android lets only the default texting app read
  them, so Ark SMS asks to be it for a moment (explain screen first; "Back up without blocked
  numbers" if you say no), then offers Switch back.
- Restore blocked numbers: only numbers not blocked yet are added (matched on the last 10
  digits). Restoring texts or blocked numbers asks for the default texting app.
- Restore order is contacts, blocked numbers, texts, calls.

## 0.1.4 (build 5) - 2026-12-11

- Back up contacts: `contacts.jsonl` (every contact with all its details, photos full size)
  and `contacts.vcf` (standard vCards made by Android, for any contacts app).
- Restore contacts: only contacts that aren't on the phone yet are added (same name and a
  shared number or email, or the same name when there's neither), into the account picked on
  a new "Where should contacts go?" step. Groups and other apps' details aren't restored.
- Restore order is contacts, texts, calls, so restored conversations show names.
- Restoring only contacts doesn't need Ark SMS to be the default texting app.

## 0.1.3 (build 4) - 2026-12-11

- Back up the call log: number, time, length, type (incoming, outgoing, missed, rejected,
  blocked…) and the other details Android keeps, into `calls.jsonl` in the backup.
- Restore the call log: only calls that aren't on the phone yet are added, marked as seen so
  no old missed-call alerts appear. Voicemail entries are skipped (Android allows only the
  voicemail app to add them).
- Restoring only the call log doesn't need Ark SMS to be the default texting app.
- Progress and done screens show texts and calls separately.

## 0.1.2 (build 3), 2026-12-11
Phase 3 (plan: `claude/docs/future_projects/ark_sms-plan.md`).
- Restore texts: pick a backup (from the folder or anywhere), see what's in it, then Ark SMS
  asks to be the default texting app and adds only the texts that aren't on the phone
  (same number, time to the second, type and body). Restoring the same file twice adds nothing.
- Texts that were waiting to send come back as failed, so nothing is ever sent.
- While Ark SMS is the default texting app, incoming texts and picture messages are saved to
  the phone's messages with a notification. Picture messages are downloaded through Android.
- Ark SMS never sends a text: the "send" parts Android requires only say so.
- Switch back button after a restore, and a reminder on Home until you have.
- New permissions: receive texts, picture messages and WAP push, send texts (required for the
  default texting app role; never used).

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
