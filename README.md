# Calculator Vault VIP

A privacy-first Android calculator and personal vault experience.

## Phase 1 — Premium UI foundation
Establishes the AMOLED black, Royal Gold and Electric Cyan design system and a navigable screen experience for Calculator, PIN access, Vault Dashboard, Photos, Videos, supported Apps Lock, Documents, Security, Recovery and Settings.

**Scope honesty:** Phase 1 is the UI foundation. Real media import, file encryption, biometric authentication, recovery and app-lock enforcement are separate implementation phases. The UI does not claim these protections are active.

## Stack
Kotlin, Jetpack Compose, Material 3 and AndroidX Activity Compose. minSdk 26; targetSdk 35.

## Build
Run `gradle :app:testDebugUnitTest :app:assembleDebug` in an environment with Gradle 8.9 installed, or use the GitHub Actions workflow to build and download the debug APK.


## Verification
The Android CI workflow runs calculator unit tests and assembles a debug APK on each push to `main`. A successful workflow is required before Phase 1 can be marked complete.
