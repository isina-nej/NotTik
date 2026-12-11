# Reliability acceptance checklist

Before merging:
- CI: Dart format, analyze, widget tests; Android lint, JVM unit tests, debug APK build and merged permission check.
- Android 8, 12, 15+ devices: grant/revoke access, reconnect, post/update/remove/repost a test notification; verify order and record/revision counts.
- Rapid bursts, process termination and high-volume capture: verify errors are surfaced and document missed events.
- Set retention to 7, 30, 90 days and forever; verify only expected records are removed. Check upgrade from DB v2/v3 and data preservation.
- Create two images with identical dimensions and sampled pixels but different content; verify distinct hashes. Retain two records referencing the same image; delete one and verify the other remains readable.
- Test oversized images, denied URI access, empty extras, and storage exhaustion.
- Export >5,000 synthetic records, verify JSON parse/count and ZIP referenced media; cancel SAF and retry, test cloud-provider warning.
- Verify backup exclusions, release merged manifest, screenshot behavior and Android 15 sensitive notification redaction.
- Verify English/Persian layout and search, category pagination, navigation and accessibility.

Not yet verified on physical hardware. CSV and logical ZIP merge are implemented but require round-trip device testing (duplicate import, malformed ZIP, oversized archive, path traversal, and existing data preservation). Biometric lock, encryption, FTS and analytics remain separate milestones.
