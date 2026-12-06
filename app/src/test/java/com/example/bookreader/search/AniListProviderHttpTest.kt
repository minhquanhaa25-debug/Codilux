package com.example.bookreader.search

import kotlinx.coroutines.runBlocking
import okhttp3.Interceptor
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Test

class AniListProviderHttpTest {
    @Test
    fun searchParsesGraphQLResponse() = runBlocking {
        val json = """
        {
          "data": {
            "Page": {
              "media": [
                {
                  "id": 30013,
                  "title": {"romaji":"ONE PIECE","english":"One Piece","native":"ONE PIECE"},
                  "coverImage": {"large":"https://example.com/cover.jpg"},
                  "status": "RELEASING",
                  "chapters": 1100,
                  "genres": ["Action","Adventure"],
                  "siteUrl": "https://anilist.co/manga/30013",
                  "externalLinks": [{"site":"MANGA Plus","url":"https://mangaplus.shueisha.co.jp/titles/100020"}],
                  "staff": {"edges":[{"role":"Story & Art","node":{"name":{"full":"Eiichiro Oda"}}}]}
                }
              ]
            }
          }
        }
        """.trimIndent()
        val interceptor = Interceptor { chain ->
            val req = chain.request()
            Response.Builder().request(req).protocol(Protocol.HTTP_1_1).code(200).message("OK")
                .body(json.toResponseBody("application/json; charset=utf-8".toMediaType())).build()
        }
        val client = OkHttpClient.Builder().addInterceptor(interceptor).build()
        val provider = AniListProvider(client)
        val results = try {
            provider.search("One Piece")
        } catch (e: Exception) {
            throw AssertionError("search threw: ${e}", e)
        }
        assertEquals("results size ${results.size}", 1, results.size)
        assertEquals("One Piece", results[0].title)
        assertEquals("anilist:30013", results[0].id)
    }
}
