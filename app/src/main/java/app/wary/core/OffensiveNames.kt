package app.wary.core

import java.text.Normalizer
import java.util.Locale

// Anyone can name a token, and the newest pools include slurs. Names are folded (compatibility forms, accents and
// invisible characters removed) and read twice: with stand-ins such as 1 for i as letters, and with them as
// separators. Stems count inside a word and short words only whole, so "Spicy" or "Kikeriki" stay; letters spelled
// out one by one are read together.
object OffensiveNames {
    private val STEMS = listOf("nigger", "nigga", "faggot", "wetback", "raghead", "towelhead")

    private val ORDINARY = listOf("snigger", "niggard")

    private val WORDS = setOf(
        "fag", "fags", "kike", "kikes", "spic", "spics", "chink", "chinks",
        "gook", "gooks", "beaner", "beaners", "tranny", "trannies",
    )

    private val STAND_INS = mapOf(
        '0' to 'o', '1' to 'i', '3' to 'e', '4' to 'a', '5' to 's', '6' to 'g', '7' to 't', '9' to 'g',
        '@' to 'a', '!' to 'i', '|' to 'i',
    )

    private val MARKS = Regex("\\p{Mn}+")
    private val INVISIBLE = Regex("\\p{Cf}+")
    private val SEPARATORS = Regex("[^a-z]+")

    fun isOffensive(name: String?): Boolean {
        if (name.isNullOrBlank()) return false
        val folded = fold(name)
        val readings = listOf(folded.map { STAND_INS[it] ?: it }.joinToString(""), folded)
        return readings.any { reading ->
            val words = reading.split(SEPARATORS).filter { it.isNotEmpty() }
            matches(words) || matches(words.map { it.replace('l', 'i') })
        }
    }

    private fun matches(words: List<String>): Boolean = (words + spelledOut(words)).any { word ->
        val rest = ORDINARY.fold(word) { remaining, ordinary -> remaining.replace(ordinary, "") }
        word in WORDS || STEMS.any { it in rest }
    }

    private fun spelledOut(words: List<String>): List<String> {
        val runs = mutableListOf<String>()
        val run = StringBuilder()
        for (word in words + "") {
            if (word.length == 1) {
                run.append(word)
            } else {
                if (run.length > 2) runs += run.toString()
                run.clear()
            }
        }
        return runs
    }

    private fun fold(text: String): String {
        val compatible = Normalizer.normalize(text, Normalizer.Form.NFKC)
        val unaccented = Normalizer.normalize(compatible, Normalizer.Form.NFD).replace(MARKS, "").replace(INVISIBLE, "")
        return unaccented.lowercase(Locale.ROOT)
    }
}
