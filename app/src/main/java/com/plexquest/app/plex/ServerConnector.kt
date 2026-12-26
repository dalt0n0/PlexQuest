package com.plexquest.app.plex

import java.util.concurrent.TimeUnit
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancelChildren
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.selects.select
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.Request

/**
 * Finds the best working address for a server.
 *
 * plex.tv lists every address a server might have, most of which don't work from where the headset
 * is. All of them are tried at once; a home-network address wins over a remote one, and Plex's
 * bandwidth-limited relay is used only when nothing else answers.
 */
class ServerConnector(private val http: PlexHttp) {
    private val probe = http.client.newBuilder()
        .connectTimeout(4, TimeUnit.SECONDS)
        .callTimeout(6, TimeUnit.SECONDS)
        .build()

    private data class Candidate(val url: String, val kind: ConnectionKind)

    suspend fun connect(resource: Resource, accountToken: String): PlexServer? {
        val token = resource.accessToken ?: accountToken
        val candidates = resource.connections.flatMap { c ->
            val kind = when {
                c.relay -> ConnectionKind.RELAY
                c.local -> ConnectionKind.LOCAL
                else -> ConnectionKind.REMOTE
            }
            buildList {
                add(Candidate(c.uri.trimEnd('/'), kind))
                // plex.direct names fail on routers that block DNS rebinding; the bare address still works.
                if (c.local && c.address.isNotEmpty() && ':' !in c.address) {
                    add(Candidate("http://${c.address}:${c.port}", kind))
                }
            }
        }.distinctBy { it.url }

        for (kind in ConnectionKind.entries) {
            val winner = firstToAnswer(candidates.filter { it.kind == kind }, resource.clientIdentifier) ?: continue
            return PlexServer(resource.clientIdentifier, resource.name, winner.url, token, kind)
        }
        return null
    }

    /** For servers plex.tv doesn't know about. Accepts "192.168.1.5", "nas:32400" or a full URL. */
    suspend fun connectManually(input: String, token: String): PlexServer {
        val url = normaliseAddress(input) ?: throw PlexException("That doesn't look like a server address")
        val info = identity(url) ?: throw PlexException("No Plex server answered at $url")
        val server = PlexServer(info.machineIdentifier.orEmpty(), url.substringAfter("://").substringBefore(':'), url, token)
        // /identity is public, so make sure this account is really allowed in before accepting it.
        val root = http.json<ContainerEnvelope>(
            Request.Builder().url("$url/").header(PlexHttp.TOKEN, token).build(), probe,
        ).container
        return server.copy(name = root.friendlyName ?: server.name)
    }

    private suspend fun firstToAnswer(candidates: List<Candidate>, id: String): Candidate? = coroutineScope {
        val pending = candidates.map { c -> async { c.takeIf { identity(c.url)?.machineIdentifier == id } } }.toMutableList()
        while (pending.isNotEmpty()) {
            val (done, result) = select { pending.forEach { d -> d.onAwait { d to it } } }
            if (result != null) {
                coroutineContext.cancelChildren()
                return@coroutineScope result
            }
            pending.remove(done)
        }
        null
    }

    private suspend fun identity(url: String): MediaContainer? = try {
        http.json<ContainerEnvelope>(Request.Builder().url("$url/identity").build(), probe).container
    } catch (e: CancellationException) {
        throw e
    } catch (_: Exception) {
        null
    }

    companion object {
        fun normaliseAddress(input: String): String? {
            val raw = input.trim().trimEnd('/')
            if (raw.isEmpty() || raw.any(Char::isWhitespace)) return null
            val hasScheme = raw.startsWith("http://") || raw.startsWith("https://")
            val parsed = (if (hasScheme) raw else "http://$raw").toHttpUrlOrNull() ?: return null
            val explicitPort = Regex(":\\d+$").containsMatchIn(raw)
            val port = if (hasScheme || explicitPort) parsed.port else 32400
            return "${parsed.scheme}://${parsed.host}:$port"
        }
    }
}
