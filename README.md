# NotTik

NotTik is an Android-only notification history app built for privacy-first, fully local use. It saves notification text, revisions, app icons, and supported notification media into local device storage so users can review what Android exposed to the notification listener.

> NotTik has no `INTERNET` permission, no backend, no telemetry, and no analytics SDK.

## Highlights

- Fully offline Android app.
- Persian-first RTL interface with English support.
- Native Kotlin `NotificationListenerService` for capture.
- Native Room database as the source of truth.
- Typed Flutter ↔ Kotlin bridge generated with Pigeon.
- Flutter UI with Riverpod, go_router, Material 3, and Liquid Glass-inspired depth.
- Local JSON/CSV export and logical ZIP archive with referenced images, retention cleanup, and user-initiated log sharing.

## Honest limits

NotTik only stores notifications that Android exposes while Notification Access is enabled.

It cannot:

- recover notifications from before installation or before permission was granted;
- recover deleted messages that were never captured;
- bypass Android OTP redaction or secure lock-screen redactions;
- download full chat history or remote media from other apps.

## Privacy model

NotTik removes the INTERNET permission in the merged manifest. This prevents direct app network access; user-selected export/share destinations can still transfer data.

- No `android.permission.INTERNET`.
- No remote server.
- No crash analytics.
- No third-party telemetry.
- Notification data is stored in local SQLite/Room and app-internal files.

See also: [`docs/privacy.md`](docs/privacy.md).

## Platform support

- Android only.
- Minimum SDK: 26.
- Requires Notification Access permission.

## Architecture

```text
Android NotificationListenerService
        ↓
Native Kotlin capture pipeline
        ↓
Room database + internal files
        ↓
Pigeon typed bridge
        ↓
Flutter UI: Riverpod + go_router + gen_l10n
```

Important project rules:

- Native Room DB is the source of truth.
- Flutter does not own persistent notification data.
- Pigeon is used instead of raw MethodChannel.
- The app must remain local-only.

## Repository layout

```text
android/                         Native Android, Room, service, signing config
lib/app/                         Flutter app code
lib/app/bridge/                  Generated Pigeon Dart bridge
lib/app/data/providers/          Riverpod providers
lib/app/routing/                 go_router setup
lib/app/ui/screens/              App screens
lib/app/ui/theme/                NotTik visual system
lib/l10n/                        ARB files and generated localizations
pigeons/messages.dart            Pigeon schema source
docs/                            Architecture, privacy, release notes
openspec/                        Feature/change specifications
```

## Development setup

Prerequisites:

- Flutter SDK.
- Android SDK and emulator/device.
- JDK 17.
- Android Notification Access for runtime testing.

Recommended commands:

```bash
flutter pub get
dart run build_runner build -d
flutter gen-l10n
```

## Run locally

```bash
flutter run -d emulator-5554
```

If `flutter install` looks for a release APK after a debug build, install the debug APK directly:

```bash
flutter build apk --debug
adb install -r build/app/outputs/flutter-apk/app-debug.apk
adb shell am start -n com.nottik.app/.MainActivity
```

## Quality gates

Run before merging or releasing:

```bash
dart format --set-exit-if-changed .
flutter analyze
flutter test
cd android && ./gradlew :app:lintDebug :app:testDebugUnitTest :app:assembleDebug
```

Privacy gate:

```bash
apkanalyzer manifest permissions build/app/outputs/flutter-apk/app-debug.apk
```

Expected: no INTERNET permission in the listed permissions. The source manifest intentionally contains a tools:node=remove directive.

## Release build

Release builds require a local upload keystore. The release build must never fall back to debug signing.

1. Copy the template:

   ```bash
   cp android/key.properties.example android/key.properties
   ```

2. Create or place your upload keystore at:

   ```text
   android/app/upload-keystore.jks
   ```

3. Fill `android/key.properties`.

4. Build the Play artifact:

   ```bash
   cd android && ./gradlew :app:bundleRelease
   ```

Output:

```text
build/app/outputs/bundle/release/app-release.aab
```

Full checklist: [`docs/release.md`](docs/release.md).

## Links

- Website: <https://nottik.app>
- GitHub: <https://github.com/isina-nej/NotTik>

## License

No open-source license has been selected by the owner. Public source visibility does not grant a general redistribution license.

## Reliability update (v1.1 development branch)
- Notification events are processed sequentially with transactional record/revision writes; a reused key after removal creates a new history record.
- Retention honors the stored setting. Until a user explicitly chooses a finite period, automatic record deletion is disabled.
- ZIP archives contain a versioned logical JSON snapshot and referenced image files. JSON/ZIP exports are unencrypted; choose a trusted destination. Logical ZIP restore merges historical records without deleting current data; legacy raw database ZIP archives are not supported. The importer enforces size, entry and media bounds; device testing remains required. CSV exports one row per revision with spreadsheet formula protection.
- Android backup/transfer exclusions and secure-window protection are configured. Optional app lock uses Android device credentials and strong biometrics on API 30+. SQLCipher-backed Room and Android Keystore AES-GCM media encryption are implemented in the development branch; production migration still requires device validation.
- Android device and stress tests are required before release. A bounded capture queue can drop events under sustained overload or while a large export snapshot is being created.

### Local privacy tools
Room FTS4 prefix search, live updates, local weekly statistics, storage usage, explicit history deletion, an extractive TF-IDF digest and a small bilingual Naive Bayes classifier (not a generative LLM). The local tools screen is available from Settings. Device testing is required for app-lock lifecycle and migrations.

### Storage migration and release
The development build verifies the encrypted database against the old history before removing the old database. Test on a backed-up device before production upgrade. SQLCipher keys are device-bound; use independent backups for portability. CI runs Flutter tests, Android lint/JVM tests, APK permission verification and instrumentation on Android API 26/35. Signed releases require the owner's upload key and must not be tagged before validation.

### Portable encrypted backup
Settings offers password-protected `.ntbk` backup and merge restore (AES-256-GCM, PBKDF2-SHA256 with 600,000 iterations, 32 MiB compressed limit). Keep the password safely; it is not recoverable. Plain JSON/CSV/ZIP remain available with an explicit warning. Device test gates still apply.

Temporary export files are encrypted with an ephemeral in-memory key, then authenticated and streamed to the user-selected destination. No passwords, notification content or exception details should be written to new application logs. The Vazirmatn font license is included in `assets/fonts/Vazirmatn/OFL.txt`.
