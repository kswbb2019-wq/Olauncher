package app.olauncher.helper

import android.content.Context
import android.os.Handler
import android.os.Looper
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.security.MessageDigest
import java.util.concurrent.Executors
import kotlin.math.abs

/**
 * Time-synced lyrics from LRCLIB (lrclib.net, free, no account), looked up by title, artist,
 * album and length. Found lyrics are kept in the app's cache folder; songs without lyrics are
 * asked again after a few days.
 */
object LyricsFetcher {

    private const val API = "https://lrclib.net/api"
    private const val AGENT = "MyLauncher (personal Olauncher fork)"
    private const val RETRY_NOT_FOUND_MS = 3L * 24 * 60 * 60 * 1000

    private val worker = Executors.newSingleThreadExecutor()
    private val main = Handler(Looper.getMainLooper())
    private val memory = object : LinkedHashMap<String, List<Lrc.Line>>(16, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, List<Lrc.Line>>?) = size > 20
    }

    // Calls done on the main thread: the lines (empty when the song has none), or null when
    // they could not be fetched (no network), so the caller may try again later
    fun load(context: Context, track: NowPlaying.Track, done: (List<Lrc.Line>?) -> Unit) {
        val key = cacheKey(track)
        memory[key]?.let { return done(it) }
        val dir = File(context.cacheDir, "lyrics")
        worker.execute {
            val lines = try {
                Lrc.parse(cachedOrFetched(dir, key, track))
            } catch (e: Exception) {
                null
            }
            main.post {
                if (lines != null) memory[key] = lines
                done(lines)
            }
        }
    }

    private fun cachedOrFetched(dir: File, key: String, track: NowPlaying.Track): String {
        val file = File(dir, "$key.lrc")
        if (file.exists() &&
            (file.length() > 0 || System.currentTimeMillis() - file.lastModified() < RETRY_NOT_FOUND_MS)
        ) return file.readText()
        val text = fetch(track)
        dir.mkdirs()
        file.writeText(text)
        return text
    }

    // The synced lyrics, or "" when LRCLIB has none for this song
    private fun fetch(track: NowPlaying.Track): String {
        if (track.title.isBlank()) return ""
        val seconds = (track.durationMs + 500) / 1000
        if (seconds > 0) {
            val exact = get(
                "$API/get?" + query(
                    "track_name" to track.title,
                    "artist_name" to track.artist,
                    "album_name" to track.album,
                    "duration" to seconds.toString(),
                )
            )
            if (exact != null) {
                val synced = JSONObject(exact).text("syncedLyrics")
                if (synced.isNotBlank()) return synced
            }
        }
        val found = JSONArray(get("$API/search?" + query("track_name" to track.title, "artist_name" to track.artist)) ?: return "")
        for (i in 0 until found.length()) {
            val song = found.optJSONObject(i) ?: continue
            val synced = song.text("syncedLyrics")
            if (synced.isBlank()) continue
            val length = (song.optDouble("duration", 0.0) * 1000).toLong()
            if (track.durationMs <= 0 || length <= 0 || abs(length - track.durationMs) <= 4000) return synced
        }
        return ""
    }

    // Body of a 200 answer, null for 404; anything else is an error worth retrying later
    private fun get(url: String): String? {
        val connection = URL(url).openConnection() as HttpURLConnection
        try {
            connection.connectTimeout = 10_000
            connection.readTimeout = 15_000
            connection.setRequestProperty("User-Agent", AGENT)
            return when (val code = connection.responseCode) {
                HttpURLConnection.HTTP_OK -> connection.inputStream.bufferedReader().use { it.readText() }
                HttpURLConnection.HTTP_NOT_FOUND -> null
                else -> throw IOException("HTTP $code")
            }
        } finally {
            connection.disconnect()
        }
    }

    private fun query(vararg pairs: Pair<String, String>) =
        pairs.filter { it.second.isNotBlank() }
            .joinToString("&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8") }

    // org.json gives "null" for a JSON null, so check for it
    private fun JSONObject.text(name: String) = if (isNull(name)) "" else optString(name)

    private fun cacheKey(track: NowPlaying.Track): String {
        val id = listOf(track.artist, track.title, track.album, (track.durationMs / 1000).toString()).joinToString("\n")
        return MessageDigest.getInstance("SHA-1").digest(id.toByteArray())
            .joinToString("") { "%02x".format(it) }
    }
}
