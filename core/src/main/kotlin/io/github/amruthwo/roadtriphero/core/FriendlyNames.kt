// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.amruthwo.roadtriphero.core

/** LocalSend-style default names, e.g. "Clever Grape". Deterministic per device id. */
object FriendlyNames {
    private val adjectives = listOf(
        "Clever", "Happy", "Speedy", "Sunny", "Brave", "Jolly", "Zippy", "Bouncy", "Cosmic", "Fuzzy",
        "Giggly", "Lucky", "Mighty", "Noble", "Peppy", "Quiet", "Silly", "Sparkly", "Swift", "Witty",
    )
    private val nouns = listOf(
        "Grape", "Mango", "Otter", "Panda", "Comet", "Rocket", "Pickle", "Taco", "Koala", "Falcon",
        "Muffin", "Penguin", "Walrus", "Waffle", "Turtle", "Banana", "Dragon", "Pretzel", "Llama", "Robot",
    )

    fun forId(deviceId: String): String {
        val h = deviceId.hashCode().toLong() and 0x7fffffff
        return adjectives[(h % adjectives.size).toInt()] + " " + nouns[((h / adjectives.size) % nouns.size).toInt()]
    }
}
