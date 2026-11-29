package de.marween.spielebacklog

import android.content.Context
import android.text.Html
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import java.text.SimpleDateFormat
import java.util.Locale

/** VR- und PlayStation-News aus RSS-Feeds sowie der QuestPorts-Katalog. */
object News {
    /** Mehrere Adressen pro Quelle: die erste, die klappt, wird genommen. */
    data class Feed(val name: String, val urls: List<String>)

    val feeds = listOf(
        Feed("MIXED", listOf("https://mixed.de/feed/", "https://mixed-news.com/de/feed/", "https://mixed-news.com/feed/")),
        Feed("UploadVR", listOf("https://www.uploadvr.com/rss/")),
        Feed("PlayStation Blog", listOf("https://blog.de.playstation.com/feed/")),
    )

    private suspend fun fetchFeed(f: Feed): String {
        var last: Exception? = null
        for (u in f.urls) {
            try {
                val xml = Net.get(u, "application/rss+xml, application/xml, text/xml", ua = Net.BROWSER_UA)
                if (xml.contains("<item") || xml.contains("<entry")) return xml
            } catch (e: Exception) { last = e }
        }
        throw last ?: java.io.IOException("Kein Feed gefunden")
    }

    class Result(val items: List<NewsItem>, val failed: List<String>)

    suspend fun load(ctx: Context, force: Boolean): Result = coroutineScope {
        val parts = feeds.map { f ->
            async {
                f.name to runCatching {
                    parse(f.name, Net.cached(ctx, "feed2_" + f.name.filter { it.isLetter() }, 2L * 3600_000, force) {
                        fetchFeed(f)
                    })
                }
            }
        }.awaitAll()
        val items = parts.flatMap { it.second.getOrDefault(emptyList()) }.sortedByDescending { it.date }
        Result(items, parts.filter { it.second.isFailure || it.second.getOrNull().isNullOrEmpty() }.map { it.first })
    }

    private val dateFormats = listOf(
        "EEE, dd MMM yyyy HH:mm:ss Z", "EEE, d MMM yyyy HH:mm:ss Z", "EEE, dd MMM yyyy HH:mm:ss zzz",
        "yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX",
    )

    private fun date(s: String): Long {
        val t = s.trim()
        for (f in dateFormats) {
            runCatching { return SimpleDateFormat(f, Locale.ENGLISH).parse(t)?.time ?: 0L }
        }
        return 0L
    }

    private fun tag(block: String, name: String): String {
        val m = Regex("<$name(?:\\s[^>]*)?>(.*?)</$name>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE)).find(block)
            ?: return ""
        return m.groupValues[1].trim().removePrefix("<![CDATA[").removeSuffix("]]>").trim()
    }

    @Suppress("DEPRECATION")
    fun clean(html: String): String =
        Html.fromHtml(html, Html.FROM_HTML_MODE_LEGACY).toString()
            .replace('￼', ' ').replace(' ', ' ').replace(Regex("\\s+"), " ").trim()

    private fun parse(source: String, xml: String): List<NewsItem> {
        val blocks = Regex("<item[\\s>](.*?)</item>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
            .findAll(xml).map { it.groupValues[1] }.toList()
            .ifEmpty {
                Regex("<entry[\\s>](.*?)</entry>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
                    .findAll(xml).map { it.groupValues[1] }.toList()
            }
        return blocks.take(40).mapNotNull { b ->
            val title = clean(tag(b, "title")).ifBlank { return@mapNotNull null }
            val link = tag(b, "link").ifBlank {
                Regex("<link[^>]+href=\"([^\"]+)\"").find(b)?.groupValues?.get(1) ?: ""
            }.let { clean(it) }
            val desc = tag(b, "description").ifBlank { tag(b, "summary") }
            val content = tag(b, "content:encoded").ifBlank { tag(b, "content") }
            val html = (desc + content).replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"")
            val image = listOf(
                Regex("<media:content[^>]+url=[\"']([^\"']+)[\"']").find(b)?.groupValues?.get(1),
                Regex("<media:thumbnail[^>]+url=[\"']([^\"']+)[\"']").find(b)?.groupValues?.get(1),
                Regex("<enclosure[^>]+url=[\"']([^\"']+)[\"'][^>]*type=[\"']image").find(b)?.groupValues?.get(1),
                Regex("<img[^>]+(?:data-src|data-lazy-src)=[\"'](https?://[^\"']+)[\"']").find(html)?.groupValues?.get(1),
                Regex("<img[^>]+src=[\"'](https?://[^\"']+)[\"']").find(html)?.groupValues?.get(1),
            ).firstOrNull { !it.isNullOrBlank() }?.replace("&amp;", "&")?.trim() ?: ""
            NewsItem(
                source = source,
                title = title,
                link = link,
                date = date(tag(b, "pubDate").ifBlank { tag(b, "published").ifBlank { tag(b, "updated") } }),
                image = image,
                summary = clean(desc).take(260),
            )
        }
    }

    // ---------------- QuestPorts ----------------

    private const val PORTS_RAW = "https://raw.githubusercontent.com/felipevc13/questports/main/app/data/mockPorts.ts"
    private const val MEDIA = "https://questports-media.questports.workers.dev"

    private val isoFormats = listOf("yyyy-MM-dd'T'HH:mm:ssXXX", "yyyy-MM-dd'T'HH:mm:ss.SSSXXX", "yyyy-MM-dd")
    private fun isoDate(s: String): Long {
        for (f in isoFormats) runCatching { return SimpleDateFormat(f, Locale.ROOT).parse(s.trim())?.time ?: 0L }
        return 0L
    }

    private fun coverUrl(raw: String, thumb: Boolean): String {
        val clean = raw.trim().substringBefore('?')
        if (clean.isEmpty()) return ""
        val local = when {
            clean.startsWith("/covers/") -> clean
            clean.startsWith("$MEDIA/covers/") -> clean.removePrefix(MEDIA)
            else -> return clean
        }
        if (thumb && !local.startsWith("/covers/thumbs/")) {
            val file = local.removePrefix("/covers/")
            val base = file.replace(Regex("\\.(png|jpe?g|webp)$", RegexOption.IGNORE_CASE), "")
            if (base != file) return "$MEDIA/covers/thumbs/$base.jpg"
        }
        return MEDIA + local
    }

    /** Alle Ports aus dem offenen QuestPorts-Katalog, neueste Updates zuerst. */
    suspend fun ports(ctx: Context, force: Boolean): List<Port> {
        val src = Net.cached(ctx, "questports2", 6L * 3600_000, force) { Net.get(PORTS_RAW, "text/plain", 60000) }
        val list = JsLiteral.arrayAfter(src, "INITIAL_PORTS")
        val ports = list.mapIndexedNotNull { idx, any ->
            @Suppress("UNCHECKED_CAST")
            val m = any as? Map<String, Any?> ?: return@mapIndexedNotNull null
            fun s(k: String) = (m[k] as? String)?.trim() ?: ""
            val slug = s("slug").ifBlank { return@mapIndexedNotNull null }
            val title = s("title").ifBlank { return@mapIndexedNotNull null }
            @Suppress("UNCHECKED_CAST")
            val hw = (m["supported_hardware"] as? List<Any?>)?.mapNotNull { it as? String } ?: emptyList()
            @Suppress("UNCHECKED_CAST")
            val loco = (m["locomotion_types"] as? List<Any?>)?.mapNotNull { it as? String } ?: emptyList()
            Port(
                slug = slug,
                title = title,
                description = s("short_description"),
                developer = s("developer"),
                status = s("status"),
                category = s("category"),
                cover = coverUrl(s("cover_image_url"), true),
                headsets = hw,
                version = s("latest_version"),
                updated = isoDate(s("last_github_update")).takeIf { it > 0 } ?: isoDate(s("updated_at")),
                originalGame = s("original_game"),
                sixDof = m["has_6dof_controls"] == true,
                developerUrl = s("developer_url"),
                installGuide = s("installation_guide"),
                troubleshooting = s("troubleshooting_notes"),
                storagePath = s("internal_storage_path"),
                baseGameUrl = s("base_game_url"),
                baseGameStore = s("base_game_store"),
                downloadUrl = s("port_download_url"),
                downloadSource = s("port_download_source"),
                githubUrl = s("github_url"),
                youtubeId = s("youtube_video_id"),
                locomotion = loco,
                workflow = s("install_workflow"),
                coverLarge = coverUrl(s("cover_image_url"), false),
            ) to idx
        }
        // Neueste Updates zuerst; ohne Datum gilt die Reihenfolge im Katalog (neue Ports stehen meist hinten)
        return ports.sortedWith(compareByDescending<Pair<Port, Int>> { it.first.updated }.thenByDescending { it.second }).map { it.first }
    }

    fun categoryLabel(c: String) = when (c) {
        "source_port" -> "Source-Port"
        "decompilation" -> "Dekompilierung"
        "engine_recreation" -> "Engine-Nachbau"
        "emulator" -> "Emulator"
        "wrapper" -> "Wrapper"
        "vr_injection" -> "VR-Injektion"
        "game_mod" -> "Mod"
        else -> c
    }
}
