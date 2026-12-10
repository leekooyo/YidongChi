package cn.yidongchi.app

import org.junit.Assert.*
import org.junit.Test

class AppearanceAndUpdatesTest {
    @Test fun preservesOldPalettesAndStoresNewPresetsSeparately() {
        val old=AcrylicAppearance.decode("Ocean|112233,445566,48|123456,abcdef,60")
        assertEquals(GlassPalette(0x123456,0xABCDEF,60),old.palette)
        assertEquals(0x112233,old.copy(preset=AcrylicPreset.Colorful).palette.primary)
        val edited=old.copy(preset=AcrylicPreset.Mint).withPalette(GlassPalette(0xFFFFFF,0,30))
        val restored=AcrylicAppearance.decode(edited.copy(preset=AcrylicPreset.Original).encode())
        assertEquals(AcrylicPreset.Original,restored.preset)
        assertEquals(edited.palette,restored.copy(preset=AcrylicPreset.Mint).palette)
        assertEquals(old.palette,restored.copy(preset=AcrylicPreset.Ocean).palette)
        assertEquals(AcrylicPreset.Original,AcrylicAppearance.decode("").preset)
    }

    @Test fun p2PrereleasePromptsAnInstalled041OnlyOnce() {
        val response="""[{"tag_name":"v0.4.2","prerelease":true,"draft":false,"assets":[{"name":"YidongChi-0.4.2-debug.apk"}]}]"""
        assertEquals(AppRelease("0.4.2"),AppUpdates.newest(response,"0.4.1"))
        assertNull(AppUpdates.newest(response,"0.4.2"))
    }

    @Test fun checksNumericPublishedVersionsWithAnInstallableAsset() {
        val response="""
            [
              {"tag_name":"v0.4.9","assets":[{"name":"YidongChi-0.4.9.apk"}]},
              {"tag_name":"v0.4.10","prerelease":true,"assets":[{"name":"YidongChi-0.4.10.apk"}]},
              {"tag_name":"v9.0.0","draft":true,"assets":[{"name":"draft.apk"}]},
              {"tag_name":"v1.0.0","assets":[{"name":"source.zip"}]}
            ]
        """.trimIndent()
        assertEquals(AppRelease("0.4.10"),AppUpdates.newest(response,"0.4.1"))
        assertNull(AppUpdates.newest(response,"0.4.10"))
    }
}
