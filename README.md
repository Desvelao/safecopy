# Phone USB backup

<!-- The app's name, id and URL live only in app.properties: see "App parameters". -->

An offline Android app that copies the phone's photos and files to a USB drive with one big button, made for elderly
and non-tech users. A helper sets it up once; after that the person plugs in the drive, presses the green button and
waits for the green tick. Native Kotlin, Jetpack Compose, Material 3. Everything builds inside Docker; nothing but
Docker (and `make`) is needed on the host.

## Screenshots

<p>
  <img src="docs/screenshots/setup-welcome.png" width="160" alt="Welcome screen of the setup">
  <img src="docs/screenshots/setup-access.png" width="160" alt="Setup step: allow access to the files">
  <img src="docs/screenshots/setup-drive.png" width="160" alt="Setup step: choose the USB drive">
  <img src="docs/screenshots/setup-folders.png" width="160" alt="Setup step: what to back up">
  <img src="docs/screenshots/home.png" width="160" alt="Main screen with the Back up now button">
</p>

## What it does

- **One button.** The main screen shows how fresh the last backup is, three steps (plug in, press, wait) and the
  button. Progress shows files, size, what is already on the drive and the time left.
- **Never destroys data.** Nothing on the drive is ever deleted or overwritten. A changed file is kept as a dated copy
  (`notes (2026-12-02).txt`); each file is written as `.part` and renamed only when complete.
- **Incremental and resumable.** An append-only `index` on the drive records every copied file, so only new or changed
  files are copied, and a run stopped by a pulled cable, a restart or the Stop button continues where it stopped.
- **Checked.** Each copied file is read back and compared with the phone's; its SHA-256 checksum goes in the index.
  "Check my backup" reads the whole backup again and says in plain words whether it is safe; a damaged copy is copied
  again at the next backup (the damaged one stays).
- **Readable without the app.** On the drive:

  ```
  PhoneBackup/
    .phone-backup-id            which drive this is
    <phone name>/
      Photos/2026/12/…          DCIM and Pictures, by month (optional: off keeps DCIM/Camera…)
      Videos/  Downloads/  Documents/  Music/  Recordings/  WhatsApp/  WhatsApp Business/  Other/
      Contacts/contacts (2026-12-02).vcf    when "Save contacts" is on (a new file only when something changed)
      Calendar/calendar (2026-12-02).ics    when "Save calendar" is on
      index                     phone path → backup file, size, date, checksum
      logs/2026-12-02_1100.txt  one plain-text log per run
    <phone name> (encrypted)/   only with encryption on: the same layout, each file as name.ext.age
    Backup key/key (2026-12-02) 1a2b3c4d.age    the backup's key, locked with the backup password
    How to open encrypted backups.txt           how to open them on a computer with the free `age` tool
  ```
- **See and restore files.** "See my files on the drive" browses the backup by folder (photos by month, with
  thumbnails) and copies a file back to the phone, never over a different file. Saved contacts and calendars go back
  through the phone's own Contacts or Calendar app.
- **Safety checks** before each run: the right drive (`.phone-backup-id`), free space, battery, and files over 4 GB on
  FAT32 drives (skipped with a warning). A plug-in prompt asks "Back up now?" when the drive is connected, and a
  weekly reminder (day chosen by the person, interval by the helper) says when it is time. Every problem shows one
  plain sentence and one button that fixes it or says who can.
- **Two drives in turn (optional).** A helper can add a second drive; backups go to whichever is plugged in, and the
  app says when to swap them, so one copy can be kept away from home.
- **Encryption (optional).** A helper can lock new backups with a password, in the standard age format. Backing up
  never asks for the password; a recovery key is shown (text and QR code) before encryption starts.
- **Free up space on the phone.** A helper can delete phone files whose copy is safely on the drive; each file and its
  copy are compared again just before it is deleted. Nothing on the drive changes.
- **Helper protection.** Risky settings (folders, skip rules, drive, encryption, freeing up space, weaker reminders,
  the PIN itself) need a helper PIN; helper mode locks again after 5 minutes. Every settings change is kept, and
  "Restore last working settings" brings back the ones of the last good backup. The backup button always works.
- **Accessible.** Atkinson Hyperlegible, a Large text option, high contrast, light/dark themes, English, Spanish,
  German, French and Italian, the result said out loud if wanted, and status never by colour alone.

This is a sideload build: it reads shared storage with the all-files permission (`MANAGE_EXTERNAL_STORAGE`), which
Google Play restricts. Other apps' private data (`Android/data`, e.g. WhatsApp chats) cannot be backed up; their media
can.

## Setup on the phone (helper)

1. Install the APK and open the app. Allow access to files when asked.
2. Plug in the USB drive. Press **Choose the USB drive**; in the picker open the menu (☰), choose the drive, press
   **Create new folder**, call it `PhoneBackup`, then **Use this folder**. (Android 11+ does not let apps use the top
   level of a drive.) Picking an existing `PhoneBackup` folder of a previous install continues its backups.
3. Check the folders and the phone name, allow reminders, and set a helper PIN in Settings.

## Commands

```bash
make check      # unit tests and lint
make android-test  # on-device tests (database upgrades, accessibility): needs a device or emulator
make age-interop  # encrypted files against the real `age` tool (an image built before it needs `make image-rebuild`)
make dev        # debug APK in dist/ as <app>-<version>-<YYYYMMDDHHmm>.apk (make debug is an alias)
make install    # install on a device/emulator
make emulator-usb  # give a running emulator a FAT32 "USB drive" to back up to
make release    # signed APK and AAB (needs signing, see below)
make release-check  # the release build's shrinking (R8) without signing, as CI does
make help       # every target
```

The dev container uses the shared `android-dev` image of the other Android projects (`make image` builds it only if
it is missing; `make image-rebuild` rebuilds it after Dockerfile changes). It runs with host networking, so `adb` inside it reaches an emulator or device on the host.

Without `make`: `env UID=$(id -u) GID=$(id -g) docker compose run --rm dev ./gradlew :core:test testDebugUnitTest lint`
(`env` passes your user and group to the container, so build outputs belong to you; `UID` is read-only in bash, so it
cannot be set with a plain `UID=…` prefix).

### Testing on the emulator

`make emulator-usb` adds a removable FAT32 disk to the running emulator; it shows up as "Virtual SD card" in the
picker, and `adb shell sm unmount public:<id>` / `sm mount public:<id>` simulate unplugging and plugging it in
(`adb shell sm list-volumes public` gives the id). Push test files with `adb push <file> /sdcard/DCIM/Camera/`.
CI runs the same targets with `RUN=` (no Docker wrapper): `.github/workflows/ci.yml` runs `make check`,
`make age-interop`, `make release-check` and `make debug` on pushes to main and on pull requests.

## App parameters

The name, id and URL are build parameters. Precedence: `-P` Gradle property, then environment variable, then the
tracked `app.properties`, then the default in `app/build.gradle.kts`.

| Parameter | Where it is set |
|---|---|
| `APP_NAME` | `app.properties` (shown on the phone and in the About dialog) |
| `APP_ID` | `app.properties` (the Android application id) |
| `APP_URL` | `app.properties` (the project link in the About dialog) |
| `APP_VERSION_NAME` / `APP_VERSION_CODE` | not in `app.properties`: the release workflow sets them (defaults `0.1.0` / `1`) |

```bash
APP_NAME="My App" APP_ID=com.example.myapp make debug
```

## Release signing

Create a keystore inside the container (kept out of git) and `keystore.properties`:

```bash
docker compose run --rm dev bash -c '
  PW=$(head -c 24 /dev/urandom | base64 | tr -dc A-Za-z0-9 | head -c 24)
  keytool -genkeypair -keystore release.jks -alias release -keyalg RSA -keysize 4096 -validity 10000 \
    -dname "CN=Release" -storepass "$PW" -keypass "$PW"
  printf "storeFile=release.jks\nstorePassword=%s\nkeyAlias=release\nkeyPassword=%s\n" "$PW" "$PW" > keystore.properties'
```

Or pass `SIGNING_KEYSTORE`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` as environment
variables. A release build without signing details fails on purpose. Back up the keystore: losing it means you
cannot update an installed app.

## Releases

`.github/workflows/release.yml` tests, signs and builds the app on GitHub and publishes a GitHub Release.

1. Add repository secrets: `SIGNING_KEYSTORE_BASE64` (`base64 -w0 release.jks`), `SIGNING_STORE_PASSWORD`,
   `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`.
2. Move the `Unreleased` entries in `CHANGELOG.md` under a new `## [x.y.z] - date` heading.
3. Tag and push: `git tag v1.2.3 && git push origin v1.2.3`. Pre-release tags (`v1.2.3-rc.1`, `-beta.N`, `-alpha.N`)
   create a GitHub pre-release.

Release tags use `versionCode = major*1000000 + minor*10000 + patch*100 + stage` and `versionName` `1.2.3+<sha>`.
`stage` is 1-29 for `-alpha.N`, 31-59 for `-beta.N`, 61-89 for `-rc.N` and 99 for the final release, so a pre-release
always installs under its release. Minor and patch must be 0-99 and the pre-release number 1-29. A manual run
(`workflow_dispatch`) builds `x.y.z-dev.<run>` with the code just after the last release (`x.y.(z+1)` stage 0): it
installs over that release, and any later release installs over it.

## License

MIT, see `LICENSE`. The Atkinson Hyperlegible font is under the SIL Open Font License (`licenses/`).
