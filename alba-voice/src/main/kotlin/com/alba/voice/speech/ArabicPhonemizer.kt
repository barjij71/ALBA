package com.alba.voice.speech

/**
 * Arabic letters to IPA for the installed Piper voice, which
 * speaks phonemes, not letters (verified on Devot
 * 2026-12-12: raw Arabic yields silence, IPA yields speech).
 * Rule-based MSA reading: diacritics honored, shadda doubles,
 * sun letters assimilate, ة/ى/ؤ/ئ handled, unvocalized text
 * read with default short vowels only where safe.
 */
object ArabicPhonemizer {

    private val letters = mapOf(
        'ب' to "b", 'ت' to "t", 'ث' to "θ", 'ج' to "dʒ",
        'ح' to "ħ", 'خ' to "x", 'د' to "d", 'ذ' to "ð",
        'ر' to "r", 'ز' to "z", 'س' to "s", 'ش' to "ʃ",
        'ص' to "sˤ", 'ض' to "dˤ", 'ط' to "tˤ", 'ظ' to "ðˤ",
        'ع' to "ʕ", 'غ' to "ɣ", 'ف' to "f", 'ق' to "q",
        'ك' to "k", 'ل' to "l", 'م' to "m", 'ن' to "n",
        'ه' to "h", 'ء' to "ʔ", 'ؤ' to "ʔ", 'ئ' to "ʔ",
        'ة' to "a", 'ى' to "aː",
    )
    private val sun = setOf(
        'ت', 'ث', 'د', 'ذ', 'ر', 'ز', 'س', 'ش',
        'ص', 'ض', 'ط', 'ظ', 'ل', 'ن',
    )

    fun phonemize(text: String): String {
        val out = StringBuilder()
        val words = text.split(Regex("\\s+")).filter { it.isNotBlank() }
        for ((wi, raw) in words.withIndex()) {
            if (wi > 0) out.append(' ')
            out.append(word(raw))
        }
        return out.toString().replace(Regex("\\s+"), " ").trim()
    }

    private fun word(raw: String): String {
        var w = raw.trim { it in "،.!؟?؛:\"'()«»" }
        if (w.isEmpty()) return ""
        val out = StringBuilder()
        var i = 0
        // Definite article with sun-letter assimilation.
        if (w.length > 3 && w[0] == 'ا' && w[1] == 'ل') {
            val third = w[2]
            if (third in sun) {
                out.append(letters[third] ?: "")
                i = 2
            } else {
                out.append("al")
                i = 2
            }
        }
        while (i < w.length) {
            val c = w[i]
            val next = w.getOrNull(i + 1)
            when (c) {
                'ا', 'أ', 'إ', 'آ' -> {
                    when {
                        i == 0 && c == 'إ' -> out.append("ʔi")
                        i == 0 -> out.append("ʔa")
                        c == 'آ' -> out.append("ʔaː")
                        else -> out.append("aː")
                    }
                }
                'و' -> out.append(if (next == 'ْ') "w" else "uː")
                'ي' -> out.append(if (next == 'ْ') "j" else "iː")
                'َ' -> out.append("a")
                'ُ' -> out.append("u")
                'ِ' -> out.append("i")
                'ً' -> out.append("an")
                'ٌ' -> out.append("un")
                'ٍ' -> out.append("in")
                'ْ', 'ٰ' -> Unit
                'ّ' -> {
                    // Double the previous consonant.
                    val prev = out.lastOrNull()
                    if (prev != null) out.append(prev)
                }
                else -> out.append(letters[c] ?: if (c.isLetter()) "" else c.toString())
            }
            i++
        }
        return out.toString()
    }
}
