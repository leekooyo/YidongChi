package cn.yidongchi.app

import org.junit.Assert.*
import org.junit.Test

class ApkUpdateTest {
    private val version="0.4.3"
    private val name="YidongChi-0.4.3-debug.apk"
    private val url="https://github.com/leekooyo/YidongChi/releases/download/v0.4.3/$name"
    private val bytes="synthetic installer fixture".toByteArray()
    private val hash=java.security.MessageDigest.getInstance("SHA-256").digest(bytes).joinToString(""){"%02x".format(it)}
    private fun response(link:String=url,digest:String="sha256:$hash",size:Long=bytes.size.toLong(),state:String="uploaded")=
        """[{"tag_name":"v0.4.3","assets":[{"name":"$name","browser_download_url":"$link","digest":"$digest","state":"$state","size":$size}]}]"""
    @Test fun directUpdateRequiresExactOfficialUrlCompletedAssetSizeAndDigest() {
        val release=AppUpdates.newest(response(),"0.4.2")!!
        assertEquals(ApkAsset(url,bytes.size.toLong(),hash),release.asset)
        for(data in listOf(response(link="https://example.org/$name"),response(link=url+"?token=x"),
            response(link=url.replace("v0.4.3/","v0.4.2/")),response(digest=""),response(size=0),
            response(size=200_000_000),response(state="starter"))){
            val manual=AppUpdates.newest(data,"0.4.2")!!
            assertNull(manual.asset)
            assertEquals("https://github.com/leekooyo/YidongChi/releases/tag/v0.4.3",manual.url)
        }
    }
    @Test fun redirectsNeverAllowHttpUnknownHostsCredentialsOrAlternatePorts() {
        val cdn="https://release-assets.githubusercontent.com/github-production-release-asset/example?sig=synthetic"
        assertEquals(cdn,ApkTrust.redirect(url,cdn,url))
        for(x in listOf("http://release-assets.githubusercontent.com/file","https://example.org/file",
            "https://user@objects.githubusercontent.com/a","https://release-assets.githubusercontent.com:8443/a",
            "https://github.com/other/repo/releases/file.apk")){
            assertThrows(UpdateProblem::class.java){ApkTrust.redirect(url,x,url)}
        }
    }
    @Test fun identityMustMatchPackageVersionAndEntireCurrentSignerSet() {
        val old=ApkIdentity("cn.yidongchi.app",10,"0.4.2",setOf("certA"))
        val new=old.copy(code=11,version=version)
        ApkTrust.validate(old,new,version)
        for(bad in listOf(new.copy(id="different.app"),new.copy(code=10),new.copy(code=9),new.copy(version="0.5.0"),
            new.copy(signers=setOf("certB")),new.copy(signers=emptySet()),new.copy(signers=setOf("certA","certB")))){
            assertThrows(UpdateProblem::class.java){ApkTrust.validate(old,bad,version)}
        }
    }
    @Test fun streamedContentChecksSizeDigestAndErasesIncompleteFileOnFailureOrCancel() {
        val file=kotlin.io.path.createTempFile().toFile()
        val asset=ApkAsset(url,bytes.size.toLong(),hash)
        try {
            var progress=0L
            ApkTransfer.copy(bytes.inputStream(),file,asset,{}, {progress=it})
            assertArrayEquals(bytes,file.readBytes());assertEquals(asset.size,progress)
            for(bad in listOf(asset.copy(size=2),asset.copy(size=bytes.size.toLong()+1),asset.copy(sha256="0".repeat(64)))){
                assertThrows(UpdateProblem::class.java){ApkTransfer.copy(bytes.inputStream(),file,bad,{}, {})}
                assertFalse(file.exists())
            }
            assertThrows(kotlinx.coroutines.CancellationException::class.java){
                ApkTransfer.copy(bytes.inputStream(),file,asset,{throw kotlinx.coroutines.CancellationException()}, {})
            }
            assertFalse(file.exists())
        }finally{file.delete()}
    }
    @Test fun unrelatedApkCannotMasqueradeAsThisAppsUpdate() {
        val data="""[{"tag_name":"v0.4.3","assets":[{"name":"different-application.apk"}]}]"""
        assertNull(AppUpdates.newest(data,"0.4.2"))
    }
}
