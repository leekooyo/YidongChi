package cn.yidongchi.app

import java.net.HttpURLConnection
import java.net.URL
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray

internal const val PROJECT_URL="https://github.com/leekooyo/YidongChi"

internal data class AppRelease(val version:String,val asset:ApkAsset?=null) {
    val url get()="$PROJECT_URL/releases/tag/v$version"
}

internal object AppUpdates {
    suspend fun check(current:String):AppRelease?=withContext(Dispatchers.IO) {
        val connection=URL("https://api.github.com/repos/leekooyo/YidongChi/releases?per_page=30")
            .openConnection() as HttpURLConnection
        try {
            connection.instanceFollowRedirects=false
            connection.connectTimeout=7000
            connection.readTimeout=7000
            connection.setRequestProperty("Accept","application/vnd.github+json")
            connection.setRequestProperty("User-Agent","YidongChi/$current")
            if(connection.responseCode!=200)throw UpdateProblem("暂时无法取得 GitHub 发布记录")
            val data=connection.inputStream.use {stream->
                val out=java.io.ByteArrayOutputStream()
                val buf=ByteArray(8192)
                while(true){val n=stream.read(buf);if(n<0)break;if(out.size()+n>2_000_000)throw UpdateProblem("发布记录过大");out.write(buf,0,n)}
                out.toString("UTF-8")
            }
            newest(data,current)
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
            val version=tag.drop(1)
            val names=listOf("YidongChi-$version-release.apk","YidongChi-$version.apk","YidongChi-$version-debug.apk")
            val choices=(0 until assets.length()).mapNotNull {assets.optJSONObject(it)}
                .filter {it.optString("name") in names}.sortedBy {names.indexOf(it.optString("name"))}
            if(choices.isEmpty())return@mapNotNull null
            val asset=choices.firstNotNullOfOrNull {a->
                val url=a.optString("browser_download_url")
                val digest=a.optString("digest")
                val size=a.optLong("size",-1)
                if(a.optString("state")=="uploaded" && size in 1L..ApkTrust.MAX_BYTES &&
                    url=="$PROJECT_URL/releases/download/$tag/${a.optString("name")}" &&
                    digest.matches(Regex("sha256:[a-fA-F0-9]{64}")))
                    ApkAsset(url,size,digest.substringAfter(':').lowercase()) else null
            }
            AppRelease(version,asset)
        }.filter{compare(it.version,current)>0}.maxWithOrNull{a,b->compare(a.version,b.version)}
    }

    private fun versionParts(value:String):List<Int>? {
        if(!value.matches(Regex("[0-9]{1,8}(\\.[0-9]{1,8}){2}")))return null
        val parts=value.split('.').map{it.toInt()}
        return parts.takeIf{it.size==3}
    }

    private fun compare(left:String,right:String):Int {
        val a=versionParts(left) ?: return 0
        val b=versionParts(right) ?: return 0
        return a.zip(b).firstOrNull{it.first!=it.second}?.let{it.first.compareTo(it.second)} ?: 0
    }
}
