# wikwok

**The app is called wikwok. The repository is called wiko.** They are the same thing: wikwok is
the product name, `wiko` is only the repository slug.

wikwok makes WhatsApp stickers with sound, entirely on your phone. Pick a video, or an image and a
sound, cut it to ten seconds in the app's own editor, and export a sticker pack that plays audio
when someone taps it in a chat.

## What it does

- A real editor, not a trim slider: filmstrip timeline, draggable playhead, waveform under it,
  trim handles, frame-by-frame stepping, crop and pan inside the 512 x 512 square, rotate and flip,
  undo and redo.
- Sound: keep the original track, mute it, import a file, or record a voice note. Loudness
  normalised, trimmed to ten seconds, exported as Ogg Opus (`.opus`) with a fallback to AAC in
  `.m4a` on devices without an Opus encoder.
- Animated WebP at 512 x 512 with a budget optimiser that keeps the file inside WhatsApp's 500 KB
  ceiling and tells you the trade-off instead of quietly wrecking the picture.
- Packs of 3 to 30 stickers, exported to WhatsApp through its own sticker ContentProvider.
- Arabic and English, full RTL, light and dark themes.

## What it deliberately does not do

- **No network.** The manifest does not merely omit the internet permission, it removes
  `INTERNET`, `ACCESS_NETWORK_STATE` and `ACCESS_WIFI_STATE` with `tools:node="remove"`, and a unit
  test fails if any of them comes back. The app works in airplane mode because it never leaves the
  device.
- No account, no sign-in, no sync, no ads, no analytics, no crash reporter, no identifiers.
- No sending a sticker straight into a chat from inside the app. WhatsApp has no public API for
  that, and anything claiming to do it uses an unofficial client.

## Building it

Requirements: JDK 17 and an Android SDK with platform 37. The Android Gradle plugin is 9.1.1 on
Gradle 9.3.1.

```
./gradlew :app:assembleDebug
```

The debug build is signed with `debug.keystore` at the repository root, which is gitignored, so a
fresh checkout needs one. CI generates a throwaway one; locally:

```
keytool -genkeypair -v -keystore debug.keystore -storepass android -keypass android \
  -alias androiddebugkey -keyalg RSA -keysize 2048 -validity 10000 \
  -dname "CN=Android Debug,O=Android,C=US"
```

## Tests

```
./gradlew :app:testDebugUnitTest
```

Tests are the release gate: `.github/workflows/tests.yml` runs them on every push and pull request
and fails the build when one fails. It also builds a debug APK and launches it on an emulator, so a
build that compiles but dies on the first screen fails too.

## Releasing

1. Run the **Bump version** workflow (Actions -> Bump version -> Run workflow) and pick patch,
   minor or major. It raises `versionCode` by one, sets `versionName`, and commits both.
2. Push a tag matching that version, e.g. `git tag v1.0 && git push origin v1.0`.

`.github/workflows/release.yml` then runs the tests, refuses a tag whose version is not the
`versionName` in `app/build.gradle.kts`, decodes the keystore into the runner's temp directory,
builds and signs the release APK, and publishes it as a GitHub release. The keystore never touches
the checkout and is deleted at the end of the run.

Three repository secrets are needed, the same three loaders-media-collector uses:

| Secret | What it is |
| --- | --- |
| `KEYSTORE_BASE64` | the keystore file, base64 encoded (`base64 -w0 upload-key.jks`) |
| `STORE_PASSWORD` | the keystore password |
| `KEY_PASSWORD` | the key password |

The key alias is not a secret: `app/build.gradle.kts` hardcodes it as `upload`, and the workflow
renames whatever alias the keystore holds to `upload` before building.

## Where things are

- `app/src/main/java/com/ziadev/wikwok/media/` - the encoding pipeline: animated WebP muxer, Ogg
  Opus muxer, edit-list-free MP4 muxer, audio DSP, frame processing.
- `app/src/main/java/com/ziadev/wikwok/validation/` - WhatsApp's limits, and the validator that
  checks every file at the binary level before export.
- `app/src/main/java/com/ziadev/wikwok/whatsapp/` - the sticker ContentProvider WhatsApp reads.
- `docs/MEDIA_PIPELINE.md` - why there is no FFmpeg here, and what replaces it.

## Licence

No licence has been chosen for this repository yet. Until one is added, the code is not licensed
for reuse.
