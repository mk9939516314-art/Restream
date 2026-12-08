package com.restream.app

import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL

/** Minimal HTTP client for the RESTREAM API. Call from background threads only. */
object Api {
    class ApiError(msg: String) : Exception(msg)

    private fun request(base: String, path: String, method: String, token: String?, body: JSONObject?): String {
        val c = URL(base.trimEnd('/') + path).openConnection() as HttpURLConnection
        c.requestMethod = method
        c.connectTimeout = 20000
        c.readTimeout = 30000
        c.setRequestProperty("Content-Type", "application/json")
        if (token != null) c.setRequestProperty("Authorization", "Bearer $token")
        if (body != null) {
            c.doOutput = true
            c.outputStream.use { it.write(body.toString().toByteArray()) }
        }
        val code = c.responseCode
        val text = (if (code in 200..299) c.inputStream else c.errorStream)
            ?.bufferedReader()?.use { it.readText() } ?: ""
        if (code !in 200..299) {
            val m = try { JSONObject(text).optString("error") } catch (_: Exception) { "" }
            throw ApiError(if (m.isNotEmpty()) m else "HTTP $code")
        }
        return text
    }

    fun auth(base: String, kind: String, email: String, pw: String): String =
        JSONObject(request(base, "/auth/$kind", "POST", null,
            JSONObject().put("email", email).put("password", pw))).getString("token")

    class Dest(val id: Int, val name: String, val url: String)

    fun destinations(base: String, token: String): List<Dest> {
        val a = JSONArray(request(base, "/destinations", "GET", token, null))
        return (0 until a.length()).map {
            val o = a.getJSONObject(it)
            Dest(o.getInt("id"), o.getString("name"), o.getString("rtmp_url"))
        }
    }

    fun addDestination(base: String, token: String, name: String, url: String, key: String) {
        request(base, "/destinations", "POST", token,
            JSONObject().put("name", name).put("rtmp_url", url).put("stream_key", key))
    }

    fun ingestUrl(base: String, token: String, id: Int): String =
        JSONObject(request(base, "/destinations/$id/ingest", "GET", token, null)).getString("url")
}
