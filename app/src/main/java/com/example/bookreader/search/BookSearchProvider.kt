package com.example.bookreader.search

import com.example.bookreader.data.OnlineBookItem
import com.example.bookreader.data.OnlineSource
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

interface BookSearchProvider {
    val source: OnlineSource

    /** Tên hiển thị của nguồn; mặc định lấy theo [source]. */
    val displayName: String
        get() = source.displayName

    suspend fun search(query: String): List<OnlineBookItem>
}

/** Phản hồi HTTP đã đọc xong body, dùng chung cho mọi provider. */
internal data class HttpTextResponse(
    val code: Int,
    val body: String
) {
    val isSuccessful: Boolean get() = code in 200..299
}

/**
 * Gọi OkHttp bằng callback và đọc body ngay trên luồng mạng. Nhờ vậy khi
 * coroutine bị huỷ (query mới / timeout), `call.cancel()` cắt luôn socket thay
 * vì để request cũ treo tới hết read-timeout.
 */
internal suspend fun OkHttpClient.fetchText(request: Request): HttpTextResponse =
    suspendCancellableCoroutine { continuation ->
        val call = newCall(request)
        continuation.invokeOnCancellation {
            runCatching { call.cancel() }
        }
        call.enqueue(object : Callback {
            override fun onFailure(call: Call, e: IOException) {
                if (continuation.isActive) continuation.resumeWithException(e)
            }

            override fun onResponse(call: Call, response: Response) {
                try {
                    response.use {
                        val text = it.body.string()
                        val result = HttpTextResponse(code = it.code, body = text)
                        if (continuation.isActive) continuation.resume(result)
                    }
                } catch (e: Exception) {
                    if (continuation.isActive) continuation.resumeWithException(e)
                }
            }
        })
    }
