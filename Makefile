# Shortcuts for building and checking the app.
# Locally every command runs inside Docker. On CI (no Docker wrapper) use: make <target> RUN=
# App parameters (APP_NAME, APP_ID, APP_URL, APP_VERSION_NAME, APP_VERSION_CODE) are read from the
# environment, so:  APP_URL=https://example.com make dev

RUN    ?= docker compose run --rm dev
# The container writes build outputs as the host user. Bash does not export UID and never sets GID, so pass them here
# (an environment variable from make, not a shell assignment: UID is read-only in bash).
export UID := $(shell id -u)
export GID := $(shell id -g)
GRADLE  = $(RUN) ./gradlew
ADB     = $(RUN) adb

# The debug APK is copied to $(DIST)/<app-name>-<version>-<YYYYMMDDHHmm>.apk (name from APP_NAME, then app.properties).
ifndef STAMP
STAMP := $(shell date +%Y%m%d%H%M)
endif
DIST        ?= dist
# Dev builds: versionName is <version>-<stamp> (stamp: YYYYMMDDHHmm). The version is APP_VERSION_NAME (environment,
# then app.properties, then the latest CHANGELOG.md release).
# versionCode is the yyMMddHH part of the stamp, because the full stamp does not fit Android's 32-bit versionCode.
# Release builds are not affected.
H           := \#
DEV_BASE     = $(or $(APP_VERSION_NAME),$(call prop,APP_VERSION_NAME),$(shell sed -n 's/^$(H)$(H) \[\([0-9][^]]*\)\].*/\1/p' CHANGELOG.md | head -n1),0.1.0)
DEV_NAME     = $(DEV_BASE)-$(STAMP)
DEV_CODE     = $(shell printf '%s' '$(STAMP)' | cut -c3-10)
DEV_VERSION  = -PAPP_VERSION_CODE=$(DEV_CODE) -PAPP_VERSION_NAME="$(DEV_NAME)"
prop  = $(shell sed -n 's/^$(1)=//p' app.properties)
slug  = $(shell printf '%s' '$(1)' | sed 's/[^A-Za-z0-9]\+/-/g; s/^-//; s/-$$//' | tr 'A-Z' 'a-z')
app_name = $(or $(APP_NAME),$(call prop,APP_NAME),app)
apk = $(DIST)/$(call slug,$(app_name))-$(DEV_NAME).apk
copy_apk = mkdir -p $(DIST) && cp app/build/outputs/apk/debug/app-debug.apk "$(apk)" && echo "-> $(apk)"

.DEFAULT_GOAL := help
.PHONY: help app-slug image image-rebuild check test release-check android-test age-interop lint debug dev install release adb-devices emulator-usb clean shell

help: ## List the available targets
	@grep -E '^[a-zA-Z_-]+:.*## ' $(MAKEFILE_LIST) | awk -F':.*## ' '{printf "  %-14s %s\n", $$1, $$2}'

app-slug: ## Print the file-name prefix of built apps (from APP_NAME); the release workflow uses it too
	@echo $(call slug,$(app_name))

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

dev: ## Build the debug APK into dist/ as <app>-<version>-<YYYYMMDDHHmm>.apk
	$(GRADLE) $(DEV_VERSION) assembleDebug
	$(call copy_apk)

debug: dev ## Alias of dev

install: ## Build and install the debug APK on a device/emulator
	$(GRADLE) $(DEV_VERSION) assembleDebug installDebug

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

clean: ## Remove build outputs (and the APKs in dist/)
	$(GRADLE) clean
	rm -f $(DIST)/*.apk

shell: ## Open a shell in the dev container
	$(RUN) bash
