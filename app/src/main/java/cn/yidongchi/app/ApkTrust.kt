package cn.yidongchi.app

import java.io.File
import java.io.InputStream
import java.net.URI
import java.security.MessageDigest

internal data class ApkAsset(val url:String,val size:Long,val sha256:String)
internal data class ApkIdentity(val id:String,val code:Long,val version:String?,val signers:Set<String>)
internal class UpdateProblem(message:String):Exception(message)

internal object ApkTrust {
    const val MAX_BYTES=96L*1024*1024
    private val githubAssetHosts=setOf("release-assets.githubusercontent.com","objects.githubusercontent.com")
    fun redirect(current:String,location:String,initial:String):String {
        val u=try {URI(current).resolve(location)} catch(e:Exception){throw UpdateProblem("无法识别下载地址")}
        if(!u.scheme.equals("https",true) || u.userInfo!=null || u.fragment!=null ||
            (u.port!=-1 && u.port!=443) || (u.host?.lowercase() !in githubAssetHosts && u.toString()!=initial))
            throw UpdateProblem("下载地址不属于此项目的 GitHub 发布服务")
        return u.toASCIIString()
    }
    fun validate(installed:ApkIdentity,archive:ApkIdentity,expected:String) {
        if(installed.id!=archive.id || archive.version!=expected || archive.code<=installed.code)
            throw UpdateProblem("安装包的应用标识或版本不符，已停止安装")
        // Fail closed on key rotation. This distribution has one long-lived test signer.
        if(installed.signers.isEmpty() || installed.signers!=archive.signers)
            throw UpdateProblem("安装包签名与已安装版本不一致，已停止安装")
    }
}

internal object ApkTransfer {
    fun copy(input:InputStream,file:File,asset:ApkAsset,checkActive:()->Unit,progress:(Long)->Unit) {
        var complete=false
        try {
            if(asset.size !in 1L..ApkTrust.MAX_BYTES)throw UpdateProblem("安装包大小不在支持范围内")
            val digest=MessageDigest.getInstance("SHA-256")
            var count=0L
            file.outputStream().buffered().use {out->
                val buffer=ByteArray(64*1024)
                var last=0L
                while(true) {
                    checkActive()
                    val n=input.read(buffer)
                    if(n<0)break
                    count+=n
                    if(count>asset.size)throw UpdateProblem("下载长度异常，请重新下载")
                    digest.update(buffer,0,n);out.write(buffer,0,n)
                    if(count-last>=256*1024 || count==asset.size){progress(count);last=count}
                }
            }
            checkActive()
            if(count!=asset.size || digest.digest().hex()!=asset.sha256)throw UpdateProblem("安装包校验失败，请重新下载")
            complete=true
        } finally {if(!complete)file.delete()}
    }
}
internal fun ByteArray.hex()=joinToString(""){"%02x".format(it)}
