package io.github.knightofgemini.recompile.data

import io.github.knightofgemini.recompile.BuildConfig
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject

// Like Digital Gate: the release "latest" is called "Compile · build N"; if N is higher than this
// app's build, the app offers to download the new APK.
object Updates {
    const val API = "https://api.github.com/repos/knightofgemini/re-compile/releases/tags/latest"
    const val APK = "https://github.com/knightofgemini/re-compile/releases/download/latest/Compile.apk"
    val build get() = BuildConfig.APP_BUILD

    sealed class Result {
        class Available(val latest: Int, val url: String) : Result()
        class UpToDate(val latest: Int) : Result()
        class Failed(val reason: String) : Result()
        object TestBuild : Result()
    }

    suspend fun check(): Result = withContext(Dispatchers.IO) {
        if (build <= 0) return@withContext Result.TestBuild
        try {
            val j = JSONObject(String(Importers.httpBytes(API)))
            val m = Regex("(?i)build[:\\s]+(\\d+)").find(j.optString("name") + " " + j.optString("body"))
                ?: return@withContext Result.Failed("no build number in the release")
            val latest = m.groupValues[1].toInt()
            val assets = j.optJSONArray("assets") ?: return@withContext Result.Failed("no files in the release")
            var url: String? = null
            for (i in 0 until assets.length()) {
                val a = assets.getJSONObject(i)
                if (a.optString("name").endsWith(".apk", true) && a.optString("state") == "uploaded") url = a.optString("browser_download_url")
            }
            when {
                latest > build && url != null -> Result.Available(latest, url)
                latest > build -> Result.Failed("build $latest is still being published")
                else -> Result.UpToDate(latest)
            }
        } catch (e: Exception) { Result.Failed(e.message ?: e.toString()) }
    }
}
