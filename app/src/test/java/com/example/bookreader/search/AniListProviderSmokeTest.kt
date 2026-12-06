package com.example.bookreader.search

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class AniListProviderSmokeTest {
    @Test
    fun mapMedia_mapsTitleAndMetadata() = runBlocking {
        val provider = AniListProvider(OkHttpClient())
        val media = AniListMedia(
            id = 30013,
            title = AniListTitle(romaji = "ONE PIECE", english = "One Piece", native = "ONE PIECE"),
            coverImage = AniListCoverImage(large = "https://example.com/cover.jpg"),
            status = "RELEASING",
            chapters = 1100,
            genres = listOf("Action", "Adventure"),
            siteUrl = "https://anilist.co/manga/30013"
        )
        val item = provider.mapMedia(media)
        assertNotNull(item)
        item ?: return@runBlocking
        assertEquals("anilist:30013", item.id)
        assertEquals("One Piece", item.title)
        assertEquals("AniList", item.sourceDisplayName)
        assertEquals("Manga", item.format)
        assertEquals("https://anilist.co/manga/30013", item.webUrl)
        assertTrue(item.ebookAccess == "metadata")
    }
}
