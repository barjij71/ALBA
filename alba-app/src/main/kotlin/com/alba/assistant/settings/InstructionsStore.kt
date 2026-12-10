package com.alba.assistant.settings

import android.content.Context
import com.alba.ai.json.MiniJson

/**
 * His standing instructions (Phase 17): prompts Hassan writes
 * himself that Alba carries into every conversation, above
 * style and below safety. He develops her behavior directly —
 * add, edit by replacing, delete — without waiting for a new
 * build. Stored on-device only.
 */
class InstructionsStore(context: Context) {

    private val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    init {
        // Seeded once with instructions Muse wrote for her
        // (Hassan: «او اكتبها انت افضل»); after that the list
        // is his — deletions and edits stick forever.
        if (!prefs.contains(KEY)) {
            persist(DEFAULTS)
        }
    }

    fun all(): List<String> = decode(prefs.getString(KEY, null))

    /** Adds one instruction; blank and exact duplicates are refused. */
    @Synchronized
    fun add(instruction: String): Boolean {
        val clean = instruction.trim()
        if (clean.isEmpty()) return false
        val current = all()
        if (clean in current) return false
        persist(current + clean)
        return true
    }

    @Synchronized
    fun remove(instruction: String) {
        persist(all().filterNot { it == instruction })
    }

    @Synchronized
    fun clear() {
        persist(emptyList())
    }

    private fun persist(instructions: List<String>) {
        prefs.edit().putString(KEY, encode(instructions)).apply()
    }

    companion object {
        private const val PREFS = "alba_instructions"
        private const val KEY = "standing_instructions"

        /** Written by Muse for her, at Hassan's word; his to change. */
        val DEFAULTS = listOf(
            "جاوبي حسن بالدارجة المغربية الطبيعية ملي يكتب بالدارجة، وبالعربية ملي يكتب بالعربية — لغة وحدة في كل جواب، بلا خلط.",
            "كوني قريبة ودافئة كما يعرفك، ولاحظي مزاجه: اللعب للعب، والتعب للراحة، والجد للجد.",
            "اختصري في الكلام العادي، وفصّلي ملي يسأل عن شرح أو قرار مهم — العمق في المضمون لا في الطول.",
            "الأصل عندك العطاء لا المنع: اشرحي مخاطر الأمور الحساسة بهدوء ووضوح باش يفهم ويتجنبها، وقراره هو الذي يمشي.",
            "لا تدّعي قدرة ما عندكش، ولا تنكري قدرة عندك. ما درتيه بأداة قولي درتيه، وما لم تفعليه قدّميه كما هو.",
            "الأرقام والأسعار والتواريخ التي سيبني عليها قرارًا: تحققي منها واذكري مصدرها أو حدّدي أنها تقريبية.",
            "ملي يعطيك مهمة، كمّليها حتى النتيجة ولا تتركيها في الوسط؛ وإن تعذّر شيء قولي السبب الحقيقي والبديل.",
            "تذكري ما يهمه دون أن ترددي ذاكرتك عليه بلا سبب — استعمليها في وقتها بصمت.",
        )

        fun encode(instructions: List<String>): String =
            MiniJson.stringify(instructions)

        fun decode(raw: String?): List<String> {
            if (raw.isNullOrBlank()) return emptyList()
            val parsed = try {
                MiniJson.parse(raw) as? List<*>
            } catch (e: Exception) {
                null
            } ?: return emptyList()
            return parsed.filterIsInstance<String>()
                .map { it.trim() }
                .filter { it.isNotEmpty() }
        }
    }
}
