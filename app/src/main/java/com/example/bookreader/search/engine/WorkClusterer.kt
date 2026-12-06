package com.example.bookreader.search.engine

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.search.SearchRelevance
import java.util.Locale

/**
 * Groups results that describe the same work and merges each group into one card.
 *
 * Two records are the same work when they share an ISBN, a catalogue id
 * (Gutenberg/IA/Wikisource), or the same canonical title (+ author). Merging keeps
 * the record with the best reading option (direct download first) and unions the
 * source labels, so "Wuthering Heights" from Open Library and Standard Ebooks is
 * shown once with both sources.
 */
object WorkClusterer {

    private val ISBN_REGEX = Regex("(?:isbn[:\\-]?)(\\d{10,13})", RegexOption.IGNORE_CASE)

    fun merge(items: List<OnlineBookItem>): List<OnlineBookItem> {
        if (items.size <= 1) return items

        val parent = IntArray(items.size) { it }
        fun find(x: Int): Int {
            var root = x
            while (parent[root] != root) {
                parent[root] = parent[parent[root]]
                root = parent[root]
            }
            return root
        }
        fun union(a: Int, b: Int) {
            val ra = find(a)
            val rb = find(b)
            if (ra != rb) parent[rb] = ra
        }

        val keyOwner = HashMap<String, Int>(items.size * 4)
        items.forEachIndexed { index, item ->
            for (key in keys(item)) {
                val owner = keyOwner[key]
                if (owner == null) keyOwner[key] = index else union(index, owner)
            }
        }

        val groups = LinkedHashMap<Int, MutableList<Int>>()
        items.indices.forEach { index ->
            groups.getOrPut(find(index)) { mutableListOf() }.add(index)
        }

        return groups.values.map { indices ->
            if (indices.size == 1) items[indices.first()]
            else mergeGroup(indices.map { items[it] })
        }
    }

    internal fun keys(item: OnlineBookItem): List<String> {
        val keys = ArrayList<String>(5)
        item.archiveId?.trim()?.takeIf { it.isNotBlank() }?.let {
            keys.add("ia:${it.lowercase(Locale.ROOT)}")
        }
        item.gutenbergId?.trim()?.takeIf { it.isNotBlank() }?.let {
            keys.add("pg:${it.trimStart('0').ifBlank { "0" }}")
        }
        item.wikisourceTitle?.trim()?.takeIf { it.isNotBlank() }?.let {
            val canonical = SearchRelevance.canonicalTitle(it)
            val author = SearchRelevance.canonicalAuthor(item.authors.firstOrNull())
            if (canonical.isNotBlank()) {
                keys.add(if (author.isNotBlank()) "ws:$canonical|$author" else "ws:$canonical")
            }
        }
        ISBN_REGEX.find(item.id)?.groupValues?.getOrNull(1)?.let { isbn ->
            if (isbn.isNotBlank()) keys.add("isbn:$isbn")
        }
        if (item.id.isNotBlank()) keys.add("id:${item.id.trim()}")

        val title = SearchRelevance.canonicalTitle(item.title)
        if (title.isNotBlank()) {
            val author = SearchRelevance.canonicalAuthor(item.authors.firstOrNull())
            keys.add(if (author.isNotBlank()) "ta:$title|$author" else "t:$title")
        }
        return keys
    }

    internal fun mergeGroup(group: List<OnlineBookItem>): OnlineBookItem {
        val best = group.maxWithOrNull(
            compareBy<OnlineBookItem> {
                when {
                    !it.downloadUrl.isNullOrBlank() -> 4
                    it.isDownloadable -> 3
                    !it.webUrl.isNullOrBlank() -> 1
                    else -> 0
                }
            }
                .thenBy { if (it.format.equals("EPUB", ignoreCase = true)) 2 else 1 }
                .thenBy { if (!it.thumbnailUrl.isNullOrBlank()) 1 else 0 }
                .thenBy { SearchRelevance.sourceTrust(it.source) }
        ) ?: group.first()

        val authors = group
            .flatMap { it.authors }
            .map { it.trim() }
            .filter { it.isNotBlank() }
            .distinctBy { SearchRelevance.canonicalAuthor(it) }
        val sourceLabels = group
            .map { it.sourceDisplayName.ifBlank { it.source } }
            .filter { it.isNotBlank() }
            .distinct()

        fun <T : Any> firstPresent(selector: (OnlineBookItem) -> T?): T? =
            group.firstNotNullOfOrNull { selector(it) }

        return best.copy(
            authors = authors,
            thumbnailUrl = best.thumbnailUrl ?: firstPresent { it.thumbnailUrl },
            webUrl = best.webUrl ?: firstPresent { it.webUrl },
            downloadUrl = best.downloadUrl ?: firstPresent { it.downloadUrl },
            language = best.language.ifBlank {
                firstPresent { it.language.takeIf(String::isNotBlank) } ?: ""
            },
            archiveId = best.archiveId ?: firstPresent { it.archiveId },
            gutenbergId = best.gutenbergId ?: firstPresent { it.gutenbergId },
            wikisourceTitle = best.wikisourceTitle ?: firstPresent { it.wikisourceTitle },
            altTitles = (best.altTitles + group.flatMap { it.altTitles })
                .map { it.trim() }
                .filter { it.isNotBlank() }
                .distinct(),
            chapterCount = best.chapterCount ?: firstPresent { it.chapterCount },
            publicationStatus = best.publicationStatus.ifBlank {
                firstPresent { it.publicationStatus.takeIf(String::isNotBlank) } ?: ""
            },
            officialUrl = best.officialUrl ?: firstPresent { it.officialUrl },
            publicationCountry = best.publicationCountry.ifBlank {
                firstPresent { it.publicationCountry.takeIf(String::isNotBlank) } ?: ""
            },
            sourceDisplayName = sourceLabels.take(3).joinToString(" · ")
                .ifBlank { best.sourceDisplayName }
        )
    }
}
