# Voice typing

Approved by the owner on December 24, 2026.

**Why:** long text is slow with sticks. Voice typing should work without leaving StickBoard, with the
keys on either screen.

**Goals:** hold a button, talk, and see the words in the field as you speak; keep StickBoard's controls
and its lack of internet permission.

**Not goals:** bundling a speech engine, voice commands, choosing a language in StickBoard (it follows
the system language).

**Must not happen:** words typed twice or into the wrong field, the microphone left on, dictation in a
password field.

## Approaches

| Approach | Trade-off |
|---|---|
| Switch to a separate voice keyboard | Small, but leaves StickBoard's controls and second screen |
| **Android's speech service (picked)** | Small and offline-capable; needs a speech service on the device |
| Engine inside StickBoard (sherpa-onnx) | Works everywhere; up to 55 MB library plus a model download |
| Send audio to a server | Needs a network and internet permission |

The owner picked Android's speech service after it transcribed speech correctly on their Retroid Pocket
Duo (Android 16) from a test keyboard over another app.

## Design

- **Controls:** hold R3 to talk, release to finish. R3 no longer types; L3 still does. A mic key on both
  layers starts and stops with a tap, and stops by itself after 10 seconds without new words.
- **Text:** words appear in the field while you speak and may be corrected until each sentence is final.
  Fields that only take raw keys, such as terminals, can't be corrected, so they get finished sentences.
  A space goes in front when the text before the caret needs one.
- **On the keyboard:** a banner shows "Listening…", then the latest words, or why it didn't work.
- **Typing while talking** keeps the words so far and stops listening. So do hiding the keyboard, moving
  to another field, and the app changing the text. Losing the controller counts as releasing R3.
- **Password fields:** voice typing is off.
- **Setup:** a fourth, optional step in the settings app handles whatever is missing: speech service,
  microphone permission, default service, or offline language.

## What the device tests showed

- Android lets a speech service use the microphone only if it came with the device or is the default
  (`voice_recognition_service`). Google's service from the Play Store is neither at first: its recording
  is silenced, and it refuses audio it is handed (error 9). Changing the default takes
  `adb shell settings put secure voice_recognition_service <service>`.
- When the keyboard records and hands the audio over (`EXTRA_AUDIO_SOURCE`, Android 13), a whole
  three-sentence test came through; when Google recorded, only part of it did. Before Android 13, Google
  has to record.
- `EXTRA_SEGMENTED_SESSION` with `EXTRA_AUDIO_SOURCE` keeps a session going through a 3 second pause and
  gives the last word 0.2 seconds after the audio ends.
- Google adds punctuation with `EXTRA_PREFER_OFFLINE` and `EXTRA_ENABLE_FORMATTING`, not without
  `EXTRA_PREFER_OFFLINE`. Offline also keeps speech on the device, so StickBoard always asks for it.
