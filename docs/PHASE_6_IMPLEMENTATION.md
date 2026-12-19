# Phase 6 — Apps Lock / App Protection Center

## Implemented in this phase
- Replaced the placeholder Apps Lock detail page with an App Protection Center.
- Uses Android's launcher-intent package visibility query to discover launchable apps without requesting QUERY_ALL_PACKAGES.
- Lets the user select and unselect apps in a local protection list.
- Persists the selected package names in private SharedPreferences on the device.
- Keeps selection state changes isolated and covered by unit tests.
- Explicitly excludes the vault app itself from the selectable list.
- Does not request Accessibility, Usage Access, device-admin, or overlay permissions.

## Important Android limitation
This implementation is a local app-selection and management list. **It does not block, lock, disable, hide, or monitor other apps.** An ordinary Android application cannot silently enforce a lock over arbitrary third-party apps. Stronger enforcement requires special user-granted capabilities and has device, OS-version, and app-store policy constraints. This project does not enable those capabilities in this phase.

For actual restrictions on other apps, use Android's built-in app-lock, Digital Wellbeing, or family/parental-control features where the device provides them.

## Security and privacy
- The selected package-name list remains in this app's private preferences.
- No app usage history is collected.
- No Accessibility Service or overlay is installed.
- Users can change or clear selections from this screen.
- This feature must not be described as actual third-party app locking.

## Verification
GitHub Actions runs `:app:testDebugUnitTest` and `:app:assembleDebug`. The phase is not complete until the latest workflow passes. Real-device verification is still needed to confirm launcher app visibility on the target Android device.
