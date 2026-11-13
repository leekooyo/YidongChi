package cn.yidongchi.app

enum class AcrylicPreset(val label:String) {
    Original("原有外观"),
    Colorful("高饱和彩色"),
    Ocean("深蓝青绿");

    fun defaults():GlassPalette = when(this) {
        Colorful -> GlassPalette(0xFF795F,0x526BFF,48)
        Ocean, Original -> GlassPalette(0x327C7A,0x526D97,58)
    }
}

data class GlassPalette(val primary:Int,val secondary:Int,val opacity:Int) {
    fun encode()="${primary.toString(16)},${secondary.toString(16)},$opacity"

    companion object {
        fun decode(text:String,defaults:GlassPalette):GlassPalette {
            val parts=text.split(',')
            if(parts.size!=3)return defaults
            val primary=parts[0].toIntOrNull(16)?.takeIf{it in 0..0xFFFFFF} ?: return defaults
            val secondary=parts[1].toIntOrNull(16)?.takeIf{it in 0..0xFFFFFF} ?: return defaults
            val opacity=parts[2].toIntOrNull()?.coerceIn(30,75) ?: return defaults
            return GlassPalette(primary,secondary,opacity)
        }
    }
}

data class AcrylicAppearance(
    val preset:AcrylicPreset=AcrylicPreset.Original,
    val colorful:GlassPalette=AcrylicPreset.Colorful.defaults(),
    val ocean:GlassPalette=AcrylicPreset.Ocean.defaults()
) {
    val palette get()=if(preset==AcrylicPreset.Colorful)colorful else ocean

    fun withPalette(value:GlassPalette)=when(preset) {
        AcrylicPreset.Colorful -> copy(colorful=value)
        AcrylicPreset.Ocean -> copy(ocean=value)
        AcrylicPreset.Original -> this
    }

    fun encode()="${preset.name}|${colorful.encode()}|${ocean.encode()}"

    companion object {
        fun decode(text:String):AcrylicAppearance {
            val parts=text.split('|')
            val preset=AcrylicPreset.entries.firstOrNull{it.name==parts.first()} ?: AcrylicPreset.Original
            return AcrylicAppearance(
                preset,
                GlassPalette.decode(parts.getOrElse(1){""},AcrylicPreset.Colorful.defaults()),
                GlassPalette.decode(parts.getOrElse(2){""},AcrylicPreset.Ocean.defaults())
            )
        }
    }
}
