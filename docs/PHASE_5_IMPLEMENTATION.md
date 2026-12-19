# Phase 5 — Video Vault

## Implemented
- Dedicated Video Vault screen connected to the private dashboard.
- Android system Photo Picker is used in video-only mode to select multiple clips.
- No broad video/media storage permission is requested by this feature.
- Selected video content is copied into the app's internal private files directory under `video-vault`.
- The vault lists imported clips, shows file sizes, and supports removal of copied items.
- A selected clip can be played inside the app using Android's VideoView and MediaController.
- Playback is stopped when the selected clip is closed or the player leaves composition.
- Import, listing, and deletion run off the main thread.
- Unsupported MIME types are rejected; unit tests cover video and non-video MIME types.

## Security and compatibility boundaries
- Files are stored in app-private internal storage and are not normally visible in the shared gallery.
- **Files are not encrypted in Phase 5.** Encryption is planned for Phase 8 and must be implemented and verified before describing the vault as encrypted.
- Import creates a copy; original gallery videos are not deleted.
- Uninstalling the app or clearing its data can remove these copies.
- Playback compatibility depends on Android's device codecs and container support. Not every video format is guaranteed.
- Device/emulator visual QA and real-device import/playback testing are still required.

## Verification
GitHub Actions runs `:app:testDebugUnitTest` and `:app:assembleDebug`. Phase 5 is not complete until the latest workflow's test and build steps succeed and real-device behavior has been checked.
