# StickBoard

An Android keyboard (IME) you type on with a controller's joysticks, in the style of the Steam Deck
keyboard. It's a split layout: the left stick moves a cursor on the left half, the right stick on the
right half, and the matching trigger types the key under that cursor. Touch typing works too.

- **Dual-screen handhelds** (Retroid Pocket Duo, AYN Thor, …): the keyboard is drawn on the bottom
  (smaller) screen while the app stays on the top screen. A setting adds a strip above the keyboard
  showing the text around the caret (off by default, since the field is visible on the top screen).
- **Single-screen handhelds and phones with a controller**: the keyboard sits under the app as usual.

## Controls

| Input | Action |
|---|---|
| Left / right stick | move the cursor on that half |
| L2 / R2 (or L3 for the left side) | type the key under that side's cursor |
| R3 | hold to talk, release to finish (see [Voice typing](#voice-typing)) |
| A | type under the cursor you moved last |
| X | backspace (hold to repeat) |
| Y | space |
| L1 | shift; press twice quickly for caps lock |
| R1 | symbols / letters |
| Start | enter, or the field's action (Go, Send, Done…) |
| D-pad | move the text caret (hold to repeat) |
| B | hide the keyboard |
| Select | dual-screen: move the keyboard between screens; single screen: switch keyboard |

"Swap shoulders and triggers" in settings makes L1 / R1 type, L2 shift and R2 symbols.

There are three stick modes, picked in the settings app:

- **Relative:** the stick steers the cursor; how far you push sets the speed.
- **Trackpad:** each stick position (angle and distance) maps straight to one spot on that half,
  like a finger on the Deck's trackpads. Centered is the middle of the half and full tilt reaches the
  edge, with corners included: the round stick gate is stretched onto the rectangular half with an
  elliptical grid mapping rather than clamped. The highlight sticks to a key until the cursor is
  clearly into the next one. If you let go of the stick and pull the trigger at the same moment, the
  key you were aiming at is still typed.
- **Console:** each stick moves a selection one key at a time in eight directions (up, down, left,
  right and diagonals), like a D-pad on a console keyboard. A push steps once; holding repeats after
  a delay, at a set rate (both adjustable). Moving between rows keeps your column, so going down
  through the space bar and back up returns to the same key.

The settings app also sets cursor speed (relative mode), which screen to use, and keyboard heights.
"Number row" hides the digits above the letters (they stay on the symbols layer) and lets the
other rows grow into the space.
"Keyboard width" sets how much of the screen the two halves cover together; they stay docked to
the left and right edges and the gap in the middle takes up the rest.
When the keyboard on the other screen is shorter than the screen, a drag handle in the middle gap
moves it up or down; the position is remembered.
"See-through middle" removes the backdrop and button guide between the halves. When the keyboard is
under the app, touches in that gap go to the app; on the other screen they're ignored, because
Android blocks touches that pass through another app's overlay.

A touch that just misses the keys, by up to about half a key, counts as the nearest one. On the other
screen that includes a thin strip above and below the keyboard.

## Fixing typos

Space fixes a clear typo in the word before it: "keybaord" becomes "keyboard". Backspace right after that takes
the fix back, and the word then stays as you typed it until the keyboard restarts. Words in Android's personal
dictionary are left alone, and so are words where the suggestion is far from what you typed. Fields for
passwords, names, web addresses, email addresses and filtering lists are never changed, and neither are
terminals. A switch in settings turns it off.

It uses the spell checker chosen in Android's settings, usually the one that comes with Gboard, so that app gets
to see the line you are typing, up to the word it checks. Without one, nothing is fixed.

## Voice typing

Hold R3 and talk, or tap the mic key to start and again to stop. The words appear in the field as you speak
and may still be corrected until you finish a sentence. Terminals can't take corrections, so they get whole
sentences. Typing something stops it, and it is off in password fields.

It uses the device's own speech service, offline, in the system language; StickBoard itself has no access to
the internet. Step 4 in the settings app walks through what is missing:

- a speech service: [Speech Recognition & Synthesis](https://play.google.com/store/apps/details?id=com.google.android.tts)
  from Google, if the device came without one
- the microphone permission
- the default speech service. Android only lets a service hear anything if it came with the device or is the
  default, so with one you installed yourself, run this once from a computer:

  ```sh
  adb shell settings put secure voice_recognition_service com.google.android.tts/com.google.android.apps.speech.tts.googletts.service.GoogleTTSRecognitionService
  ```
- your language, as a download for offline use (English is about 60 MB)

## Install

Signed APKs are on the [Releases](https://github.com/brpjerry/stickboard-ds/releases) page.
Install one, open StickBoard and follow its setup steps.

## Build

Needs JDK 17 or newer and the Android SDK (set `sdk.dir` in `local.properties` or `ANDROID_HOME`):

```sh
./gradlew :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb shell ime enable dev.stickboard/.StickBoardIme
adb shell ime set dev.stickboard/.StickBoardIme
adb shell appops set dev.stickboard SYSTEM_ALERT_WINDOW allow   # dual-screen only
```

CI builds every pull request and push to `main`; pushing a version tag publishes a signed
release. See [docs/releasing.md](docs/releasing.md).

## How the dual-screen part works

Android always puts the IME window on the screen of the focused text field. On a dual-screen device
StickBoard leaves that window empty and draws the keyboard in a non-focusable overlay on the other
screen. That needs the "display over other apps" permission, and the overlay never takes focus, so
the field on the top screen keeps receiving input.

Touching something behind the keyboard, such as a launcher, makes Android send the controller's input there.
The next touch on the keyboard brings it back by opening an invisible activity on the app's screen, which
closes at once. The app is paused for a moment, about 50 ms, when that happens.

Meanwhile the empty window takes no space from the app. On Android 15 and newer it also hides the
hide-keyboard and switch-keyboard buttons that gesture navigation puts there: use B or the back gesture
to hide the keyboard. Android's gesture handle stays, because apps can't hide it while a keyboard is open.

Apps that can hide other apps' overlays (Settings, the permission controller, Play sign-in) would make
that overlay invisible. For those apps the keyboard goes under the app instead.
