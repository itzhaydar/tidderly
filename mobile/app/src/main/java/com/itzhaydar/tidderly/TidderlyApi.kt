package com.itzhaydar.tidderly

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.Cookie
import okhttp3.CookieJar
import okhttp3.HttpUrl
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.toRequestBody
import org.json.JSONArray
import org.json.JSONException
import org.json.JSONObject
import java.io.IOException
import java.security.KeyStore
import java.util.concurrent.TimeUnit
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

private const val SESSION_NAME = "tidderly_session"
private const val SESSION_KEY = "tidderly.session"
private const val ORIGIN = "https://tidderly-web.vercel.app"
private const val SIGNAL_HOST = "tidderly-web.tidderly-web.workers.dev"
private val JSON = "application/json; charset=utf-8".toMediaType()

internal class ApiFailure(val status: Int, message: String) : Exception(message)

internal fun json(vararg values: Pair<String, Any?>) = JSONObject().apply {
    values.forEach { (key, value) -> put(key, value) }
}

internal fun JSONArray?.objects(): List<JSONObject> =
    if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)

internal class TidderlyApi(context: Context) {
    private val base = ORIGIN.toHttpUrl()
    private val sessions = Sessions(context.applicationContext, base)
    private val network = OkHttpClient.Builder()
        .followRedirects(false)
        .followSslRedirects(false)
        .connectTimeout(15, TimeUnit.SECONDS)
        .build()
    private val http = network.newBuilder()
        .cookieJar(sessions)
        .callTimeout(25, TimeUnit.SECONDS)
        .build()

    suspend fun hasSession(): Boolean = withContext(Dispatchers.IO) {
        sessions.loadForRequest(base).isNotEmpty()
    }

    suspend fun request(
        path: String,
        method: String = "GET",
        data: JSONObject? = null,
        query: Map<String, String> = emptyMap(),
    ): JSONObject = withContext(Dispatchers.IO) {
        val builder = base.newBuilder().addPathSegment("api")
        path.split('/').forEach(builder::addPathSegment)
        query.forEach { (key, value) -> builder.addQueryParameter(key, value) }
        val body = when {
            method == "GET" || (method == "DELETE" && data == null) -> null
            else -> (data ?: JSONObject()).toString().toRequestBody(JSON)
        }
        val request = Request.Builder().url(builder.build())
            .header("Origin", ORIGIN)
            .method(method, body)
            .build()
        try {
            http.newCall(request).execute().use { response ->
                val result = JSONObject(response.body?.string().orEmpty())
                if (!response.isSuccessful) {
                    throw ApiFailure(response.code, result.optString("error", "Please try again."))
                }
                result
            }
        } catch (_: IOException) {
            throw ApiFailure(0, "Could not reach Tidderly. Check your connection and try again.")
        } catch (_: JSONException) {
            throw ApiFailure(0, "Tidderly returned an unexpected response. Try again.")
        }
    }

    fun openMingle(url: String, listener: okhttp3.WebSocketListener): okhttp3.WebSocket {
        val target = url.replaceFirst("wss://", "https://").toHttpUrl()
        require(url.startsWith("wss://") && target.host == SIGNAL_HOST && target.port == 443 &&
            target.encodedPath == "/api/mingle/socket" && target.username.isEmpty() &&
            target.password.isEmpty() && target.queryParameterNames == setOf("ticket"))
        return network.newWebSocket(Request.Builder().url(url).header("Origin", ORIGIN).build(), listener)
    }
}

private class Sessions(context: Context, private val base: HttpUrl) : CookieJar {
    private val prefs = context.getSharedPreferences("session", Context.MODE_PRIVATE)
    private var cookie: Cookie? = null
    private var initialized = false

    @Synchronized
    override fun loadForRequest(url: HttpUrl): List<Cookie> {
        if (!initialized) {
            initialized = true
            cookie = runCatching {
                val stored = prefs.getString(SESSION_NAME, null) ?: return@runCatching null
                val bytes = Base64.decode(stored, Base64.NO_WRAP)
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.DECRYPT_MODE, key(), GCMParameterSpec(128, bytes.copyOfRange(0, 12)))
                Cookie.parse(base, cipher.doFinal(bytes.copyOfRange(12, bytes.size)).decodeToString())
            }.getOrNull()
        }
        return listOfNotNull(cookie?.takeIf { it.expiresAt > System.currentTimeMillis() && it.matches(url) })
    }

    @Synchronized
    override fun saveFromResponse(url: HttpUrl, cookies: List<Cookie>) {
        val session = cookies.firstOrNull {
            it.name == SESSION_NAME && it.secure && it.httpOnly && it.hostOnly && it.domain == base.host
        } ?: return
        initialized = true
        cookie = session.takeIf { it.expiresAt > System.currentTimeMillis() }
        val stored = cookie?.let {
            runCatching {
                val cipher = Cipher.getInstance("AES/GCM/NoPadding")
                cipher.init(Cipher.ENCRYPT_MODE, key())
                Base64.encodeToString(cipher.iv + cipher.doFinal(it.toString().encodeToByteArray()), Base64.NO_WRAP)
            }.getOrNull()
        }
        if (stored == null) prefs.edit().remove(SESSION_NAME).commit()
        else prefs.edit().putString(SESSION_NAME, stored).commit()
    }

    private fun key(): SecretKey {
        val store = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (store.getKey(SESSION_KEY, null) as? SecretKey)?.let { return it }
        return KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore").apply {
            init(KeyGenParameterSpec.Builder(SESSION_KEY, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .build())
        }.generateKey()
    }
}
