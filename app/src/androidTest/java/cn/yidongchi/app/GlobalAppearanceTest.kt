package cn.yidongchi.app

import android.graphics.Bitmap
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class GlobalAppearanceTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun globalAppearanceAndAbout() {
        if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithText("开始使用").performClick()
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        val initial=state.acrylic
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        try {
            for(preset in listOf(AcrylicPreset.Rose,AcrylicPreset.Mint,AcrylicPreset.Violet,AcrylicPreset.Amber)) {
                ui.runOnIdle{state.saveAcrylic(AcrylicAppearance(preset))}
                ui.onNodeWithText("规则",substring=false).performClick()
                ui.onNodeWithText("搜索板块、条款或关键字").assertExists()
                screenshot(context,"preset-${preset.name.lowercase()}.png")
            }
            for((tab,tag) in listOf("计算" to "calculation","推演" to "forecast","预警" to "warnings")) {
                ui.onNodeWithText(tab,substring=false).performClick()
                ui.onNodeWithTag("stock-search-$tag").assertExists()
                screenshot(context,"global-$tag.png")
            }
            ui.onNodeWithContentDescription("设置").performClick()
            ui.onNodeWithText("关于",substring=false).performClick()
            ui.onNodeWithText("版本 ${context.packageManager.getPackageInfo(context.packageName,0).versionName}",substring=false).assertExists()
            ui.onNodeWithText("GitHub",substring=false).assertExists()
            ui.onNodeWithText("检查更新").performClick()
            ui.waitUntil(20000){
                ui.onAllNodes(hasText("当前已是最新版本") or hasText("发现新版本",substring=true) or
                    hasText("暂时无法检查更新",substring=true)).fetchSemanticsNodes().isNotEmpty()
            }
            screenshot(context,"about-041.png")
        } finally {
            ui.runOnIdle{state.saveAcrylic(initial)}
        }
    }

    private fun screenshot(context:android.content.Context,name:String) {
        ui.waitForIdle()
        Thread.sleep(400)
        File(context.getExternalFilesDir(null),name).outputStream().use {
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                .compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }
}
