# OuchLive QA report: UI bugs, call isolation and app-wide audit

Build under test: `com.ouchlive.app` 1.0.1 (versionCode 3), targetSdk/compileSdk 36, minSdk 24.
Branch: `claude/project-thread-izl6jg` (built on top of `claude/app-id-com-ouchlive-app`).

## How to read the statuses

| Status | Meaning |
|---|---|
| **PASS** | Verified directly by running code: a unit test, a real Compose layout measured by Robolectric, a real Node server, or the app's own client code talking to that server. |
| **SIMULATED** | Verified with a stand-in for the hardware: pure state-machine tests, Robolectric layout on the JVM (no GPU, no system bars), or signalling through the real server with fake SDP. |
| **FAIL** | Ran and failed. (None at the time of writing.) |
| **BLOCKED** | Needs a phone or emulator. Emulator runs were **skipped at the person's request** for this round (and this build machine has no KVM, so an x86 emulator could not boot anyway). Each BLOCKED case has exact steps in QA-24. |

Nothing below is claimed as seen on a device. No screenshots were taken.

---

## 1. Executive summary and root-cause matrix

| # | Bug | Root cause (file:line on `main` before the fix) | Fix | Status |
|---|---|---|---|---|
| 1 | Profile: Light and Dark mode look differently sized/aligned | `SelectChip` changed **geometry** with selection: bold label when selected and an 18 dp check icon added only when selected (`ui/components/Tactile.kt:193`, `:200`). Profile's Light/Dark chips are selected according to the theme, so switching theme swapped which chip had the extra icon and bolder text. Its label wrapped differently and the two chips in the row got different heights. Same for the identity chips and Live's mode cards (`LiveHomeScreen.kt:290`, border 1↔2 dp, Bold↔Medium). | `SelectChip` (`Tactile.kt:163`) now has a constant font weight, a constant 1.5 dp stroke (`CHIP_BORDER`, `Tactile.kt:230`), and the check mark's slot is always laid out (alpha 0 when off). Selection is announced through `stateDescription`. Chip rows use `IntrinsicSize.Min` + `fillMaxHeight` so siblings are always the same height. The saving spinner/error under the identity row got a fixed-height slot. Only colours change between themes. | **PASS** (Robolectric measures every element's bounds in Light, Dark and back, at 1.0x and 1.3x, 360 dp wide; identical. The same test **fails** against the old chip, which was checked by temporarily restoring it.) |
| 2 | Tapping a Recent Calls row does nothing | `RecentsScreen.CallRow` had no click handler (`RecentsScreen.kt:103`), and the app never knew who the partner was: `matched.peer` had no id, and `CallRecord` stored only nickname/identity/country. | Server sends `peer.id` in `matched`. `CallRecord.peerId` is a new column (Room v3→v4 migration, additive, no wipe). Every row is tappable (`RecentsScreen.kt`) and opens a new **person screen** (`ui/screens/PeerProfileScreen.kt`): avatar, name, identity, country, all calls with that person, and **Message / Voice / Video** buttons. These send a new `direct_invite`. The partner gets a ringing Accept/Decline card (`IncomingInviteDialog.kt`). On accept, a normal session (`kind: direct`) starts with the existing chat, emoji, photos, voice notes, voice and video calls, ticks and retry. The server allows it only between people who have been in a session together, and never if either blocked the other. | **PASS** (server tests + app↔server e2e); on-device UI **BLOCKED** |
| 3 | Live: room code field and Join button misaligned | `OutlinedTextField` with a floating `label` reserves 8 dp above its box (`LiveHomeScreen.kt:241`), so the field was 64 dp with its box shifted down, next to a 52 dp `OuchButton` centred in the row. Different heights, different midlines and different corner radii. | New `RoomCodeRow` (`LiveHomeScreen.kt:306`): a placeholder instead of the floating label, and the row is `height(IntrinsicSize.Min)`. The field is `weight(1f)` with at least 56 dp height. The button is `fillMaxHeight` with at least 96 dp width. Both have 16 dp corners and an 8 dp gap. The hint/error is one always-present line under the row, so the button never moves. Input is cleaned (`cleanRoomCode`: drops spaces, dashes and non-ASCII, upper-cases, max 12) and validated (`isValidRoomCode`). Join is throttled. | **PASS** (Robolectric: same height, same midline within 1 px, ≥96 dp button, 8 dp gap, for empty, 2-char, 6-char and 16-char-pasted input, Light and Dark, 1.0x and 1.3x) |
| 4 | Photo Send/Cancel hidden off-screen (chat and mid-call) | The preview was a Compose `Dialog` (`SessionScreen.kt:777`). Dialog windows don't receive the activity's edge-to-edge insets, so `navigationBarsPadding()` inside it was 0 while the window could extend under the gesture/3-button bar. On tall phones and with long screenshots the action row ended up under the nav bar. Mid-call it sat under the call's SurfaceViews as well. Pre-Android 9 decoding used `MediaStore.getBitmap` at full resolution (OOM risk), and the photo was decoded twice (once for the preview, once to send). | `PhotoPreviewOverlay` (`SessionScreen.kt:811`) is drawn in the activity window above chat or call, padded by `WindowInsets.safeDrawing` (status bar, cutout, nav bar, keyboard). The layout is header, then the photo in `weight(1f)` with `ContentScale.Fit`, then Cancel/Send at ≥56 dp. The photo is prepared once off the main thread (`ChatImages.fromUri` on IO, compress/decode on Default), and that same result is sent. Android 7–8 decode now samples by powers of two (`ChatImages.sampleSize`). The full-screen viewer was moved the same way. | **PASS** (Robolectric: Cancel and Send fully on screen and ≥48 dp for a 400×4000 screenshot at 1.3x font, and for a 4000×1000 landscape photo). Real nav-bar insets **BLOCKED** (needs device). |
| 5a | Remote flips camera → my own camera disrupted/hidden | Both videos used `SurfaceViewRenderer` (`LiveComponents.kt:47`). SurfaceViews are separate compositor layers outside the view hierarchy. When the partner flips, their stream's resolution changes, the full-screen remote surface is resized and re-layered, and it can cover my picture-in-picture. Their `clip(RoundedCornerShape)` was also ignored. Separately, my preview was always `mirror = true`, so my rear camera was shown mirrored. | New `TextureVideoRenderer` (TextureView + `EglRenderer`), which stacks and clips like any view, so one video can't cover the other. Each `VideoView` is bound to exactly one track. My preview mirrors only for the front camera (`CallMedia.mirrorLocal(facing)`), and the partner's video is never mirrored. `switchCamera()` works on my capturer only, on a serial camera thread, and ignores taps while a flip is in progress. | Logic **PASS** (unit tests); rendering **BLOCKED** (needs two phones) |
| 5b | I turn my camera off → partner's camera turns off / their video hides | The camera button **switched the whole call between audio and video** (`LiveViewModel.kt:556`, `call_switch`). The partner's phone then ran `setVideo(false)` on **their own** camera (`LiveViewModel.kt:678`), and both screens hid video because `showRemoteVideo` depended on the shared `call.mode`. | Strict per-person state: `CallParticipants(local, remote)` + `CallMedia.reduce` (`live/CallMedia.kt`). The camera button changes only my track and capturer (`RtcSession.setCamera`), keeps audio flowing, and sends `media_state {video, audio, facing}`. The server rebuilds that message and stamps it with `senderId`/`sessionId`. The receiver applies it only to the partner's slot, and only if the sender and session match (`Protocol.parseMediaState`), so echoes and old sessions are ignored. Remote video shows when *their* `videoEnabled` is true; otherwise their avatar and "X's camera is off". Billing: turning a camera on in an audio call still upgrades to the video rate; it drops to audio only when **both** cameras are off. A `call_mode: audio` from an older app no longer turns my camera off. | Logic **PASS** (unit + e2e through the real server); on-device **BLOCKED** |

### Newly found and fixed

| Issue | Where | Fix | Status |
|---|---|---|---|
| Camera start/stop (`stopCapture` blocks up to ~1 s) and hang-up cleanup ran on the UI thread | `RtcSession.setCamera`, `close` | All camera work runs on one serial background executor, in order. Rapid taps queue instead of racing. The camera is released after queued work, so the indicator always goes off. | PASS (code), device BLOCKED |
| Failed messages could not be retried; text sent while offline was silently dropped | `LiveViewModel.sendChat` | Every outgoing text/photo/voice note is kept until the server echoes it. If not confirmed within 15 s, or if sending fails, the bubble shows "Not sent · Tap to retry". | PASS (compile + unit), device BLOCKED |
| Photo/voice uploads had no retry | `LiveViewModel` | Up to 3 tries on network errors, exponential backoff with jitter. | PASS |
| WebSocket reconnect backoff had no jitter (all phones reconnect in lockstep after a server restart) | `LiveSocket.scheduleReconnect` | `Backoff.delayMs`: exponential, capped at 15 s, jittered between half and the full ceiling. | PASS (unit) |
| Received photos decoded on the main thread | `MediaCache.putImage` | Decoding moved to `Dispatchers.Default`. | PASS |
| No debounce on Join, Send, Start, call, camera, flip, mute, speaker, end | various | `rememberThrottled` / `TapThrottle` (one action per 400–1000 ms window, depending on the control). | PASS (unit: 5 taps → 1 action) |
| Touch targets under 48 dp (chat header icons 44, composer icons 42, call top buttons 44) | `SessionScreen`, `CallScreen` | 48 dp | PASS (code) |
| Two lint **errors**: `LocalContext` cast to `Activity` | `AppNavigation.kt`, `LiveComponents.kt` | `LocalActivity` | PASS (lint: 0 errors) |
| Matchmaking screen could clip at 1.3x font on small phones | `MatchmakingScreen` | Scrollable column | PASS (code) |
| Screenshots blocked, so UI problems couldn't be reported | `MainActivity` | **Temporarily off, as requested**: `BuildConfig.SCREENSHOT_BLOCKING` (default `false`) is the master switch, and Settings shows the toggle disabled with a note. To re-enable, set `SCREENSHOT_BLOCKING=true` in `.env` and rebuild. | PASS (build) |

---

## 2. Unique theme preservation

No colour, gradient, shape language, animation or brand token was changed: `ui/theme/Color.kt`, `Theme.kt` and `Type.kt` are untouched. The violet gradient (`VioletGradient`), Violet300 selected strokes, glow shadows, press-to-96% scale, ripples and the obsidian/off-white surfaces are as before. Geometry was the only thing changed:

* chip and mode-card stroke is now 1.5 dp in every state (was 1 dp off / 2 dp on), and the colour still distinguishes states;
* selected labels keep SemiBold instead of jumping Medium→Bold;
* new screens (person screen, invite card, photo preview) are built only from existing components (`OuchButton`, `Avatar`, `IdentityBadge`, Material cards on the existing scheme).

Contrast: text tokens are unchanged (light `#16141F` on `#F6F6FB`/`#FFFFFF`, dark `#F1EFF8` on `#0D0C12`/`#16151D`; both far above 4.5:1). White on the violet gradient is ≥4.5:1 at the `#7C3AED` end. New overlays use white on black (photo preview) or white on `rgba(0,0,0,.45)` pills over video.

---

## 3. Screen-by-screen audit

Light/Dark here means colour-only switching with identical geometry. "Measured" = Robolectric layout test. "Code" = reviewed and fixed in code, not run on a device.

| Screen / modal | Light | Dark | Geometry parity | 360 dp / tall | Font 1.3x | Keyboard & insets | Notes | Status |
|---|---|---|---|---|---|---|---|---|
| Onboarding (nickname, DOB mask, picker) | ✓ | ✓ | code | code | code | Scaffold insets | untouched; DOB tests pass | BLOCKED (visual) |
| Live setup (identity, country) | ✓ | ✓ | via `SelectChip` fix | code | code | Scaffold | chips now fixed-geometry | SIMULATED |
| **Live home** (modes, filters, Start, room code) | measured | measured | **measured** | 360 measured | **measured** | Scaffold + scroll | Join row fixed (bug 3); mode cards/identity chips equal height | **PASS** |
| Matchmaking: searching / room code / **inviting** | ✓ | ✓ | n/a | code | scroll added | `systemBarsPadding` | new "Ringing…" state for talk-again | SIMULATED |
| **Incoming talk-again card** (new) | ✓ | ✓ | n/a | code | code | AlertDialog | Accept asks for mic/camera first | BLOCKED (visual) |
| Chat (header, ticks, emoji, photos, voice, composer) | ✓ | ✓ | n/a | code | code | `imePadding` + nav bar, `adjustResize` | 48 dp icons; failed → tap to retry | BLOCKED (visual) |
| **Photo preview** (chat & mid-call) | measured | measured | n/a | 360 measured | **measured** | `safeDrawing` | bug 4 | **PASS** (layout) / BLOCKED (real insets) |
| Full-screen photo viewer | ✓ | ✓ | n/a | code | n/a | `safeDrawing` | moved out of Dialog | SIMULATED |
| Call screen: incoming / outgoing / active / reconnecting | fixed dark call palette | same | n/a | code | code | status/nav bar padding | per-person video, camera-off pill, muted pill | BLOCKED |
| Session ended | ✓ | ✓ | n/a | code | code | Scaffold | untouched | BLOCKED (visual) |
| **Recent calls** | ✓ | ✓ | n/a | code | code | Scaffold | rows tappable, scroll kept on back (saveable list state), long names ellipsize | SIMULATED |
| **Person screen** (new) | ✓ | ✓ | equal-height action row | code | code | Scaffold | old rows (no id) explain why they can't be invited | SIMULATED |
| Wallet (+ top-up) | ✓ | ✓ | code | code | code | Scaffold | untouched; tests pass | BLOCKED (visual) |
| **Profile** | measured | measured | **measured identical** | 360 measured | **measured** | Scaffold | bug 1 | **PASS** |
| Settings | ✓ | ✓ | n/a | code | code | Scaffold | switch rows 48 dp; screenshot toggle note | SIMULATED |
| Country picker, Report, Leave, Clear recents dialogs | ✓ | ✓ | n/a | n/a | n/a | AlertDialog | untouched | BLOCKED (visual) |
| Snackbars | ✓ | ✓ | n/a | n/a | n/a | above composer in session | untouched | BLOCKED (visual) |

---

## 4. Video call and per-person state isolation

**Pipeline, end to end.** The camera button calls `CallScreen.toggleCamera`, then `LiveViewModel.toggleVideo`, then `RtcSession.setVideo/setCamera`, which works only on my `videoTrack.setEnabled` and capturer. `CallMedia.reduce(LocalCamera)` updates my slot, and `onLocalMedia` sends `signal{kind: media_state}`. The server rebuilds it (`live.ts`, `media_state` branch) with the real `senderId` and `sessionId`. On the partner's phone, `LiveViewModel.onSignal` calls `Protocol.parseMediaState(data, expectedSender = peer.id, sessionId, myId)`, then `RtcSession.applyRemote(Remote(state))`, which updates the remote slot only. Their `CallScreen` then shows my avatar and "X's camera is off".

| Signalling key | Sent by | Meaning | Receiver rule |
|---|---|---|---|
| `kind: "media_state"` | the person whose camera/mic changed | their own state only | ignored unless `senderId == partner id`, `sessionId == current session`, `senderId != my id` |
| `video` (bool) | | their camera on/off | drives only their tile |
| `audio` (bool) | | their mic on/off | shows "X is muted" pill; never touches my mic |
| `facing` (`front`/`rear`) | | their camera direction | informational; never changes my mirroring |
| `senderId`, `sessionId` | **server-stamped** | who and which session | client-sent values are overwritten (server test proves a spoofed `senderId` is replaced) |

**Tracks and renderers.** `localVideo` is the track from my capturer and goes only to the PiP `VideoView(name = "local")`. `remoteVideo` comes from `onTrack` and goes only to the full-screen `VideoView(name = "remote")`. Each `VideoView` adds its sink in a `DisposableEffect(track, renderer)` and removes it on change or exit. `switchCamera()` uses `CameraVideoCapturer.switchCamera` on my capturer: same track, same sender, no `replaceTrack` or renegotiation needed, nothing remote touched.

**Mirroring.** Mine: front mirrored, rear not (`CallMedia.mirrorLocal`). Partner's: never mirrored on my phone (`CallMedia.MIRROR_REMOTE = false`); their facing never changes my preview.

**Sibling controls.**

| Control | Isolation | Debounce | Status |
|---|---|---|---|
| Mute/unmute | `setMic` → my audio track only, `media_state.audio` | 400 ms | PASS (unit) |
| Speaker/earpiece | local `AudioManager` routing only | 400 ms | code; BLOCKED on device |
| Bluetooth headset | not handled explicitly (Android routes to BT when connected, using `setCommunicationDevice` on S+) | | **debt**, BLOCKED |
| Audio→video | my camera on + `call_switch(video)` for billing; partner's camera unaffected (they get a prompt) | 700 ms | PASS (unit) |
| Video→audio | my camera off only; rate drops only when both cameras are off | 700 ms | PASS (unit) |
| Flip | my capturer only, serial thread, ignores taps mid-flip | 700 ms + in-flight guard | PASS (unit), BLOCKED device |
| Background/foreground | unchanged: no foreground service, so calls stop in the background (README already says so) | | **debt**, BLOCKED |
| Hang-up | throttled 1 s; `close()` disposes the peer, then stops/disposes the camera on the camera thread; `KeepScreenOn` cleared on dispose | 1 s | code; BLOCKED device |
| Permission denied | existing messages; person screen offers **Open Settings** | | code |

---

## 5. Engineering standard compliance

| Pillar | Findings | Fixed now | Remaining debt |
|---|---|---|---|
| 1. Async and bounded concurrency | `stopCapture`/`startCapture`/dispose on main; received photo decode on main; pre-P full-res decode | single-thread camera executor; Default/IO dispatchers for decode/compress; sampled decode | `MediaCache.putVoice` copies a small file on the caller thread (voice notes are ≤ a few hundred KB) |
| 2. Errors and timeouts | no timeout on unconfirmed messages; silent drop when offline | 15 s echo timeout → FAILED + retry; typed `LiveApiException` codes drive retry decisions; server error codes for invites (`peer_offline`, `peer_busy`, `peer_unknown`, `peer_unavailable`, `invite_gone`) | existing: server-side `mediaConnectTimeoutMs`, OkHttp 15/20 s timeouts, 60 s connect watchdog |
| 3. Backoff and debounce | reconnect without jitter; no upload retry; no tap debounce | jittered backoff; 3-try upload backoff; throttling on all money/call/camera actions | room-join retries are manual (a failed join returns to Live with a message) |
| 4. Resource cleanup | SurfaceView layers; camera released on main | TextureView renderers released on dispose; camera released on the serial thread after queued ops; sinks removed on track change | no foreground service / ongoing-call notification (documented) |
| 5. Upgrade-safe persistence | Room v3 with explicit migrations, no destructive fallback | v4: additive `peerId` column + index (`MIGRATION_3_4`); old rows kept with `""` and handled in the UI; theme stays in `user_profile` | no migration test on a device (Room's `MigrationTestHelper` needs instrumentation); chat history is intentionally not stored (privacy design) |

---

## 6. QA use cases

| ID | Category | Preconditions | Steps | Expected (functional parity + OuchLive theme) | Actual result | Status |
|---|---|---|---|---|---|---|
| QA-01 | Profile light/dark geometry | Signed in, live account | Open Profile in Light; switch to Dark; back to Light; cold-start in each | Every element keeps the same position and size; only colours change | Robolectric: all element bounds identical Light→Dark→Light at 1.0x and 1.3x (360 dp). The same test fails on the old chip. | PASS (layout), BLOCKED (on-device cold start) |
| QA-02 | App-wide spacing/theme | — | Walk every screen in §3 | 16 dp gutters, 8/12/16/24 spacing, equal-height siblings, violet theme intact | Code audit + measured Live and Profile | SIMULATED |
| QA-03 | Sizes, nav modes, 1.3x font | 360 dp and 411 dp; gesture and 3-button | Open Live, Profile, photo preview | No clipping or overlap; buttons ≥48 dp | 360 dp and 1.3x measured for Live/Profile/photo preview | SIMULATED; nav-bar modes BLOCKED |
| QA-04 | Recents → person | Have finished incoming, outgoing, missed, audio, video, room-code sessions | Tap each row | Opens that person's screen by stable id; back returns to the same scroll position | Navigation wired; id round-trip verified e2e (`matched.peer.id == partner's id`) | PASS (data), BLOCKED (UI) |
| QA-05 | Person → private session | Partner online | Tap Message / Voice / Video | Partner's phone rings with Accept/Decline; on accept a `direct` session opens with chat, emoji, photos, voice notes, voice/video calls | Server: invite, accept, decline, timeout, cancel all pass; e2e through app client code passes | PASS (protocol), BLOCKED (UI) |
| QA-05b | Unknown/offline/blocked peer | Old row, offline partner, blocked partner | Tap actions | Clear message, nothing breaks | Server returns `peer_offline` / `peer_unavailable` / `peer_unknown` (tested); old rows show an explanation and disabled buttons | PASS (server), SIMULATED (UI) |
| QA-06 | Join row alignment | Live tab | Empty, short, standard, very long (pasted 16) code; 1.0x / 1.3x; Light/Dark | Same height, same midline, fixed gap, button never moves | Measured: all pass within 1 px | PASS |
| QA-07 | Code validation and debounce | Live tab | Type `" ab 12-cd "`; tap Join 5 times fast; 3-char code + Go | Cleaned to `AB12CD`; one join; error line under the row | Unit tests: cleaning, validation, 5 taps → 1 action | PASS |
| QA-08 | Photo preview in chat | In a session | Pick portrait, landscape, 400×4000 screenshot, 50 MP photo; keyboard open | Photo fits; Cancel/Send always visible, ≥48 dp | Measured for tall and landscape at 1.3x; sampled decode unit-tested | PASS (layout), BLOCKED (real nav bar/keyboard) |
| QA-09 | Photo preview mid-call | In an audio and a video call | Minimise call → attach photo | Overlay above everything; buttons above the nav bar | Overlay is drawn in the activity window with `safeDrawing`; videos are TextureViews, so they can't draw over it | SIMULATED, BLOCKED (device) |
| QA-10 | Picker cancel / denial / failure | — | Back out of picker; deny camera; airplane mode then Send | Nothing sent on cancel; clear message on denial; bubble "Not sent · Tap to retry"; tap resends | Code paths in place; retry/backoff logic unit-tested | SIMULATED |
| QA-11 | My flip front→rear→front | Video call | Flip twice | Smooth; front mirrored, rear not; partner unaffected | `mirrorLocal` and isolation unit-tested | SIMULATED, BLOCKED (device) |
| QA-12 | Partner flips | Video call | Partner flips | My preview stays visible and mirrored; only their tile changes | Reducer test: remote facing never changes local; TextureView removes the layering cause | SIMULATED, BLOCKED (device) |
| QA-13 | My camera off/on | Video call | Turn mine off, then on | Only mine stops; partner sees my avatar; their camera stays live; audio continues | Unit + e2e (`media_state` stamped and applied to the sender only) | SIMULATED, BLOCKED (device) |
| QA-14 | Partner camera off/on | Video call | Partner turns theirs off/on | Only their tile shows "camera is off"; mine keeps sending | Unit | SIMULATED, BLOCKED (device) |
| QA-15 | 5 rapid flips/toggles | Video call | Tap flip ×5, camera ×5 | No race, freeze or crash; ends in the last requested state | Throttle + in-flight guard + serial executor; reducer ends correctly after 5 toggles (unit) | SIMULATED, BLOCKED (device) |
| QA-16 | Mute and speaker isolation | Call | Mute; partner mutes; toggle speaker | Each mute affects only that person; partner sees "X is muted" | Unit | SIMULATED, BLOCKED (audio routing) |
| QA-17 | Permissions denied | Fresh install | Deny mic/camera for a call; permanently deny | Clear message; person screen offers Settings | Code | BLOCKED |
| QA-18 | Background / lock during call | Video call | Home, lock, return | Documented limitation: calls stop in the background (no foreground service) | Unchanged | BLOCKED (known debt) |
| QA-19 | Network loss | In a session | Toggle airplane mode | Socket reconnects with jittered backoff; ICE restart; session ends cleanly after grace | Backoff unit-tested; reconnect paths unchanged and covered by server tests | SIMULATED |
| QA-20 | Hang-up cleanup | Video call | End; partner drops | Camera indicator off, no stuck screen-on, renderers released | Code: TextureView release + camera dispose on serial thread | BLOCKED (indicator needs device) |
| QA-21 | Cold restart / upgrade | v1.0 (vc2) installed with recents | Install vc3 over it | Recents, theme, account kept; old rows open but can't be invited | Additive migration 3→4, no destructive fallback | SIMULATED, BLOCKED (real upgrade) |
| QA-22 | Offline mode | No network | Open Live and a person screen | "Offline. We'll reconnect automatically."; actions disabled | Code | SIMULATED |
| QA-23 | Logcat stability | — | Run all of the above with logcat | No FATAL, ANR or StrictMode violations | Not run (emulator skipped) | BLOCKED |
| QA-24 | Two-phone final check | Two phones, two accounts, both online, this AAB/APK | see below | | | BLOCKED (to do) |

### QA-24: two-phone checklist

Use phone **A** and phone **B** on different networks (Wi-Fi + mobile data), both on this build.

1. A and B connect by room code (video). On A: flip ×2. B's screen shows A's rear then front camera; **B's own preview never disappears, and B's preview stays mirrored** (front).
2. On B: flip. A's PiP stays visible; A's preview mirroring doesn't change.
3. On A: camera off. **A's audio continues**; B shows A's avatar + "A's camera is off"; **B's own camera keeps running and A still sees B's video**. A: camera on. No black frame >1 s, no freeze.
4. On B: camera off then on. Same, mirrored roles.
5. Both cameras off → the rate line shows the audio rate; one camera on → video rate.
6. A: mute. B sees "A is muted"; B's mic unaffected. Speaker/earpiece on each phone, plus a Bluetooth headset if available.
7. A: 5 rapid flips, then 5 rapid camera toggles. No crash; final state matches the last tap.
8. In the call, minimise → attach a long screenshot → **Cancel and Send are both visible above the nav bar** (gesture nav and 3-button nav), keyboard open and closed. Send. B receives it.
9. End call from A. Camera indicator (green dot) disappears on both within 2 s; the screen can sleep again.
10. Recents on A → tap B's row → Video. B gets the ringing card → Accept → video session. Repeat with Decline, with no answer (30 s), and with B offline.
11. Profile on both: Light → Dark → Light; force-stop and reopen in each mode. Nothing moves.
12. Live tab: Join row with empty / `AB` / `ABCDEF` / pasted long code, font size at maximum in system settings.
13. `adb logcat *:E` throughout: no `FATAL EXCEPTION`, `ANR`, `SIGABRT`, `StrictMode`.
14. Upgrade: install the old vc2 AAB/APK with some recents, then this build over it. Recents remain; old rows show the "older version" note.

---

## 7. Files changed, commands, results

**Server** (`server/`): `src/live.ts` (`peer.id` in `matched`; `media_state` relay with server-stamped sender/session; `direct_invite` / `direct_accept` / `direct_decline` / `direct_cancelled` with ring timeout and cleanup on disconnect/search/match), `src/store.ts` (`haveMet`, `sessions_pair` index), `test/live.test.ts` (+4 tests), `README.md`.

**App**: `live/CallMedia.kt` (new), `live/RtcSession.kt`, `live/Protocol.kt`, `live/LiveModels.kt`, `live/LiveSocket.kt`, `live/ChatMedia.kt`, `domain/TapThrottle.kt` (new: `TapThrottle`, `Backoff`), `ui/components/TextureVideoRenderer.kt` (new), `ui/components/LiveComponents.kt`, `ui/components/Tactile.kt`, `ui/screens/ProfileScreen.kt`, `ui/screens/RecentsScreen.kt`, `ui/screens/PeerProfileScreen.kt` (new), `ui/screens/SettingsScreen.kt`, `ui/screens/live/LiveHomeScreen.kt`, `ui/screens/live/SessionScreen.kt`, `ui/screens/live/CallScreen.kt`, `ui/screens/live/MatchmakingScreen.kt`, `ui/screens/live/IncomingInviteDialog.kt` (new), `ui/AppNavigation.kt`, `ui/viewmodel/LiveViewModel.kt`, `data/Entities.kt`, `data/Daos.kt`, `data/AppDatabase.kt`, `MainActivity.kt`, `app/build.gradle.kts` (versionCode 3, versionName 1.0.1, `SCREENSHOT_BLOCKING`, Robolectric), `gradle/libs.versions.toml`, `.env.example`, `README.md`.

**Tests added**: `CallMediaIsolationTest` (9), `TalkAgainAndInputTest` (7), `ui/LayoutParityTest` (8, Robolectric), e2e `recentCallTalkAgainAndPerPersonCameraState`.

| Command | Result |
|---|---|
| `cd server && npm run typecheck` | clean |
| `cd server && npm test` | **45/45 pass** (was 41) |
| `E2E_SERVER_URL=http://127.0.0.1:18090 gradle assembleDebug testDebugUnitTest lintDebug` | BUILD SUCCESSFUL; **70/70 app tests pass** (unit 52, layout 8, app↔server e2e 10); lint **0 errors**, 27 warnings (dependency-version notices, unused resources, two pre-existing "condition always true") |
| `gradle bundleRelease` with the upload keystore | signed AAB, cert SHA-256 `BD:6B:38:CC:…:9F:05:2D` (matches `ouchlive-upload.jks`), package `com.ouchlive.app`, 1.0.1 (3) |
| Emulator | **not run** (skipped at the person's request; no KVM on this machine) |

**Deploy note:** the talk-again buttons and the camera-off placeholder need the updated server. Until it is deployed on Render, an old server drops `media_state`, so when someone turns their camera off the other phone shows a black or frozen frame instead of their avatar. Cameras are still isolated: nobody's camera is turned off by the other person. An old server also answers `direct_invite` with `unknown_type`; the app shows that message and returns to Live.
