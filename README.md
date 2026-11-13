# OuchLive

An 18+ Android app for random 1-on-1 text chat, audio calls and video calls with real people, plus private rooms by code. Paid per minute from an in-app wallet. There is no AI chat and no third-party AI API.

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
- Settings: nickname, dark mode, screenshot blocking (`FLAG_SECURE`), privacy policy link, delete all data (this also deletes the live account on the server).
- Backups disabled; cleartext traffic disabled; release builds minified.

## Run locally

1. Install [Android Studio](https://developer.android.com/studio) and open this directory.
2. Copy `.env.example` to `.env`. Optionally set `PRIVACY_POLICY_URL`.
3. For Live, run the server (`cd server && npm ci && npm start`, see [server/README.md](server/README.md)) behind HTTPS and set `LIVE_SERVER_URL=https://…` in `.env`. For local testing, a tunnel such as `cloudflared tunnel --url http://localhost:8080` gives you an HTTPS address.
4. Run on an emulator or device. By default the app talks to the hosted server at `https://ouchlive.onrender.com` (set in `.env.example`); set `LIVE_SERVER_URL` in `.env` to use your own.

## Tests

```
./gradlew testDebugUnitTest
```

Unit tests cover the age check and the live protocol parsing. Server tests: `cd server && npm test`.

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
- Complete the Data safety form and the content rating questionnaire, and declare the app as 18+.
- Live is user-to-user content: complete Play's UGC requirements (published terms, in-app reporting and blocking, which exist, and a moderation process for reports in the `reports` table), and declare camera/microphone use in the Data safety form.
- Run a TURN server (e.g. coturn) and set `TURN_URLS`/`TURN_SECRET`; without it many calls on mobile data won't connect.
- Calls currently stop if the app goes to the background (no foreground service yet).
- Decide on the application ID; it cannot change after the first upload.
