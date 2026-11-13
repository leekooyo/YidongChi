package cn.yidongchi.app

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal const val PROJECT_URL="https://github.com/leekooyo/YidongChi"

internal data class AppRelease(val version:String) {
    val url get()="$PROJECT_URL/releases/tag/v$version"
}

internal object AppUpdates {
    suspend fun check(current:String):AppRelease?=withContext(Dispatchers.IO) {
        val connection=URL("https://api.github.com/repos/leekooyo/YidongChi/releases?per_page=30")
            .openConnection() as HttpURLConnection
        try {
            connection.connectTimeout=7000
            connection.readTimeout=7000
            connection.setRequestProperty("Accept","application/vnd.github+json")
            connection.setRequestProperty("User-Agent","YidongChi/$current")
            newest(connection.inputStream.bufferedReader().use{it.readText()},current)
        } finally {
            connection.disconnect()
        }
    }

    fun newest(json:String,current:String):AppRelease? {
        val rows=JSONArray(json)
        return (0 until rows.length()).mapNotNull { index->
            val row=rows.getJSONObject(index)
            val tag=row.optString("tag_name")
            if(row.optBoolean("draft")||!tag.startsWith("v")||versionParts(tag.drop(1))==null)return@mapNotNull null
            val assets=row.optJSONArray("assets") ?: return@mapNotNull null
            if((0 until assets.length()).none{assets.optJSONObject(it)?.optString("name")?.endsWith(".apk")==true})
                return@mapNotNull null
            AppRelease(tag.drop(1))
        }.filter{compare(it.version,current)>0}.maxWithOrNull{a,b->compare(a.version,b.version)}
    }

    private fun versionParts(value:String):List<Int>? {
        val parts=value.split('.').map{it.toIntOrNull()?.takeIf{n->n>=0} ?: return null}
        return parts.takeIf{it.size==3}
    }

    private fun compare(left:String,right:String):Int {
        val a=versionParts(left) ?: return 0
        val b=versionParts(right) ?: return 0
        return a.zip(b).firstOrNull{it.first!=it.second}?.let{it.first.compareTo(it.second)} ?: 0
    }
}
