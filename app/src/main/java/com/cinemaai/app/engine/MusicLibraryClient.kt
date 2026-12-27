package com.cinemaai.app.engine

import com.cinemaai.app.model.OnlineMusicItem
import okhttp3.OkHttpClient
import okhttp3.Request
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.TimeUnit

/**
 * Section 9: Legal Licensed Online Music & SFX Search Client.
 * Uses official REST APIs (Jamendo & Freesound) when the user enters their free API key/client_id.
 * Never downloads copyrighted music or bypasses terms; returns full license & commercial-use metadata.
 */
class MusicLibraryClient {

    private val client = OkHttpClient.Builder()
        .connectTimeout(12, TimeUnit.SECONDS)
        .readTimeout(20, TimeUnit.SECONDS)
        .build()

    fun searchJamendo(clientId: String, query: String): Result<List<OnlineMusicItem>> {
        if (clientId.isBlank()) {
            return Result.failure(IllegalStateException("أدخل Jamendo Client ID (مجاني) من الإعدادات للبحث أونلاين."))
        }
        return runCatching {
            val enc = URLEncoder.encode(query.ifBlank { "cinematic" }, "UTF-8")
            val url = "https://api.jamendo.com/v3.0/tracks/?client_id=$clientId&format=json&limit=12&search=$enc&audioformat=mp32"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("خطأ اتصال Jamendo (HTTP ${resp.code})")
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("results") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val streamUrl = o.optString("audio")
                        if (streamUrl.isBlank()) continue
                        val licenseUrl = o.optString("license_ccurl", "")
                        val nonCommercial = licenseUrl.contains("-nc", ignoreCase = true)
                        add(
                            OnlineMusicItem(
                                id = "jam_${o.optString("id")}",
                                title = o.optString("name", "Track"),
                                artist = o.optString("artist_name", "Artist"),
                                source = "Jamendo",
                                mood = query.ifBlank { "cinematic" },
                                durationSec = o.optInt("duration", 0),
                                streamUrl = streamUrl,
                                licenseLabel = if (nonCommercial) "CC غير تجاري (تحقق قبل النشر)" else "CC مسموح مع ذكر المصدر",
                                commercialAllowed = !nonCommercial
                            )
                        )
                    }
                }
            }
        }
    }

    fun searchFreesoundSfx(token: String, query: String): Result<List<OnlineMusicItem>> {
        if (token.isBlank()) {
            return Result.failure(IllegalStateException("أدخل Freesound API Token (مجاني) من الإعدادات للبحث عن المؤثرات."))
        }
        return runCatching {
            val enc = URLEncoder.encode(query.ifBlank { "whoosh cinematic" }, "UTF-8")
            val url = "https://freesound.org/apiv2/search/text/?query=$enc&fields=id,name,username,duration,license,previews&page_size=10&token=$token"
            val req = Request.Builder().url(url).get().build()
            client.newCall(req).execute().use { resp ->
                if (!resp.isSuccessful) error("خطأ اتصال Freesound (HTTP ${resp.code})")
                val root = JSONObject(resp.body?.string().orEmpty())
                val arr = root.optJSONArray("results") ?: return@use emptyList()
                buildList {
                    for (i in 0 until arr.length()) {
                        val o = arr.getJSONObject(i)
                        val preview = o.optJSONObject("previews")?.optString("preview-hq-mp3").orEmpty()
                        if (preview.isBlank()) continue
                        val lic = o.optString("license", "")
                        val cc0 = lic.contains("zero", ignoreCase = true)
                        add(
                            OnlineMusicItem(
                                id = "fs_${o.optString("id")}",
                                title = o.optString("name", "SFX"),
                                artist = o.optString("username", "Creator"),
                                source = "Freesound",
                                mood = "SFX",
                                durationSec = o.optDouble("duration", 0.0).toInt(),
                                streamUrl = preview,
                                licenseLabel = if (cc0) "CC0 مرخّص للاستخدام التجاري" else "CC يتطلب ذكر المصدر",
                                commercialAllowed = !lic.contains("nc", ignoreCase = true)
                            )
                        )
                    }
                }
            }
        }
    }
}
