package com.example.bookreader.search

import android.util.Log
import com.example.bookreader.data.OnlineAccess
import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import com.example.bookreader.data.TextNormalizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import java.util.concurrent.TimeUnit

/**
 * Metadata manga / light novel from AniList (public GraphQL, no API key).
 *
 * Metadata + official reading link only. No chapters are downloaded or stored;
 * no chapter images are cached or hosted. Official reading links are taken from
 * AniList `externalLinks` (MangaPlus / VIZ / Webtoon / ...).
 */
class AniListProvider(
    private val okHttpClient: OkHttpClient
) : BookSearchProvider {

    override val source: OnlineSource = OnlineSource.ANILIST

    companion object {
        private const val TAG = "AniListProvider"
        private const val ENDPOINT = "https://graphql.anilist.co"
        private const val USER_AGENT = "BookReader/1.0 (Android; open-source-ebook-reader)"
        private const val PAGE_SIZE = 10

        val MEDIA_FIELDS = """
            id
            title { romaji english native }
            coverImage { large medium extraLarge }
            status
            chapters
            volumes
            genres
            countryOfOrigin
            format
            siteUrl
            externalLinks { site url }
            staff { edges { role node { name { full } } } }
        """.trimIndent()

        /**
         * Hosts that legally publish chapters or official publisher catalogues.
         * These are link targets only: the app never fetches chapter content.
         */
        private val OFFICIAL_READING_HOSTS = listOf(
            "mangaplus.shueisha.co.jp",
            "shonenjump.com",
            "viz.com",
            "vizmedia.com",
            "shueisha.co.jp",
            "kodansha.us",
            "kodansha.co.jp",
            "kodansha.com",
            "yenpress.com",
            "sevenseasentertainment.com",
            "webtoons.com",
            "comic.naver.com",
            "page.kakao.com",
            "tapas.io",
            "bookwalker.jp",
            "global.bookwalker.jp",
            "comikey.com",
            "manga-up.com",
            "square-enix.com",
            "darkhorse.com",
            "vertical-inc.com",
            "jnovelclub.com",
            "crossinfworld.com",
            "kadokawa.co.jp"
        )

        /** Directories/social pages: not reading sources, never preferred. */
        private val NON_READING_HOSTS = listOf(
            "wikipedia.org",
            "twitter.com",
            "x.com",
            "facebook.com",
            "instagram.com",
            "reddit.com",
            "youtube.com",
            "fandom.com",
            "anilist.co",
            "myanimelist.net",
            "animenewsnetwork.com",
            "amazon.com",
            "goodreads.com"
        )
    }

    private val client = okHttpClient.newBuilder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .followRedirects(true)
        .build()

    private val json = Json {
        ignoreUnknownKeys = true
        isLenient = true
        coerceInputValues = true
    }

    override suspend fun search(query: String): List<OnlineBookItem> = withContext(Dispatchers.IO) {
        val trimmed = query.trim()
        if (trimmed.isBlank()) return@withContext emptyList()

        val (graphqlQuery, variables) = buildQuery(trimmed)
        try {
            val body = json.encodeToString(
                AniListRequest.serializer(),
                AniListRequest(query = graphqlQuery, variables = variables)
            )
            val request = Request.Builder()
                .url(ENDPOINT)
                .header("Content-Type", "application/json")
                .header("Accept", "application/json")
                .header("User-Agent", USER_AGENT)
                .post(body.toRequestBody("application/json".toMediaType()))
                .build()

            val response = client.fetchText(request)
            if (!response.isSuccessful) {
                Log.w(TAG, "AniList HTTP ${response.code}")
                return@withContext emptyList()
            }
            val parsed = json.decodeFromString<AniListResponse>(response.body)
            if (parsed.errors.isNotEmpty()) {
                Log.w(TAG, "AniList errors: ${parsed.errors.map { it.message }}")
            }
            parsed.data?.page?.media
                ?.mapNotNull { mapMedia(it) }
                ?: emptyList()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.w(TAG, "AniList search failed: ${e.message}")
            emptyList()
        }
    }

    /**
     * Build the GraphQL query based on intent:
     *  - genre chips ("Manga", "Manhwa", "Manhua", "Light novel") become
     *    country/format listing queries;
     *  - everything else searches by title.
     *
     * Only whole normalised phrases are treated as genres. Substring checks like
     * `contains("kr")` used to turn titles such as "Krakatoa" into a Korean
     * listing, so they are intentionally avoided.
     */
    internal fun buildQuery(raw: String): Pair<String, Map<String, String>> {
        val norm = TextNormalizer.normalize(raw)
            .replace(Regex("[^a-z0-9\\s]"), " ")
            .replace(Regex("\\s+"), " ")
            .trim()
        val tokens = norm.split(' ').filter { it.isNotBlank() }.toSet()

        val isManhwa = norm in setOf(
            "manhwa", "manhwa han quoc", "manhwa tieng han",
            "truyen tranh han quoc", "truyen tranh han"
        ) || (tokens.contains("manhwa") && tokens.contains("korean"))
        val isManhua = norm in setOf(
            "manhua", "manhua trung quoc", "manhua tieng trung",
            "truyen tranh trung quoc", "truyen tranh trung"
        ) || (tokens.contains("manhua") && tokens.contains("chinese"))
        val isLightNovel = norm in setOf(
            "light novel", "tieu thuyet nhe", "tieu thuyet light novel"
        )
        val isMangaJp = norm in setOf(
            "manga", "manga nhat", "manga tieng nhat",
            "truyen tranh nhat", "truyen tranh nhat ban"
        )

        val countryQuery =
            "query (\$country: CountryCode) { Page(perPage: $PAGE_SIZE) { " +
                "media(type: MANGA, countryOfOrigin: \$country, sort: POPULARITY_DESC) { " +
                "$MEDIA_FIELDS } } }"
        val formatQuery =
            "query (\$format: MediaFormat) { Page(perPage: $PAGE_SIZE) { " +
                "media(type: MANGA, format: \$format, sort: POPULARITY_DESC) { " +
                "$MEDIA_FIELDS } } }"
        val searchQuery =
            "query (\$search: String) { Page(perPage: $PAGE_SIZE) { " +
                "media(search: \$search, type: MANGA, sort: SEARCH_MATCH) { " +
                "$MEDIA_FIELDS } } }"

        return when {
            isManhwa -> countryQuery to mapOf("country" to "KR")
            isManhua -> countryQuery to mapOf("country" to "CN")
            isLightNovel -> formatQuery to mapOf("format" to "NOVEL")
            isMangaJp -> countryQuery to mapOf("country" to "JP")
            else -> searchQuery to mapOf("search" to raw.trim())
        }
    }

    internal fun extractAuthors(media: AniListMedia): List<String> {
        val edges = media.staff?.edges.orEmpty()
        val filtered = edges
            .filter { edge ->
                val role = edge.role.orEmpty().lowercase()
                role.contains("story") || role.contains("art") ||
                    role.contains("original") || role.contains("creator")
            }
            .mapNotNull { it.node?.name?.full?.trim()?.takeIf(String::isNotBlank) }
            .distinct()
        if (filtered.isNotEmpty()) return filtered
        return edges.firstOrNull()?.node?.name?.full?.trim()
            ?.takeIf(String::isNotBlank)?.let { listOf(it) } ?: emptyList()
    }

    /**
     * Pick the best official reading link. Wikipedia/social/directory links are
     * rejected; known publisher/reading platforms win over unknown ones.
     */
    internal fun extractOfficialLink(media: AniListMedia): String? {
        val candidates = media.externalLinks
            .filter { !it.url.isNullOrBlank() }
            .sortedByDescending { link -> officialLinkScore(link) }
        val best = candidates.firstOrNull()
        return best?.url?.takeIf { officialLinkScore(best) > 0 }
    }

    private fun officialLinkScore(link: AniListExternalLink): Int {
        val url = link.url.orEmpty().lowercase()
        val site = link.site.orEmpty().lowercase()
        if (!url.startsWith("http")) return -1000
        val host = runCatching { java.net.URI(url).host?.lowercase().orEmpty() }.getOrDefault("")
            .removePrefix("www.")
        if (NON_READING_HOSTS.any { host == it || host.endsWith(".$it") }) return -1000
        if (OFFICIAL_READING_HOSTS.any { host == it || host.endsWith(".$it") }) return 1000
        if (site.contains("official") || site.contains("publisher")) return 500
        val readingWords = listOf("manga", "comic", "read", "book", "webtoon", "novel")
        return if (readingWords.any { site.contains(it) || url.contains(it) }) 200 else 50
    }

    internal fun mapMedia(media: AniListMedia): OnlineBookItem? {
        val title = media.title.english?.trim()?.takeIf { it.isNotBlank() }
            ?: media.title.romaji?.trim()?.takeIf { it.isNotBlank() }
            ?: media.title.native?.trim()?.takeIf { it.isNotBlank() }
            ?: return null

        val altTitles = listOfNotNull(
            media.title.romaji,
            media.title.english,
            media.title.native
        )
            .map { it.trim() }
            // Keep romanised/native variants even when only letter case differs
            // ("ONE PIECE" vs "One Piece"); exact duplicates are collapsed.
            .filter { it.isNotBlank() && it != title }
            .distinct()

        val country = media.countryOfOrigin
            ?.trim()
            ?.uppercase()
            ?.takeIf { it in setOf("JP", "KR", "CN", "TW") }
            .orEmpty()

        val formatLabel = when (media.format?.uppercase()) {
            "NOVEL" -> "Light novel"
            "ONE_SHOT" -> "One-shot"
            else -> when (country) {
                "KR" -> "Manhwa"
                "CN", "TW" -> "Manhua"
                else -> "Manga"
            }
        }

        val officialLink = extractOfficialLink(media)
        val webUrl = media.siteUrl?.takeIf { it.startsWith("http") } ?: officialLink

        return OnlineBookItem(
            id = if (media.id > 0) "anilist:${media.id}" else "anilist:${title.hashCode()}",
            title = title,
            authors = extractAuthors(media),
            thumbnailUrl = media.coverImage?.large
                ?: media.coverImage?.extraLarge
                ?: media.coverImage?.medium,
            webUrl = webUrl,
            downloadUrl = null,
            format = formatLabel,
            source = OnlineSource.ANILIST.name,
            sourceDisplayName = OnlineSource.ANILIST.displayName,
            // Country is not a language; keep language blank so language filters
            // do not mislabel a Japanese manga as an "other language" book.
            language = "",
            archiveId = null,
            gutenbergId = null,
            wikisourceTitle = null,
            ebookAccess = OnlineAccess.METADATA,
            license = "",
            matchedBy = "title",
            altTitles = altTitles,
            chapterCount = media.chapters?.takeIf { it > 0 },
            publicationStatus = media.status.orEmpty(),
            officialUrl = officialLink,
            publicationCountry = country
        )
    }

    // ---- aliases for test/compatibility ----
    internal fun mapManga(media: AniListMedia): OnlineBookItem? = mapMedia(media)

    internal fun mapBook(media: AniListMedia): OnlineBookItem? = mapMedia(media)

    internal fun map(media: AniListMedia): OnlineBookItem? = mapMedia(media)

    internal fun mapItem(media: AniListMedia): OnlineBookItem? = mapMedia(media)

    internal fun toOnlineBookItem(media: AniListMedia): OnlineBookItem? = mapMedia(media)
}

// ---- DTOs ----

@Serializable
internal data class AniListRequest(
    val query: String,
    val variables: Map<String, String> = emptyMap()
)

@Serializable
internal data class AniListResponse(
    val data: AniListData? = null,
    val errors: List<AniListError> = emptyList()
)

@Serializable
internal data class AniListError(val message: String? = null)

@Serializable
internal data class AniListData(@SerialName("Page") val page: AniListPage? = null)

@Serializable
internal data class AniListPage(val media: List<AniListMedia> = emptyList())

@Serializable
internal data class AniListMedia(
    val id: Int = 0,
    val title: AniListTitle = AniListTitle(),
    val coverImage: AniListCoverImage? = null,
    val status: String? = null,
    val chapters: Int? = null,
    val volumes: Int? = null,
    val genres: List<String> = emptyList(),
    val countryOfOrigin: String? = null,
    val format: String? = null,
    val siteUrl: String? = null,
    val externalLinks: List<AniListExternalLink> = emptyList(),
    val staff: AniListStaffConnection? = null
)

@Serializable
internal data class AniListTitle(
    val romaji: String? = null,
    val english: String? = null,
    val native: String? = null
)

@Serializable
internal data class AniListCoverImage(
    val large: String? = null,
    val medium: String? = null,
    val extraLarge: String? = null
)

@Serializable
internal data class AniListExternalLink(
    val site: String? = null,
    val url: String? = null
)

@Serializable
internal data class AniListStaffConnection(
    val edges: List<AniListStaffEdge> = emptyList()
)

@Serializable
internal data class AniListStaffEdge(
    val role: String? = null,
    val node: AniListStaffNode? = null
)

@Serializable
internal data class AniListStaffNode(
    val name: AniListStaffName? = null
)

@Serializable
internal data class AniListStaffName(
    val full: String? = null
)

// ---- aliases for naming variants ----
internal typealias AniListManga = AniListMedia
internal typealias AniListResult = AniListMedia
internal typealias AniListCover = AniListCoverImage
internal typealias AniListImage = AniListCoverImage
internal typealias AniListStaff = AniListStaffConnection
internal typealias AniListStaffEdgeAlias = AniListStaffEdge
