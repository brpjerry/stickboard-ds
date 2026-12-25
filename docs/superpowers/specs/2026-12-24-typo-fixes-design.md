# Fixing typos

Approved by the owner on December 24, 2026.

**Why:** typing fast with sticks or on a small touchscreen leaves typos. Phone keyboards fix most of them.

**Goals:** fix clear typos without extra presses, with the spell checker the device already has; respect the
personal dictionary; make every fix easy to take back.

**Not goals:** finishing words or guessing the next one (autocomplete comes later), fixing grammar, bundling a
dictionary.

**Must not happen:** changed commands in a terminal, changed passwords or addresses, a real word or a name
replaced by something else without a way back.

## Approaches

| Approach | Trade-off |
|---|---|
| **Fix on space, Backspace takes it back (picked)** | No extra presses; sometimes changes a word that was right |
| Show the fix above the keys, a button applies it | Never surprises; an extra press for every typo |

## Design

- **When:** on space, the word in front of it is checked together with the text before it on the line, because
  the checker needs that to see that "teh" is wrong. The answer takes up to about 0.2 seconds. Letters typed in
  the meantime stay, and after 40 of them the word is left as it is.
- **What is fixed:** a word the checker calls a typo, if its best suggestion is one word and close: one changed,
  missing, extra or swapped letter, or two in words longer than five letters. That keeps "kubectl" from becoming
  "cubicle". A word it knows is only fixed when two neighboring letters are swapped, as in "teh".
- **What is left alone:** words in the personal dictionary, words with digits or with capitals after the first
  letter, parts of addresses and paths, and words the user already took back.
- **Taking it back:** Backspace right after a fix restores the word as typed. It then stays that way until the
  keyboard restarts.
- **Where it's off:** fields for passwords, names, web addresses, email addresses and filtering lists, fields that
  ask for no suggestions, and fields for raw keys such as terminals.
- **Setting:** a switch, on by default.
- **Without a spell checker,** or with it turned off in Android's settings, nothing is fixed.

On the owner's Retroid Pocket Duo, Gboard's checker answered a test app within 0.2 seconds after the first word,
and found "recieve", "definately", "dont", "keybaord" and, inside a sentence, "teh".
