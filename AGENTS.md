# AGENTS.md

Guidance for AI coding agents working in this repository. `README.md` is for humans.

## What this is

A native Android app (Kotlin, Jetpack Compose, Material 3) that copies the phone's files to a USB drive with one big
button, for elderly and non-tech users. Offline only. The UI follows the "Calm" (A + C) style of the design canvas
(cream background, one deep green, Atkinson Hyperlegible).

## Hard constraints (do not break)

1. **Docker-only toolchain.** Never ask the user to install Java, Gradle, Android Studio or SDK packages on the
   host. Every build, test and `adb` command runs through `docker compose run --rm dev ...` (or `make`).
2. **Name only in `app.properties`.** The app name, id and URL are build parameters kept in the tracked
   `app.properties`. Do not hard-code the name in code, resources or docs: read it from `R.string.app_name` /
   `BuildConfig`. Internal names stay neutral (`App`, `app.phone_usb_backup`, `android-dev`).
3. **Native only.** No cross-platform frameworks, no WebView.
4. Do not commit secrets: `release.jks` and `keystore.properties` are git-ignored. Check `git status` before
   committing, and never `git add -A` blindly.
5. **Changelog.** Every user-visible change adds a line under `[Unreleased]` in `CHANGELOG.md`. CI
   (`.github/workflows/ci.yml` on pushes to main and on pull requests, `release.yml` for releases) builds on GitHub's runner, not in Docker; the Docker-only rule is about the
   user's host. When a release is tagged, its entries move from `[Unreleased]` to a `## [x.y.z] - date` heading
   and `[Unreleased]` starts empty.

## Commands

```bash
make image      # once: builds the shared image only if it is missing
make image-rebuild  # after Dockerfile changes (replaces the shared image)
make check      # the standard check: unit tests and lint (and compiles the on-device tests)
make android-test # on-device tests: Room migrations (DatabaseSchemaTest), accessibility; needs a device/emulator
make age-interop  # encrypted files against the real `age` tool, both ways (after changes to core/crypto)
make dev        # debug APK in dist/ as <app>-<version>-<YYYYMMDDHHmm>.apk (make debug is an alias)
make install    # needs a device/emulator
make release    # needs signing (README)
make release-check  # the release build's R8 and resource shrinking, no signing needed (CI runs it)
```

`RUN` defaults to the Docker wrapper; CI calls `make check RUN=`, `make age-interop RUN=`, `make release-check RUN=`, `make debug RUN=` (ci.yml) and `make release RUN=`
(release.yml) so both use the same Gradle commands. Keep the Makefile and the workflows in sync.

A change is done when tests pass, `lint` reports **0 errors**, and the release build still builds (`make release-check` without a keystore). Do not chain
`git commit` after a check with `&&` through a pipe or `grep`: a failed build can still let the commit run.

## Layout

```
core/             pure Kotlin/JVM, no Android dependencies, domain rules, JUnit tests (core/src/test, fakes in Fakes.kt)
  fs/             SourceFs (phone, read), PhoneFs (phone, restore) and DriveFs (drive) interfaces; tests use fakes
  DriveLayout, DriveIndex, BackupPlanner, BackupEngine, Preflight, Freshness/ReminderRule, DriveMarker, RunLog,
  RunHistory (RunResult rules), Checksums (SHA-256), BackupCheck (re-reads the whole backup), DriveBrowser
  (folder tree from the index), Restorer (copies a file back to the phone, never overwriting), Exports
  (contacts/calendar files, ExportWriter), IcsWriter (calendar as RFC 5545), Rotation (swap rule), FreeUp (what may be
  deleted from the phone, checked again first), Problems (each failure and its one HelpAction; the app's wording is in
  `backup/ProblemHelp.kt`), Clock (Clock, RandomSource), ExcludeRules (skip rules), Progress
  crypto/         age format (Age, ChaChaPoly, Primitives), FileCodec/AgeCodec, DriveReader
  settings/       Settings + codec, SettingsGuard (risky vs safe), Pin (PinHasher, HelperLock, PinAttempts), FolderCatalog
app/              Android application (namespace app.phone_usb_backup)
  src/main/kotlin/app/phone_usb_backup/
    data/         Room (backup_run, settings_row, settings_snapshot), SettingsRepository, Hilt AppModule
    storage/      AllFilesSource (java.io.File), PhoneFiles (restore target), PersonalData (contacts, calendar),
                  SafDrive (DocumentsContract), DriveInfo, FileAccess (permission checks, settings screens)
    backup/       BackupController (run state), BackupService (foreground), Notifications, DriveMountedReceiver,
                  ProblemHelp and RunMessages (the wording of problems and results), DoneSpeaker (result out loud)
    crypto/       Encryption (key lifecycle, key files on the drive), KeyStoreBox (KeyBox: keys in the Android Keystore)
    reminder/     ReminderWorker (daily WorkManager check)
    settings/     HelperSession (PIN unlock, 5-minute helper mode), PinAttemptStore, AppLanguage
    ui/           theme (Calm tokens, icons), Components, Format, home, history, browse, drives, folders, freeup,
                  settings, setup, preview (Compose previews)
  src/test/       JVM unit tests (fakes for the DAO, key box and drive)
  src/androidTest/  on-device tests: DatabaseSchemaTest (Room migrations), AccessibilityTest (`make android-test`)
scripts/          age-interop.sh, android-test.sh (run by make)
```

Drive format rules (never break them; later phases rely on them):
- The app never deletes or overwrites a file on the drive. `DriveFs` has no delete; a changed file is copied as
  `name (yyyy-MM-dd).ext`, a clash as `name (2).ext`.
- Files are written as `name.part`, synced to the drive, and renamed when complete; the index line is appended after the rename.
- `index` is append-only, versioned TSV; the last line for a phone path wins. Its checksum column holds
  `sha256:<hex>`, `damaged` (a check found the copy broken: the next backup copies the file again) or nothing
  (copies made before checksums). Only append a checksum line for the latest entry of a phone path.
- Contacts and calendar are saved as `Contacts/contacts (yyyy-MM-dd).vcf` and `Calendar/calendar (yyyy-MM-dd).ics`
  under the phone folder, indexed under the reserved phone paths `/export/contacts` and `/export/calendar` (never a
  real file); a new file only when the checksum changed. The ICS output must stay deterministic (no "now").
- The picked folder is the `PhoneBackup` folder (Android 11+ cannot pick a drive's top level); if the top level was
  picked (Android 10 and older), `PhoneBackup/` is created inside it. `.phone-backup-id` sits next to the phone folders.
- Encrypted backups (opt-in) go to `<phone> (encrypted)/` with the same layout, each copy as `name.ext.age` (age v1,
  X25519 recipient, `core/crypto`); the index stays plain TSV and keeps the phone file's checksum. Password-locked key
  files are `Backup key/key (yyyy-MM-dd) <fingerprint>.age`, never replaced; `How to open encrypted backups.txt` sits
  next to the phone folders. Keep files openable with the real `age` tool (`AgeInteropTest`, run both ways by `make age-interop`).
- Photos from `DCIM`/`Pictures` go to `Photos/<yyyy>/<MM>/` while `Settings.sortPhotosByDate` is on (default); off, they keep
  their phone path. Files already copied never move when it changes.
- With drive rotation both drives carry their own marker and full backup; runs record their drive in `backup_run.driveId`.

Keep domain logic in `core` and out of the UI. All randomness and time go through injected
dependencies so tests are deterministic.

## Conventions
- **Database:** Room is set up in the build (`app/schemas/` holds the exported schema). Any schema change needs a
  version bump and a real `Migration` (checked on a device by `make android-test`); never use destructive migration. Commit the exported schema.
- **Dependency injection:** Hilt. `App` is `@HiltAndroidApp` and `MainActivity` is `@AndroidEntryPoint`; add
  `@HiltViewModel` view models and `@Module`s as the app grows.
- **App standards:** Settings inputs, language selector, theme selector and the version/About modal follow
  `docs/APP_STANDARDS.md`.
- **UI text** lives in string resources. The app name comes from `R.string.app_name`, never hard-coded.
- **Accessibility:** touch targets at least 48dp, `contentDescription` on icon-only controls, and never colour as
  the only cue.

## Gotchas

- The `android-dev` image is shared with the other Android projects and its WORKDIR depends on which project built
  it last; `docker-compose.yml` sets `working_dir: /workspace`, so never rely on the image's WORKDIR.
- Core runs on Android 8+: avoid JDK APIs newer than the Android API level (e.g. `InputStream.readNBytes`,
  ranged `Arrays.equals` need API 33). Lint does not check the `core` module for this.
- Test on the emulator with `make emulator-usb` (a FAT32 "Virtual SD card" that behaves like a USB drive).

- AGP 9 has built-in Kotlin: do not apply `org.jetbrains.kotlin.android`. `compileSdk` and `targetSdk` are 37;
  `minSdk` is 26.
- The launcher icon folder must stay `mipmap-anydpi-v26`. Lint suggests `mipmap-anydpi`, but that breaks the build.
- Paint the background behind the system bars (the root `Surface` fills the window; only content is inset),
  otherwise the light theme shows dark bars.
- The debug and release builds use different signatures: uninstall one before installing the other.
- A released keystore cannot be regenerated. Never delete or overwrite `release.jks`.

## App parameters

`APP_NAME`, `APP_ID`, `APP_URL`, `APP_VERSION_NAME`, `APP_VERSION_CODE` come from, in order: a `-P` Gradle property,
an environment variable, the tracked `app.properties` (holds `APP_NAME`, `APP_ID`, `APP_URL` only; the versions are
set by the release workflow), then the default in `app/build.gradle.kts`. Signing uses `SIGNING_KEYSTORE`,
`SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD` or `keystore.properties`.
