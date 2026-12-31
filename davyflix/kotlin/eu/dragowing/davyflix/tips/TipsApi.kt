package eu.dragowing.davyflix.tips

import io.ktor.client.HttpClient
import io.ktor.client.plugins.ResponseException
import io.ktor.client.request.parameter
import io.ktor.client.request.request
import io.ktor.client.request.setBody
import io.ktor.client.statement.HttpResponse
import io.ktor.client.statement.bodyAsText
import io.ktor.http.ContentType
import io.ktor.http.HttpMethod
import io.ktor.http.content.TextContent
import io.ktor.http.encodeURLPathPart
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.network.authScope

// Client for "Tip voor jou" (`/api/v2/davyflix/tips`, see CLAUDE.md in
// DragoWing/DavyFlix): one profile recommends a title to another.

data class TipRecipient(
    val userId: String,
    val profileId: String,
    val name: String,
    /** A profile on the viewer's own account. */
    val household: Boolean,
) {
    val key: String get() = "$userId:$profileId"
}

data class ReceivedTip(val fromName: String, val message: String)

/** A failed call. [status] is the HTTP status, or 0 when there was no response. */
class TipsException(val status: Int) : Exception("Tips request failed ($status)")

object TipsApi {
    private const val PATH = "/api/v2/davyflix/tips"

    suspend fun recipients(): List<TipRecipient> =
        call(HttpMethod.Get, "$PATH/recipients").items().map(::recipient)

    /** Returns who did not get it because the title is not in their catalog. */
    suspend fun send(itemId: String, to: List<TipRecipient>, message: String): List<TipRecipient> {
        val body = JSONObject()
            .put("item_id", itemId)
            .put("message", message)
            .put(
                "recipients",
                JSONArray().apply {
                    to.forEach { put(JSONObject().put("user_id", it.userId).put("profile_id", it.profileId)) }
                },
            )
        return call(HttpMethod.Post, PATH, body).items("skipped").map(::recipient)
    }

    suspend fun received(itemId: String): List<ReceivedTip> =
        call(HttpMethod.Get, PATH, itemId = itemId).items()
            .map { ReceivedTip(it.optString("from_name"), it.optString("message")) }

    suspend fun dismiss(itemId: String) {
        call(HttpMethod.Delete, "$PATH/${itemId.encodeURLPathPart()}")
    }

    private fun recipient(o: JSONObject) =
        TipRecipient(o.optString("user_id"), o.optString("profile_id"), o.optString("name"), o.optBoolean("household"))

    private fun JSONObject.items(name: String = "items"): List<JSONObject> {
        val array = optJSONArray(name) ?: return emptyList()
        return (0 until array.length()).mapNotNull { array.optJSONObject(it) }
    }

    private suspend fun call(
        method: HttpMethod,
        path: String,
        body: JSONObject? = null,
        itemId: String? = null,
    ): JSONObject = try {
        val koin = GlobalContext.get()
        val scope = koin.get<TokenManager>().snapshotCurrentScope() ?: throw TipsException(0)
        val response: HttpResponse = try {
            koin.get<HttpClient>().request(scope.serverUrl.trimEnd('/') + path) {
                this.method = method
                authScope(scope)
                if (itemId != null) parameter("item_id", itemId)
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        } catch (e: ResponseException) {
            e.response
        }
        if (!response.status.isSuccess()) throw TipsException(response.status.value)
        JSONObject(response.bodyAsText().ifBlank { "{}" })
    } catch (e: CancellationException) {
        throw e
    } catch (e: TipsException) {
        throw e
    } catch (_: Exception) {
        throw TipsException(0)
    }
}
