# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/). Add every user-visible change under `Unreleased`; the release
workflow publishes the matching section as the GitHub Release notes.

## [Unreleased]

## [0.1.0] - 2026-12-22

First release.

### Added

**Backup**
- One-button backup to a USB drive: a main screen with the freshness of the last backup, three steps and a big button.
- Incremental copy that never deletes or overwrites: only new and changed files are copied, each as `.part` and renamed when complete; changed files are kept as dated copies and name clashes are numbered.
- Names are treated as case-insensitive, as FAT32/exFAT do (`IMG_1.JPG` and `img_1.jpg` become `img_1 (2).jpg`); names over 250 characters are shortened and keep their extension; names Windows cannot open (`CON`, `NUL`, `COM1`, …) get a `_` (`con_.txt`).
- Checks before each run: free space (allowing for the extra room thousands of small files take on FAT32/exFAT), battery, and files too large for FAT32 drives (skipped with a warning, also for encrypted copies).
- A progress screen (files, size, already on the drive, time left) with a safe "Stop for now", and a done screen with a summary and a reminder to eject the drive.
- Resume: a run stopped by the user, a pulled cable, a restart or Android's daily time limit for long copies (also on Android 15 and newer) continues where it stopped, and the app says why it paused.
- When the drive fills up, the backup stops and says "The drive is full"; everything copied so far is kept.
- A copy interrupted before it finished is recognised on the next run, and its room counts as free.
- Folders on the phone that cannot be read are reported as problems and named in the drive log.
- Every problem shows one plain sentence and one button that fixes it or says who can, for example "The app cannot see your files" with "Allow access", or "This drive is not set up yet" with "Use this drive instead".

**The drive**
- Format: `PhoneBackup/<phone>/Photos/yyyy/MM`, `Videos`, `Downloads`, `Documents`, `WhatsApp`, …, an append-only `index` written through to the drive after each file, and a plain-text log per run in `logs/`.
- "Sort photos by year and month" (Settings and setup, on by default): turn it off to keep the phone's own folders (`DCIM/Camera`) on the drive. Files already copied stay where they are.
- Drive identity (`.phone-backup-id`): a different drive shows "This is not your backup drive"; a drive whose ID file was cut short can be chosen again.
- Dates on the drive follow the phone's current time zone, and folder names and log sizes always use plain digits.
- WhatsApp media is offered in the folder list; WhatsApp Business photos and videos go to their own `WhatsApp Business/` folder.

**Checking the backup**
- Each copied file is read back from the drive and compared with the phone's, and its SHA-256 checksum is kept in the index; the done screen says "Checked: All 86 files". A copy that does not match is copied again next time, and the bad copy is left untouched.
- "Check my backup" reads every file on the drive and says in plain words whether they are safe ("All 1,240 files on the drive are safe"). Damaged files are copied again at the next backup. If the check stops on an error, it says why and offers the matching help.
- A "Check each copied file" setting, on by default; turning it off needs the helper PIN.

**Browsing and restoring**
- "See my files on the drive": browse the backup by folder (photos by month, with thumbnails), open a file, and copy it back to the phone. It goes back to its original folder with its original date; a different file already there is never replaced (the copy is called `name (restored).ext`), and a damaged copy is not put on the phone. Going back up keeps the place in the list.

**Contacts and calendar**
- Contacts and calendar can be saved to the drive at each backup (`Contacts/contacts (date).vcf`, `Calendar/calendar (date).ics`). A step in first-run setup asks, and "Save contacts" / "Save calendar" switches sit in the helper settings (turning one off needs the helper PIN). A new file is written only when something changed, and older ones stay. A contact that cannot be read is skipped. The calendar holds only your own calendars, not read-only ones such as birthdays or subscribed holidays. The done screen shows "Saved", "No changes" or "Not saved".
- On the drive, a contacts or calendar file can be put back with "Put back into Contacts" / "Put back into Calendar", which opens the phone's own app to import it.

**Setup and folders**
- First-run setup: file access, picking the drive, folders found on the phone, contacts and calendar, reminders. Steps 2 to 6 have a "Back" link, and the phone's Back gesture goes to the previous step. On Android 8 to 10 it also asks for permission to write to storage (needed to restore files), and explains a refusal with a button to the app's settings.
- The Folders screen shows sizes, the real phone folder under each preset (`DCIM` under Camera photos), where each folder goes on the drive ("On the drive: Videos"), extra folders ("Add a folder", with a "Looking…" state for large folders) and "always skip" rules. It cannot be saved with no folder ticked, and leaving with unsaved changes asks "Save changes?".

**Reminders and notifications**
- A weekly reminder notification that names the drive to use, checked daily at about 10:00 and never at night. Settings warns "Notifications are off" when the phone blocks them, with a button to the app's notification settings.
- "Back up now?" when the backup drive is plugged in; it goes away when the drive is unplugged or after 30 minutes.
- When a backup or check ends, pauses or cannot start while the app is closed, a notification says how it ended. Problems make a sound in the "Backup results that need you" channel; good results stay quiet. Progress notifications update at most once a second.

**Safety**
- Helper PIN for risky settings (including the phone's name on the drive), with a wait after 5 wrong tries (30 seconds, doubling up to 15 minutes) that survives closing the app. Helper mode locks again after 5 minutes, also after sleep or a clock change.
- Settings snapshots with "Restore last working settings" (asks first), and a full reset for a forgotten PIN that keeps the history.

**Drives**
- Drives have their own screen (Settings → Drives): drive A and B, the swap interval, "See my files on the drive" and "Check my backup".
- Drive rotation: a helper can add a second backup drive. Backups go to whichever of the two is plugged in, the main screen says which one ("Done · Drive B"), and after "Swap drives every 1, 2 or 4 weeks" it says "Time to swap drives: next time, back up to Drive A", so one copy can be kept away from home. Past backups show which drive each backup went to.
- Past backups lists every run.

**Encryption**
- Opt-in encryption (helper settings, needs the helper PIN): "Encrypt backups" locks new backups with a password, in the standard age format that opens on any computer with the free `age` tool. Backing up never asks for the password. Switching it on shows a recovery key as text and QR code, which can be printed, and encryption starts only once the helper confirms it was kept. The password-locked key and a "How to open encrypted backups" note are put on each drive. Encrypted backups go to their own folder, and checks, browsing (with thumbnails), restore and free up space keep working. The password can be changed and encryption turned off; nothing on the drive is deleted either way. Every key the phone used is kept, so earlier encrypted backups stay readable.

**Free up space**
- "Free up space on the phone" (helper settings, needs the helper PIN): lists the phone folders whose files are safely on the plugged-in drive (copied, checked, and unchanged since), and deletes the chosen ones after a clear confirmation. Just before each file is deleted, it and its copy are read again and compared; a file that changed or whose copy cannot be confirmed is kept. Helper mode is checked again before deleting. Nothing on the drive is ever changed.

**Look and accessibility**
- Calm design: Atkinson Hyperlegible, light and dark themes, a new app icon (with themed and notification versions) and a gear Settings button.
- English, Spanish, German, French and Italian, chosen in Settings → Language; numbers and dates follow each language's own form.
- Large text and High contrast options (text at least 7:1, thicker lines), and a sound when done. "Say the result out loud" speaks how a backup or check went.
- Settings are grouped by topic (Appearance, What to save, Drives, Safety, Reminders, Phone space, Helper PIN); rows that need the helper show a lock. Theme and language are rows that open a list; text size and theme are equal pills, at least 48dp tall.
- Screen readers announce progress every 10%, say whether each main-screen step is done, to do now, later or needs attention, and say "Damaged copy" for damaged files. Colour is never the only cue.
- An About dialog with the project link and a dedication: "With ❤️ for mum".
- Released under the MIT license.
