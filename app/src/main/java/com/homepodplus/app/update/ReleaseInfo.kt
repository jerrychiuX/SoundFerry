package com.homepodplus.app.update

import org.json.JSONObject

data class ReleaseInfo(
    val version: String,
    val notes: String,
    val pageUrl: String,
    val apkUrl: String,
    val apkSize: Long,
    /** 小写十六进制；GitHub 未提供时为 null。 */
    val sha256: String?
)

/** 解析 GitHub `releases/latest`；没有可安装的 APK 时返回 null。 */
fun parseRelease(json: String): ReleaseInfo? {
    val root = JSONObject(json)
    if (root.optBoolean("draft") || root.optBoolean("prerelease")) return null
    val assets = root.optJSONArray("assets") ?: return null
    val apk = (0 until assets.length()).map { assets.getJSONObject(it) }
        .firstOrNull { it.optString("name").endsWith(".apk", ignoreCase = true) } ?: return null
    val url = apk.getString("browser_download_url")
    if (!url.startsWith("https://")) return null
    return ReleaseInfo(
        version = root.getString("tag_name").removePrefix("v"),
        notes = if (root.isNull("body")) "" else root.optString("body").trim(),
        pageUrl = root.optString("html_url"),
        apkUrl = url,
        apkSize = apk.optLong("size"),
        sha256 = if (apk.isNull("digest")) null else
            apk.optString("digest").takeIf { it.startsWith("sha256:") }?.removePrefix("sha256:")?.lowercase()
    )
}

/** 只比较数字段："3.10" > "3.9"，"3.0" == "3.0.0"，忽略 "-pin" 之类的后缀。 */
fun isNewerVersion(candidate: String, current: String): Boolean {
    fun parts(v: String) = v.removePrefix("v").substringBefore('-').split('.').map { it.toIntOrNull() ?: 0 }
    val a = parts(candidate)
    val b = parts(current)
    for (i in 0 until maxOf(a.size, b.size)) {
        val x = a.getOrElse(i) { 0 }
        val y = b.getOrElse(i) { 0 }
        if (x != y) return x > y
    }
    return false
}

private val NOTES_HEADING = Regex("^#+\\s*(中文|简体中文|English)\\s*$", RegexOption.IGNORE_CASE)

/**
 * 发布说明用「## 中文」和「## English」分段时，只取 [language] 对应的一段；
 * 其他语言取英文，没有分段则原样返回。
 */
fun notesFor(notes: String, language: String): String {
    val sections = LinkedHashMap<String, StringBuilder>()
    var current: StringBuilder? = null
    for (line in notes.lines()) {
        val heading = NOTES_HEADING.find(line.trim())?.groupValues?.get(1)
        if (heading != null) current = sections.getOrPut(if (heading.equals("English", true)) "en" else "zh") { StringBuilder() }
        else current?.appendLine(line)
    }
    val picked = sections[if (language == "zh") "zh" else "en"] ?: sections.values.firstOrNull()
    return (picked?.toString()?.trim()?.ifEmpty { null } ?: notes).replace("**", "")
}
