package com.halal.music

import android.net.Uri
import org.json.*
import java.net.URL

data class Track(val title: String, val artist: String, val url: String)
data class Reciter(val name: String, val server: String, val surahs: List<Int>)
data class Album(val id: String, val title: String)

private fun get(u: String) = JSONObject(URL(u).openConnection().apply { connectTimeout = 15000; readTimeout = 20000 }
    .getInputStream().bufferedReader().use { it.readText() })
private fun JSONArray.objects() = (0 until length()).map { getJSONObject(it) }

object Api {
    fun surahNames() = get("https://mp3quran.net/api/v3/suwar?language=eng").getJSONArray("suwar")
        .objects().associate { it.getInt("id") to it.getString("name").trim() }

    fun reciters() = get("https://mp3quran.net/api/v3/reciters?language=eng").getJSONArray("reciters").objects().mapNotNull { r ->
        r.getJSONArray("moshaf").objects().firstOrNull()?.let { m ->
            Reciter(r.getString("name"), m.getString("server"), m.getString("surah_list").split(",").mapNotNull { it.toIntOrNull() })
        }
    }

    fun tracks(r: Reciter, names: Map<Int, String>) =
        r.surahs.map { Track("$it. ${names[it] ?: "Surah"}", r.name, r.server + "%03d.mp3".format(it)) }

    // Creative Commons tagged uploads on Internet Archive. Tags come from uploaders: review before public release.
    fun nasheedAlbums() = get("https://archive.org/advancedsearch.php?q=" +
        Uri.encode("subject:nasheed AND mediatype:audio AND licenseurl:*creativecommons*") +
        "&fl[]=identifier&fl[]=title&rows=60&output=json")
        .getJSONObject("response").getJSONArray("docs").objects()
        .map { Album(it.getString("identifier"), it.optString("title", it.getString("identifier"))) }

    fun albumTracks(a: Album) = get("https://archive.org/metadata/${a.id}").getJSONArray("files").objects()
        .filter { it.getString("name").endsWith(".mp3", true) }
        .map { Track(it.optString("title", it.getString("name").removeSuffix(".mp3")), a.title,
            "https://archive.org/download/${a.id}/${Uri.encode(it.getString("name"), "/")}") }
}
