package cn.yidongchi.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.platform.app.InstrumentationRegistry
import java.io.File
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test

class AcrylicRestartTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    private val fixture=AcrylicAppearance(AcrylicPreset.Ocean).withPalette(GlassPalette(0x070809,0xFFFFFF,65))

    @Test fun saveBeforeProcessRestart() {
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir,"acrylic-restart-original.txt").writeText(state.acrylic.encode())
        ui.runOnIdle{state.saveAcrylic(fixture)}
        assertEquals(fixture,LocalStore(context).acrylic())
    }

    @Test fun restoreAfterProcessRestart() {
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val original=File(context.filesDir,"acrylic-restart-original.txt")
        org.junit.Assume.assumeTrue(original.isFile)
        try {
            assertEquals(fixture,state.acrylic)
            ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("外观",substring=false).performClick()
            ui.onNodeWithText("亚克力外观 · 深蓝青绿").assertExists()
        } finally {
            ui.runOnIdle{state.saveAcrylic(AcrylicAppearance.decode(original.readText()))}
            original.delete()
        }
    }
}
