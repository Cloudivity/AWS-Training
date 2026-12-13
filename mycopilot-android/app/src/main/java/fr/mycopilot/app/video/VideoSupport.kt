package fr.mycopilot.app.video

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import fr.mycopilot.app.data.db.PlatformEntity
import fr.mycopilot.app.data.db.VideoEntity
import fr.mycopilot.app.security.HostMatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import org.json.JSONTokener
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/** Où ouvrir une vidéo : lecteur intégré, site intégré (avec ou sans identifiants), ou application externe. */
sealed interface OpenTarget {
    data class Player(val videoId: Long) : OpenTarget
    data class Browser(val platformId: Long, val url: String) : OpenTarget
}

object VideoOpen {
    private val mediaExt = Regex("\\.(mp4|m4v|webm|mkv|mov|m3u8|mpd|mp3|m4a|ogg)(\\?.*)?$", RegexOption.IGNORE_CASE)

    fun isDirectMedia(url: String) = mediaExt.containsMatchIn(url.substringBefore('#'))

    fun platformFor(url: String?, platforms: List<PlatformEntity>): PlatformEntity? {
        val host = HostMatcher.hostOf(url) ?: return null
        return platforms.firstOrNull { HostMatcher.matches(host, HostMatcher.parse(it.allowedHosts)) }
    }

    fun resolve(v: VideoEntity, platforms: List<PlatformEntity>, resumeAtMarker: Boolean = true): OpenTarget? {
        if (v.localUri != null) return OpenTarget.Player(v.id)
        val url = (if (resumeAtMarker) v.markerUrl else null) ?: v.url ?: return null
        if (isDirectMedia(url)) return OpenTarget.Player(v.id)
        val p = v.platformId?.let { id -> platforms.firstOrNull { it.id == id } } ?: platformFor(url, platforms)
        return OpenTarget.Browser(p?.id ?: 0L, url)
    }

    fun isOnline(ctx: Context): Boolean {
        val cm = ctx.getSystemService(ConnectivityManager::class.java) ?: return false
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Décode le résultat de `evaluateJavascript` (chaîne JSON contenant elle-même du JSON). */
    fun decodeJs(raw: String?): JSONObject? = runCatching {
        val inner = JSONTokener(raw ?: return null).nextValue()
        when (inner) {
            is String -> if (inner.isBlank()) null else JSONObject(inner)
            is JSONObject -> inner
            else -> null
        }
    }.getOrNull()
}

/**
 * VID-02 : récupère les métadonnées publiques d'un lien (titre, auteur), sans cookie ni identifiant,
 * pour proposition à l'utilisateur. Aucun téléchargement de contenu vidéo.
 */
object MetadataFetcher {
    data class Meta(val title: String?, val author: String?, val siteName: String?, val durationSec: Long?)

    private fun isYouTube(url: String) = HostMatcher.hostOf(url)?.let { it.endsWith("youtube.com") || it == "youtu.be" } == true

    suspend fun fetch(url: String): Meta? = withContext(Dispatchers.IO) {
        runCatching {
            if (isYouTube(url)) {
                val body = get("https://www.youtube.com/oembed?format=json&url=" + URLEncoder.encode(url, "UTF-8"), 64 * 1024)
                val o = JSONObject(body)
                Meta(o.optString("title").ifBlank { null }, o.optString("author_name").ifBlank { null }, "YouTube", null)
            } else {
                parseHtml(get(url, 512 * 1024))
            }
        }.getOrNull()
    }

    private fun get(url: String, max: Int): String {
        val conn = (URL(url).openConnection() as HttpURLConnection).apply {
            connectTimeout = 8000; readTimeout = 8000; instanceFollowRedirects = true
            setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) MyCopilot/1.0")
            setRequestProperty("Accept-Language", "fr-FR,fr;q=0.9,en;q=0.6")
            useCaches = false
        }
        try {
            if (conn.responseCode !in 200..299) error("HTTP ${conn.responseCode}")
            val bytes = conn.inputStream.use { input ->
                val buf = ByteArray(max); var total = 0
                while (total < max) { val n = input.read(buf, total, max - total); if (n <= 0) break; total += n }
                buf.copyOf(total)
            }
            return String(bytes, Charsets.UTF_8)
        } finally {
            conn.disconnect()
        }
    }

    fun parseHtml(html: String): Meta {
        fun meta(attr: String, name: String): String? =
            Regex("<meta[^>]+$attr=[\"']${Regex.escape(name)}[\"'][^>]*content=[\"']([^\"']*)[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
                ?: Regex("<meta[^>]+content=[\"']([^\"']*)[\"'][^>]*$attr=[\"']${Regex.escape(name)}[\"']", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        val title = meta("property", "og:title") ?: Regex("<title[^>]*>([^<]*)</title>", RegexOption.IGNORE_CASE).find(html)?.groupValues?.get(1)
        val author = meta("name", "author")
        val site = meta("property", "og:site_name")
        val duration = (meta("property", "og:video:duration") ?: meta("property", "video:duration"))?.toLongOrNull()
        return Meta(title?.let(::decode)?.trim()?.ifBlank { null }, author?.let(::decode), site?.let(::decode), duration)
    }

    private fun decode(s: String) = s.replace("&amp;", "&").replace("&quot;", "\"").replace("&#39;", "'").replace("&#x27;", "'")
        .replace("&lt;", "<").replace("&gt;", ">").replace("&nbsp;", " ")
}

/**
 * VID-06 : recommandations fondées sur les objectifs choisis et le temps disponible (jamais sur l'engagement).
 */
object VideoRecommender {
    data class Suggestion(val video: VideoEntity, val reasons: List<String>, val score: Int)

    private val stop = setOf(
        "de", "la", "le", "et", "en", "un", "du", "au", "of", "to", "in", "on", "an", "is",
        "pour", "avec", "dans", "les", "des", "une", "sur", "aux", "the", "and", "for", "certification", "objectif",
    )

    /** Mots significatifs (2 caractères minimum pour garder « S3 », « EC2 »…). */
    fun keywords(text: String): Set<String> = text.lowercase()
        .split(Regex("[^\\p{L}\\p{Nd}]+"))
        .filter { it.length >= 2 && it !in stop }
        .toSet()

    fun suggest(
        videos: List<VideoEntity>,
        availableMin: Int,
        goalTitles: List<String>,
        queueIds: List<Long>,
        online: Boolean,
        today: Long,
        limit: Int = 3,
    ): List<Suggestion> {
        val goalWords = goalTitles.flatMap { keywords(it) }.toSet()
        return videos.asSequence()
            .filter { it.status != fr.mycopilot.app.data.db.VideoStatus.VU || (it.reviewDate != null && it.reviewDate <= today) }
            .filter { online || it.localUri != null }
            .mapNotNull { v ->
                val reasons = mutableListOf<String>()
                var score = 0
                val remainingSec = v.durationSec?.let { d -> (d - v.positionMs / 1000).coerceAtLeast(0) }
                if (remainingSec != null) {
                    if (remainingSec > availableMin * 60L + 120) {
                        // Trop long : proposé seulement s'il reste au moins un segment utile.
                        if (availableMin < 10) return@mapNotNull null
                        reasons += "à découper (${availableMin} min sur ${remainingSec / 60} restantes)"
                    } else { score += 3; reasons += "tient dans ${availableMin} min" }
                }
                if (v.status == fr.mycopilot.app.data.db.VideoStatus.EN_COURS) { score += 3; reasons += "déjà commencée" }
                val qi = queueIds.indexOf(v.id)
                if (qi >= 0) { score += (3 - qi).coerceAtLeast(1); reasons += "dans la file" }
                if (v.reviewDate != null && v.reviewDate <= today) { score += 3; reasons += "révision prévue" }
                val words = keywords("${v.title} ${v.theme} ${v.tags} ${v.collection}")
                val match = words.intersect(goalWords)
                if (match.isNotEmpty()) { score += 2 + match.size.coerceAtMost(2); reasons += "liée à un objectif (${match.take(2).joinToString()})" }
                if (v.favorite) score += 1
                if (score == 0) null else Suggestion(v, reasons, score)
            }
            .sortedWith(compareByDescending<Suggestion> { it.score }.thenByDescending { it.video.lastOpenedAt ?: 0 })
            .take(limit)
            .toList()
    }
}
