package com.example.ytsaver

object MediaClassification {
    private val quranTerms = Regex("""(?i)(?<![a-z0-9])(qur['’]?an|surah?|recitation|tilawah|tilawat|qari|ayat|ayah)(?![a-z0-9])""")
    private val arabicQuranTerms = Regex("القرآن|قرآن|تلاوة|ترتيل|سورة|سوره|آيات|آية|المصحف")

    fun isQuranRecitation(vararg values: String?): Boolean =
        values.filterNotNull().any { quranTerms.containsMatchIn(it) || arabicQuranTerms.containsMatchIn(it) }
}
