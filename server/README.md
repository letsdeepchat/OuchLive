# OuchLive server

Accounts, wallet, UPI top-ups, 1-on-1 matchmaking and WebRTC signalling for the OuchLive app.
Node.js 22.18+ (runs TypeScript directly), SQLite (`node:sqlite`), one dependency (`ws`).

```
npm ci
cp .env.example .env   # fill in, never commit
npm start              # or: docker build -t ouchlive-server . && docker run -p 8080:8080 -v ouchlive-data:/app/data --env-file .env ouchlive-server
npm test               # 23 tests: matching rules, billing, room codes, payments
npm run typecheck
```

Serve it behind HTTPS (the app only talks to `https://` / `wss://`). Set `TRUST_PROXY=1` behind a proxy that sets `X-Forwarded-For`.

## Deploy on Render

The Docker build context must be the `server/` folder, because that's where `package.json`, `package-lock.json` and `src/` are.

- **Easiest:** in Render choose **New → Blueprint** and pick this repo. `render.yaml` at the repo root sets everything up, including a 1 GB disk at `/app/data` for the SQLite database. Render asks for the Razorpay and TURN values when it creates the service.
- **By hand (New → Web Service, Docker):**
  - Branch `main`
  - Root Directory `server`
  - Dockerfile Path `./Dockerfile`
  - Docker Build Context Directory `.`
  - Health Check Path `/healthz`
  - A disk mounted at `/app/data`. Disks need a paid instance type; on the free plan, accounts and wallets are wiped on every deploy.
  - Environment variables: `TRUST_PROXY=1` plus the Razorpay and TURN variables. Render sets `PORT` itself.

The container starts as root only long enough to make the data disk writable. It then runs the server as the unprivileged `node` user.

## Rules the server enforces

- **Signup credit.** Every new account gets `SIGNUP_CREDIT_PAISE` (₹10,000) exactly once, written as a ledger entry in the same transaction that creates the account. Birth date is checked for 18+ on the server.
- **Exactly two people per session.** Pairing happens in one synchronous step on the event loop; a user is in at most one queue entry or one room. Rooms can't be joined by a third person.
- **Filters.** Every user has an identity, Alpha (men), Beta (women) or Lambda (LGBTQ+), and picks which of those they want to meet. A match needs both people's filters to accept each other.
- **Regional, then global.** Only same-country matches until *both* searchers have waited `REGIONAL_TIMEOUT_MS`; then worldwide. Same-country partners are still preferred.
- **Room codes.** The first person to enter a code waits on it (or asks the server for a fresh code with `create_code`); the second person entering the same code and mode is connected. Codes expire after `ROOM_CODE_TTL_MS`.
- **Billing.** Nothing is charged while searching or ringing. A chat session is "connected" as soon as both are in the room; an audio/video session only once *both* apps report the WebRTC connection is up. Each minute is prepaid by both people in one transaction; when the session ends early the unused part is refunded, so people pay only for connected time. If media drops, billing pauses and the session closes after `MEDIA_RECONNECT_GRACE_MS`. When someone can't pay a full minute, the last period is shortened to exactly what they hold and the session ends at ₹0, with a warning a minute before.
- **Payments.** The app never credits the wallet. `POST /v1/payments/orders` creates a Razorpay order for a server-checked amount; the app opens Razorpay Checkout (UPI intent to the user's UPI app); `POST /v1/payments/confirm` verifies the checkout signature *and* fetches the payment from Razorpay to check it was captured for that order, in INR, for that amount. The webhook does the same for payments that are captured later. Crediting is idempotent per payment.
- **Safety.** Report ends the session and blocks the pair from ever matching again. Chat is rate-limited and size-limited. Dead connections are detected by ping/pong heartbeats and the partner is told immediately.

## HTTP API

All bodies are JSON. Authenticated calls send `Authorization: Bearer <token>`.

| Method | Path | |
|---|---|---|
| GET | `/v1/config` | Rates, signup credit, whether payments are enabled, top-up packs |
| POST | `/v1/auth/register` | `{nickname, birthDate: "DD/MM/YYYY", identity, country: "IN"}` → `{token, user}` |
| GET/PATCH/DELETE | `/v1/me` | Profile (birth date can't be changed) |
| GET | `/v1/wallet` | Balance and ledger |
| GET | `/v1/rtc/ice-servers` | STUN/TURN (TURN credentials are short-lived, coturn shared-secret scheme) |
| POST | `/v1/payments/orders` | `{amountPaise}` → `{orderId, publicKey, ...}` |
| POST | `/v1/payments/confirm` | `{orderId, paymentId, signature}` → `credited` (200) or `pending` (202) |
| GET | `/v1/payments/orders/{id}` | Order status, for polling while pending |
| POST | `/v1/payments/webhook` | Razorpay webhook (`X-Razorpay-Signature`) |

## Live protocol (`wss://<host>/v1/live`)

JSON text frames with a `type`.

App → server: `search {mode, wants[]}`, `cancel_search`, `create_code {mode}`, `join_code {code, mode}`, `chat {text, clientId}`, `typing`, `signal {data: {kind: offer|answer|ice|restart, ...}}`, `media {connected}`, `leave`, `report {reason}`.

Server → app: `hello`, `searching {phase: regional|global}`, `search_cancelled {reason}`, `code_waiting {code}`, `matched {sessionId, mode, initiator, peer, iceServers, ratePaisePerMinute}`, `chat {from: me|peer, ...}`, `typing`, `signal`, `billing {state: live|paused, balancePaise, secondsLeft}`, `low_balance {secondsLeft}`, `session_ended {reason, durationMs, balancePaise}`, `error {code, message}`.

The `initiator` side creates the WebRTC offer; the other side answers.

## Scaling note

Matching state lives in one process. That is correct and simple for a single instance (thousands of concurrent users). To run several instances, move the queue and room registry to Redis and pin each user's socket to one instance.
