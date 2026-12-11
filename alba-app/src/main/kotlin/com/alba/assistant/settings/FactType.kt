package com.alba.assistant.settings

/**
 * Typed memory (Master Prompt P3): every remembered fact is
 * classified deterministically — no model call, no guessing
 * beyond transparent keywords — so the Memory screen groups
 * what she knows and Hassan can review it by kind.
 */
enum class FactType {
    IMPORTANT, PERSONAL, PREFERENCE, GENERAL;

    companion object {
        private val importantHints = listOf(
            "مهم", "ضروري", "موعد", "عيد ميلاد", "ذكرى", "دواء", "حساسية",
            "important", "deadline", "birthday", "allergy", "medicine",
            "important", "anniversaire", "allergie", "médicament",
        )
        private val preferenceHints = listOf(
            "يحب", "يفضل", "يعشق", "يكره", "لا يحب", "المفضل", "كنبغي", "كيعجبني",
            "likes", "loves", "prefers", "hates", "favorite", "favourite",
            "aime", "préfère", "déteste", "favori",
        )
        private val personalHints = listOf(
            "اسمه", "يسكن", "يعمل", "عمره", "أخوه", "أخته", "صديقه", "حبيبته",
            "زوجته", "عائلته", "مدينته", "ساكن", "خدام",
            "lives", "works", "brother", "sister", "friend", "girlfriend",
            "wife", "family", "habite", "travaille", "frère", "sœur", "ami",
        )

        fun classify(fact: String): FactType {
            val lower = fact.lowercase()
            return when {
                importantHints.any { it in lower } -> IMPORTANT
                preferenceHints.any { it in lower } -> PREFERENCE
                personalHints.any { it in lower } -> PERSONAL
                else -> GENERAL
            }
        }
    }
}
