package com.armageddon.play.data

import java.util.Locale

/** Dil kodları ve adları. Eklentiler "tur", "tr-TR" ya da "Turkish" yazabilir; hepsi iki harfli koda iner. */
object Langs {
    /** Ayarlarda sunulan diller. */
    val offered = listOf("tr", "en", "de", "fr", "es", "it", "pt", "nl", "ru", "uk", "ar", "fa", "az", "ku", "ja", "ko", "zh", "hi", "pl", "ro", "el", "bg")
    private val names: Map<String, String> by lazy {
        HashMap<String, String>().apply {
            Locale.getISOLanguages().filter { it.length == 2 }.forEach { l ->
                val loc = Locale.forLanguageTag(l); put(l, l); runCatching { loc.isO3Language }.getOrNull()?.takeIf { it.length == 3 }?.let { put(it, l) }
                listOf(Locale.ENGLISH, Locale.forLanguageTag("tr"), loc).forEach { x -> foldText(loc.getDisplayLanguage(x)).takeIf { it.length > 3 }?.let { n -> if (n !in this) put(n, l) } }
            }
            // Eski üç harfli kodlar.
            putAll(mapOf("ger" to "de", "fre" to "fr", "dut" to "nl", "gre" to "el", "chi" to "zh", "cze" to "cs", "per" to "fa", "rum" to "ro", "slo" to "sk", "alb" to "sq", "arm" to "hy", "geo" to "ka", "ice" to "is", "mac" to "mk", "may" to "ms", "kur" to "ku", "aze" to "az", "pob" to "pt", "iw" to "he", "in" to "id"))
            listOf("und", "mul", "zxx", "mis").forEach { remove(it) }
        }
    }
    fun code(s: String?): String? {
        val f = foldText(s ?: return null).trim().replace('_', '-'); if (f.isEmpty()) return null
        return names[f] ?: names[f.substringBefore('-').trim()] ?: names[f.substringBefore('(').trim()] ?: names[f.substringBefore(' ')]
    }
    fun same(a: String?, b: String?): Boolean { val x = code(a); return x != null && x == code(b) }
    fun name(code: String, app: String): String { val loc = Locale.forLanguageTag(app); val n = Locale.forLanguageTag(code.replace('_', '-')).getDisplayLanguage(loc); return if (n.isEmpty() || n == code) code else n.replaceFirstChar { it.uppercase(loc) } }

    private val dubbed = Regex("\\b(turkce|turkish|dublaj\\w*|yerli)\\b")
    /** Parçanın adında geçen dil: "Türkçe Dublaj", "English SDH". Tek başına "tr" gibi kısaltmalar yanıltabildiği için sayılmaz. */
    fun inside(title: String): String? {
        val f = foldText(title); if (dubbed.containsMatchIn(f)) return "tr"
        return f.split(Regex("[^\\p{L}]+")).filter { it.length > 3 }.firstNotNullOfOrNull { w -> names[w]?.takeIf { it in offered } }
    }

    /** VLC'nin parça adı: "Yönetmen yorumu - [Turkish]", "Track 2 - [English]" ya da yalnız "Track 2". Dönen: kullanıcının verdiği ad ve dil. */
    fun track(raw: String): Pair<String, String?> {
        val tag = Regex("\\[([^\\[\\]]+)]$").find(raw.trim())?.groupValues?.get(1)
        val own = (if (tag != null) raw.trim().removeSuffix("[$tag]").trim().removeSuffix("-").trim() else raw.trim()).takeIf { !it.matches(Regex("Track \\d+", RegexOption.IGNORE_CASE)) }.orEmpty()
        val lang = tag?.let { code(it) } ?: inside(own)
        return (if (tag != null && lang == null && code(tag) == null && !tag.equals("und", true)) listOf(own, tag).filter { it.isNotEmpty() }.joinToString(" • ") else own) to lang
    }

    private val common = mapOf(
        "tr" to "bir ve bu ne icin degil mi ben sen cok var yok evet hayir ama gibi daha bana seni beni sey iyi tamam nasil neden simdi burada onu benim senin olarak kadar",
        "en" to "the you and to is that it what of i'm this have not don't are we my for on with was be your he she they do can just",
        "de" to "ich du und das ist nicht die der es sie wir ein was mir mich dich zu mit auf den eine haben hier ja nein",
        "fr" to "je vous est pas que le la les et un une c'est nous tu ne de il elle ce mais pour oui avec dans suis",
        "es" to "que no de la el es y en lo un por una te los esta con para mi si pero como muy yo tu",
        "it" to "che non di e la il un per sono mi ti ho una cosa con si ma come io lo del questo hai",
        "pt" to "que nao de o e um uma voce eu para esta isso com se mas do da meu bem ele foi",
        "nl" to "ik je het de een dat niet is en van wat we zijn hij ze maar voor hebben met naar",
        "pl" to "nie to sie jest co na w ze jak tak do ale mnie ty ja czy za mam bo",
        "ro" to "nu sa si este ce la un pe in mai o am de cu ma te eu asta daca",
        "id" to "yang tidak aku kamu dan ini itu di apa kau ada untuk dengan saya akan",
        "sv" to "jag du det att och inte en vi har ar som pa for med den vad kan",
    ).mapValues { it.value.split(' ').toSet() }

    /** Birkaç satır yazıdan dili tahmin eder; emin değilse boş döner. */
    fun guess(text: String): String? {
        val s = text.replace(Regex("<[^>]*>|\\{[^}]*\\}"), " "); val letters = s.filter { it.isLetter() }; if (letters.length < 30) return null
        fun share(vararg b: Character.UnicodeBlock) = letters.count { Character.UnicodeBlock.of(it) in b } / letters.length.toFloat()
        if (share(Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA) > .12f) return "ja"
        if (share(Character.UnicodeBlock.HANGUL_SYLLABLES) > .4f) return "ko"
        if (share(Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS) > .4f) return "zh"
        if (share(Character.UnicodeBlock.ARABIC) > .5f) return if (letters.count { it in "پچژگکی" } > letters.length / 40) "fa" else "ar"
        if (share(Character.UnicodeBlock.GREEK) > .5f) return "el"
        if (share(Character.UnicodeBlock.HEBREW) > .5f) return "he"
        if (share(Character.UnicodeBlock.DEVANAGARI) > .4f) return "hi"
        if (share(Character.UnicodeBlock.CYRILLIC) > .5f) return if (letters.any { it in "іїєґІЇЄҐ" }) "uk" else if (letters.none { it in "ыэЫЭ" } && letters.count { it in "ъЪ" } > letters.length / 90) "bg" else "ru"
        if (letters.count { it == 'ə' || it == 'Ə' } > letters.length / 50) return "az"
        val words = foldText(s.replace('’', '\'')).split(Regex("[^\\p{L}']+")).filter { it.isNotEmpty() }; if (words.size < 12) return null
        val score = common.mapValues { (_, w) -> words.count { it in w } / words.size.toFloat() }.toMutableMap()
        // Yalnız Türkçede bir arada görülen harfler.
        val marks = letters.count { it in "ğışĞİŞ" } / letters.length.toFloat(); score["tr"] = score["tr"]!! + marks * 4
        val best = score.maxByOrNull { it.value }!!; val next = score.filterKeys { it != best.key }.maxOf { it.value }
        return best.key.takeIf { best.value >= .14f && best.value >= next * 1.35f }
    }
}
