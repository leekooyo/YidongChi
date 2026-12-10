package cn.yidongchi.app

import android.content.ClipData
import android.content.Context
import android.content.Intent
import android.content.pm.PackageInfo
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.core.content.FileProvider
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.security.MessageDigest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import kotlin.coroutines.coroutineContext

class UpdateFileProvider:FileProvider()

internal class ApkInstaller(private val context:Context) {
    private val staged get()=File(context.cacheDir,"update-parts")
    private val verified get()=File(context.cacheDir,"verified-updates")
    private val pm get()=context.packageManager
    private val active=java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
    fun cancelTransfer() {
        val connection=active.getAndSet(null)?:return
        // Closing a socket may block; never do this work on the UI thread.
        Dispatchers.IO.dispatch(kotlin.coroutines.EmptyCoroutineContext,Runnable {runCatching {connection.disconnect()}})
    }
    fun allowed()=pm.canRequestPackageInstalls()
    fun permissionIntent()=Intent(Settings.ACTION_MANAGE_UNKNOWN_APP_SOURCES,Uri.parse("package:"+context.packageName))
    private fun ready(a:ApkAsset)=File(verified,a.sha256+".apk")

    fun prune() {
        val now=System.currentTimeMillis()
        listOf(staged to 60*60*1000L,verified to 24*60*60*1000L).forEach {(dir,ttl)->
            dir.listFiles()?.filter {it.isFile && it.lastModified()<now-ttl}?.forEach {it.delete()}
        }
    }

    suspend fun prepare(release:AppRelease,progress:(Long)->Unit):File=withContext(Dispatchers.IO) {
        val asset=release.asset?:throw UpdateProblem("发布附件缺少校验信息，请到发布页核对")
        val ctx=coroutineContext
        prune();if(!verified.isDirectory && !verified.mkdirs())throw UpdateProblem("无法打开安装包缓存")
        val final=ready(asset)
        if(final.isFile) {
            if(matches(final,asset)){verifyIdentity(final,release);progress(asset.size);return@withContext final}
            final.delete()
        }
        if(!staged.isDirectory && !staged.mkdirs())throw UpdateProblem("无法创建下载位置")
        val partial=File.createTempFile("download-",".apk",staged)
        try {
            var url=asset.url
            var copied=false
            for(attempt in 0..5) {
                ctx.ensureActive()
                val conn=URL(url).openConnection() as HttpURLConnection
                conn.instanceFollowRedirects=false;conn.connectTimeout=8_000;conn.readTimeout=10_000
                conn.useCaches=false;conn.setRequestProperty("Accept-Encoding","identity")
                conn.setRequestProperty("User-Agent","YidongChi-Android-Updater")
                active.set(conn)
                try {
                    ctx.ensureActive()
                    val code=conn.responseCode
                    if(code in setOf(301,302,303,307,308)) {
                        val loc=conn.getHeaderField("Location")?:throw UpdateProblem("GitHub 未提供有效下载地址")
                        url=ApkTrust.redirect(url,loc,asset.url)
                        continue
                    }
                    if(code!=200)throw UpdateProblem("GitHub 下载未成功（HTTP $code）")
                    val length=conn.contentLengthLong
                    if(length>=0 && length!=asset.size)throw UpdateProblem("下载长度与发布记录不符")
                    conn.inputStream.use {ApkTransfer.copy(it,partial,asset,{ctx.ensureActive()},progress)}
                    copied=true;break
                } finally {active.compareAndSet(conn,null);conn.disconnect()}
            }
            if(!copied)throw UpdateProblem("下载重定向过多")
            ctx.ensureActive()
            verifyIdentity(partial,release)
            ctx.ensureActive()
            if(!partial.renameTo(final))throw UpdateProblem("无法保存已核验的安装包")
            final
        } finally {partial.delete()}
    }

    private suspend fun matches(file:File,asset:ApkAsset):Boolean {
        if(!file.isFile || file.length()!=asset.size)return false
        val hash=MessageDigest.getInstance("SHA-256")
        val ctx=coroutineContext
        file.inputStream().buffered().use {stream->
            val b=ByteArray(64*1024)
            while(true){ctx.ensureActive();val n=stream.read(b);if(n<0)break;hash.update(b,0,n)}
        }
        return hash.digest().hex()==asset.sha256
    }

    @Suppress("DEPRECATION")
    private fun verifyIdentity(file:File,release:AppRelease) {
        val flags=if(Build.VERSION.SDK_INT>=28)PackageManager.GET_SIGNING_CERTIFICATES else PackageManager.GET_SIGNATURES
        fun PackageInfo.identity():ApkIdentity {
            val signers=if(Build.VERSION.SDK_INT>=28)signingInfo?.apkContentsSigners else signatures
            val certs=signers.orEmpty().map {MessageDigest.getInstance("SHA-256").digest(it.toByteArray()).hex()}.toSet()
            return ApkIdentity(packageName,if(Build.VERSION.SDK_INT>=28)longVersionCode else versionCode.toLong(),versionName,certs)
        }
        val pkg=pm.getPackageArchiveInfo(file.absolutePath,flags)?:throw UpdateProblem("无法读取或验证 APK 签名")
        ApkTrust.validate(pm.getPackageInfo(context.packageName,flags).identity(),pkg.identity(),release.version)
    }
    // Only called after an explicit tap; re-check the cached bytes and identity immediately before URI grant.
    @Suppress("DEPRECATION")
    suspend fun handoff(release:AppRelease):Intent {
        if(!allowed())throw UpdateProblem("请先在系统设置中允许异动尺请求安装")
        val asset=release.asset?:throw UpdateProblem("发布附件不可用")
        val file=withContext(Dispatchers.IO) {
            val f=ready(asset)
            if(!matches(f,asset)){f.delete();throw UpdateProblem("缓存的安装包无效，请重新下载")}
            verifyIdentity(f,release);f
        }
        val uri=FileProvider.getUriForFile(context,context.packageName+".updatefiles",file)
        for(action in listOf(Intent.ACTION_INSTALL_PACKAGE,Intent.ACTION_VIEW)) {
            val intent=Intent(action).setDataAndType(uri,"application/vnd.android.package-archive").addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            val handler=pm.queryIntentActivities(intent,PackageManager.MATCH_SYSTEM_ONLY or PackageManager.MATCH_DEFAULT_ONLY)
                .map {it.activityInfo}.firstOrNull {info->info.exported &&
                    pm.checkPermission(android.Manifest.permission.INSTALL_PACKAGES,info.packageName)==PackageManager.PERMISSION_GRANTED}?:continue
            intent.setClassName(handler.packageName,handler.name)
            intent.clipData=ClipData.newRawUri("异动尺安装包",uri)
            return intent
        }
        throw UpdateProblem("本机未找到系统安装器，可前往发布页手动安装")
    }
}
