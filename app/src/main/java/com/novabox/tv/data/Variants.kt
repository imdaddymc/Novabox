package com.novabox.tv.data

/**
 * Settings → Picture → Best version. Many providers carry the same channel or film more than once,
 * with the quality in the name ("CP24", "CP24 HD", "CP24 4K"; "Insidious - 4K"). These helpers find the
 * copies of one title and put the best first, so the player can start there and fall back down the
 * list when a copy doesn't play.
 */
object Variants {
    /** Quality words, from best to worst; anything else counts as plain (between HD and SD). */
    private val TAGS: List<Pair<Regex, Int>> = listOf(
        Regex("""\b(?:4k|uhd|2160p?)\b|ᵁᴴᴰ|⁴ᴷ""") to 50,
        Regex("""\b(?:fhd|1080[pi]?)\b|ᶠᴴᴰ""") to 40,
        Regex("""\b(?:hd|720p?)\b|ᴴᴰ""") to 30,
        Regex("""\b(?:sd|576[pi]?|480[pi]?|lq|low)\b|ˢᴰ""") to 10,
    )
    private const val PLAIN = 20

    /** Words that only describe the stream, left out when comparing names. */
    private val NOISE = Regex(
        """\b(?:4k|uhd|2160p?|fhd|1080[pi]?|hd|720p?|sd|576[pi]?|480[pi]?|lq|low|hevc|h\.?26[45]|x26[45]|50\s?fps|60\s?fps|hdr(?:10)?|raw|backup)\b|ᵁᴴᴰ|⁴ᴷ|ᶠᴴᴰ|ᴴᴰ|ˢᴰ""",
    )

    /** How good the name says a copy is: 4K 50, FHD 40, HD 30, plain 20, SD 10. */
    fun rank(name: String): Int {
        val n = name.lowercase()
        return TAGS.firstOrNull { it.first.containsMatchIn(n) }?.second ?: PLAIN
    }

    /** "CP24 4K" and "CP24 (HD)" both give "cp24": the name without quality words or punctuation. */
    fun baseName(name: String): String =
        name.lowercase()
            .replace(NOISE, " ")
            .replace(Regex("""[^\p{L}\p{N}+&!]+"""), " ")
            .trim()

    /**
     * What to ask a portal's search for, to find every copy of [name]: its opening words up to the first
     * punctuation, quality words left out ("Insidious: Out of the Further - 4K" → "Insidious"), since
     * portals match the search text exactly and copies differ in their punctuation.
     */
    fun searchKey(name: String): String {
        val words = name.replace(Regex(NOISE.pattern, RegexOption.IGNORE_CASE), " ").trim()
            .trimStart { !it.isLetterOrDigit() }
        val lead = Regex("""^[\p{L}\p{N}' ]+""").find(words)?.value?.trim().orEmpty()
        return lead.takeIf { it.length >= 3 } ?: baseName(name)
    }

    /** What to search for to find better copies of [item], or null when that isn't wanted: it's off in Settings, or not a film. */
    fun queryFor(item: VodItem): String? =
        if (!AppGraph.settings.bestVariant || item.kind != VodKind.MOVIE) null else searchKey(item.name).takeIf { it.length >= 2 }

    /** A short word for a copy's quality, for messages: "4K", "FHD", "HD", "SD", or "". */
    fun label(name: String): String = when (rank(name)) {
        50 -> "4K"; 40 -> "Full HD"; 30 -> "HD"; 10 -> "SD"; else -> ""
    }

    /**
     * The copies of [c] in [all] (same name once quality words are left out), best first, with [c]
     * itself ahead of others of the same rank. [maxRank] leaves out better copies than the TV can show
     * (the profile's resolution limit, or no 4K decoder). Always holds [c].
     */
    /** Channels grouped by base name, built once per channel list (it used to be rebuilt on every zap). */
    @Volatile private var index: Pair<List<Channel>, Map<String, List<Channel>>>? = null

    private fun groups(all: List<Channel>): Map<String, List<Channel>> =
        index?.takeIf { it.first === all }?.second ?: all.groupBy { baseName(it.name) }.also { index = all to it }

    /** Builds the index ahead of the first zap (call off the main thread). */
    fun warm(all: List<Channel>) { groups(all) }

    fun forChannel(c: Channel, all: List<Channel>, maxRank: Int = Int.MAX_VALUE): List<Channel> {
        val base = baseName(c.name)
        if (base.isEmpty()) return listOf(c)
        val same = groups(all)[base].orEmpty().filter { it.id != c.id && rank(it.name) <= maxRank }
            .distinctBy { it.id }
        if (same.isEmpty()) return listOf(c)
        return (listOf(c) + same).sortedWith(compareByDescending<Channel> { rank(it.name) }.thenBy { if (it.id == c.id) 0 else 1 })
    }

    /** Better copies of film [item] among [found] (a portal search for its name), best first. */
    fun betterFilms(item: VodItem, found: List<VodItem>, maxRank: Int = Int.MAX_VALUE): List<VodItem> {
        val base = baseName(item.name)
        if (base.isEmpty()) return emptyList()
        val mine = rank(item.name)
        return found.filter {
            it.id != item.id && it.kind == VodKind.MOVIE && it.cmd.isNotBlank() &&
                baseName(it.name) == base &&
                // A remake shares the name: when both say their year, it must match.
                (item.year.isBlank() || it.year.isBlank() || item.year.take(4) == it.year.take(4)) &&
                rank(it.name) > mine && rank(it.name) <= maxRank
        }.distinctBy { it.id }.sortedByDescending { rank(it.name) }
    }

    /** The highest rank worth playing for a picture limit like "1920x1080" and the TV's decoders. */
    fun maxRankFor(maxHeight: Int?, can4k: Boolean): Int = when {
        maxHeight != null && maxHeight < 720 -> 20
        maxHeight != null && maxHeight < 1080 -> 30
        maxHeight != null && maxHeight < 2160 -> 40
        !can4k -> 40
        else -> Int.MAX_VALUE
    }
}
