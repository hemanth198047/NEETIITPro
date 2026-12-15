# Android / iOS feature parity and build verification

The mobile app is one Expo / React Native code base for both platforms. "Parity" below is web vs mobile; Android vs iOS differ only where noted.

## What was and was NOT verified
| Check | Result |
|---|---|
| TypeScript typecheck | **Ran, passed** |
| Metro bundle, Android and iOS (`npx expo export --platform android --platform ios`) | **Ran, passed**: Android 712 modules, iOS 714 modules, about 1.7 MB each |
| Native project generation (`npx expo prebuild --platform android`) | **Ran, passed** (validates app config and plugins; output deleted) |
| Android APK/AAB build | **NOT run.** The build sandbox has no Android SDK and cannot reach the Gradle or Google download hosts |
| Install and run on an Android emulator or device | **NOT run** |
| iOS native build, simulator, install, TestFlight | **NOT run.** Needs macOS, Xcode and an Apple signing identity |
| Mobile automated UI tests / smoke test | **None exist** |
| Offline engine (download, hash check, queue, sync) on a phone | **NOT run.** Its server half is tested (`OfflineIT`); the client half is only typechecked and bundled |
| Screen reader (TalkBack, VoiceOver), font scaling, touch-target audit on a device | **NOT done**; labels, roles and 48 dp targets are in the code only |
| Push notifications | **Not connected** (see NOTIFICATIONS.md) |

## Parity matrix (web = React app, mobile = Expo app)
Legend: **Yes** built and tested at least on one side; **Partial**; **No** not built. Mobile column values are "typechecked and bundled, not run on a device".

| Capability | Web | Mobile |
|---|---|---|
| Sign in (cookie / bearer token in secure storage), sign out | Yes | Yes |
| Lesson list and reader (text, definitions, worked examples, mistakes) | Yes | Yes |
| Rendered equations (KaTeX) | Yes | **No**: plain text form shown |
| Figures (exact SVG) with alt text | Yes | Yes (react-native-svg) |
| Quick / deeper lesson views, flashcards, recall check | Yes | Partial: standard view and recall check only |
| Topic practice with hints, confidence, distractor feedback | Yes | Partial: answers and feedback; confidence capture online and offline |
| Timed tests, palette, review, submit, results, repair plan | Yes | **No** (tests are web-only for now) |
| Study profile / onboarding, baseline check | Yes | **No** (use web first) |
| Today's plan, revision due, mark done | Yes | Partial: view and mark done; skip/move/change need web |
| Error notebook (own cause classification) | Yes | Yes |
| Progress signals, family access, studio, teaching | Yes | **No** |
| Offline lessons and practice, queued sync | n/a | Yes (untested on device) |
| Text-first / low-bandwidth mode | Yes (profile) | Yes (setting) |
| High contrast | Yes (profile) | Yes (setting) |
| Larger text | Yes (profile) | System font size only |
| Reduced motion | Yes | Not applied (no animations used) |
| Notification preferences | No UI | Yes (saved; nothing is delivered) |
| Two-step sign-in code at sign-in | Yes | Yes |
| Forced temporary-password change | Yes | Yes (Phase 8) |
| Two-step sign-in set-up | Yes | **No**: the app asks to set it up on the website |
| Forgotten password | Yes | **No**: the app points to the website |
| Plans, purchase, receipts, refunds | Yes (sandbox) | **No** (see docs/APP_STORE.md on store payment rules) |
| Account and privacy (consents, export, deletion request) | Yes | **No** (stores require an in-app deletion path before release) |
| Admission notices | Yes (read and manage) | Read only (typechecked, not run on a device) |
| "Guardian consent needed" screen | Yes (not browser-tested: dev policy off) | Yes (typechecked only) |
| Tax, prices, legal notices, dates of birth (admin) | Yes | **No** (web only) |

## Android vs iOS
No platform-specific code was written, so behaviour should match, but nothing has been run on either. Known platform needs: Android `10.0.2.2` is the emulator's address for the host machine (default `EXPO_PUBLIC_API_URL`); iOS simulator uses `http://localhost:8080`; a physical device needs the computer's LAN address and, on iOS, an exception for cleartext HTTP in development. Production needs HTTPS.

## How to build for real (not executed here)
Android: install Android Studio and JDK 17+, then `cd frontend/mobile && npm ci && npx expo run:android` (emulator) or `npx eas build` (cloud build, needs an Expo account). iOS: on a Mac with Xcode, `npx expo run:ios`; store release needs an Apple Developer account and signing. App-store policies and privacy labels need professional review before submission (spec section 9).
