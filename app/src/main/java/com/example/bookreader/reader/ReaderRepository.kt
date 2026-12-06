package com.example.bookreader.reader

import org.readium.r2.shared.publication.Publication
import java.util.concurrent.ConcurrentHashMap

object ReaderRepository {

    private val map = ConcurrentHashMap<String, Publication>()

    fun put(bookId: String, publication: Publication) {
        map[bookId] = publication
    }

    fun get(bookId: String): Publication? = map[bookId]

    fun remove(bookId: String) {
        map.remove(bookId)
    }
}
