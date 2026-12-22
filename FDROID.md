# F-Droid Deployment Guide for AirFTP

This repository includes the files required to prepare and submit **AirFTP** (`com.aistudio.airftp.vlnxkp`) to **F-Droid**.

## Included F-Droid Files

| Path | Purpose |
| --- | --- |
| `LICENSE` | Apache License 2.0 (OSI-approved FOSS license) |
| `fdroid/com.aistudio.airftp.vlnxkp.yml` | Build recipe to submit to `gitlab.com/fdroid/fdroiddata` |
| `fastlane/metadata/android/en-US/title.txt` | Store title (`AirFTP`) |
| `fastlane/metadata/android/en-US/short_description.txt` | Short summary (≤ 80 characters) |
| `fastlane/metadata/android/en-US/full_description.txt` | Full F-Droid store description |
| `fastlane/metadata/android/en-US/changelogs/1.txt` | Release notes for `versionCode = 1` (`1.0`) |
| `fastlane/metadata/android/en-US/images/icon.png` | 512×512 PNG store icon |
| `fastlane/metadata/android/en-US/images/featureGraphic.png` | 1024×500 PNG feature banner |
| `fastlane/metadata/android/en-US/images/phoneScreenshots/` | Drop 2–4 phone screenshots here (`1.png`, `2.png`, ...) |

## What Was Cleaned for FOSS Compliance

- Disabled Gradle `dependenciesInfo` for both APK and App Bundle (`includeInApk = false`, `includeInBundle = false`) in `app/build.gradle.kts`.
- Commented out unused `firebase-bom` (no Firebase, Google Play Services, ads, or trackers are compiled into the app).
- Added a `prebuild` block in `fdroid/com.aistudio.airftp.vlnxkp.yml` that strips the unused `google-services`, `secrets`, and `ksp` plugins plus local `signingConfigs` during F-Droid's isolated build—keeping this repo's local and AI Studio builds intact.

## Steps to Publish on F-Droid

### 1. Add Screenshots (Recommended)
Take 2–4 PNG screenshots of the **Broadcast**, **Settings**, and **Activity** tabs on your phone and save them into:

```text
fastlane/metadata/android/en-US/images/phoneScreenshots/
```

(e.g. `1.png`, `2.png`, `3.png`).

### 2. Verify Metadata & Tag the Release
Push all files to `main` on GitHub (`https://github.com/Thunder5912/Air_Ftp`), then create a git tag matching `CurrentVersion` (`v1.0`):

```bash
git tag -a v1.0 -m "AirFTP 1.0"
git push origin v1.0
```

### 3. Test Locally with `fdroidserver` (Optional)

```bash
# Install fdroidserver in Python venv
pip install fdroidserver

# Copy recipe into your fork of fdroiddata
cp fdroid/com.aistudio.airftp.vlnxkp.yml /path/to/fdroiddata/metadata/

# Lint, inspect for proprietary libs, and test-build
cd /path/to/fdroiddata
fdroid lint com.aistudio.airftp.vlnxkp
fdroid build -v -l com.aistudio.airftp.vlnxkp
```

### 4. Submit to F-Droid
1. Fork [`https://gitlab.com/fdroid/fdroiddata`](https://gitlab.com/fdroid/fdroiddata).
2. Add `fdroid/com.aistudio.airftp.vlnxkp.yml` to `metadata/com.aistudio.airftp.vlnxkp.yml`.
3. Open a Merge Request using the **New App** template.
   - Note for reviewers regarding `MANAGE_EXTERNAL_STORAGE`: serving user-chosen internal storage folders over local Wi-Fi/Hotspot FTP is the app's core functionality (falls back to `READ_EXTERNAL_STORAGE` on Android 10 and below).

### 5. Releasing Future Versions
For each update (e.g., `1.1`, `versionCode = 2`):
1. Bump `versionCode` and `versionName` in `app/build.gradle.kts`.
2. Add `fastlane/metadata/android/en-US/changelogs/2.txt`.
3. Tag and push `v1.1` — F-Droid's `AutoUpdateMode: Version v%v` + `UpdateCheckMode: Tags` detects it automatically.
