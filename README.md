# OuchLive

An 18+ Android app with two sides:

- **Live**: random 1-on-1 text chat, audio calls and video calls with real people, plus private rooms by code. Paid per minute from an in-app wallet.
- **AI companions**: chat with clearly labelled AI characters for friendship, relationship perspective, confidence practice and wellness. Those conversations stay on the device and go to Google Gemini only to generate replies.

Kotlin · Jetpack Compose · Room · OkHttp · WebRTC · minSdk 24 · targetSdk 35 · App ID `com.aistudio.ouchlive.gpkjqy`
Server: Node.js 22 + SQLite in [`server/`](server/README.md).

## What the app does

- Onboarding with nickname, date-of-birth check (18+) and disclosure. The server checks 18+ again.
- **Live** (needs the server):
  - You pick your own identity, **Alpha** (men), **Beta** (women) or **Lambda** (LGBTQ+), and which of those you want to meet. A match needs both people's choices to include each other.
  - Matching is same-country first, then worldwide after 15 seconds.
  - Every session is exactly two people. Text goes over a WebSocket; audio and video go peer-to-peer over WebRTC, with the server relaying the offer, answer and ICE candidates.
  - Room codes: create or enter a code, and the two people who use it are connected privately.
  - Controls: mute, camera on/off, flip camera, speaker, next, end, and report-and-block.
- **Wallet**: ₹10,000 credited once at sign-up. Per-minute charges apply only while both people are connected, never while searching or ringing, and the session ends cleanly at ₹0. Top-ups go through Razorpay with UPI first, and the wallet is credited only after the server has verified the payment with Razorpay.
- **Recent Calls** (kept on the device) and **Profile** (date of birth, identity, country, wallet, settings).
- AI companions as before, with local history, crisis phrases answered locally with Indian helpline numbers (Tele-MANAS 14416, KIRAN 1800-599-0019, emergency 112), and the option to clear a conversation or delete all data.
- Settings: nickname, dark mode, screenshot blocking (`FLAG_SECURE`), privacy policy link, delete all data (this also deletes the live account on the server).
- Backups disabled; cleartext traffic disabled; release builds minified.

## Run locally

1. Install [Android Studio](https://developer.android.com/studio) and open this directory.
2. Copy `.env.example` to `.env` and set `GEMINI_API_KEY`. Optionally set `PRIVACY_POLICY_URL`.
3. For Live, run the server (`cd server && npm ci && npm start`, see [server/README.md](server/README.md)) behind HTTPS and set `LIVE_SERVER_URL=https://…` in `.env`. For local testing, a tunnel such as `cloudflared tunnel --url http://localhost:8080` gives you an HTTPS address.
4. Run on an emulator or device. Without a valid key the AI chat shows "The AI service is not configured"; without `LIVE_SERVER_URL` the Live tab says it isn't set up.

## Tests

```
./gradlew testDebugUnitTest
```

Unit tests cover the age check, crisis filter, companion catalogue, the Gemini request/response handling (including HTTP failure mapping, using a mock server) and the live protocol parsing. Server tests: `cd server && npm test`.

## Release build

Set `KEYSTORE_PATH`, `STORE_PASSWORD`, `KEY_PASSWORD` (and optionally `KEY_ALIAS`, default `upload`), then:

```
./gradlew bundleRelease
```

## Payments (Razorpay UPI)

1. Create a Razorpay account and generate API keys (test mode first).
2. On the server set `RAZORPAY_KEY_ID`, `RAZORPAY_KEY_SECRET` and `RAZORPAY_WEBHOOK_SECRET`. The secret never goes into the app; the app receives only the public key id for each order.
3. In the Razorpay dashboard add a webhook to `https://<server>/v1/payments/webhook` for `payment.captured`, `payment.failed` and `order.paid`.
4. Enable UPI (intent flow) for your account. The checkout shows UPI first and opens the user's UPI app.

The wallet is credited only when the server has verified the checkout signature and Razorpay confirms the payment was captured for that order and amount, either straight away or later through the webhook.

## Before publishing to Google Play

- Host a privacy policy and set `PRIVACY_POLICY_URL`; link it in the Play Console.
- Do not ship a Gemini key inside the APK for a public release. Route requests through your own backend that holds the key and enforces rate limits, and point `GeminiClient` at it.
- Complete the Data safety form (chat content is sent to Google Gemini) and the content rating questionnaire; declare the app as 18+ and AI-generated content.
- Add the in-app report/feedback mechanism Play expects for AI-generated content, and verify the helpline numbers for each region you target.
- Live is user-to-user content: complete Play's UGC requirements (published terms, in-app reporting and blocking, which exist, and a moderation process for reports in the `reports` table), and declare camera/microphone use in the Data safety form.
- Run a TURN server (e.g. coturn) and set `TURN_URLS`/`TURN_SECRET`; without it many calls on mobile data won't connect.
- Calls currently stop if the app goes to the background (no foreground service yet).
- Decide on the application ID; it cannot change after the first upload.
