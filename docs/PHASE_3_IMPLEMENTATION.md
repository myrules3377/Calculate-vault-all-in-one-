# Phase 3 — Vault Dashboard and Navigation

## Implemented
- Central navigation history for the private area.
- Successful PIN setup/unlock opens a fresh dashboard route.
- Feature cards navigate to Photos, Videos, Apps Lock, Documents, Security, Recovery and Settings screens.
- Hardware/system back and in-app back button return through the previous route.
- Bottom navigation provides Home, Security and Settings shortcuts.
- Selecting Home resets the private route history.
- Responsive adaptive dashboard grid adjusts the number of columns to available width.
- Dashboard grid and detail pages have bounded, independently scrollable content areas.
- When the app leaves the foreground, private navigation is reset to the calculator; the lifecycle observer reads the latest route state.
- Navigation history has unit tests for feature routes, back behavior, home reset, and prohibited direct calculator/PIN navigation.

## Scope boundary
This phase implements the dashboard and route flow. Photo/video/document import, encrypted storage, app-lock enforcement, biometric authentication, and recovery operations are not activated by these screens. Those are implemented in their dedicated phases.
