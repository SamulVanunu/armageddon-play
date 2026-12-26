package com.armageddon.play.data

/**
 * Ana sayfanın kapaklı kartları. Eklentilerin manifestinde yazan listelerden ve türlerden kurulur; hazır liste ya da resim taşınmaz.
 */
object Tiles {
    /** Bu raflar bir adresten gelmez, eklentilerden hesaplanır. */
    const val AUTO = "auto:"
    const val NEW = "new"; const val PLATFORMS = "platforms"; const val GENRES = "genres"

    private val fresh = Regex("\\b(yeni\\w*|son eklenen\\w*|vizyon\\w*|new\\w*|latest|recent\\w*|just added|now playing|airing|upcoming|yakinda)\\b")
    private val loved = Regex("\\b(populer\\w*|popular\\w*|trend\\w*|one cikan\\w*|featured|top|en cok\\w*|en iyi\\w*|onerilen\\w*|oneri\\w*|recommended|best|imdb\\w*|gundem\\w*)\\b")
    /** Kartta görünecek ad ve katalog adında aranacak biçim. */
    private val platforms = listOf(
        "Netflix" to "netflix", "Prime Video" to "prime ?video|amazon( prime)?", "Disney+" to "disney ?(\\+|plus)", "Max" to "hbo( ?max)?|\\bmax\\b", "Apple TV+" to "apple ?tv ?(\\+|plus)?", "tabii" to "\\btabii\\b", "Exxen" to "exxen", "GAİN" to "\\bgain\\b",
        "TOD" to "\\btod\\b", "BluTV" to "blu ?tv", "puhutv" to "puhu ?tv", "MUBI" to "mubi", "Paramount+" to "paramount ?(\\+|plus)", "Hulu" to "hulu", "Peacock" to "peacock", "Crunchyroll" to "crunchyroll", "Discovery+" to "discovery ?(\\+|plus)", "Star+" to "star ?(\\+|plus)",
    ).map { it.first to Regex(it.second) }

    fun platform(name: String): String? { val f = foldText(name); return platforms.firstOrNull { it.second.containsMatchIn(f) }?.first }
    fun isFresh(c: Catalog) = foldText(c.name + " " + c.id.replace(Regex("[._-]"), " ")).let { fresh.containsMatchIn(it) || loved.containsMatchIn(it) }

    /** Aynı türün farklı yazılışlarını birleştiren ad: "Sci-Fi", "Science Fiction" ve "Bilim-Kurgu" aynıdır. */
    fun genreKey(g: String) = foldText(genreName(g, true)).filter { it.isLetterOrDigit() }
    fun genreKeys(g: String) = g.split("&", "/", ",").map { genreKey(it) }.filter { it.isNotEmpty() }.toSet()
    /** Herkesin ilk baktığı türler önce gelir, ötekiler eklentinin sırasıyla ardından. */
    private val order = listOf("Aksiyon", "Komedi", "Korku", "Dram", "Aile", "Bilim kurgu", "Animasyon", "Gerilim", "Romantik", "Suç", "Macera", "Fantastik", "Gizem", "Belgesel", "Savaş", "Tarih", "Biyografi", "Müzik", "Spor", "Vahşi Batı").map(::genreKey)

    private fun shows(c: Catalog) = c.type == "movie" || c.type == "series"
    private fun part(c: Catalog, genre: String?, title: String) = Part(c.addon, c.type, c.id, genre, title)

    fun shelves(addons: List<Addon>, tr: Boolean, names: Map<String, String>): List<Shelf> {
        val all = addons.flatMap { it.catalogs }.filter { shows(it) }
        val plain = all.filter { !it.needs }
        val word = { c: Catalog -> if (c.type == "movie") names.getValue("movie") else names.getValue("series") }
        fun shelf(id: String, l: List<ShelfTile>) = l.takeIf { it.size > 1 }?.let { Shelf(id, names.getValue(id), false, it.take(16)) }
        // Aynı platformun film ve dizi listeleri tek kartta durur.
        val byPlatform = all.filter { !it.needs || it.byGenre }.mapNotNull { c -> platform(c.name)?.let { it to c } }.groupBy({ it.first }, { it.second })
        val platformTiles = byPlatform.map { (n, l) -> tile("p|$n", n, l.map { part(it, if (it.byGenre) it.genres.firstOrNull() else null, word(it)) }) }
        val taken = byPlatform.values.flatten().toSet()
        val news = plain.filter { it !in taken && isFresh(it) }.groupBy { foldText(it.name.replace(TYPES, "").trim(' ', '•', '-').ifEmpty { it.name }) }
            .map { (k, l) -> tile("n|$k", l.first().name.replace(TYPES, "").trim(' ', '•', '-').ifEmpty { l.first().name }, l.map { part(it, null, word(it)) }) }
        // Türü olan listelerden film ve dizi için birer tane yeter; çok izlenenler öne alınır.
        val withGenres = all.filter { (!it.needs || it.byGenre) && it !in taken && it.genres.any(::real) }.sortedBy { if (loved.containsMatchIn(foldText(it.name + " " + it.id))) 0 else 1 }
        val keys = LinkedHashMap<String, String>(); withGenres.forEach { c -> c.genres.filter(::real).forEach { g -> keys.putIfAbsent(genreKey(g), g) } }
        val genres = keys.entries.sortedBy { e -> order.indexOf(e.key).let { if (it < 0) 99 else it } }.map { (k, g) ->
            tile("t|$k", genreName(g, tr), listOf("movie", "series").mapNotNull { t -> withGenres.firstNotNullOfOrNull { c -> if (c.type != t) null else c.genres.firstOrNull { genreKey(it) == k }?.let { part(c, it, word(c)) } } })
        }
        return listOfNotNull(shelf(NEW, news), shelf(PLATFORMS, platformTiles), shelf(GENRES, genres))
    }
    private val TYPES = Regex("\\s*\\b(film(ler)?i?|dizi(ler)?i?|movies?|series|tv shows?|shows?)$", RegexOption.IGNORE_CASE)
    /** Bazı eklentiler tür yerine yıl ya da puan sıralar; bunlar kart olmaz. */
    private fun real(g: String) = g.length in 3..24 && g.none { it.isDigit() } && genreKey(g) !in setOf("none", "all", "hepsi", "tumu", "adult", "yetiskin")
    private fun tile(id: String, title: String, parts: List<Part>) = ShelfTile(id, title, null, null, "", true, false, parts)

    /** Filmle ortak türü olan listeler; en çok ortak tür sayısı kadar. */
    fun alike(addons: List<Addon>, type: String, genres: List<String>): List<Triple<Addon, Catalog, String>> {
        val want = genres.flatMap { genreKeys(it) }.distinct()
        val l = addons.flatMap { a -> a.catalogs.filter { it.type == type && (!it.needs || it.byGenre) && it.genres.isNotEmpty() && platform(it.name) == null }.map { a to it } }.sortedBy { if (loved.containsMatchIn(foldText(it.second.name + " " + it.second.id))) 0 else 1 }
        return want.mapNotNull { k -> l.firstNotNullOfOrNull { (a, c) -> c.genres.firstOrNull { k in genreKeys(it) }?.let { Triple(a, c, it) } } }.distinctBy { it.second.id + it.third }.take(3)
    }
    /** Birden çok türde birden görünen yapımlar öne geçer; sıra içinde eklentinin sırası korunur. */
    fun blend(lists: List<List<Poster>>, selfId: String, selfName: String): List<Poster> {
        val n = HashMap<String, Int>(); lists.forEach { l -> l.distinctBy { it.id }.forEach { n.merge(it.id, 1, Int::plus) } }
        val mixed = (0 until (lists.maxOfOrNull { it.size } ?: 0)).flatMap { i -> lists.mapNotNull { it.getOrNull(i) } }
        return mixed.distinctBy { it.id }.filter { it.id != selfId && foldText(it.name) != foldText(selfName) && it.poster != null }.sortedByDescending { n[it.id] }.take(20)
    }
}

/**
 * Ekranda gösterilecek ad. Türkçede katalogdan tıklanan ad, bilgi kaynağının İngilizce adına ("Back Streets") tercih edilir;
 * bilgi kaynağının adı belirgin biçimde Türkçeyse o kalır.
 */
fun shownName(got: String, asked: String, tr: Boolean) = when {
    got.isEmpty() -> asked
    !tr || asked.isBlank() || foldText(asked) == foldText(got) || (isTurkish(got) && !isTurkish(asked)) -> got
    else -> asked
}
