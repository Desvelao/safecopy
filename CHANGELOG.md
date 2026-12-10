# Changelog

All notable changes to this project are documented here.
The format follows [Keep a Changelog](https://keepachangelog.com/en/1.1.0/) and the project uses
[Semantic Versioning](https://semver.org/). Add every user-visible change under `Unreleased`; the release
workflow publishes the matching section as the GitHub Release notes.

## [Unreleased]

## [0.1.0] - 2026-12-10

First release.

### Added
- The Settings button on the main screen is a gear.
- The folder lists (setup and Settings) say where each phone folder goes on the drive, for example "On the drive: Videos".
- "Sort photos by year and month" (Settings and setup, on by default): turn it off to keep the phone's own folders (`DCIM/Camera`) on the drive. Files already copied stay where they are.
- Setup's folder step can add other folders too ("Add a folder"), not only the suggested ones.
- Setup has a "Back" link on steps 2 to 6, and the phone's Back gesture goes to the previous step instead of closing the app and starting setup over.
- Settings warns "Notifications are off" when reminders are on but the phone does not let the app show notifications, with a button that opens the app's notification settings.
- Released under the MIT license.
- German, French and Italian translations, offered in Settings → Language.
- One-button backup to a USB drive: main screen with the freshness of the last backup, three steps and a big button.
- Incremental copy that never deletes or overwrites: new and changed files only, `.part` then rename, changed files
  kept as dated copies, name clashes numbered.
- Drive format: `PhoneBackup/<phone>/Photos/yyyy/MM`, `Videos`, `Downloads`, `Documents`, `WhatsApp`, …, an
  append-only `index`, and a plain-text log per run in `logs/`.
- Progress screen (files, size, already on the drive, time left) with a safe "Stop for now", and a done screen with a
  summary and a reminder to eject the drive.
- Resume: a run stopped by the user, a pulled cable or a restart continues where it stopped.
- First-run setup: file access, picking the drive, folders found on the phone (WhatsApp media included), reminders.
- Folders screen with sizes, extra folders and "always skip" rules.
- Past backups list.
- Drive identity (`.phone-backup-id`): a different drive shows "This is not your backup drive".
- Checks before each run: free space, battery, and files too large for FAT32 drives (skipped with a warning).
- "Back up now?" prompt when the backup drive is plugged in, and a weekly reminder notification.
- Helper PIN for risky settings, a helper mode that locks again after 5 minutes, settings snapshots with
  "Restore last working settings", and a full reset for a forgotten PIN that keeps the history.
- Calm design: Atkinson Hyperlegible, Large text option, light and dark themes, English and Spanish, sound when done.
- WhatsApp Business photos and videos are offered in the folder list and copied to their own `WhatsApp Business/` folder on the drive.
- If a backup finishes, pauses or cannot start while the app is in the background, a notification says how it ended (and that the drive can be ejected when it worked).
- Each copied file is read back from the drive and compared with the phone's, and its checksum (SHA-256) is kept in the drive's index; the done screen says "Checked: All 86 files". A copy that does not match is copied again next time, and the bad copy is left untouched.
- "Check my backup" on the Past backups screen reads every file on the drive and says in plain words whether they are safe ("All 1,240 files on the drive are safe"). Damaged files are copied again at the next backup; older copies get a checksum the first time they are checked.
- A "Check each copied file" setting, on by default; turning it off needs the helper PIN.
- "See my files on the drive" on the Past backups screen: browse the backup by folder (photos by month, with thumbnails), open a file, and copy it back to the phone. It goes back to the folder it came from with its original date; a different file already there is never replaced (the copy is called `name (restored).ext`), and a damaged copy is not put on the phone.
- Contacts and calendar can be saved to the drive at each backup (`Contacts/contacts (date).vcf`, `Calendar/calendar (date).ics`): a new step in first-run setup asks, and "Save contacts" / "Save calendar" switches sit in the helper settings (turning one off needs the helper PIN). A new file is written only when something changed, and older ones stay. The done screen shows "Saved", "No changes" or "Not saved".
- On the drive, a contacts or calendar file can be put back with "Put back into Contacts" / "Put back into Calendar", which opens the phone's own app to import it.
- "High contrast" setting: stronger colours (at least 7:1 for text) and thicker lines, in light and dark.
- "Say the result out loud" setting: when a backup or check ends, the phone says how it went.
- Every problem now shows one plain sentence and one button that fixes it or says who can, for example "The app cannot see your files" with "Allow access", or "This drive is not set up yet" with "Use this drive instead". This covers a full drive, a drive that refuses new files, copies that did not match, folders that could not be read, and a backup that Android refused to start or that was stopped when the phone restarted.

- Drive rotation: a helper can add a second backup drive in the settings. Backups go to whichever of the two is plugged in, the main screen says which one ("Done · Drive B"), and after "Swap drives every 1, 2 or 4 weeks" it says "Time to swap drives: next time, back up to Drive A", so one copy can be kept away from home. The weekly reminder names the drive to use, and Past backups shows which drive each backup went to.
- Opt-in encryption (helper settings, needs the helper PIN): "Encrypt backups" locks new backups with a password, in the standard age format that opens on any computer with the free `age` tool. Backing up never asks for the password. Switching it on shows a recovery key as text and QR code, which can be printed, and encryption starts only once the helper confirms it was kept. The password-locked key and a "How to open encrypted backups" note are put on each drive. Encrypted backups go to their own folder, and checks, browsing (with thumbnails), restore and free up space keep working. The password can be changed, and encryption turned off; nothing on the drive is deleted either way.
- "Free up space on the phone" (helper settings, needs the helper PIN): lists the phone folders whose files are safely on the plugged-in drive (copied, checked, and unchanged since), and deletes the chosen ones from the phone after a clear confirmation. Just before each file is deleted, it and its copy on the drive are read again and compared; a file that changed or whose copy cannot be confirmed is kept. Nothing on the drive is ever changed.
- Project scaffolded from the `android-compose` template.

### Changed
- `make dev` (and its alias `make debug`) names the debug APK `<app>-<version>-<YYYYMMDDHHmm>.apk` in `dist/` and builds it with that version; `make slug` is now `make app-slug`.
- Text size in Settings uses two large equal buttons under its name (the app's standard for short choices), with a border and bold text on the chosen one.
- The encryption menu and the second-drive menu show plain action buttons instead of unselected round choice marks, and screen readers announce them as buttons.
- When a backup or check ends with a problem while the app is closed (stopped, failed, files left out, damaged copies), the notification now makes a sound in a new "Backup results that need you" channel; good results stay quiet.
- The saved calendar only holds your own calendars: read-only ones such as contacts' birthdays and subscribed holidays are left out, so putting the calendar back no longer adds them twice.
- About dialog: tap the project link to open it; the "Open link" and "Copy link" buttons are gone, leaving one Close button.
- About dialog ends with a dedication: "With ❤️ for mum".
- New app icon: two copies with a check (the page on the phone and the copy kept safe), with a matching themed icon and notification icon.
- Drives have their own screen (Settings → Drives): drive A and B, the swap interval, "See my files on the drive" and "Check my backup" are together there. Past backups only lists the runs.
- Settings are grouped by topic (Appearance, What to save, Drives, Safety, Reminders, Phone space, Helper PIN)
  instead of by who may change them; rows that need the helper still show a lock.
- The app is now called SafeCopy (app ID `io.github.desvelao.safecopy`); About links to its project page.
- Theme and language are now chosen like the reminder day: a row in Settings showing the current choice, which opens a list.
- After an interrupted backup, numbered copies (`a (2).txt`) and dated copies of changed files that were already on the drive are recognised, instead of being copied a second time.
- The free-space check before a backup now allows for the extra room thousands of small files take on FAT32/exFAT drives, so a backup is less likely to run out of space halfway.
- After 5 wrong helper PINs, the PIN box asks to wait before trying again (30 seconds, doubling up to 15 minutes).
- The daily backup reminder now checks at about 10:00 and never notifies at night, instead of firing at whatever time the app was set up.
- The progress notification updates at most once a second, so its bar moves smoothly instead of stalling with many small files.
- The "Back up now?" notification goes away when the backup drive is unplugged (or after 30 minutes), instead of offering a backup to a missing drive.
- During a backup, screen readers announce progress every 10% instead of every percent, and the percentage is written the way the phone's language does ("50 %" in Spanish).
- When the drive fills up during a backup, the backup stops and says "The drive is full" (everything copied so far is kept), instead of trying every remaining file.
- When Android's daily time limit pauses a backup, the app now says so on its own screen too, not only in a notification.
- Leaving the Folders screen with unsaved changes now asks "Save changes?" instead of dropping them.
- The folder list shows the real folder on the phone under each preset choice (e.g. `DCIM` under Camera photos).

### Fixed
- Large counts on the result screens and in the file browser are written with the language's digit grouping ("2,300", "2.300"), like the rest of the app.
- On the Folders screen, the size next to each folder is worked out again after a skip rule is added or removed, so it matches what will be copied.
- In "See my files on the drive", going back up from a sub-folder returns to the place you had scrolled to, instead of the top of the list.
- "Free up space" calls files at the top of the phone's storage "The main folder" instead of showing "/".
- The helper PIN dialog shows that it is checking and takes one tap at a time, so tapping "Unlock" twice no longer counts as two wrong tries. The keyboard's Done key also unlocks.
- The Drives screen no longer says "Plug in your backup drive" when the drive is plugged in: it says when the drive is empty, not yours, or its file list could not be read.
- Counts like "1 of 1 file" and "1 could not be copied" are now grammatical with a count of one in every language.
- Older dates in History and the file browser follow each language's own form ("sábado, 28 de noviembre", "Samstag, 28. November") instead of a fixed English order.
- In "See my files on the drive", screen readers now say "Damaged copy" for a damaged file, in the list and on its picture.
- The "Problems" line of a backup result has a tick or a warning mark, not only a colour.
- The three steps on the main screen no longer differ by colour alone: a step still to come has a lighter title, and screen readers say whether each step is done, to do now, later or needs attention.
- On Android 8 to 10, if access to files was refused during setup, the app now explains it and its button opens the app's settings page, instead of doing nothing.
- The phone's Back gesture no longer leaves "Free up space" while files are being deleted, so the result is always shown.
- "Free up space" checks helper mode again just before deleting: if the helper's five minutes ran out while the screen was open, nothing is deleted. The screen also shows the helper banner.
- The main screen's "last backup" line and colour now move on when the app is opened on a later day with no drive plugged in.
- The wait after several wrong helper PINs now continues after the app is closed or the phone restarts, instead of giving the free tries back.
- When "Check my backup" stops because of an error, it now says why (drive unplugged, drive full or locked, backup password needed) and offers the matching help, instead of a general failure message.
- Starting a backup or check right after the previous one ended no longer leaves the big button stuck on "Getting ready".
- Starting a backup clears the "Time to back up" reminder, the "Back up now?" offer and the last result from the notification shade, so they no longer linger after the backup is done.
- On Android 12 and older, the language picked in Settings stays after turning the phone or changing the theme, for the screen, notifications and the spoken result.
- Dates on the drive (changed copies, contacts and calendar files, key files) follow the phone's current time zone after travelling, instead of the one the app started in.
- One contact that cannot be read no longer stops the whole contacts file from being saved: that contact is skipped and the rest are saved.
- Each line added to the backup list on the drive is now written through to the drive at once, so pulling the drive out right after a backup no longer loses the record of the last files copied.
- A drive whose ID file was cut short (pulled out while it was being set up) can be chosen again: the broken file is kept under another name and a new one is written. Small text files on the drive are now written in full or not at all.
- Turning encryption on again with a new key no longer makes the earlier encrypted backups impossible to open in the app: the phone keeps every key it used, and saves a new one only once the change is accepted.
- With encrypted backups on a FAT32 drive, a file just under 4 GB is reported as too large up front, instead of failing after copying almost all of it on every backup.
- Files in a folder whose name starts with `#` are no longer copied again on every backup.
- Changing the language no longer flashes a black screen: the open screen switches in place.
- On Android 8–10, the app now also asks for permission to write to the phone's storage, which copying a file back from the drive needs.
- A new drive that is not set up yet is no longer shown as "Not plugged in yet".
- A drive that does not accept new files (locked or damaged) is no longer reported as "The drive was unplugged": the backup stops and says "The drive does not accept new files".
- The "Plug in your backup drive" message goes away as soon as the drive is plugged back in.
- A file left half-copied by a backup that was cut off (app closed, phone restarted) no longer makes the next backup say "The drive is full": its room counts as free, since the next backup writes it again.
- The "Checking your backup" screen no longer hides its last line behind the "Stop for now" button, and on any screen where more is below the buttons a line now shows it continues.
- The "Eject the USB drive" reminder now stays on screen above the Finish button after a backup or check, so it can no longer scroll out of sight with large text.
- When Android's time limit pauses a backup in the background, only the "Backup paused" notification that can be heard is shown, not a second silent one.
- Each copy is now saved to the drive before it is given its real name, so a drive that fills up (or fails) during a copy is noticed straight away instead of leaving a broken copy behind; the backup then says "The drive is full".
- Two files whose names differ only in upper/lower case (e.g. `IMG_1.JPG` and `img_1.jpg`) no longer clash on FAT32/exFAT drives: the second is kept as `img_1 (2).jpg`.
- After a cable was pulled while the drive index was being written, the next backup's first file is no longer lost from the index.
- Photo folders and log sizes on the drive always use plain digits (`Photos/2026/12`), whatever the phone's language.
- Changing the phone's name (its folder on the drive) now needs the helper PIN when protection is on, since a new name starts a new full copy.
- Files with very long names (over 250 characters) are now copied with a shortened name that keeps the extension, instead of failing on every backup.
- File names that Windows cannot open (`CON`, `NUL`, `COM1`, …) get a `_` on the drive, e.g. `con_.txt`.
- If the drive gives a copied file a different name than asked for, the file is reported as a problem instead of being recorded under the wrong name in the index.
- The app now treats names on the drive as case-insensitive, as FAT32/exFAT do, so it no longer leaves stray empty files when two names differ only in case.
- "Restore last working settings" now restores the settings the last successful backup really used, and that snapshot is no longer lost after many settings changes.
- Folders on the phone that cannot be read are now reported as problems (and named in the drive log) instead of being skipped silently.
- On Android 15 and newer, a backup that reaches Android's daily time limit for long copies now pauses safely and says so, instead of crashing the app.
- If Android refuses to start the backup, the main screen now shows "Something went wrong" instead of staying stuck on "Getting ready".
- A backup that fails with an error now shows once in Past backups (not twice, one stuck as "running"), and the error is written to the drive log.
- Checking or setting the helper PIN no longer freezes the screen for a moment on slower phones.
- Helper mode now locks again within a second of the phone waking up once its five minutes are over, instead of looking unlocked after sleep.
- When notifications are blocked, the backup reminder is no longer counted as sent: it is tried again on the next daily check.
- On Android 12 and older, changing the app language now also changes the language of notifications without restarting the phone.
- The Folders screen no longer lets you save with no folder ticked, and says why.
- "Restore last working settings" on the Folders screen now asks first, and says "Locked" when helper mode has ended instead of "nothing to restore".
- Turning the phone no longer closes an open settings dialog or clears a half-typed PIN, rule or folder choice.
- Text size and theme pills and the "Always skip" rule chips are now at least 48dp tall, easier to tap.
- Settings follows the app standard more closely: the theme is three equal pills (System, Light, Dark) and each settings panel has a thin border.
- Opening a large folder in "Add another folder" no longer freezes the screen; it shows "Looking…" while the list loads.
- The "Add a rule" text box now has a label, so screen readers say what it is for.
- If the phone's clock goes backwards while helper mode is on, helper mode now ends instead of staying open until the clock catches up.
