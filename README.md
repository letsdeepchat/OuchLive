# OuchLive

An 18+ Android app for random 1-on-1 text chat, audio calls and video calls with real people, plus private rooms by code. Paid per minute from an in-app wallet. There is no AI chat and no third-party AI API.

Kotlin · Jetpack Compose · Room · OkHttp · WebRTC · minSdk 24 · targetSdk 36 · App ID `com.ouchlive.app`
Server: Node.js 22 + SQLite in [`server/`](server/README.md).

## What the app does

- Violet theme with a Light/Dark switch in Profile (saved on the phone). Every button, chip and card shrinks slightly and ripples when pressed, and selected choices are filled violet with a check mark.
- Onboarding with nickname and date of birth. The field formats itself as DD/MM/YYYY while you type digits (05041998 → 05/04/1998), has a calendar picker, and Continue stays disabled until the date is real and you're 18+. The server checks 18+ again.
- **Live** (needs the server):
  - You pick your own identity, **Alpha** (men), **Beta** (women) or **Lambda** (LGBTQ+), and any combination of those you want to meet (multi-select). A match needs both people's choices to include each other.
  - Matching is same-country first, then worldwide after 15 seconds.
  - Every session is exactly two people. Text goes over a WebSocket; audio and video go peer-to-peer over WebRTC, with the server relaying the offer, answer and ICE candidates.
  - Room codes: create or enter a code, and the two people who use it are connected privately, with the same features as random sessions.
  - Chat (WhatsApp-style): partner's name and status (Online, typing…, recording audio…, In call), voice and video call buttons, violet bubbles with time and sent/delivered/read ticks, emoji panel, photos (gallery or camera, with a preview before sending and a full-screen viewer), and voice notes (timer and cancel while recording; play, pause, seek and duration in the bubble).
  - Calls from the chat ring the partner, who can accept or decline. The call screen is full screen with mute, speaker, camera (switches audio ↔ video, and the rate with it), flip, an MM:SS timer, a red end button, and a button back to the chat.
- **Wallet**: ₹10,000 credited once at sign-up. Per-minute charges apply only while both people are connected, never while searching or ringing, and the session ends cleanly at ₹0. Top-ups go through Razorpay with UPI first, and the wallet is credited only after the server has verified the payment with Razorpay.
- **Recent Calls** (kept on the device). Tap a row to open that person: every call with them, and Message, Voice and Video buttons that invite them to a new private session (they get a ringing card and can accept or decline).
- **Profile** (date of birth, identity, country, wallet, settings).
- Settings: nickname, dark mode, screenshot blocking (`FLAG_SECURE`; switched off in current builds so UI issues can be reported with screenshots. Set `SCREENSHOT_BLOCKING=true` in `.env` to turn it back on), privacy policy link, delete all data (this also deletes the live account on the server).
- Backups disabled; cleartext traffic disabled; release builds minified.

## Run locally

1. Install [Android Studio](https://developer.android.com/studio) and open this directory.
2. Copy `.env.example` to `.env`. Optionally set `PRIVACY_POLICY_URL`.
3. For Live, run the server (`cd server && npm ci && npm start`, see [server/README.md](server/README.md)) behind HTTPS and set `LIVE_SERVER_URL=https://…` in `.env`. For local testing, a tunnel such as `cloudflared tunnel --url http://localhost:8080` gives you an HTTPS address.
4. Run on an emulator or device. By default the app talks to the hosted server at `https://ouchlive.onrender.com` (set in `.env.example`); set `LIVE_SERVER_URL` in `.env` to use your own.

## Tests

```
./gradlew testDebugUnitTest                      # unit tests
cd server && npm test                            # 45 server tests
```

- App unit tests: date-of-birth mask, cursor mapping and 18+ check; top-up amount limits; Razorpay error messages; photo scaling; chat/call status text; wallet history; the live protocol (every event and message).
- App ↔ server end-to-end (`app/src/test/java/com/example/e2e`): the app's own `LiveApi`/`LiveSocket` against a real server. Random matching after a room-code session, chat both ways with typing and read receipts, random audio call signalling and billing, in-chat video call ring/accept/switch/hang-up, declined and unanswered calls, photos and voice notes (and that outsiders can't fetch them), room-code video sessions, and wallet history. They run when `E2E_SERVER_URL` is set; CI starts a server and runs them on every push:

  ```
  (cd server && PORT=18090 REGISTER_PER_IP_PER_HOUR=10000 RING_TIMEOUT_MS=5000 DB_PATH=/tmp/e2e.db MEDIA_DIR=/tmp/e2e-media npm start) &
  E2E_SERVER_URL=http://127.0.0.1:18090 ./gradlew testDebugUnitTest
  ```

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
- Set up TURN; without it many calls on mobile data won't connect (see "Calls across networks" in [server/README.md](server/README.md)).
- Calls currently stop if the app goes to the background (no foreground service yet).
- Turn screenshot blocking back on: `SCREENSHOT_BLOCKING=true` in `.env` (or in CI variables) before building the store release.
- Decide on the application ID; it cannot change after the first upload.
