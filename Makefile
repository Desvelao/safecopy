# Shortcuts for building and checking the app.
# Locally every command runs inside Docker. On CI (no Docker wrapper) use: make <target> RUN=
# App parameters (APP_NAME, APP_ID, APP_URL, APP_VERSION_NAME, APP_VERSION_CODE) are read from the
# environment, so:  APP_URL=https://example.com make debug

RUN    ?= docker compose run --rm dev
# The container writes build outputs as the host user. Bash does not export UID and never sets GID, so pass them here
# (an environment variable from make, not a shell assignment: UID is read-only in bash).
export UID := $(shell id -u)
export GID := $(shell id -g)
GRADLE  = $(RUN) ./gradlew
ADB     = $(RUN) adb
STAMP  := $(shell date +%Y%m%d%H%M)
SLUG    = $(shell sed -n 's/^APP_NAME=//p' app.properties | tr 'A-Z ' 'a-z-')

.DEFAULT_GOAL := help
.PHONY: help slug image image-rebuild check test release-check android-test age-interop lint debug dev install release adb-devices emulator-usb clean shell

help: ## List the available targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-14s %s\n", $$1, $$2}'

slug: ## Print the file-name form of APP_NAME (dist/ and release asset names)
	@echo $(SLUG)

# The android-dev image is shared with the other Android projects; it only needs building if it is missing.
image: ## Build the shared Docker dev image, only if android-dev is missing
	docker image inspect android-dev >/dev/null 2>&1 || docker compose build

image-rebuild: ## Rebuild the shared Docker dev image after Dockerfile changes (replaces it for every project)
	docker compose build

check: ## Standard check: unit tests and lint (also compiles the on-device tests)
	$(GRADLE) :core:test testDebugUnitTest lint assembleDebugAndroidTest

test: ## Unit tests only
	$(GRADLE) :core:test testDebugUnitTest

release-check: ## The release build's code and resource shrinking (R8), without signing (CI runs it)
	$(GRADLE) :app:minifyReleaseWithR8 :app:optimizeReleaseResources

android-test: ## On-device tests (database migrations, accessibility); needs a device or emulator. Keeps the app and its data
	$(RUN) ./scripts/android-test.sh

age-interop: ## Check encrypted files against the real age tool, both ways
	$(RUN) ./scripts/age-interop.sh

lint: ## Android lint only
	$(GRADLE) lint

debug: ## Build the debug APK
	$(GRADLE) assembleDebug

dev: debug ## Build the debug APK and copy it to dist/<app>-debug-<YYYYMMDDHHmm>.apk
	mkdir -p dist
	cp app/build/outputs/apk/debug/app-debug.apk dist/$(SLUG)-debug-$(STAMP).apk
	@echo "-> dist/$(SLUG)-debug-$(STAMP).apk"

install: ## Build and install the debug APK on a device/emulator
	$(GRADLE) assembleDebug installDebug

release: ## Build the signed release APK and AAB (needs signing, see README)
	$(GRADLE) assembleRelease bundleRelease

adb-devices: ## List devices seen by adb inside the container
	$(ADB) devices

# The emulator gets a virtual removable disk, partitioned as a public FAT32 volume: the system picker shows it as
# "Virtual SD card", and mounting it sends the same broadcast as plugging in a USB drive.
emulator-usb: ## Give the running emulator a removable FAT32 "USB drive" for testing backups
	$(ADB) shell sm set-virtual-disk true
	sleep 3
	@# Partitioning erases the disk, so it only happens while there is no public volume yet.
	$(ADB) shell 'sm list-volumes public | grep -q mounted || sm partition $$(sm list-disks | head -n1) public'
	$(ADB) shell sm list-volumes public

clean: ## Remove build outputs
	$(GRADLE) clean

shell: ## Open a shell in the dev container
	$(RUN) bash
