# Voice typing implementation plan

> **For agentic workers:** REQUIRED SUB-SKILL: Use superpowers:subagent-driven-development (recommended) or superpowers:executing-plans to implement this plan task-by-task. Steps use checkbox (`- [ ]`) syntax for tracking.

**Goal:** Hold R3 or tap a mic key to type by voice.

**Architecture:** `VoiceInput` runs one recognizer session at a time and reports what it hears.
`DictatedText` keeps the field in step with that. `SpeechServices` finds the service to use, for both the
keyboard and the settings app. The IME connects them; `KeyboardController` maps the controls.

**Tech stack:** Kotlin, `android.speech`, `AudioRecord`; Robolectric for tests. No new dependencies.

**Spec:** `docs/superpowers/specs/2026-12-24-voice-input-design.md`

## Global constraints

- minSdk 29; handing audio over needs API 33. No internet permission.
- Every test has the `// Bugs caught: 0, False positives: 0` comment.
- Always request `EXTRA_PREFER_OFFLINE`, `EXTRA_PARTIAL_RESULTS` and `FORMATTING_OPTIMIZE_QUALITY`.

## Review focus

- An app that sets its text again after every change: no word appears twice (Task 1).
- The app clears the field, or the caret moves, while talking: nothing more is inserted (Task 1).
- A result that arrives after moving to another field: it is not typed there (Task 2).
- The controller disconnects with R3 held: listening ends (Task 2).
- The system language carries extensions such as `en-US-u-mu-celsius`: ask for `en-US` (Task 2).

### Task 1: Keep the field in step with what was heard

**Files:** create `DictatedText.kt`, `DictatedTextTest.kt`.

**Produces:** `class DictatedText(raw: Boolean, charBefore: Char?, connection: () -> InputConnection?)` with
`fun show(done: String, live: String): Boolean`; false once the field no longer ends in the words shown.

- [x] Tests: live words get corrected in place; a space is added after `a` or `.` but not after a space, a
  bracket or at the start; a raw editor gets only `done`; `setsTextAgain` never doubles words; cleared text
  returns false and stays cleared; a field that upper-cases keeps working.
- [x] Implement by deleting from the first difference and committing the rest, without composing text.
- [x] Run, commit.

### Task 2: Listen, and connect the controls

**Files:** create `SpeechServices.kt`, `VoiceInput.kt`, `VoiceTypingTest.kt`; modify `StickBoardIme.kt`,
`KeyboardController.kt`, `KeyboardLayout.kt`, `KeyboardView.kt`, `AndroidManifest.xml`.

**Produces:**
- `SpeechServices.find(context): Found?` with `Found(component: ComponentName, trusted: Boolean)`; order:
  the default, a preinstalled one, Google's (`trusted = false`), else null. `SpeechServices.language(): String`.
- `VoiceInput(context, host)`: `start(handsFree: Boolean)`, `finish()`, `cancel()`, `say(text: String)`,
  `listening: Boolean`, `banner: String?`.
- `KeyType.VOICE`; the mic key sits right of the layer key, and the left space bar gives up its width.

- [x] Tests: hold, talk, release; a pause between sentences; typing while talking; another field; hidden
  keyboard; disconnect; password field; no permission; no service; mic key toggles and stops after 10 s;
  which service is found.
- [x] Implement, run, commit.

### Task 3: Setup and docs

**Files:** modify `SettingsActivity.kt`, `activity_settings.xml`, `README.md`; create `VoiceSetupTest.kt`.

- [x] Test each state of step 4: no service, no permission, not the default, language missing, ready.
- [x] Implement, run all tests and lint, commit.

### Task 4: On the device

- [x] Install over the debug build on the Duo; check hold, release, a terminal and the second screen.
