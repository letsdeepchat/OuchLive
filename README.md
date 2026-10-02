# OuchLive

Connect and make friends with expert consultants on OuchLive. Free preview limits, flat rate pricing, secure GPay/UPI payments via Razorpay, and private calls protected with screen security (`FLAG_SECURE`).

App ID: `com.aistudio.ouchlive.gpkjqy` · minSdk 24 · targetSdk 35 · Kotlin + Jetpack Compose + Room

View your app in AI Studio: https://ai.studio/apps/9cddb836-995f-4476-ae78-197563e0d296

## Features

- Free preview: first 5 sessions, random chat, and the first 5 minutes of each session are free.
- Flat rate: 49 per started hour after the free preview, deducted from the wallet balance.
- Wallet top-ups through Razorpay Checkout.
- Real-time communications over Socket.IO with a cloud sync fallback.
- Gemini-powered AI features (`gemini-3.5-flash`).
- Google AdSense banner and interstitial ads.

## Run Locally

**Prerequisites:** [Android Studio](https://developer.android.com/studio), JDK 11+

1. Open Android Studio.
2. Select **Open** and choose the directory containing this project.
3. Allow Android Studio to fix any incompatibilities as it imports the project.
4. Create a file named `.env` in the project directory (see `.env.example`) and set:
   - `GEMINI_API_KEY`: your Gemini API key.
   - `RAZORPAY_KEY_ID`: your Razorpay key ID.
   - `RAZORPAY_KEY_SECRET`: your Razorpay key secret (keep it out of version control; `.env` is git-ignored).
5. Debug builds sign with `debug.keystore` in the project root (git-ignored). Either restore it with `base64 -d debug.keystore.base64 > debug.keystore`, or remove this line from the app's `build.gradle.kts` file: `signingConfig = signingConfigs.getByName("debugConfig")`
6. Run the app on an emulator or physical device.

## Release Build

Set these environment variables before building the `release` variant:

- `KEYSTORE_PATH`: path to the upload keystore (default: `my-upload-key.jks` in the project root).
- `STORE_PASSWORD`: keystore password.
- `KEY_PASSWORD`: key password (key alias is `upload`).

## Tests

```
./gradlew testDebugUnitTest
```
