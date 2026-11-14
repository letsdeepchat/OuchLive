# OuchLive QA checklist

Manual checks on two real phones (A and B), ideally one on Wi-Fi and one on mobile data. Automated coverage is noted where it exists; see the Tests section of the main README.

## Theme and feedback
- [ ] Profile → Appearance: switch Light ↔ Dark. The whole app changes at once and stays that way after closing and reopening the app.
- [ ] Every button, chip, card and list row shrinks a little and ripples while pressed.
- [ ] Selected chips (modes, Alpha/Beta/Lambda, wallet amounts) are violet-filled with white text; unselected ones have a thin border. You can tell them apart at a glance in both themes.
- [ ] Live home: Alpha, Beta and Lambda can be selected in any combination; deselecting all disables Start and says "Pick at least one."

## Onboarding (unit-tested: `DobMaskTest`)
- [ ] Typing `05041998` shows `05/04/1998`; backspace removes digits smoothly, never gets stuck on a `/`.
- [ ] The calendar icon opens a date picker limited to 18+ dates; picking fills the field.
- [ ] `31/02/2000` → "That isn't a real date"; a future date and an under-18 date show an error; Continue stays disabled until the date is valid, the nickname is 2–20 characters and the 18+ box is ticked.

## Matching (e2e: `peopleWhoMetByCodeCanStillMeetRandomly`, `randomAudioCall…`)
- [ ] A and B both start Random Chat with filters that include each other: they're matched within a few seconds.
- [ ] Repeat for Random Audio and Random Video.
- [ ] After a room-code session, A and B can still be matched by random search.
- [ ] Denying the microphone/camera shows a clear message and doesn't start a search.

## Chat (e2e: `chatBothWaysWithTypingAndTicks`, `photosAndVoiceNotes…`)
- [ ] Header shows avatar, name, flag and status; "typing…" while the other types, "recording audio…" while they record.
- [ ] Own bubbles are violet with time and ticks: clock → one tick → two ticks → two blue ticks once B has the chat open.
- [ ] Emoji button opens the emoji panel; the input grows up to 5 lines; mic turns into send when there's text.
- [ ] Photo from gallery and from camera: preview first, then sent; tapping it opens full screen with pinch-zoom.
- [ ] Voice note: tap mic, timer runs, trash cancels, send sends; B can play, pause and drag the scrubber.
- [ ] Back arrow during a paid session asks before leaving; leaving ends the session for both.

## Calls (e2e: `videoCallFromChat…`, `declinedAndUnansweredCalls…`, `roomCodeVideoSession…`)
- [ ] From the chat, A taps video: A sees "Ringing…", B sees Accept/Decline. Decline and no-answer (30 s) both return to the chat with a note.
- [ ] After accepting: full-screen call, MM:SS timer starts only once connected, rate shown.
- [ ] Mute, speaker, flip work. Camera button switches video ↔ audio for both and the billed rate follows.
- [ ] Chat button goes back to the chat with a green "return to call" bar; the call keeps going.
- [ ] Red end button: the call stops, billing returns to the chat rate (in-chat calls) or the session ends (random audio/video).
- [ ] Same features in a room-code session.

## Wallet (unit: `TopUpAmountTest`, `CheckoutErrorsTest`; e2e: `walletShows…`)
- [ ] ₹100/200/500/1000 chips select clearly; typing a custom amount deselects them.
- [ ] ₹5 and ₹10 are accepted; below the minimum or above the maximum shows the limit under the field and disables Pay.
- [ ] A cancelled payment says so; a failed payment shows Razorpay's reason; a successful one updates the balance without reopening the screen.
- [ ] History lists credits (+, green), debits (−) and failed or unfinished top-ups with their status.
