# Touches around the keys

Approved by the owner on December 24, 2026.

**Why:** on a dual-screen handheld with a keyboard lower than the screen, a touch that just misses the keys
lands on the launcher behind it. Android then sends the controller's input there. Touching a key still types,
but the sticks do nothing and the highlights stay away until the user touches the app.

**Goals:** near misses type the key that was meant; touching a key always makes the sticks work again.

**Not goals:** making likely next letters easier to hit. FUTO Keyboard does that with its dictionary, up to
half a key further, so it belongs with autocomplete.

**Must not happen:** the launcher becoming unusable while the keyboard is open, or the app losing its field.

## Approaches

| Approach | Trade-off |
|---|---|
| Block the whole screen behind the keys | No misses, but the launcher can't be used while typing |
| Only widen the tap zones | Fewer misses, but a deliberate touch on the launcher still strands the sticks |
| **Widen the tap zones and take the controller back (picked)** | A thin strip around the keys no longer reaches the launcher |

## Design

- **Tap zones:** space between keys already belongs to them. A touch up to 24 dp outside a half, about half a
  key, now counts as its nearest key. That covers the outer edges and the middle gap.
- **On the other screen** the window reaches as far above and below the keys, as far as the screen allows. Nothing
  is drawn there. The text strip, when shown, takes the place of the part above.
- **Under the app** the window doesn't grow: above it is the app. With a see-through middle, the 24 dp of the gap
  next to each half type instead of reaching the app.
- **Taking the controller back:** a touch outside the keyboard's window on that screen may have moved the
  controller's focus. After one, unless controller input still arrives through the app, the next touch on the
  keyboard opens an invisible activity on the app's screen that closes at once. That moves the focus there, and
  the app keeps its field. The app is paused for about 50 ms.

The first version made the keyboard's own window focusable instead. When that window gave the focus up, the
launcher behind it got it, Android took the launcher for the app being typed in, and the keyboard closed and
didn't open again until the user switched apps. Adding a focusable window on the app's screen, or making the
empty keyboard window there focusable, didn't move the controller.

The owner's Retroid Pocket Duo (Android 16) showed all of this with taps through its real touch panel.
