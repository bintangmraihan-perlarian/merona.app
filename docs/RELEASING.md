# Releasing

## Local signed build

The release signing config reads `~/.merona/keystore.properties` (outside the repo):

```properties
storeFile=/home/you/.merona/merona-release.jks
storePassword=...
keyAlias=merona
keyPassword=...
```

Build and copy the artifact:

```sh
export JAVA_HOME=/path/to/jdk-21
export ANDROID_HOME=/path/to/android-sdk

./gradlew :app:assembleRelease
cp app/build/outputs/apk/release/app-release.apk dist/merona-0.8.37.apk
```

Verify what is inside:

```sh
apksigner verify --print-certs dist/merona-0.8.37.apk
aapt dump badging dist/merona-0.8.37.apk | grep -E '^package:|application-label:'
```

## Version bump

Update both values in `app/build.gradle.kts`:

```kotlin
versionCode = 59
versionName = "0.9.0"
```

Then add an entry to `CHANGELOG.md` and rename the APK to match.

## GitHub release

```sh
git tag -a v0.8.37 -m "Merona 0.8.37"
git push origin v0.8.37
gh release create v0.8.37 dist/merona-0.8.37.apk --generate-notes
```

Keep `dist/` out of git; it is ignored and holds local build artifacts only.

## CI

`.github/workflows/ci.yml` runs the Rust tests and builds a debug APK on every push and pull
request. It does not sign releases.

If you later want CI-signed releases, add these repository secrets and a tag-triggered workflow:

- `KEYSTORE_BASE64` — base64 of `merona-release.jks`
- `KEYSTORE_PASSWORD`
- `KEY_ALIAS`
- `KEY_PASSWORD`

Never commit the keystore or the properties file.
