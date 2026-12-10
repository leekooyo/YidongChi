package cn.yidongchi.app

import android.content.pm.PackageManager
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.core.content.FileProvider
import androidx.test.platform.app.InstrumentationRegistry
import cn.yidongchi.app.ui.UpdateActions
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

/** Offline, no network requests, settings changes or actual installation. */
class UpdateBoundaryTest {
    @get:Rule val ui=createComposeRule()
    @Test fun providerOnlyNamesVerifiedPrivateCacheFiles() {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val authority=context.packageName+".updatefiles"
        val info=context.packageManager.resolveContentProvider(authority,PackageManager.GET_META_DATA)!!
        assertFalse(info.exported);assertTrue(info.grantUriPermissions)
        val uri=FileProvider.getUriForFile(context,authority,File(context.cacheDir,"verified-updates/fixture.apk"))
        assertEquals("content",uri.scheme);assertEquals(authority,uri.authority)
        for(path in listOf("update-parts/partial.apk","preferences.xml")) {
            assertThrows(IllegalArgumentException::class.java){FileProvider.getUriForFile(context,authority,File(context.cacheDir,path))}
        }
    }
    @Test fun downloadIsUserInitiatedAndUnsignedMetadataOffersOnlyTheManualRoute() {
        val release=androidx.compose.runtime.mutableStateOf(AppRelease("0.4.3"))
        ui.setContent {UpdateActions(release.value)}
        ui.onNodeWithText("前往 GitHub 手动下载").assertExists()
        ui.onNodeWithText("下载更新",substring=true).assertDoesNotExist()
        ui.runOnIdle {
            release.value=AppRelease("0.4.3",ApkAsset("https://github.com/leekooyo/YidongChi/releases/download/v0.4.3/YidongChi-0.4.3-debug.apk",1024,"0".repeat(64)))
        }
        ui.onNodeWithText("下载更新",substring=true).assertIsEnabled()
        ui.onNodeWithText("取消下载").assertDoesNotExist()
        ui.onNodeWithText("安装更新",substring=false).assertDoesNotExist()
    }
}
