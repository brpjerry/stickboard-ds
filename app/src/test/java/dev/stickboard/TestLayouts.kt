package dev.stickboard

/** Every keyboard half the app can show, with a name for failure messages. */
val allHalves: Map<String, Half> = mapOf(
    "letters" to Layouts.LETTERS,
    "letters without number row" to Layouts.LETTERS_NO_NUMBERS,
    "symbols" to Layouts.SYMBOLS,
).flatMap { (name, layout) -> listOf("$name, left" to layout.left, "$name, right" to layout.right) }.toMap()
