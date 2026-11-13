package cn.yidongchi.app

enum class AcrylicPreset(val label:String) {
    Original("原有外观"),
    Colorful("高饱和彩色"),
    Ocean("深蓝青绿"),
    Rose("暮霞玫瑰"),
    Mint("极光薄荷"),
    Violet("星夜紫"),
    Amber("琥珀暮金");

    fun defaults():GlassPalette = when(this) {
        Colorful -> GlassPalette(0xFF795F,0x526BFF,48)
        Rose -> GlassPalette(0xD96584,0x7756AB,55)
        Mint -> GlassPalette(0x32B498,0x427FC6,54)
        Violet -> GlassPalette(0xA375E8,0x5363CB,57)
        Amber -> GlassPalette(0xD08A42,0x936052,57)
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
    val palettes:Map<AcrylicPreset,GlassPalette> = emptyMap()
) {
    val palette get()=palettes[preset] ?: preset.defaults()

    fun withPalette(value:GlassPalette):AcrylicAppearance {
        if(preset==AcrylicPreset.Original)return this
        val updated=if(value==preset.defaults())palettes-preset else palettes+(preset to value)
        return copy(palettes=updated)
    }

    // Preserve the first two palette slots used by 0.4.0.
    fun encode():String=buildString {
        append(preset.name)
        for(style in AcrylicPreset.entries.drop(1)) {
            append('|')
            append((palettes[style]?:style.defaults()).encode())
        }
    }

    companion object {
        fun decode(text:String):AcrylicAppearance {
            val parts=text.split('|')
            val preset=AcrylicPreset.entries.firstOrNull{it.name==parts.first()} ?: AcrylicPreset.Original
            val palettes=buildMap {
                AcrylicPreset.entries.drop(1).forEachIndexed {index,style->
                    val defaults=style.defaults()
                    val palette=GlassPalette.decode(parts.getOrElse(index+1){""},defaults)
                    if(palette!=defaults)put(style,palette)
                }
            }
            return AcrylicAppearance(preset,palettes)
        }
    }
}
