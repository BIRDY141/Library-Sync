package com.example.librarysync.data

import io.ktor.client.HttpClient
import io.ktor.client.request.get
import io.ktor.client.request.header
import io.ktor.client.request.parameter
import io.ktor.client.statement.bodyAsText
import kotlinx.coroutines.delay
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive

/** One hit from a Steam name search: the appid and the name Steam gives it. */
data class SteamCandidate(val appId: String, val name: String)

/** A chosen hit: the image URL, the Steam name it matched, and the appid it came from. */
data class ArtMatch(val url: String, val steamName: String, val appId: String)

/**
 * Box art from Steam's public name search.
 *
 * EA's own API would not name an art field, and per-page og:image only covers some titles, so art
 * comes from Steam: two public searches (the community app search, which also orders better for
 * short names, and the store search), then the capsule of the best-scoring hit.
 *
 * Two rules keep wrong art off a card. A different number in the title is a different game
 * (Titanfall 2 is not Titanfall, The Sims 4 is not The Sims 3), and a hit has to score clearly
 * above the runner-up or it is treated as ambiguous and left out. A year written in full and in
 * short form is the same year: "Madden NFL 2022" matches "Madden NFL 22".
 */
class SteamArtLookup(
    private val client: HttpClient = createPlatformHttpClient(),
) {
    private val cache = mutableMapOf<String, ArtMatch?>()

    /** The image URL for a title, or null when nothing matched confidently. */
    suspend fun artFor(title: String, slug: String? = null): String? = matchFor(title, slug)?.url

    /**
     * The best hit for a title, or null. The slug EA reports is used as a second search term when
     * it says something the title does not: EA titles a game "Battlefield" and its slug says which
     * Battlefield it is.
     */
    suspend fun matchFor(title: String, slug: String? = null): ArtMatch? {
        val key = normaliseTitle(title) + "|" + slug.orEmpty()
        if (cache.containsKey(key)) return cache[key]
        val found = runCatching { resolve(title, slug) }.getOrNull()
        cache[key] = found
        return found
    }

    private suspend fun resolve(title: String, slug: String?): ArtMatch? {
        for (term in searchTerms(title, slug)) {
            val candidates = candidatesFor(term)
            val match = bestMatch(term, candidates)
            if (match != null) return match
            // Steam throttles a burst of searches, so the next one waits a beat.
            delay(SEARCH_SPACING_MS)
        }
        // Nothing matched: the card keeps its placeholder and the status line names the game.
        // A delisted title (Steam no longer indexes it) stays a placeholder on purpose.
        return null
    }

    /** Both searches, merged by appid, community first because its ordering suits short names. */
    private suspend fun candidatesFor(term: String): List<SteamCandidate> {
        val merged = LinkedHashMap<String, SteamCandidate>()
        val community = getJson("https://steamcommunity.com/actions/SearchApps/" + encodeTerm(term))
        for (candidate in parseCommunity(community)) merged.putIfAbsent(candidate.appId, candidate)
        val store = getJson(
            "https://store.steampowered.com/api/storesearch/?term=" + encodeTerm(term) + "&cc=us&l=en",
        )
        for (candidate in parseStore(store)) merged.putIfAbsent(candidate.appId, candidate)
        return merged.values.toList()
    }

    /** One request, with a single retry when Steam answers 429. */
    private suspend fun getJson(url: String): String {
        repeat(2) { attempt ->
            val body = runCatching {
                client.get(url) {
                    header("User-Agent", USER_AGENT)
                    header("Accept", "application/json")
                }
            }.getOrNull()?.let { response ->
                if (response.status.value in 200..299) return response.bodyAsText()
                if (response.status.value != 429) return ""
            } ?: return ""
            if (attempt == 0) delay(RETRY_DELAY_MS)
        }
        return ""
    }

    /** Whether the image URL actually serves an image, so a blank tile can be diagnosed. */
    suspend fun imageStatus(url: String): String = runCatching {
        val response = client.get(url) {
            header("User-Agent", USER_AGENT)
        }
        response.status.value.toString() + " " +
            (response.headers["Content-Type"] ?: "no content-type")
    }.getOrElse { error -> "no answer: " + (error.message ?: "unknown") }

    /** One short line about what the searches actually answered, for the diagnostics tap. */
    suspend fun diagnose(title: String, slug: String? = null): String {
        val notes = mutableListOf<String>()
        for (term in searchTerms(title, slug)) {
            val community = runCatching {
                getJson("https://steamcommunity.com/actions/SearchApps/" + encodeTerm(term))
            }.getOrElse { error -> "failed: " + (error.message ?: "unknown") }
            val store = runCatching {
                getJson(
                    "https://store.steampowered.com/api/storesearch/?term=" + encodeTerm(term) +
                        "&cc=us&l=en",
                )
            }.getOrElse { error -> "failed: " + (error.message ?: "unknown") }
            val communityHits = parseCommunity(community)
            val storeHits = parseStore(store)
            notes += "[" + term + "] community " + communityHits.size +
                ", store " + storeHits.size +
                ", best " + (bestMatch(term, communityHits + storeHits)?.steamName ?: "none")
        }
        return notes.joinToString("; ")
    }

    companion object {
        const val USER_AGENT =
            "Mozilla/5.0 (Linux; Android 14; Pixel 8) AppleWebKit/537.36 (KHTML, like Gecko) " +
                "Chrome/131.0.0.0 Mobile Safari/537.36"

        /** A hit under this score is not the same game. */
        const val MATCH_THRESHOLD = 0.8

        /** Two hits this close to each other are an ambiguity, not a match. */
        const val AMBIGUITY_GAP = 0.15

        private const val SEARCH_SPACING_MS = 350L
        private const val RETRY_DELAY_MS = 1_200L

        fun headerImageUrl(appId: String): String =
            "https://cdn.cloudflare.steamstatic.com/steam/apps/" + appId + "/header.jpg"

        /** The search terms for one game: its title, then its slug in words when that differs. */
        fun searchTerms(title: String, slug: String? = null): List<String> {
            val terms = mutableListOf<String>()
            val cleanTitle = title.trim()
            if (cleanTitle.isNotBlank()) terms += cleanTitle
            val fromSlug = slug.orEmpty().replace('-', ' ').replace('_', ' ').trim()
            if (fromSlug.isNotBlank() && normaliseTitle(fromSlug) != normaliseTitle(cleanTitle)) {
                terms += fromSlug
            }
            return terms
        }

        /** Lowercase, no trademark marks, no punctuation, single spaces. */
        fun normaliseTitle(title: String): String {
            val stripped = buildString {
                for (ch in title) {
                    when {
                        ch.isLetterOrDigit() -> append(ch.lowercaseChar())
                        ch == ' ' || ch == '-' || ch == ':' || ch == '\'' || ch == ',' -> append(' ')
                    }
                }
            }
            return stripped.split(' ').filter { it.isNotBlank() }.joinToString(" ")
        }

        /** Edition words that do not change which game this is. */
        private val EDITION_WORDS = setOf(
            "edition", "definitive", "deluxe", "ultimate", "standard", "gold", "legendary",
            "complete", "premium", "remastered", "digital",
        )

        /** Publisher words Steam puts in front of a name and EA leaves out. */
        private val IGNORABLE_LEADING = setOf("ea", "sports", "electronic", "arts")

        /** A number is the same number in full or in short year form: 2022 == 22. */
        fun canonicalNumber(token: String): String = when {
            token.length == 4 && token.startsWith("20") -> token
            token.length <= 2 && token.all { it.isDigit() } && token.toInt() in 0..35 ->
                "20" + token.padStart(2, '0')
            else -> token
        }

        fun canonicalTokens(normalised: String): List<String> =
            normalised.split(' ').filter { it.isNotBlank() }.map { token ->
                if (token.all { it.isDigit() }) canonicalNumber(token) else token
            }

        fun canonicalise(normalised: String): String = canonicalTokens(normalised).joinToString(" ")

        fun coreTitle(title: String): String {
            val words = normaliseTitle(title).split(' ').filter { it.isNotBlank() }
            val withoutEditions = words.filter { it !in EDITION_WORDS }
            val start = withoutEditions.indexOfFirst { it !in IGNORABLE_LEADING }
            val core = if (start < 0) emptyList() else withoutEditions.drop(start)
            return core.joinToString(" ")
        }

        /** Numeric tokens in a normalised title, so sequels do not get each other's art. */
        fun numbersIn(normalised: String): List<String> =
            canonicalTokens(normalised).filter { token -> token.isNotEmpty() && token.all { it.isDigit() } }

        /**
         * How likely a Steam hit is the game we asked for, from 0 to 1. Zero means it cannot be:
         * the numbers in the two titles disagree.
         */
        fun score(asked: String, candidate: String): Double {
            val a = normaliseTitle(asked)
            val b = normaliseTitle(candidate)
            if (a.isEmpty() || b.isEmpty()) return 0.0
            // A different number in the title is a different game.
            if (numbersIn(a) != numbersIn(b)) return 0.0
            if (a == b) return 1.0
            if (canonicalise(a) == canonicalise(b)) return 0.98
            val ca = canonicalise(coreTitle(asked))
            val cb = canonicalise(coreTitle(candidate))
            if (ca.isNotEmpty() && ca == cb) return 0.95
            val ta = canonicalTokens(a).toSet()
            val tb = canonicalTokens(b).toSet()
            val common = ta.count { it in tb }
            if (common == 0) return 0.0
            val jaccard = common.toDouble() / (ta.size + tb.size - common)
            val shorter = if (a.length <= b.length) a else b
            val longer = if (a.length <= b.length) b else a
            val containment = if (shorter.length >= 4 && longer.contains(shorter)) {
                shorter.length.toDouble() / longer.length
            } else {
                0.0
            }
            return maxOf(jaccard, containment * 0.9)
        }

        /** True when the hit is the same game with enough confidence to use its art. */
        fun isCloseMatch(asked: String, candidate: String): Boolean =
            score(asked, candidate) >= MATCH_THRESHOLD

        /**
         * The single best hit, or null when nothing scores high enough or two hits are too close
         * to call. Leaving the tile empty beats putting another game's art on it.
         */
        fun bestMatch(asked: String, candidates: List<SteamCandidate>): ArtMatch? {
            var best: SteamCandidate? = null
            var bestScore = 0.0
            var runnerUp = 0.0
            for (candidate in candidates) {
                val value = score(asked, candidate.name)
                if (value <= 0.0) continue
                if (value > bestScore) {
                    runnerUp = maxOf(runnerUp, bestScore)
                    best = candidate
                    bestScore = value
                } else if (value > runnerUp) {
                    runnerUp = value
                }
            }
            val winner = best ?: return null
            if (bestScore < MATCH_THRESHOLD) return null
            if (bestScore < 1.0 && bestScore - runnerUp < AMBIGUITY_GAP) return null
            val appId = winner.appId.trim()
            if (appId.isEmpty()) return null
            return ArtMatch(headerImageUrl(appId), winner.name.trim(), appId)
        }

        /** The community app search answers a plain array of {appid, name}. */
        fun parseCommunity(body: String): List<SteamCandidate> {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body)
            }.getOrNull() as? JsonArray ?: return emptyList()
            return root.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                val appId = item["appid"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isBlank() || appId.isBlank()) return@mapNotNull null
                SteamCandidate(appId, name)
            }
        }

        /** The store search answers {items: [{id, name}]}. */
        fun parseStore(body: String): List<SteamCandidate> {
            val root = runCatching {
                Json { ignoreUnknownKeys = true; isLenient = true }.parseToJsonElement(body).jsonObject
            }.getOrNull() ?: return emptyList()
            val items = root["items"] as? JsonArray ?: return emptyList()
            return items.mapNotNull { element ->
                val item = element as? JsonObject ?: return@mapNotNull null
                val name = item["name"]?.jsonPrimitive?.contentOrNull?.trim() ?: return@mapNotNull null
                val appId = item["id"]?.jsonPrimitive?.contentOrNull?.trim().orEmpty()
                if (name.isBlank() || appId.isBlank()) return@mapNotNull null
                SteamCandidate(appId, name)
            }
        }

        /** Store-search body to the best hit's image URL. */
        fun parseSearch(body: String, askedTitle: String): String? =
            bestMatch(askedTitle, parseStore(body))?.url

        /** Percent-encodes a search term for a URL path or query. */
        fun encodeTerm(term: String): String {
            val out = StringBuilder()
            for (ch in term) {
                when {
                    ch.isLetterOrDigit() || ch == '-' || ch == '_' || ch == '.' || ch == '~' -> out.append(ch)
                    ch == ' ' -> out.append("%20")
                    else -> {
                        for (byte in ch.toString().encodeToByteArray()) {
                            out.append('%').append(HEX[(byte.toInt() shr 4) and 0xF])
                                .append(HEX[byte.toInt() and 0xF])
                        }
                    }
                }
            }
            return out.toString()
        }

        private const val HEX = "0123456789ABCDEF"
    }
}
