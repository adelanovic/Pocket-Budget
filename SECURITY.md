# Security

Thank Me Later keeps personal financial data on one Android phone. This page records what the app protects against, the audit of version 0.12.0 (December 2026), and the risks that are accepted on purpose.

## What it protects against

- **Data leaving the phone without you choosing to send it.** The app has no internet permission, no runtime libraries, no analytics and no logging. Android cloud backup and device-to-device transfer are turned off. Data leaves only in files you save yourself (master CSV, full backup, valuations CSV).
- **Someone picking up your unlocked phone.** The optional app lock asks for a strong biometric (such as fingerprint) or your screen lock when the app opens and after a minute in the background.
- **Screenshots and screen recording.** Release builds block screenshots, screen recording and the preview in Recent apps.
- **Malicious or broken files.** Imports are size-limited and checked before anything is saved, and a snapshot is taken before every import or restore.

It does **not** protect against a rooted or compromised phone, or against malware with accessibility access that can read the screen. No app sandbox can.

## Audit, December 2026

### Fixed

| Severity | Finding | Fix |
|---|---|---|
| High | **App lock bypass.** The lock was installed when the main screen was created. If Android closed the app in the background while another screen (for example Net worth) was open, reopening it from Recent apps recreated that screen first and showed it without asking to unlock. Reproduced on the emulator. | The lock is now installed by the application itself (`App`), before any screen is created. Retested: the same steps now show the unlock prompt. |
| Medium | Screen contents could appear for a moment before the lock screen covered them, and a "recurring transactions entered" message could show over the lock screen. | Screens stay hidden until unlocked; the message waits until the app is unlocked. |
| Medium | The lock accepted weak biometrics (for example some camera-only face unlock). | It now requires strong biometrics or the screen lock (PIN, pattern or password). |
| Low | The keyboard could learn payees, memos and amounts and offer them as suggestions in other apps, or sync them if the keyboard syncs. | Every text field asks the keyboard not to learn what is typed. Keyboards are expected, though not forced, to honour this. |
| Low | Several lock screens could stack on top of each other. | The lock screen opens once (`singleTop`). |

### Checked and fine

- **Entry points:** only the launcher screen can be opened from outside the app, and it reads no data from the intent that opens it. Other screens are not exported.
- **Permissions:** the only permission is `USE_BIOMETRIC`, used for the app lock.
- **SQL:** every query uses bound parameters. The one table name put into a query is checked against a fixed list.
- **CSV exports:** cells that a spreadsheet could run as a formula (starting with `=`, `+`, `-`, `@`, tab or carriage return) get a leading apostrophe, which master imports remove again.
- **Imports:** files over 5 MB are rejected, along with reviews over 1,500 rows. YNAB exports are limited to 8 MB per file, 32 MB expanded and 30 files per ZIP, and ZIP entries are read in memory, never written to disk. Backups are checked in full and restored in a single database transaction.
- **Recurring catch-up:** at most 400 occurrences are entered per rule at once.
- **Repository:** no signing key, password, token, database or personal export has ever been committed. `.gitignore` excludes them, and the samples are synthetic.
- **Release builds** are not debuggable.

### Accepted risks

- **Data on the phone is not encrypted by the app.** It relies on Android's file-based encryption and the app sandbox. A rooted phone or a forensic tool used on an unlocked phone could read it.
- **Exports are plain text.** Master CSVs and full backups are readable by anyone who gets the file. Save them to local storage or a place you trust. If you choose a cloud folder for the automatic master CSV, that provider stores your transactions.
- **Removing the phone's screen lock turns the app lock off,** because there is nothing left to check against. Without a screen lock, anyone holding the phone can open it anyway.
- **The signing key and its passwords** are stored in `%USERPROFILE%\.pocket-budget\` on the build PC. Anyone with that folder could sign an update that installs over the app. Keep a private copy (for example on a USB stick or in a password manager) and don't share the folder.
- **The GitHub CLI token** is stored in the Windows credential manager and can read and write the private repository and its releases.

## Reporting

This is a personal project. Problems go to the repository owner.
