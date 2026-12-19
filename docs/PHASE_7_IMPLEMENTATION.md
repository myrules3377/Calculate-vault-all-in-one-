# Phase 7 — Documents Vault

## Implemented
- Replaced the Documents placeholder with a working Documents Vault screen.
- Uses Android's system Open Multiple Documents picker; no broad storage permission is requested.
- Validates MIME types and imports supported application/*, text/*, and image/* files.
- Copies selected files into the app-private documents-vault directory using unique names while retaining a safe display filename.
- Lists imported files with file size and supports removing a copied vault file.
- Performs file listing, copying, and deletion on Dispatchers.IO.
- Does not delete the user's original document.
- Includes unit tests for accepted and rejected MIME types.

## Privacy and platform boundaries
- Files are stored in app-private internal storage, not encrypted in this phase.
- Encryption is planned for Phase 8.
- Clearing app data or uninstalling the app removes these private copies.
- This phase does not promise previews or editing for every file format; it is a private file collection/import feature.

## Verification
- GitHub Actions must pass both :app:testDebugUnitTest and :app:assembleDebug.
- Physical testing is still required to confirm picker behavior and imports on the target Android phone.
