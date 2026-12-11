# NotTik privacy and safety

- Notification access requires explicit Android user permission. NotTik records only what the OS exposes; it cannot bypass redactions or recover uncaptured data.
- Records and supported images are stored in the application's private storage. No backend or analytics service is included.
- The manifest explicitly removes INTERNET and disables Android automatic backup. Cloud and device-transfer exclusions are configured; final APK verification and OEM-specific testing remain required.
- The activity uses FLAG_SECURE to reduce screenshots and recent-app previews. This is not an app lock or a guarantee against physical access.
- The development build encrypts the Room database with SQLCipher and media with AES-256-GCM. Database key material is wrapped by Android Keystore; media keys remain in Keystore. Background capture requires keys available without app-level biometric authentication after device unlock. Lost device keys mean encrypted data cannot be recovered without an independent backup.
- JSON, CSV and ZIP exports are unencrypted and may contain private content. A user-selected document provider or share destination can transmit data. Use a trusted local destination.
- Select a retention policy in Settings; missing or unknown policy never deletes notification records automatically.
- Logical ZIP import is a local, non-destructive merge of trusted archives. It does not import app permission/retention settings or legacy raw database backups. Optional app lock uses Android device security; it does not encrypt data or replace the device lock. The native lock is a UI access control; it does not prevent an already compromised device or app process from reading data. Local digest ranks original excerpts without any cloud or generative model.

Existing plaintext history is copied into a separate encrypted database and verified before old database removal. Media replacements use AtomicFile. Filesystem-level secure erasure cannot be guaranteed; previously exported copies and historical backups remain outside app control. Device migration and lock lifecycle tests are release gates.

Password-protected NTBK1 backups use AES-256-GCM and PBKDF2-HMAC-SHA256 (600,000 iterations), with fresh random salt and nonce. The compressed archive is limited to 32 MiB; lost passwords cannot be recovered. Restore validates the authentication tag before any database changes and encrypts temporary extraction files with an ephemeral key. Ordinary JSON/CSV/ZIP remain deliberately unencrypted user exports.

Plain exports are intentionally readable at the chosen destination, but internal temporary snapshots use authenticated ephemeral encryption. Older application logs or exported copies from previous builds may contain data; deleting these is a separate user action. No guarantee of physical secure erase is made.
