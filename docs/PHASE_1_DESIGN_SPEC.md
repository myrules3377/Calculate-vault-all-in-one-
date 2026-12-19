# Phase 1 — Premium UI/UX Design Specification

## Visual system
- AMOLED canvas: #000000.
- Elevated surfaces: #0D0D12 and #171720.
- Royal Gold: #FFD700.
- Electric Cyan: #00E5FF.
- Fine white borders at low opacity; restrained gold-to-cyan gradient hero.
- Rounded cards: 20–25dp; calculator keys sized for comfortable touch.
- Strong type hierarchy, readable contrast and concise labels.

## Implemented screen flow
1. Calculator: arithmetic keypad, expression/result, recent calculation hint and discreet lock affordance.
2. Private Access: PIN entry visual flow and numeric keypad.
3. Vault Dashboard: Photos, Videos, Apps Lock, Documents, Security, Recovery and Settings tiles.
4. Photo Vault and Video Vault: dedicated private-media landing and explanatory empty states.
5. Apps Lock: supported-app protection categories.
6. Documents: private-file landing.
7. Security Center, Recovery and Settings: dedicated control-category screens.

## Motion and accessibility
- Animated screen transitions.
- Edge-to-edge system bars with safe-drawing insets to prevent content overlap.
- Scroll-safe calculator, PIN and detail layouts for shorter screens.
- Android system Back navigation between the prototype screens.
- Large keypad and card touch targets.
- Content labels for primary lock and navigation controls.
- Dark surfaces with high-contrast text and accent states.

## Scope boundary
This phase implements the premium UI foundation and navigable prototype flow. The PIN is not yet real authentication; tapping confirm accepts a 4+ digit preview PIN. Media is not imported or encrypted yet. Biometrics, recovery and enforcement of locks on other apps are not active. Those require dedicated engineering and verification in later phases.
