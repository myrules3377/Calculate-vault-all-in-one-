# Phase 4 — Photo Vault

## Implemented
- Dedicated Photo Vault screen connected to the private dashboard.
- Android system Photo Picker is used for selecting multiple images.
- No broad photo/media storage permission is requested by this feature.
- Selected image content is copied into the app's internal private files directory under `photo-vault`.
- The gallery lists imported image files, displays sampled thumbnails, and supports removing a copied item.
- Import and file listing/deletion work off the main thread.
- Unsupported MIME types are rejected; unit tests cover image and non-image MIME types.
- Empty, busy, success, and failure messaging is included.

## Security boundary
- Files are app-private under Android's internal files directory, not publicly browsable through the normal shared gallery.
- **Files are not encrypted in Phase 4.** Do not treat this as a fully encrypted vault until Phase 8 implements and verifies encryption.
- The app-private copies may be removed when the app is uninstalled or its app data is cleared.
- This phase does not delete the original images from the device's photo library.
- Device/emulator visual QA and real-device import testing are still required.

## Verification
The GitHub Actions workflow runs `:app:testDebugUnitTest` and `:app:assembleDebug`. Phase 4 is not complete until the latest run succeeds and its test/build steps are verified.
