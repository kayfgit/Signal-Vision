package app.signalvision.data

import java.io.IOException
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.suspendCancellableCoroutine
import okhttp3.Call
import okhttp3.Callback
import okhttp3.FormBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

/** POSTs one form field and returns the body, or throws [SourceFailure] for an HTTP error status. */
internal suspend fun OkHttpClient.postForm(url: String, userAgent: String, accept: String, field: String, value: String): String {
    val request = Request.Builder()
        .url(url)
        .header("User-Agent", userAgent)
        .header("Accept", accept)
        .post(FormBody.Builder().add(field, value).build())
        .build()
    newCall(request).await().use { r ->
        val body = r.body.string()
        if (!r.isSuccessful) throw SourceFailure.forHttpStatus(r.code, r.header("Retry-After")).withDetail(body)
        return body
    }
}

/** Adds the server's own one-line explanation (e.g. a QLever exception) to the failure message. */
private fun SourceFailure.withDetail(body: String): SourceFailure {
    val detail = Regex(""""exception"\s*:\s*"((?:[^"\\]|\\.){1,160})""").find(body)?.groupValues?.get(1) ?: return this
    return SourceFailure("$message: $detail", pauseMs, retrySameServer)
}

internal fun hostOf(url: String) = url.substringAfter("://").substringBefore('/')

internal suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response)
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(e)
        }
    })
    cont.invokeOnCancellation { runCatching { cancel() } }
}
