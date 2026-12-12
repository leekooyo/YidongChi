package cn.yidongchi.app.ui

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp
import cn.yidongchi.app.AcrylicAppearance
import cn.yidongchi.app.AcrylicPreset
import kotlin.random.Random

internal val LocalAcrylic=staticCompositionLocalOf<AcrylicAppearance?>{null}
internal val GlassUp=Color(0xFFFFA59B)
internal val GlassDown=Color(0xFF83E5BF)
internal val GlassWarning=Color(0xFFFFD38C)

internal fun rgb(value:Int)=Color(0xFF000000.toInt() or value)

@Composable
internal fun AcrylicTheme(appearance:AcrylicAppearance,content:@Composable ()->Unit) {
    val enabled=appearance.preset!=AcrylicPreset.Original
    val palette=appearance.palette
    val highlight=lerp(rgb(palette.secondary),Color.White,.74f)
    val colors=if(!enabled)MaterialTheme.colorScheme else darkColorScheme(
        primary=highlight,
        onPrimary=Color(0xFF13192C),
        secondaryContainer=lerp(Color(0xFF262C43),rgb(palette.secondary),.21f),
        onSecondaryContainer=Color.White,
        background=Color(0xFF10182C),
        surface=lerp(acrylicBase(appearance.preset),rgb(palette.secondary),.12f),
        surfaceContainerHigh=lerp(acrylicBase(appearance.preset),rgb(palette.secondary),.16f),
        onSurface=Color(0xFFF8F9FF),
        onSurfaceVariant=Color(0xFFD8DDEF),
        outline=Color(0xFFAAB5CF),
        outlineVariant=Color(0xFF64708B),
        error=Color(0xFFFFB3AD)
    )
    CompositionLocalProvider(LocalAcrylic provides appearance.takeIf{enabled},LocalContentColor provides colors.onSurface) {
        MaterialTheme(colorScheme=colors,content=content)
    }
}

private fun backdropTint(value:Int):Color {
    val color=rgb(value)
    return color.copy(alpha=if(color.luminance()>.45f).32f else .54f)
}

internal fun Modifier.acrylicBackdrop(appearance:AcrylicAppearance)=drawWithCache {
    val palette=appearance.palette
    val base=acrylicBase(appearance.preset)
    val radius=size.maxDimension*.72f
    val warm=Brush.radialGradient(listOf(backdropTint(palette.primary),Color.Transparent),
        center=Offset(size.width*.04f,0f),radius=radius)
    val cool=Brush.radialGradient(listOf(backdropTint(palette.secondary),Color.Transparent),
        center=Offset(size.width*.96f,size.height*.38f),radius=radius)
    onDrawBehind {
        drawRect(base)
        drawRect(warm)
        drawRect(cool)
    }
}

@Composable
internal fun AcrylicPanel(
    modifier:Modifier=Modifier,
    prominent:Boolean=false,
    content:@Composable ColumnScope.()->Unit
) {
    val appearance=LocalAcrylic.current
    if(appearance==null) {
        Surface(
            modifier.fillMaxWidth(),
            shape=RoundedCornerShape(16.dp),
            color=MaterialTheme.colorScheme.surface,
            border=if(prominent)BorderStroke(1.dp,MaterialTheme.colorScheme.primary.copy(alpha=.18f)) else null
        ) {
            Column(Modifier.padding(horizontal=16.dp,vertical=12.dp),verticalArrangement=Arrangement.spacedBy(8.dp),content=content)
        }
        return
    }
    val shape=RoundedCornerShape(16.dp)
    val palette=appearance.palette
    val primary=rgb(palette.primary)
    val secondary=rgb(palette.secondary)
    val vivid=appearance.preset==AcrylicPreset.Colorful
    val glass=palette.opacity.coerceIn(30,75)/100f
    val base=acrylicBase(appearance.preset)
    val tertiary=when(appearance.preset) {
        AcrylicPreset.Colorful -> Color(0xFF873AFF)
        AcrylicPreset.Rose -> Color(0xFFA45183)
        AcrylicPreset.Mint -> Color(0xFF389B85)
        AcrylicPreset.Violet -> Color(0xFF774CB6)
        AcrylicPreset.Amber -> Color(0xFFAD6735)
        else -> Color(0xFF59788A)
    }
    val edge=Brush.linearGradient(listOf(Color.White.copy(alpha=if(prominent).65f else .30f),
        secondary.copy(alpha=.38f),Color.White.copy(alpha=.16f)))
    val fill=if(prominent)Brush.linearGradient(listOf(
        lerp(base,primary,if(vivid).88f else .62f),
        lerp(base,tertiary,.58f),
        lerp(base,secondary,.78f),
        lerp(base,Color(0xFF39A58F),.44f)
    )) else Brush.linearGradient(listOf(lerp(base,secondary,.15f),base,lerp(base,primary,.10f)))
    val scrim=if(maxOf(primary.luminance(),secondary.luminance())>.45f).58f else .44f
    val layer=if(prominent)Modifier.drawWithCache {
        val random=Random(7)
        val grain=List(580){Offset(random.nextFloat()*size.width,random.nextFloat()*size.height)}
        onDrawBehind {
            drawRect(fill,alpha=.65f+glass*.35f)
            drawRect(Color(0xFF080D21),alpha=scrim)
            grain.forEach {drawCircle(Color.White.copy(alpha=.055f),radius=.55.dp.toPx(),center=it)}
        }
    } else Modifier.background(fill,alpha=.70f+glass*.28f).background(Color(0xFF0C1329).copy(alpha=.35f))
    Column(
        modifier.fillMaxWidth().clip(shape).then(layer).border(1.dp,edge,shape).padding(horizontal=16.dp,vertical=12.dp),
        verticalArrangement=Arrangement.spacedBy(8.dp),
        content=content
    )
}


private fun acrylicBase(preset:AcrylicPreset)=when(preset) {
    AcrylicPreset.Colorful -> Color(0xFF151334)
    AcrylicPreset.Rose -> Color(0xFF261526)
    AcrylicPreset.Mint -> Color(0xFF0A2329)
    AcrylicPreset.Violet -> Color(0xFF1B1530)
    AcrylicPreset.Amber -> Color(0xFF261B18)
    else -> Color(0xFF081827)
}
