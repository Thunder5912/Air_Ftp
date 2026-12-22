# F-Droid Deployment Guide for AirFTP

This repository is configured for **F-Droid** submission under **`com.thunder5912.airftp.vlnxkp`** (`Thunder5912`).

## Included F-Droid Files

| Path | Purpose |
| --- | --- |
| `LICENSE` | Apache License 2.0 (OSI-approved FOSS license, Copyright 2026 Thunder5912) |
| `fdroid/com.thunder5912.airftp.vlnxkp.yml` | Clean `fdroiddata` recipe (LF endings, no duplicated Fastlane fields) |
| `fastlane/metadata/android/en-US/title.txt` | Store title (`AirFTP`) |
| `fastlane/metadata/android/en-US/short_description.txt` | Short summary (74 chars, ≤ 80 chars) |
| `fastlane/metadata/android/en-US/full_description.txt` | Full F-Droid store description |
| `fastlane/metadata/android/en-US/changelogs/1.txt` | Release notes for `versionCode = 1` (`1.0.0`) |
| `fastlane/metadata/android/en-US/images/icon.png` | 512×512 PNG store icon |
| `fastlane/metadata/android/en-US/images/featureGraphic.png` | 1024×500 PNG feature banner |
| `fastlane/metadata/android/en-US/images/phoneScreenshots/` | Add 2–4 PNG phone screenshots (`1.png`, `2.png`, ...) |

## FOSS Compliance Changes Applied

- Refactored `namespace` and source packages to `com.thunder5912.airftp` and set `applicationId = "com.thunder5912.airftp.vlnxkp"`, `versionCode = 1`, `versionName = "1.0.0"`.
- Removed `google-services`, `secrets`, and `ksp` plugins from root and app Gradle files.
- Stripped all unused Firebase / Play Services / proprietary entries from `gradle/libs.versions.toml` and `app/build.gradle.kts`.
- Disabled `dependenciesInfo` for both APK and App Bundle (`includeInApk = false`, `includeInBundle = false`).
- Made `release` signing conditional so `./gradlew clean assembleRelease` builds an unsigned APK when no `.jks` keystore file is present.

## Steps Before Submitting to `gitlab.com/fdroid/fdroiddata`

### 1. Remove AI Studio Export Artifacts on GitHub (if present)
- Delete `debug.keystore.base64` and `.env.example` from your GitHub repo if you don't need them (never commit `.env`, `.keystore`, `.jks`, `.apk`, or `.aab`).
- Add 2–4 PNG screenshots to `fastlane/metadata/android/en-US/images/phoneScreenshots/`.

### 2. Tag Release `v1.0.0` & Grab Its 40-Character Commit SHA
```bash
git tag -a v1.0.0 -m "AirFTP 1.0.0"
git push origin v1.0.0
git rev-list -n 1 v1.0.0
```
Replace `commit: 0000000000000000000000000000000000000000` in `fdroid/com.thunder5912.airftp.vlnxkp.yml` with the exact 40-character SHA printed above.

### 3. Test Locally with `fdroidserver` (Optional)
```bash
pip install fdroidserver
cp fdroid/com.thunder5912.airftp.vlnxkp.yml /path/to/fdroiddata/metadata/
cd /path/to/fdroiddata
fdroid lint com.thunder5912.airftp.vlnxkp
fdroid build -v -l com.thunder5912.airftp.vlnxkp
```

### 4. Open Merge Request on `fdroiddata`
Fork `https://gitlab.com/fdroid/fdroiddata`, place `metadata/com.thunder5912.airftp.vlnxkp.yml`, and open a Merge Request using the **New App** template. Mention in the MR description that `MANAGE_EXTERNAL_STORAGE` is required for the core purpose of serving user-selected device folders over local Wi-Fi/Hotspot FTP (Android 11+).
