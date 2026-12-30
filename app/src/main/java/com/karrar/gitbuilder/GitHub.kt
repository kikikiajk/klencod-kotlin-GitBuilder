package com.karrar.gitbuilder

import android.util.Base64
import org.json.*
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class Repo(val full: String, val name: String, val lang: String, val branch: String)

object GitHub {
    var token = ""

    private fun open(url: String, method: String = "GET", body: String? = null) =
        (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            setRequestProperty("Accept", "application/json")
            if (token.isNotEmpty()) setRequestProperty("Authorization", "Bearer $token")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
                outputStream.use { it.write(body.toByteArray()) }
            }
        }

    private fun text(url: String, method: String = "GET", body: JSONObject? = null): String {
        val c = open(url, method, body?.toString())
        if (c.responseCode >= 300) error("GitHub ${c.responseCode}: " + c.errorStream?.bufferedReader()?.readText())
        return c.inputStream.bufferedReader().readText()
    }

    private fun api(path: String, method: String = "GET", body: JSONObject? = null) =
        JSONObject(text("https://api.github.com$path", method, body))

    fun deviceCode(clientId: String) = JSONObject(text("https://github.com/login/device/code", "POST",
        JSONObject().put("client_id", clientId).put("scope", "repo workflow")))

    fun poll(clientId: String, code: String) = JSONObject(text("https://github.com/login/oauth/access_token", "POST",
        JSONObject().put("client_id", clientId).put("device_code", code)
            .put("grant_type", "urn:ietf:params:oauth:grant-type:device_code")))

    fun user(): String = api("/user").getString("login")

    fun create(name: String, lang: String): Repo {
        val r = api("/user/repos", "POST", JSONObject().put("name", name).put("private", true)
            .put("auto_init", true).put("description", "GitBuilder:$lang"))
        return Repo(r.getString("full_name"), name, lang, r.getString("default_branch"))
    }

    fun repos(): List<Repo> {
        val a = JSONArray(text("https://api.github.com/user/repos?per_page=100&sort=updated&affiliation=owner"))
        return (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.optString("description").startsWith("GitBuilder:") }
            .map { Repo(it.getString("full_name"), it.getString("name"),
                it.getString("description").substringAfter(':'), it.getString("default_branch")) }
    }

    fun paths(r: Repo): List<String> {
        val a = api("/repos/${r.full}/git/trees/${r.branch}?recursive=1").getJSONArray("tree")
        return (0 until a.length()).map { a.getJSONObject(it) }
            .filter { it.getString("type") == "blob" }.map { it.getString("path") }
    }

    // all files in ONE commit, so only one build runs
    fun commit(r: Repo, files: Map<String, ByteArray>, message: String) {
        val base = "/repos/${r.full}/git"
        val head = api("$base/ref/heads/${r.branch}").getJSONObject("object").getString("sha")
        val oldTree = api("$base/commits/$head").getJSONObject("tree").getString("sha")
        val tree = JSONArray()
        files.forEach { (path, bytes) ->
            val sha = api("$base/blobs", "POST", JSONObject()
                .put("content", Base64.encodeToString(bytes, Base64.NO_WRAP)).put("encoding", "base64")).getString("sha")
            tree.put(JSONObject().put("path", path).put("mode", "100644").put("type", "blob").put("sha", sha))
        }
        val t = api("$base/trees", "POST", JSONObject().put("base_tree", oldTree).put("tree", tree)).getString("sha")
        val c = api("$base/commits", "POST", JSONObject().put("message", message).put("tree", t)
            .put("parents", JSONArray().put(head))).getString("sha")
        api("$base/refs/heads/${r.branch}", "PATCH", JSONObject().put("sha", c))
    }

    fun status(r: Repo): String {
        val a = api("/repos/${r.full}/actions/runs?per_page=1").getJSONArray("workflow_runs")
        if (a.length() == 0) return "ماكو بناء بعد"
        val run = a.getJSONObject(0)
        return when {
            run.getString("status") != "completed" -> "⏳ قيد البناء"
            run.getString("conclusion") == "success" -> "✅ نجح البناء"
            else -> "❌ فشل البناء، شوف تبويب Actions"
        }
    }

    /** temporary direct link of the latest APK (no token needed to download it) */
    fun apkUrl(r: Repo): String {
        val asset = api("/repos/${r.full}/releases/latest").getJSONArray("assets").getJSONObject(0)
        val c = open(asset.getString("url"))
        c.instanceFollowRedirects = false
        c.setRequestProperty("Accept", "application/octet-stream")
        return c.getHeaderField("Location") ?: error("ماكو ملف APK")
    }
}
