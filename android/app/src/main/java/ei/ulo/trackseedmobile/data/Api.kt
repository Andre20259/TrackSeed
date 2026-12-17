package ei.ulo.trackseedmobile.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONObject
import java.io.IOException
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/** HTTP and WebSocket access to the TrackSeed backend. Failures are [IOException]s with a message for the user. */
class Api(private val server: () -> String, private val token: () -> String) {
    private val client = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(10, TimeUnit.SECONDS)
        .pingInterval(10, TimeUnit.SECONDS) // notices a lost connection, which a silent WebSocket would not
        .build()

    suspend fun get(path: String): String = call("GET", path, null)
    suspend fun patch(path: String, body: JSONObject): String = call("PATCH", path, body)
    suspend fun delete(path: String): String = call("DELETE", path, null)

    fun webSocket(path: String, listener: WebSocketListener): WebSocket = client.newWebSocket(request(path).build(), listener)

    private fun request(path: String): Request.Builder = try {
        Request.Builder().url(server() + path).apply { if (token().isNotEmpty()) header("Authorization", "Bearer ${token()}") }
    } catch (e: IllegalArgumentException) {
        throw IOException("\"${server()}\" is not a valid server address. Change it in Settings.", e)
    }

    private suspend fun call(method: String, path: String, body: JSONObject?): String = withContext(Dispatchers.IO) {
        val request = request(path).method(method, body?.toString()?.toRequestBody("application/json".toMediaType())).build()
        val response = try {
            client.newCall(request).execute()
        } catch (e: IOException) {
            throw IOException("Can't reach the server at ${server()}", e)
        }
        response.use {
            val text = it.body.string()
            if (!it.isSuccessful) throw IOException(refusal(it.code, text))
            text
        }
    }

    companion object {
        fun segment(id: String): String = URLEncoder.encode(id, "UTF-8").replace("+", "%20")

        fun refusal(code: Int, body: String): String =
            if (code == 401) "The server needs the team token. Set it in Settings."
            else runCatching { JSONObject(body).getString("message") }.getOrDefault("The server answered $code")
    }
}
