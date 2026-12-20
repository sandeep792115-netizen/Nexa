# Nexa — Connect without limits.

Nexa is a completely free, native Android messaging and communication application built with Kotlin, Jetpack Compose, Material 3, Room, DataStore, and Firebase. There are no subscriptions, paid tiers, paywalls, in-app purchases, or advertisements.

## Architecture

- **UI & Design (`com.example.nexa.core.design`, `feature.*`)**: Jetpack Compose + Material 3 with three appearance modes (Dark, Light, AMOLED Black), five accent presets, four wallpapers, three bubble styles, and scalable typography. Adaptive layout switches between a bottom `NavigationBar` and a `NavigationRail` at `600.dp`.
- **State & Navigation (`com.example.nexa.navigation`)**: MVVM with `ViewModel`, `StateFlow`, `collectAsStateWithLifecycle`, user-scoped `ViewModel` keys, and Navigation Compose string routes.
- **Data & Repositories (`com.example.nexa.data.*`)**:
  - **Authentication**: Google Sign-In via Jetpack `CredentialManager` (`GetSignInWithGoogleOption` + silent `GetGoogleIdOption`).
  - **Cloud Database**: Firebase Firestore named database (`ai-studio-android-nexa-db5a1b07-e0fc-4421-914f-d1b4deaa45d2`) in project `gen-lang-client-0545965077`. Private user fields (such as email) live under owner-only `/users/{uid}`, separated from `/publicUsers/{uid}` and exact-lookup `/usernames/{usernameLower}`.
  - **Local Storage (`NexaDatabase`)**: Room database storing per-user drafts, offline retry queue, and local private vault metadata.
  - **Preferences (`PreferencesRepository`)**: DataStore storing theme, notification settings, AI opt-in toggle, device ID, and STUN/TURN URLs.
  - **Optional AI (`NexaAiRepository`)**: Firebase AI Logic (`Firebase.ai`) guarded by Firebase App Check (`DebugAppCheckProviderFactory` in debug builds, `RecaptchaAppCheckProviderFactory` in release builds). Every in-chat AI action requires approving an exact preview dialog first, with email/phone redaction via `PrivacySanitizer`.

## Implemented Features

- Onboarding, Google Sign-In, profile setup, profile editing, unique case-insensitive `@username` claims, privacy controls, active device list, blocked users, sign-out, and double-confirmed account deletion.
- Real-time 1:1 chats, groups (admin/moderator roles, announcements, invite links `nexa://join/CODE`, admin-approved join requests, disappearing timers, live polls), and Saved Messages.
- Messages with idempotent IDs, replies, forwarding, editing with edit history, delete for me vs. everyone, reactions, pins, bookmarks, reporting, multi-select, typing indicators, delivery/read checkmarks, date separators, pagination, in-chat and global search, draft preservation, offline retry queue, and explicit-consent approximate location sharing.
- Voice note recording/playback with live amplitude waveform, playback speed, and optional Gemini transcription (under 18 MB). Zero-permission Android Photo Picker and SAF document picker saved to the local private vault with MIME/size/path-traversal validation, plus pinch-to-zoom image viewer and text preview viewer.
- Communities with admin announcements, invite codes, and linked groups.
- 1:1 call signaling & history (`Limited Beta — Signaling Only`) with terminal-state locking in Firestore.
- Optional AI Assistant tab (streaming multi-turn chat + quick writing tools) and in-chat AI helpers (smart replies, summarize, translate, grammar, tone rewrite).
- Local Android notification channels (`POST_NOTIFICATIONS` on Android 13+), preview toggle, and sound preference.

## External Services Requiring Manual Configuration

Features that depend on external infrastructure not provisioned in this environment are clearly disclosed inside the app rather than simulated:

1. **Email/Password & Phone Auth**: Only Google Sign-In is enabled here. Enable additional providers (and SMS billing for Phone Auth) in the Firebase Console.
2. **Remote Media Uploads**: Photos, documents, and voice notes are stored privately on-device. Enable **Firebase Cloud Storage** and deploy storage security rules to upload media to remote conversations.
3. **Background Push Notifications**: Local channels fire while the app is active. Configure **Firebase Cloud Messaging (FCM)** and a trusted server-side sender (e.g., Cloud Functions) for reliable background delivery.
4. **Live Audio/Video Calling**: Currently labeled **Limited Beta — Signaling Only** using Firestore for ringing/accept/reject/end/history. Live media requires adding a native **WebRTC SDK** and configuring production **STUN/TURN** servers (URLs can already be saved in Settings).
5. **End-to-End Encryption (E2EE)**: Messages are protected in transit with HTTPS/TLS and at rest by Firebase. Do not deploy custom encryption; integrate an audited protocol (such as the Signal Protocol / MLS) before claiming E2EE.
6. **Scheduled Delivery**: Scheduling currently attaches a metadata timestamp. Reliable delayed delivery requires a backend scheduler (e.g., Cloud Functions + Cloud Tasks).

## Firebase Files & Security Rules Testing

- `firebase-blueprint.json`: Strict schema blueprint for all Firestore collections.
- `firestore.rules`: Default-deny rules with PII separation, membership checks, action-based updates, and terminal-state locking on calls.
- `firestore.indexes.json`: Composite index definitions for production queries.
- `firebase.json`: Emulator configuration targeting port `8085`.
- `firestore.test.js`: Automated rules tests using `@firebase/rules-unit-testing` and `node:test`. Run locally where Node.js (v18+) and Firebase CLI are installed:

```bash
npm install --no-save @firebase/rules-unit-testing firebase
firebase emulators:exec --only firestore "node --test firestore.test.js"
```

Deploy composite indexes with Firebase CLI if desired:

```bash
firebase deploy --only firestore:indexes --project gen-lang-client-0545965077
```

## Building & Running Tests

```bash
./gradlew :app:assembleDebug
./gradlew :app:testDebugUnitTest
```

Release builds use `RecaptchaAppCheckProviderFactory` reading `recaptcha_site_key` from `app/src/main/res/values/firebase_applet_config.xml`. Configure your release keystore via the `KEYSTORE_PATH`, `STORE_PASSWORD`, and `KEY_PASSWORD` environment variables before running `./gradlew :app:bundleRelease`.
