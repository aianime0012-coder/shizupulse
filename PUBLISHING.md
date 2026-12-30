# Publishing ShizuPulse to GitHub Releases & F-Droid

## 1. GitHub Releases (with Signed APK)

Generate your upload/release signing keystore once (keep `shizupulse-release.jks` private — never commit it to Git):

```powershell
keytool -genkeypair -v -keystore shizupulse-release.jks -alias shizupulse -keyalg RSA -keysize 2048 -validity 10000
```

To build a signed release APK locally:

```powershell
$env:SHIZUPULSE_KEYSTORE_PATH = "C:\path\to\shizupulse-release.jks"
$env:SHIZUPULSE_KEYSTORE_PASSWORD = "<store-password>"
$env:SHIZUPULSE_KEY_ALIAS = "shizupulse"
$env:SHIZUPULSE_KEY_PASSWORD = "<key-password>"
.\gradlew.bat assembleRelease --no-daemon
```

For automated signed releases via GitHub Actions (`.github/workflows/android-release.yml`), add these repository secrets in GitHub (**Settings → Secrets and variables → Actions**):
- `KEYSTORE_BASE64` (base64-encoded `shizupulse-release.jks`)
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Then tag a release:
```bash
git tag v1.0.0
git push origin v1.0.0
```

## 2. Submitting to F-Droid

ShizuPulse already includes F-Droid-ready configuration:
- **GPL-3.0** license in `LICENSE`
- `dependenciesInfo { includeInApk = false; includeInBundle = false }` in `app/build.gradle.kts`
- Fastlane store metadata in `fastlane/metadata/android/en-US/` and `fastlane/metadata/android/pt-BR/`
- No proprietary SDKs or closed-source blobs

Once your GitHub repository is public and tagged (`v1.1.0`), fork [`fdroid/fdroiddata`](https://gitlab.com/fdroid/fdroiddata) on GitLab and add `metadata/com.shizu.power.yml`:

```yaml
Categories:
  - System
License: GPL-3.0-only
SourceCode: https://github.com/aianime0012-coder/shizupulse
IssueTracker: https://github.com/aianime0012-coder/shizupulse/issues

AutoName: ShizuPulse

RepoType: git
Repo: https://github.com/aianime0012-coder/shizupulse.git

Builds:
  - versionName: 1.1.0
    versionCode: 2
    commit: v1.1.0
    subdir: app
    gradle:
      - yes

AutoUpdateMode: Version
UpdateCheckMode: Tags
CurrentVersion: 1.1.0
CurrentVersionCode: 2
```

Open a Merge Request on `fdroid/fdroiddata` to submit it to the official F-Droid catalog.
