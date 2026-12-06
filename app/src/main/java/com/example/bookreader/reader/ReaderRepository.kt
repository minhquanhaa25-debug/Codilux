package com.example.bookreader.reader

import org.readium.r2.shared.publication.Publication
import java.util.concurrent.ConcurrentHashMap

object ReaderRepository {

    private val map = ConcurrentHashMap<String, Publication>()

    fun put(bookId: String, publication: Publication) {
        val previous = map.put(bookId, publication)
        if (previous != null && previous !== publication) {
            runCatching { previous.close() }
        }
    }

    fun get(bookId: String): Publication? = map[bookId]

    fun remove(bookId: String, expected: Publication? = null) {
        val removed = if (expected != null) {
            if (map.remove(bookId, expected)) expected else null
        } else {
            map.remove(bookId)
        }
        if (removed != null) {
            runCatching { removed.close() }
        }
    }
}
