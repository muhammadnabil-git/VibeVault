package com.example.ytsaver

import java.net.URI
import java.net.URLEncoder
import java.util.Locale

object PlayerReadingLinks {
    private const val SURAH_MUHAMMAD_NUMBER = 47

    fun shouldShowYouTubeButton(item: HistoryItem): Boolean =
        item.format == "MP4" && FeedLoader.isYouTubeSource(item.sourceUrl) &&
            !item.isMusicRecommendation &&
            !MediaClassification.isQuranRecitation(item.name, item.sourceUrl, item.uploader)

    fun youtubeVideoAtTimeUrl(sourceUrl: String, positionMs: Long): String? {
        val uri = try {
            URI(sourceUrl)
        } catch (_: java.net.URISyntaxException) {
            return null
        }
        val host = uri.host?.lowercase(Locale.ROOT)?.removePrefix("www.") ?: return null
        if (host != "youtube.com" && host != "youtu.be" && !host.endsWith(".youtube.com")) return null
        val videoId = Regex("""(?:[?&]v=|youtu\.be/|shorts/|embed/|live/)([A-Za-z0-9_-]{11})""")
            .find(sourceUrl)
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
        val seconds = positionMs.coerceAtLeast(0L) / 1000L
        return "https://www.youtube.com/watch?v=$videoId&t=${seconds}s"
    }

    private data class Surah(val arabic: String, val english: String, val aliases: List<String> = emptyList())

    private val surahs = listOf(
        Surah("الفاتحة", "Al-Fatihah", listOf("Al-Fatiha")),
        Surah("البقرة", "Al-Baqarah"),
        Surah("آل عمران", "Ali Imran", listOf("Aal Imran", "Al Imran")),
        Surah("النساء", "An-Nisa"),
        Surah("المائدة", "Al-Maidah"),
        Surah("الأنعام", "Al-Anam"),
        Surah("الأعراف", "Al-Araf"),
        Surah("الأنفال", "Al-Anfal"),
        Surah("التوبة", "At-Tawbah"),
        Surah("يونس", "Yunus"),
        Surah("هود", "Hud"),
        Surah("يوسف", "Yusuf"),
        Surah("الرعد", "Ar-Rad"),
        Surah("إبراهيم", "Ibrahim"),
        Surah("الحجر", "Al-Hijr"),
        Surah("النحل", "An-Nahl"),
        Surah("الإسراء", "Al-Isra"),
        Surah("الكهف", "Al-Kahf"),
        Surah("مريم", "Maryam"),
        Surah("طه", "Ta-Ha"),
        Surah("الأنبياء", "Al-Anbiya"),
        Surah("الحج", "Al-Hajj"),
        Surah("المؤمنون", "Al-Muminun"),
        Surah("النور", "An-Nur"),
        Surah("الفرقان", "Al-Furqan"),
        Surah("الشعراء", "Ash-Shuara"),
        Surah("النمل", "An-Naml"),
        Surah("القصص", "Al-Qasas"),
        Surah("العنكبوت", "Al-Ankabut"),
        Surah("الروم", "Ar-Rum"),
        Surah("لقمان", "Luqman"),
        Surah("السجدة", "As-Sajdah"),
        Surah("الأحزاب", "Al-Ahzab"),
        Surah("سبأ", "Saba"),
        Surah("فاطر", "Fatir"),
        Surah("يس", "Ya-Sin", listOf("Yaseen", "Yasin")),
        Surah("الصافات", "As-Saffat"),
        Surah("ص", "Sad"),
        Surah("الزمر", "Az-Zumar"),
        Surah("غافر", "Ghafir"),
        Surah("فصلت", "Fussilat"),
        Surah("الشورى", "Ash-Shura"),
        Surah("الزخرف", "Az-Zukhruf"),
        Surah("الدخان", "Ad-Dukhan"),
        Surah("الجاثية", "Al-Jathiyah"),
        Surah("الأحقاف", "Al-Ahqaf"),
        Surah("محمد", "Muhammad"),
        Surah("الفتح", "Al-Fath"),
        Surah("الحجرات", "Al-Hujurat"),
        Surah("ق", "Qaf"),
        Surah("الذاريات", "Adh-Dhariyat"),
        Surah("الطور", "At-Tur"),
        Surah("النجم", "An-Najm"),
        Surah("القمر", "Al-Qamar"),
        Surah("الرحمن", "Ar-Rahman"),
        Surah("الواقعة", "Al-Waqiah", listOf("Al Waqi'ah", "Al-Waqia", "Waqiah")),
        Surah("الحديد", "Al-Hadid"),
        Surah("المجادلة", "Al-Mujadilah"),
        Surah("الحشر", "Al-Hashr"),
        Surah("الممتحنة", "Al-Mumtahanah"),
        Surah("الصف", "As-Saff"),
        Surah("الجمعة", "Al-Jumuah"),
        Surah("المنافقون", "Al-Munafiqun"),
        Surah("التغابن", "At-Taghabun"),
        Surah("الطلاق", "At-Talaq"),
        Surah("التحريم", "At-Tahrim"),
        Surah("الملك", "Al-Mulk"),
        Surah("القلم", "Al-Qalam"),
        Surah("الحاقة", "Al-Haqqah"),
        Surah("المعارج", "Al-Maarij"),
        Surah("نوح", "Nuh"),
        Surah("الجن", "Al-Jinn"),
        Surah("المزمل", "Al-Muzzammil"),
        Surah("المدثر", "Al-Muddaththir"),
        Surah("القيامة", "Al-Qiyamah"),
        Surah("الإنسان", "Al-Insan"),
        Surah("المرسلات", "Al-Mursalat"),
        Surah("النبأ", "An-Naba"),
        Surah("النازعات", "An-Naziat"),
        Surah("عبس", "Abasa"),
        Surah("التكوير", "At-Takwir"),
        Surah("الانفطار", "Al-Infitar"),
        Surah("المطففين", "Al-Mutaffifin"),
        Surah("الانشقاق", "Al-Inshiqaq"),
        Surah("البروج", "Al-Buruj"),
        Surah("الطارق", "At-Tariq"),
        Surah("الأعلى", "Al-Ala"),
        Surah("الغاشية", "Al-Ghashiyah"),
        Surah("الفجر", "Al-Fajr"),
        Surah("البلد", "Al-Balad"),
        Surah("الشمس", "Ash-Shams"),
        Surah("الليل", "Al-Layl"),
        Surah("الضحى", "Ad-Duha"),
        Surah("الشرح", "Ash-Sharh"),
        Surah("التين", "At-Tin"),
        Surah("العلق", "Al-Alaq"),
        Surah("القدر", "Al-Qadr"),
        Surah("البينة", "Al-Bayyinah"),
        Surah("الزلزلة", "Az-Zalzalah"),
        Surah("العاديات", "Al-Adiyat"),
        Surah("القارعة", "Al-Qariah"),
        Surah("التكاثر", "At-Takathur"),
        Surah("العصر", "Al-Asr"),
        Surah("الهمزة", "Al-Humazah"),
        Surah("الفيل", "Al-Fil"),
        Surah("قريش", "Quraysh"),
        Surah("الماعون", "Al-Maun"),
        Surah("الكوثر", "Al-Kawthar"),
        Surah("الكافرون", "Al-Kafirun"),
        Surah("النصر", "An-Nasr"),
        Surah("المسد", "Al-Masad"),
        Surah("الإخلاص", "Al-Ikhlas"),
        Surah("الفلق", "Al-Falaq"),
        Surah("الناس", "An-Nas"),
    )

    fun anghamiLyricsUrl(songUrl: String): String? {
        val id = Regex("""^https?://(?:play\.)?anghami\.com/song/(\d+)/?$""", RegexOption.IGNORE_CASE)
            .matchEntire(songUrl.trim())
            ?.groupValues
            ?.getOrNull(1)
            ?: return null
        return "https://kalimat.anghami.com/lyrics/$id"
    }

    fun anghamiLyricsPageUrl(url: String): String? {
        val id = Regex(
            """^https?://(?:www\.)?kalimat\.anghami\.com/lyrics/(\d+)/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        ).matchEntire(url.trim())?.groupValues?.getOrNull(1) ?: return null
        return "https://kalimat.anghami.com/lyrics/$id"
    }

    fun firstAnghamiLyricsPage(results: List<Pair<String, String>>): String? =
        results.firstNotNullOfOrNull { (url, _) -> anghamiLyricsPageUrl(url) }

    fun findAnghamiLyricsPage(title: String, artist: String): String? {
        val query = listOf(artist, title, "lyrics").filter(String::isNotBlank).joinToString(" ")
        return firstAnghamiLyricsPage(FeedLoader.siteLinks("kalimat.anghami.com", query))
    }

    fun musixmatchLyricsPageUrl(url: String): String? {
        val match = Regex(
            """^https?://(?:www\.)?musixmatch\.com/lyrics/([^/?#]+)/([^/?#]+)/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        ).matchEntire(url.trim()) ?: return null
        return "https://www.musixmatch.com/lyrics/${match.groupValues[1]}/${match.groupValues[2]}"
    }

    fun firstMusixmatchLyricsPage(results: List<Pair<String, String>>): String? =
        results.firstNotNullOfOrNull { (url, _) -> musixmatchLyricsPageUrl(url) }

    fun findMusixmatchLyricsPage(title: String, artist: String): String? {
        val query = listOf(artist, title, "lyrics").filter(String::isNotBlank).joinToString(" ")
        return firstMusixmatchLyricsPage(FeedLoader.siteLinks("musixmatch.com", query))
    }

    fun geniusLyricsPageUrl(url: String): String? {
        val match = Regex(
            """^https?://(?:www\.)?genius\.com/((?!search(?:/|$))[^?#]*-lyrics(?:-[a-zA-Z0-9]+)?)/?(?:[?#].*)?$""",
            RegexOption.IGNORE_CASE,
        ).matchEntire(url.trim()) ?: return null
        return "https://genius.com/${match.groupValues[1]}"
    }

    fun firstGeniusLyricsPage(results: List<Pair<String, String>>): String? =
        results.firstNotNullOfOrNull { (url, _) -> geniusLyricsPageUrl(url) }

    fun findGeniusLyricsPage(title: String, artist: String): String? {
        val query = listOf(artist, title, "lyrics").filter(String::isNotBlank).joinToString(" ")
        return firstGeniusLyricsPage(FeedLoader.siteLinks("genius.com", query))
    }

    fun containsArabic(value: String): Boolean = value.any {
        it.isLetter() && (it.code in 0x0600..0x06FF || it.code in 0x0750..0x077F || it.code in 0x08A0..0x08FF)
    }

    fun googleLuckyLyricsUrl(title: String, artist: String): String {
        val query = listOf(artist, title, "lyrics").filter(String::isNotBlank).joinToString(" ")
        return "https://www.google.com/search?btnI=I&q=${URLEncoder.encode(query, "UTF-8")}"
    }

    fun surahQuranUrl(trackName: String, reciterName: String? = null): String {
        val number = findSurahNumber(trackName, reciterName) ?: return "https://surahquran.com/fahras.html"
        return "https://surahquran.com/$number.html"
    }

    private fun findSurahNumber(trackName: String, reciterName: String?): Int? {
        val title = trackName.replace(Regex("""(?i)\.(?:mp3|mp4)$"""), "").replace('_', ' ').trim()
        val arabic = normalizeArabic(title)
        val english = normalizeEnglish(title)
        val number = Regex("""(?:^|\s)(?:surah|surat|chapter|سوره)\s+(\d{1,3})(?:\s|$)""")
            .find("$arabic $english")
            ?.groupValues
            ?.getOrNull(1)
            ?.toIntOrNull()
        if (number != null && number in 1..114) return number

        val arabicMarker = Regex("""(?:^|\s)سوره\s+""").find(arabic)
        if (arabicMarker != null) {
            return surahNameAtStart(arabic.substring(arabicMarker.range.last + 1), arabic = true)
        }
        val englishMarker = Regex("""(?:^|\s)(?:surah|surat|chapter)\s+""").find(english)
        if (englishMarker != null) {
            return surahNameAtStart(english.substring(englishMarker.range.last + 1), arabic = false)
        }

        val unmarkedTitle = titleBeforeReciter(title)
        val unmarkedArabic = normalizeArabic(unmarkedTitle)
        val unmarkedEnglish = normalizeEnglish(unmarkedTitle)
        val reciterArabic = normalizeArabic(reciterName.orEmpty())
        val reciterEnglish = normalizeEnglish(reciterName.orEmpty())
        val matches = mutableListOf<SurahNameMatch>()
        surahs.forEachIndexed { index, surah ->
            val number = index + 1
            if (number == SURAH_MUHAMMAD_NUMBER) return@forEachIndexed

            val arabicName = normalizeArabic(surah.arabic)
            val arabicPosition = phrasePosition(unmarkedArabic, arabicName)
            if (arabicName.isNotBlank() && arabicPosition != null && phrasePosition(reciterArabic, arabicName) == null) {
                matches += SurahNameMatch(arabicPosition, arabicName.length, number)
            }

            (listOf(surah.english) + surah.aliases).forEach { candidate ->
                val name = normalizeEnglish(candidate)
                val position = phrasePosition(unmarkedEnglish, name)
                if (name.isNotBlank() && position != null && phrasePosition(reciterEnglish, name) == null) {
                    matches += SurahNameMatch(position, name.length, number)
                }
            }
        }
        return matches.minWithOrNull(compareBy<SurahNameMatch> { it.position }.thenByDescending { it.length })?.number
    }

    private fun normalizeArabic(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[\\u064B-\\u065F\\u0670\\u0640]"), "")
            .replace(Regex("[أإآٱ]"), "ا")
            .replace('ى', 'ي')
            .replace('ة', 'ه')
            .replace(Regex("[^\\p{L}\\p{N}]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private fun normalizeEnglish(value: String): String =
        value.lowercase(Locale.ROOT)
            .replace(Regex("[^a-z0-9]+"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()

    private data class SurahNameMatch(val position: Int, val length: Int, val number: Int)

    private val reciterAttribution = Regex(
        """(?i)\b(?:recited by|reciter|sheikh|shaikh|qari)\b|الشيخ|شيخ|القارئ|بصوت|تلاوة|قراءة""",
    )

    private fun titleBeforeReciter(title: String): String =
        title.split(Regex("""\s+[-–—|]\s+"""))
            .mapNotNull { segment ->
                val end = reciterAttribution.find(segment)?.range?.first ?: segment.length
                segment.substring(0, end).trim().takeIf(String::isNotBlank)
            }
            .joinToString(" ")

    private fun phrasePosition(text: String, phrase: String): Int? {
        if (text.isBlank() || phrase.isBlank()) return null
        return " $text ".indexOf(" $phrase ").takeIf { it >= 0 }
    }

    private fun surahNameAtStart(value: String, arabic: Boolean): Int? =
        surahs.flatMapIndexed { index, surah ->
            val names = if (arabic) listOf(surah.arabic) else listOf(surah.english) + surah.aliases
            names.map { (if (arabic) normalizeArabic(it) else normalizeEnglish(it)) to (index + 1) }
        }
            .filter { it.first.isNotBlank() }
            .distinctBy { it.first }
            .sortedByDescending { it.first.length }
            .firstOrNull { (name, _) -> value == name || value.startsWith("$name ") }
            ?.second
}
