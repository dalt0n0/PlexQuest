package com.plexquest.app.plex

import com.plexquest.app.BuildConfig
import java.io.IOException
import java.util.concurrent.TimeUnit
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.serialization.decodeFromString
import okhttp3.Call
import okhttp3.Callback
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response

class PlexException(message: String, val code: Int = 0, cause: Throwable? = null) : IOException(message, cause)

/**
 * One HTTP client for the API, artwork and video.
 *
 * The server token travels only as a header, and only to the server it belongs to, so it never
 * ends up in a URL, a log line or a third-party request.
 */
class PlexHttp(val clientId: String) {
    @Volatile var server: PlexServer? = null

    val client: OkHttpClient = OkHttpClient.Builder()
        .connectTimeout(10, TimeUnit.SECONDS)
        .readTimeout(30, TimeUnit.SECONDS)
        .addNetworkInterceptor { chain ->
            // A network interceptor runs again after redirects, so the host check cannot be bypassed.
            val request = chain.request()
            val active = server
            val sameHost = active?.baseUrl?.toHttpUrlOrNull()?.let {
                it.host == request.url.host && it.port == request.url.port
            } == true
            chain.proceed(
                if (sameHost && request.header(TOKEN) == null) {
                    request.newBuilder().header(TOKEN, active!!.token).build()
                } else request,
            )
        }
        .addInterceptor { chain ->
            val b = chain.request().newBuilder()
            identity().forEach { (k, v) -> b.header(k, v) }
            chain.proceed(b.build())
        }
        .build()

    fun identity(): Map<String, String> = mapOf(
        "X-Plex-Client-Identifier" to clientId,
        "X-Plex-Product" to "PlexQuest",
        "X-Plex-Version" to BuildConfig.VERSION_NAME,
        "X-Plex-Platform" to "Android",
        "X-Plex-Platform-Version" to android.os.Build.VERSION.RELEASE.orEmpty(),
        "X-Plex-Device" to "Meta Quest",
        "X-Plex-Device-Name" to "PlexQuest",
    )

    suspend inline fun <reified T> json(request: Request, client: OkHttpClient = this.client): T {
        val body = text(request, client)
        return withContext(Dispatchers.Default) {
            try {
                PlexJson.decodeFromString<T>(body)
            } catch (e: IllegalArgumentException) {
                throw PlexException("The server sent a reply PlexQuest couldn't read", cause = e)
            }
        }
    }

    suspend fun text(request: Request, client: OkHttpClient = this.client): String {
        val withAccept = request.newBuilder().header("Accept", "application/json").build()
        return withContext(Dispatchers.IO) {
            client.newCall(withAccept).await().use { response ->
                if (!response.isSuccessful) throw PlexException(describe(response.code), response.code)
                response.body?.string().orEmpty()
            }
        }
    }

    private fun describe(code: Int) = when (code) {
        401 -> "Your Plex sign-in has expired"
        403 -> "This account doesn't have access"
        404 -> "That's no longer on the server"
        in 500..599 -> "The Plex server had a problem ($code)"
        else -> "Plex returned an error ($code)"
    }

    companion object {
        const val TOKEN = "X-Plex-Token"
    }
}

private suspend fun Call.await(): Response = suspendCancellableCoroutine { cont ->
    cont.invokeOnCancellation { cancel() }
    enqueue(object : Callback {
        override fun onResponse(call: Call, response: Response) = cont.resume(response) { _, r, _ -> r.close() }
        override fun onFailure(call: Call, e: IOException) {
            if (!cont.isCancelled) cont.resumeWithException(PlexException("Can't reach the server", cause = e))
        }
    })
}
