package com.example.lightmykolaiv

import android.util.Log
import com.google.gson.annotations.SerializedName
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import retrofit2.Retrofit
import retrofit2.converter.gson.GsonConverterFactory
import retrofit2.http.GET
import retrofit2.http.Headers

data class GithubRelease(
    @SerializedName("tag_name") val tagName: String,
    val name: String?,
    val body: String?,
    @SerializedName("html_url") val htmlUrl: String,
    val assets: List<GithubAsset> = emptyList()
)

data class GithubAsset(
    val name: String,
    @SerializedName("browser_download_url") val downloadUrl: String
)

data class AppUpdateInfo(
    val latestVersion: String,
    val releaseTitle: String,
    val releaseNotes: String,
    val downloadUrl: String,
    val releaseUrl: String
)

interface GithubApiService {
    @Headers(
        "User-Agent: LightMykolaiv-App",
        "Accept: application/vnd.github+json",
        "Cache-Control: no-cache"
    )
    @GET("repos/npolelyuk/mykolaiv-outage-schedule/releases/latest")
    suspend fun getLatestRelease(): GithubRelease
}

object UpdateChecker {
    private const val REPO_OWNER = "npolelyuk"
    private const val REPO_NAME = "mykolaiv-outage-schedule"
    private const val RELEASES_LATEST_WEB_URL = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/latest"

    private val okHttpClient: OkHttpClient by lazy {
        OkHttpClient.Builder()
            .followRedirects(true)
            .build()
    }

    private val api: GithubApiService by lazy {
        Retrofit.Builder()
            .baseUrl("https://api.github.com/")
            .client(okHttpClient)
            .addConverterFactory(GsonConverterFactory.create())
            .build()
            .create(GithubApiService::class.java)
    }

    suspend fun checkForUpdate(currentVersion: String): AppUpdateInfo? = withContext(Dispatchers.IO) {
        val currentClean = cleanVersion(currentVersion)

        try {
            val release = api.getLatestRelease()
            Log.d("UpdateChecker", "Latest release from API: ${release.tagName}")
            val latestClean = cleanVersion(release.tagName)

            return@withContext if (isNewerVersion(latestClean, currentClean)) {
                val apkAsset = release.assets.firstOrNull { it.name.endsWith(".apk", ignoreCase = true) }
                AppUpdateInfo(
                    latestVersion = release.tagName,
                    releaseTitle = release.name ?: release.tagName,
                    releaseNotes = formatReleaseNotes(release.body.orEmpty()),
                    downloadUrl = apkAsset?.downloadUrl ?: release.htmlUrl,
                    releaseUrl = release.htmlUrl
                )
            } else {
                null
            }
        } catch (e: Exception) {
            Log.w("UpdateChecker", "GitHub API check failed, trying web fallback", e)
        }

        // Fallback через веб-сторінку GitHub (не залежить від ліміту 60 запитів/год REST API)
        checkViaWebRedirect(currentClean)
    }

    private fun checkViaWebRedirect(currentClean: String): AppUpdateInfo? {
        return try {
            val request = Request.Builder()
                .url(RELEASES_LATEST_WEB_URL)
                .header("User-Agent", "LightMykolaiv-App")
                .header("Cache-Control", "no-cache")
                .head()
                .build()

            okHttpClient.newCall(request).execute().use { response ->
                val finalUrl = response.request.url.toString()
                val tag = extractTagFromReleaseUrl(finalUrl) ?: return null
                Log.d("UpdateChecker", "Latest release from web redirect: $tag")
                val latestClean = cleanVersion(tag)
                if (isNewerVersion(latestClean, currentClean)) {
                    val apkUrl = "https://github.com/$REPO_OWNER/$REPO_NAME/releases/download/$tag/LightMykolaiv-$tag.apk"
                    AppUpdateInfo(
                        latestVersion = tag,
                        releaseTitle = tag,
                        releaseNotes = "",
                        downloadUrl = apkUrl,
                        releaseUrl = finalUrl
                    )
                } else {
                    null
                }
            }
        } catch (e: Exception) {
            Log.e("UpdateChecker", "Web fallback update check failed", e)
            null
        }
    }

    fun extractTagFromReleaseUrl(url: String): String? {
        val marker = "/releases/tag/"
        val idx = url.indexOf(marker)
        if (idx == -1) return null
        return url.substring(idx + marker.length)
            .substringBefore("?")
            .substringBefore("#")
            .trim('/')
            .takeIf { it.isNotBlank() }
    }

    fun cleanVersion(v: String): String {
        return v.trim().removePrefix("v").removePrefix("V")
    }

    fun isNewerVersion(remote: String, current: String): Boolean {
        val remoteParts = cleanVersion(remote).split(".").mapNotNull { it.toIntOrNull() }
        val currentParts = cleanVersion(current).split(".").mapNotNull { it.toIntOrNull() }
        if (remoteParts.isEmpty() || currentParts.isEmpty()) return false
        val maxLen = maxOf(remoteParts.size, currentParts.size)
        for (i in 0 until maxLen) {
            val r = remoteParts.getOrElse(i) { 0 }
            val c = currentParts.getOrElse(i) { 0 }
            if (r > c) return true
            if (r < c) return false
        }
        return false
    }

    fun formatReleaseNotes(rawBody: String): String {
        if (rawBody.isBlank()) return ""
        return rawBody
            .replace("\r\n", "\n")
            .lines()
            .filterNot { line ->
                val trimmed = line.trim()
                trimmed.startsWith("**Full Changelog**:") || trimmed == "---"
            }
            .joinToString("\n") { line ->
                var cleaned = line.trimEnd()
                if (cleaned.trimStart().startsWith("#")) {
                    cleaned = cleaned.trimStart().dropWhile { it == '#' }.trim()
                }
                cleaned = cleaned.replace("**", "")
                cleaned = cleaned.replace("`", "")
                if (cleaned.startsWith("- ")) {
                    "• " + cleaned.removePrefix("- ")
                } else {
                    cleaned
                }
            }
            .replace(Regex("\n{3,}"), "\n\n")
            .trim()
    }
}
