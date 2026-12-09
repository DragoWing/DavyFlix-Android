package eu.dragowing.davyflix.admin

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
import io.ktor.http.isSuccess
import kotlinx.coroutines.CancellationException
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import org.koin.core.context.GlobalContext
import org.siloserver.silo.network.TokenManager
import org.siloserver.silo.network.authScope
import java.time.Instant

// Client for the admin API of the DavyFlix server (DragoWing/DavyFlix,
// contracts/api/v2/openapi.json). Requests go through the app's shared Ktor
// client pinned to the active server and profile, so the bearer token, profile
// headers and token refresh work as for every other call. The server checks
// the admin role on every request; the app only hides the entry point.

data class AdminUser(
    val id: String,
    val username: String,
    val email: String,
    val role: String,
    val enabled: Boolean,
    val isOwner: Boolean,
    val passwordLogin: Boolean,
    val passwordChangeRequired: Boolean,
    val lastActiveAtMs: Long?,
    val createdAtMs: Long?,
) {
    val isAdmin: Boolean get() = role.equals("admin", ignoreCase = true)
}

/** One device's live status (`GET /admin/davyflix/presence`, see presence/DavyFlixPresence.kt). */
data class AdminPresence(
    val userId: String,
    val profileName: String?,
    val deviceId: String,
    val deviceName: String?,
    val client: String?,
    val label: String,
    val online: Boolean,
    val lastSeenMs: Long?,
    val sinceMs: Long?,
) {
    /** "DavyFlix Android TV · SHIELD · Davy". */
    val deviceLine: String
        get() = listOfNotNull(
            client?.takeIf { it.isNotBlank() } ?: "Onbekende app",
            deviceName?.takeIf { it.isNotBlank() && it != client },
            profileName?.takeIf { it.isNotBlank() },
        ).joinToString(" · ")
}

data class NewAdminUser(
    val username: String,
    val email: String,
    val password: String,
    val admin: Boolean,
    val requirePasswordChange: Boolean,
)

data class PasswordResetResult(
    val delivery: String,
    val deliveryStatus: String,
    val expiresAtMs: Long?,
    val resetUrl: String?,
)

data class AdminLibrary(
    val id: String,
    val name: String,
    val type: String,
    val paths: List<String>,
    val enabled: Boolean,
    val lastScannedAtMs: Long?,
    val scanWarning: String?,
)

data class HealthComponent(val configured: Boolean, val ok: Boolean?, val latencyMs: Double?)

data class ServerStatus(
    val startedAtMs: Long?,
    val restartRequired: Boolean,
    val restartRequiredReasons: List<String>,
    val restartRequested: Boolean,
    val postgres: HealthComponent?,
    val redis: HealthComponent?,
    val errors24h: Int,
    val warnings24h: Int,
)

data class BuildInfo(val available: Boolean, val display: String, val buildNumber: Int, val revision: String, val builtAtMs: Long?)

data class TaskExecution(val status: String, val startedAtMs: Long?, val completedAtMs: Long?, val durationMs: Long, val error: String?)

data class AdminTask(
    val key: String,
    val name: String,
    val description: String,
    val category: String,
    val state: String,
    val progress: Double,
    val manualOnly: Boolean,
    val nextRunAtMs: Long?,
    val lastExecution: TaskExecution?,
) {
    val isRunning: Boolean get() = state == "running" || state == "cancelling"
}

data class SettingsSaveResult(val restartRequired: Boolean, val restartKeys: List<String>)

data class CheckResult(val success: Boolean, val message: String)

data class RestartResult(val status: String, val message: String, val notifiedSessions: Int)

/** A failed admin call. [status] is the HTTP status, or 0 when there was no response. */
class AdminException(val status: Int, message: String) : Exception(message)

object AdminApi {
    private const val V2 = "/api/v2"

    private val client: HttpClient get() = GlobalContext.get().get<HttpClient>()
    private val tokens: TokenManager get() = GlobalContext.get().get<TokenManager>()

    // --- status ----------------------------------------------------------------

    suspend fun serverStatus(): ServerStatus {
        val o = call(HttpMethod.Get, "$V2/admin/server/status")
        val health = o.optJSONObject("health")
        return ServerStatus(
            startedAtMs = o.instant("started_at"),
            restartRequired = o.optBoolean("restart_required"),
            restartRequiredReasons = o.optJSONArray("restart_required_reasons").strings()
                .ifEmpty { listOfNotNull(o.str("restart_required_reason")?.takeIf { it.isNotBlank() }) },
            restartRequested = o.optBoolean("restart_requested"),
            postgres = health?.optJSONObject("postgres")?.let(::parseHealth),
            redis = health?.optJSONObject("redis")?.let(::parseHealth),
            errors24h = health?.optInt("errors_24h") ?: 0,
            warnings24h = health?.optInt("warnings_24h") ?: 0,
        )
    }

    suspend fun buildInfo(): BuildInfo {
        val o = call(HttpMethod.Get, "$V2/admin/system/build")
        return BuildInfo(
            available = o.optBoolean("available"),
            display = o.str("display").orEmpty(),
            buildNumber = o.optInt("build_number"),
            revision = o.str("revision").orEmpty(),
            builtAtMs = o.instant("built_at"),
        )
    }

    suspend fun restartServer(): RestartResult {
        val o = call(
            HttpMethod.Post,
            "$V2/admin/server/restart",
            JSONObject().put("reason", "Herstart vanuit de DavyFlix-app"),
        )
        return RestartResult(o.str("status").orEmpty(), o.str("message").orEmpty(), o.optInt("notified_sessions"))
    }

    // --- users -----------------------------------------------------------------

    suspend fun users(): List<AdminUser> {
        val all = mutableListOf<AdminUser>()
        var cursor: String? = null
        do {
            val query = buildMap {
                put("limit", "200")
                cursor?.let { put("cursor", it) }
            }
            val o = call(HttpMethod.Get, "$V2/admin/users", query = query)
            all += o.optJSONArray("items").objects().map(::parseUser)
            val page = o.optJSONObject("page")
            cursor = page?.str("next_cursor")?.takeIf { page.optBoolean("has_more") && it.isNotBlank() }
        } while (cursor != null)
        return all
    }

    /** Every device seen lately with its live status; an older server without it gives an empty list. */
    suspend fun presence(): List<AdminPresence> {
        val o = try {
            call(HttpMethod.Get, "$V2/admin/davyflix/presence")
        } catch (e: AdminException) {
            if (e.status == 404 || e.status == 405) return emptyList() else throw e
        }
        return o.optJSONArray("items").objects().map {
            AdminPresence(
                userId = it.str("user_id").orEmpty(),
                profileName = it.str("profile_name"),
                deviceId = it.str("device_id").orEmpty(),
                deviceName = it.str("device_name"),
                client = it.str("client"),
                label = it.str("label").orEmpty(),
                online = it.optBoolean("online"),
                lastSeenMs = it.instant("last_seen"),
                sinceMs = it.instant("since"),
            )
        }
    }

    /** Creates an account with a default profile and returns its id. */
    suspend fun createUser(user: NewAdminUser): String {
        val body = JSONObject()
            .put("username", user.username.trim())
            .put("email", user.email.trim())
            .put("password", user.password)
            .put("role", if (user.admin) "admin" else "user")
            .put("create_default_profile", true)
            .put("require_password_change", user.requirePasswordChange)
        return call(HttpMethod.Post, "$V2/admin/users", body).str("id").orEmpty()
    }

    suspend fun setRole(userId: String, admin: Boolean) =
        updateUser(userId, JSONObject().put("role", if (admin) "admin" else "user"))

    suspend fun setEnabled(userId: String, enabled: Boolean) =
        updateUser(userId, JSONObject().put("enabled", enabled))

    /** Sets a new password; with [requireChange] the user must pick another at the next sign-in. */
    suspend fun setPassword(userId: String, password: String, requireChange: Boolean) =
        updateUser(userId, JSONObject().put("password", password).put("require_password_change", requireChange))

    private suspend fun updateUser(userId: String, body: JSONObject) {
        call(HttpMethod.Put, "$V2/admin/users/${encode(userId)}", body)
    }

    suspend fun deleteUser(userId: String) {
        call(HttpMethod.Delete, "$V2/admin/users/${encode(userId)}")
    }

    /** [delivery] is "email" (the server mails the link) or "link" (returned to show). */
    suspend fun passwordReset(userId: String, delivery: String): PasswordResetResult {
        val o = call(HttpMethod.Post, "$V2/admin/users/${encode(userId)}/password-reset", JSONObject().put("delivery", delivery))
        return PasswordResetResult(
            delivery = o.str("delivery").orEmpty(),
            deliveryStatus = o.str("delivery_status").orEmpty(),
            expiresAtMs = o.instant("expires_at"),
            resetUrl = o.str("reset_url")?.takeIf { it.isNotBlank() },
        )
    }

    // --- libraries ---------------------------------------------------------------

    suspend fun libraries(): List<AdminLibrary> =
        call(HttpMethod.Get, "$V2/libraries").optJSONArray("items").objects().map(::parseLibrary)

    suspend fun createLibrary(name: String, type: String, paths: List<String>): AdminLibrary {
        val body = JSONObject()
            .put("name", name.trim())
            .put("type", type)
            .put("paths", JSONArray(paths))
        return parseLibrary(call(HttpMethod.Post, "$V2/libraries", body))
    }

    suspend fun updateLibrary(id: String, name: String? = null, paths: List<String>? = null, enabled: Boolean? = null): AdminLibrary {
        val body = JSONObject()
        name?.let { body.put("name", it.trim()) }
        paths?.let { body.put("paths", JSONArray(it)) }
        enabled?.let { body.put("enabled", it) }
        return parseLibrary(call(HttpMethod.Patch, "$V2/libraries/${encode(id)}", body))
    }

    /** Queues the job that deletes the library and its items (the files stay on disk). */
    suspend fun deleteLibrary(id: String) {
        call(HttpMethod.Delete, "$V2/libraries/${encode(id)}")
    }

    suspend fun scanLibrary(id: String) {
        call(HttpMethod.Post, "$V2/scan", JSONObject().put("library_id", id))
    }

    /** [mode] is "quick" or "full". */
    suspend fun refreshLibraryMetadata(id: String, mode: String) {
        call(HttpMethod.Post, "$V2/libraries/${encode(id)}/refresh-metadata", JSONObject().put("mode", mode))
    }

    // --- settings ----------------------------------------------------------------

    /** Effective settings: stored values over the server defaults. Secrets are left out. */
    suspend fun settings(): Map<String, String> {
        val o = call(HttpMethod.Get, "$V2/admin/settings/effective")
        return buildMap {
            o.keys().forEach { key -> put(key, if (o.isNull(key)) "" else o.optString(key)) }
        }
    }

    suspend fun saveSettings(values: Map<String, String>): SettingsSaveResult {
        val o = call(HttpMethod.Put, "$V2/admin/settings", JSONObject().put("values", JSONObject(values)))
        return SettingsSaveResult(o.optBoolean("restart_required"), o.optJSONArray("restart_required_keys").strings())
    }

    /** Runs the server's connection check [kind] (for example "virtual_library") on unsaved values. */
    suspend fun checkSettings(kind: String, values: Map<String, String>): CheckResult {
        val body = JSONObject()
            .put("values", JSONObject(values))
            .put("dirty_keys", JSONArray(values.keys.toList()))
        val o = call(HttpMethod.Post, "$V2/admin/settings/check/${encode(kind)}", body)
        return CheckResult(o.optBoolean("success"), o.str("message").orEmpty())
    }

    // --- tasks -------------------------------------------------------------------

    suspend fun tasks(): List<AdminTask> =
        call(HttpMethod.Get, "$V2/admin/tasks").optJSONArray("items").objects().map(::parseTask)

    suspend fun runTask(key: String): AdminTask =
        parseTask(call(HttpMethod.Post, "$V2/admin/tasks/${encode(key)}/run"))

    suspend fun cancelTask(key: String): AdminTask =
        parseTask(call(HttpMethod.Post, "$V2/admin/tasks/${encode(key)}/cancel"))

    // --- plumbing ----------------------------------------------------------------

    private suspend fun call(
        method: HttpMethod,
        path: String,
        body: JSONObject? = null,
        query: Map<String, String> = emptyMap(),
    ): JSONObject {
        val scope = try {
            tokens.snapshotCurrentScope()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            null
        } ?: throw AdminException(0, "Je bent niet aangemeld bij een DavyFlix-server.")

        val response: HttpResponse = try {
            client.request(scope.serverUrl.trimEnd('/') + path) {
                this.method = method
                authScope(scope)
                query.forEach { (key, value) -> parameter(key, value) }
                if (body != null) setBody(TextContent(body.toString(), ContentType.Application.Json))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: ResponseException) {
            e.response
        } catch (e: Exception) {
            throw AdminException(0, "Geen verbinding met de server: ${e.message ?: e.javaClass.simpleName}")
        }

        val text = try {
            response.bodyAsText()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            ""
        }
        val status = response.status.value
        if (!response.status.isSuccess()) throw AdminException(status, problemMessage(status, text))
        if (text.isBlank()) return JSONObject()
        return try {
            JSONObject(text)
        } catch (e: JSONException) {
            throw AdminException(status, "De server gaf een onverwacht antwoord.")
        }
    }

    private fun problemMessage(status: Int, text: String): String {
        val problem = try {
            JSONObject(text)
        } catch (e: JSONException) {
            null
        }
        val detail = problem?.str("detail")?.takeIf { it.isNotBlank() }
            ?: problem?.str("title")?.takeIf { it.isNotBlank() }
        val fieldErrors = problem?.optJSONArray("errors").objects()
            .mapNotNull { e -> e.str("message")?.takeIf { it.isNotBlank() }?.let { m -> e.str("location")?.let { "$it: $m" } ?: m } }
        val full = listOfNotNull(detail, fieldErrors.takeIf { it.isNotEmpty() }?.joinToString("; ")).joinToString(" ")
            .takeIf { it.isNotBlank() }
        return when (status) {
            401 -> "Je sessie is verlopen. Meld je opnieuw aan."
            403 -> full?.let { "Geen toegang: $it" } ?: "Geen toegang. Dit kan alleen een beheerder."
            404 -> full ?: "Niet gevonden op de server."
            409, 412 -> full ?: "Dit is intussen op de server gewijzigd. Vernieuw en probeer opnieuw."
            503 -> full ?: "Deze functie is nu niet beschikbaar op de server."
            else -> full ?: "Serverfout ($status)."
        }
    }

    private fun parseUser(o: JSONObject) = AdminUser(
        id = o.str("id").orEmpty(),
        username = o.str("username").orEmpty(),
        email = o.str("email").orEmpty(),
        role = o.str("role").orEmpty(),
        enabled = o.optBoolean("enabled", true),
        isOwner = o.optBoolean("is_owner"),
        passwordLogin = o.optBoolean("password_login", true),
        passwordChangeRequired = o.optBoolean("password_change_required"),
        lastActiveAtMs = o.instant("last_active_at"),
        createdAtMs = o.instant("created_at"),
    )

    private fun parseLibrary(o: JSONObject) = AdminLibrary(
        id = o.str("id").orEmpty(),
        name = o.str("name").orEmpty(),
        type = o.str("type").orEmpty(),
        paths = o.optJSONArray("paths").strings(),
        enabled = o.optBoolean("enabled", true),
        lastScannedAtMs = o.instant("last_scanned_at"),
        scanWarning = o.str("scan_warning_message")?.takeIf { it.isNotBlank() },
    )

    private fun parseHealth(o: JSONObject) = HealthComponent(
        configured = o.optBoolean("configured"),
        ok = if (o.has("ok") && !o.isNull("ok")) o.optBoolean("ok") else null,
        latencyMs = if (o.has("latency_ms") && !o.isNull("latency_ms")) o.optDouble("latency_ms") else null,
    )

    private fun parseTask(o: JSONObject) = AdminTask(
        key = o.str("key").orEmpty(),
        name = o.str("name").orEmpty(),
        description = o.str("description").orEmpty(),
        category = o.str("category").orEmpty(),
        state = o.str("state").orEmpty(),
        progress = o.optDouble("progress", 0.0).takeIf { !it.isNaN() } ?: 0.0,
        manualOnly = o.optBoolean("manual_only"),
        nextRunAtMs = o.instant("next_run_at"),
        lastExecution = o.optJSONObject("last_execution")?.let { e ->
            TaskExecution(
                status = e.str("status").orEmpty(),
                startedAtMs = e.instant("started_at"),
                completedAtMs = e.instant("completed_at"),
                durationMs = e.optLong("duration_ms"),
                error = e.str("error_message")?.takeIf { it.isNotBlank() },
            )
        },
    )

    private fun encode(segment: String): String =
        java.net.URLEncoder.encode(segment, "UTF-8").replace("+", "%20")

    private fun JSONObject.str(key: String): String? = if (!has(key) || isNull(key)) null else optString(key)

    private fun JSONObject.instant(key: String): Long? {
        val value = str(key)?.takeIf { it.isNotBlank() } ?: return null
        return try {
            Instant.parse(value).toEpochMilli()
        } catch (e: Exception) {
            null
        }
    }

    private fun JSONArray?.objects(): List<JSONObject> {
        if (this == null) return emptyList()
        return buildList { for (i in 0 until length()) optJSONObject(i)?.let(::add) }
    }

    private fun JSONArray?.strings(): List<String> {
        if (this == null) return emptyList()
        return buildList { for (i in 0 until length()) optString(i).takeIf { it.isNotBlank() }?.let(::add) }
    }
}
