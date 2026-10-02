# OuchLive

An 18+ Android app for chatting with AI companions: friendship, relationship perspective, confidence practice and wellness. Every companion is clearly labelled as an AI. Conversations are stored only on the device and sent to Google Gemini solely to generate replies.

Kotlin · Jetpack Compose · Room · OkHttp · minSdk 24 · targetSdk 35 · App ID `com.aistudio.ouchlive.gpkjqy`

## What the app does

- Onboarding with nickname, date-of-birth check (18+) and AI disclosure.
- Six AI companions in four categories, each stating it is an AI.
- Chat with local history, typing indicator, clear-conversation and delete-all-data controls.
- Crisis phrases are answered locally with Indian helpline numbers (Tele-MANAS 14416, KIRAN 1800-599-0019, emergency 112) and never sent to the AI.
- Settings: nickname, dark mode, screenshot blocking (`FLAG_SECURE`), privacy policy link.
- Backups disabled; cleartext traffic disabled; release builds minified.

There are no payments, ads, calls or peer matching. Companions are not real people and the app makes no such claim.

## Run locally

1. Install [Android Studio](https://developer.android.com/studio) and open this directory.
2. Copy `.env.example` to `.env` and set `GEMINI_API_KEY`. Optionally set `PRIVACY_POLICY_URL`.
3. Run on an emulator or device. Without a valid key the chat shows "The AI service is not configured."

## Tests

```
./gradlew testDebugUnitTest
```

Unit tests cover the age check, crisis filter, companion catalogue and the Gemini request/response handling (including HTTP failure mapping, using a mock server).

## Release build

Set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` (and optionally `KEY_ALIAS`, default `upload`), then:

```
./gradlew bundleRelease
```

## Before publishing to Google Play

- Host a privacy policy and set `PRIVACY_POLICY_URL`; link it in the Play Console.
- Do not ship a Gemini key inside the APK for a public release. Route requests through your own backend that holds the key and enforces rate limits, and point `GeminiClient` at it.
- Complete the Data safety form (chat content is sent to Google Gemini) and the content rating questionnaire; declare the app as 18+ and AI-generated content.
- Add the in-app report/feedback mechanism Play expects for AI-generated content, and verify the helpline numbers for each region you target.
- Decide on the application ID; it cannot change after the first upload.
