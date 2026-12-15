# App-store release preparation

**Status: checklist only. No store build, no signing, no submission has been made.** The Expo app (`frontend/mobile`) has only been typechecked and Metro-bundled for Android and iOS; it has **never run on a device** (docs/MOBILE_PARITY.md).

## Identity (from `app.json`)

Name NEETIITPro, slug `neetiitpro`, Android package and iOS bundle id `app.neetiitpro.mobile`, version 0.1.0. Icons, splash screen and screenshots do not exist yet.

## Before the first build

1. Accounts: Google Play Console and Apple Developer Program in the business's name (needs legal entity details, a D-U-N-S number for an Apple organisation account).
2. Expo Application Services (`eas build`) or local Gradle/Xcode builds; signing keys stored outside the repository; build numbers increasing per release.
3. App icon (1024 px), adaptive Android icon, splash, store screenshots (phone and 7"/10" tablet for Play; 6.7"/6.5"/5.5" for iOS), short and full descriptions, a support URL and a public privacy-policy URL (docs/PRIVACY.md must be turned into a reviewed public notice first).
4. Point `EXPO_PUBLIC_API_URL` at the production https address; the debug default `http://10.0.2.2:8080` must never ship. Android release builds block plain http.
5. A device test pass: sign-in (including two-step code and forced password change), lessons, practice, offline download and sync, accessibility with TalkBack and VoiceOver.

## Store declarations (answers the app will need)

| Question | Current answer |
|---|---|
| Target audience | Students preparing for NEET/JEE, mostly 15-18. If any users are under 13, Google Play's Families policy and Apple's Kids rules apply; the owner must decide the declared age range |
| Data collected | Email, name, learning activity, test results, device platform and app version; optional photos in doubts (web); no location, contacts, advertising id or analytics SDK |
| Data shared with third parties | None from the app. Server-side processors (hosting, and if enabled email, payments, AI) must be listed in the privacy notice |
| Ads | None |
| Account deletion | Must be available in the app or via a web link (both stores require it). The request flow exists on the web (Account and privacy); the app has **no** deletion screen yet: add one or link to the web page |
| Encryption export (iOS) | Uses only standard HTTPS/TLS: exempt category, to be confirmed in App Store Connect |
| Content rating | Educational; no user-to-user public content (doubts are private to student, teacher and admins) |

## Purchases inside the apps

The app has **no purchase screens**. Plans are bought on the web only. Apple and Google have rules for digital goods sold to app users (in-app purchase requirements, rules on linking out, regional exceptions). Before showing any price or "buy" link in the app, the business must decide its approach with current store rules; until then the app must not mention prices or link to checkout.

## Not done

Icons, screenshots, store listings, privacy-policy URL, an in-app deletion entry, push notification credentials (FCM/APNs), a device test, release builds, signing, submission.
