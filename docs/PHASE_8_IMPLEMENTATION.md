# Phase 8 — Vault Encryption & Security

## Implemented

- Added `VaultEncryption`, using AES-256-GCM (`AES/GCM/NoPadding`) with a fresh 96-bit IV per file and a 128-bit authentication tag.
- The AES key is generated and held by Android Keystore under alias `calculator_vault_file_key_v1`; the key is not stored in app preferences or source code and is not exportable through the app.
- At initial Phase 8 implementation, photo, video, and document imports were encrypted while streaming into app-private vault directories. Plaintext copies are not written to those vault directories during new imports.
- Existing Phase 4–7 plaintext vault files are migrated when their library is opened. Migration uses a temporary encrypted file and a plaintext backup/rename sequence; interrupted migration files are reconciled on the next scan.
- At initial Phase 8 implementation, vault listings and deletion operations accepted only files with the encrypted file header.
- Photo thumbnails are decoded from a temporary decrypted cache file which is deleted after decoding.
- Video playback decrypts to an app-private temporary cache file; the temporary file is deleted when playback is closed or the vault screen is disposed.
- The PIN remains stored as a salted PBKDF2-HMAC-SHA256 hash, never as plaintext. The existing lockout behavior remains.
- App backup remains disabled in the manifest.

## File format

Each encrypted file contains a 4-byte version marker (`CVG1`), a random 12-byte GCM IV, and authenticated ciphertext with a 16-byte GCM tag. GCM authentication detects modified or corrupted ciphertext; failed decryption does not return a successful plaintext file.

## Important limitations

- Android Keystore keys are device/app-install bound. Uninstalling or clearing app data can make encrypted files unrecoverable; this app does not yet provide encrypted export/backup or a user-controlled recovery key.
- Video playback requires a temporary decrypted copy in the app-private cache while playing. The app deletes it on close/disposal, but abrupt process termination can leave a cache file until Android clears app cache.
- Existing file migration happens when the corresponding vault is opened. Users should keep the app installed and avoid clearing app data during migration.
- This phase does not claim to lock arbitrary third-party apps. Android restricts that capability for ordinary apps.
- Android Keystore encryption must still be exercised on a physical Android device. CI compilation and JVM tests cannot prove hardware/device-specific Keystore behavior.


## Storage mode update — 2026-12-19

The app no longer encrypts newly imported vault media files. New photos, videos, audio and documents are copied directly into Android app-private storage to reduce CPU and I/O overhead during import, preview, playback and export. The app PIN remains a UI access gate; it is not file encryption. A rooted or otherwise compromised device, or someone who can access the app's private files, may be able to read these media files.

Backward compatibility remains for older AES-GCM encrypted vault items: they can still be read and exported. New imports and restored backup media are stored without per-file encryption. Portable backup archives remain protected by the password entered by the user.
