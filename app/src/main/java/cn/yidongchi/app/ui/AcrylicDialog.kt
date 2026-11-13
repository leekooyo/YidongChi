package cn.yidongchi.app.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.background
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yidongchi.app.*
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun AcrylicDialog(saved:AcrylicAppearance,onSave:(AcrylicAppearance)->Unit,onDismiss:()->Unit) {
    var draft by remember{mutableStateOf(saved)}
    var editingPrimary by remember{mutableStateOf(true)}
    val palette=draft.palette
    var primary by remember{mutableStateOf(hex(palette.primary))}
    var secondary by remember{mutableStateOf(hex(palette.secondary))}
    val p=primary.takeIf{it.length==6}?.toIntOrNull(16)
    val s=secondary.takeIf{it.length==6}?.toIntOrNull(16)
    val valid=p!=null&&s!=null
    val preview=draft.withPalette(palette.copy(primary=p?:palette.primary,secondary=s?:palette.secondary))
    fun select(next:AcrylicAppearance) {
        draft=next
        primary=hex(next.palette.primary)
        secondary=hex(next.palette.secondary)
    }
    AlertDialog(
        onDismissRequest=onDismiss,
        title={Text("亚克力外观")},
        text={
            Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    AcrylicPreset.entries.forEach{preset->
                        FilterChip(
                            selected=draft.preset==preset,
                            onClick={select(preview.copy(preset=preset))},
                            label={Text(preset.label)},
                            leadingIcon=if(preset==AcrylicPreset.Original)null else {{
                                val colors=preview.copy(preset=preset).palette
                                Canvas(Modifier.size(14.dp)) {
                                    drawCircle(Brush.linearGradient(listOf(rgb(colors.primary),rgb(colors.secondary))))
                                }
                            }}
                        )
                    }
                }
                AcrylicTheme(preview) {
                    val background=if(preview.preset==AcrylicPreset.Original)Modifier
                        else Modifier.acrylicBackdrop(preview)
                    Column(background.padding(6.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        AcrylicPanel(prominent=true) {
                            Text("今日可能异动",fontWeight=FontWeight.Bold,color=MaterialTheme.colorScheme.onSurface)
                            Text("配色预览",color=MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                        AcrylicPanel {
                            Text("触发价",color=MaterialTheme.colorScheme.onSurfaceVariant)
                            Text("26.88",fontSize=23.sp,fontWeight=FontWeight.Bold,color=if(LocalAcrylic.current!=null)GlassUp else Up)
                        }
                    }
                }
                if(draft.preset!=AcrylicPreset.Original) {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        FilterChip(editingPrimary,{editingPrimary=true},label={Text("渐变主色")})
                        FilterChip(!editingPrimary,{editingPrimary=false},label={Text("渐变辅助色")})
                    }
                    val selected=if(editingPrimary)preview.palette.primary else preview.palette.secondary
                    val setColor:(Int)->Unit={value->
                        if(editingPrimary)primary=hex(value) else secondary=hex(value)
                    }
                    key(editingPrimary,draft.preset) { ColorPicker(selected,setColor) }
                    HexField("色值",if(editingPrimary)primary else secondary) {
                        if(editingPrimary)primary=it else secondary=it
                    }
                    Text("玻璃透明度 ${100-palette.opacity}%")
                    Slider(
                        value=(100-palette.opacity).toFloat(),
                        onValueChange={draft=draft.withPalette(palette.copy(opacity=100-it.roundToInt()))},
                        valueRange=25f..70f,
                        modifier=Modifier.fillMaxWidth().testTag("acrylic-transparency")
                    )
                    TextButton(onClick={select(draft.withPalette(draft.preset.defaults()))}){Text("恢复预设默认值")}
                }
            }
        },
        confirmButton={TextButton(enabled=valid||draft.preset==AcrylicPreset.Original,onClick={onSave(preview)}){Text("保存")}},
        dismissButton={TextButton(onClick=onDismiss){Text("取消")}}
    )
}

@Composable
private fun HexField(label:String,value:String,onChange:(String)->Unit) {
    OutlinedTextField(
        value=value,
        onValueChange={text->onChange(text.filter{it in '0'..'9'||it.lowercaseChar() in 'a'..'f'}.take(6).uppercase(Locale.ROOT))},
        modifier=Modifier.fillMaxWidth(),
        label={Text(label)},
        prefix={Text("#")},
        singleLine=true,
        keyboardOptions=KeyboardOptions(capitalization=KeyboardCapitalization.Characters),
        supportingText=if(value.length!=6){{Text("输入 6 位十六进制颜色")}}else null,
        isError=value.length!=6
    )
}

private fun hex(value:Int)=value.toString(16).padStart(6,'0').uppercase(Locale.ROOT)

@Composable
private fun ColorPicker(color:Int,onColor:(Int)->Unit) {
    val hsv=remember(color){FloatArray(3).also{android.graphics.Color.colorToHSV(0xFF000000.toInt() or color,it)}}
    var hue by remember{mutableFloatStateOf(hsv[0])}
    // Preserve the chosen hue for grayscale, where the RGB value has no hue.
    LaunchedEffect(color){if(hsv[1]>0f&&hsv[2]>0f)hue=hsv[0]}
    val currentHue by rememberUpdatedState(hue)
    val updateColor by rememberUpdatedState(onColor)
    Canvas(
        Modifier.fillMaxWidth().height(104.dp).testTag("acrylic-color-plane")
            .semantics{contentDescription="饱和度与明度调色盘"}
            .pointerInput(Unit) {
                fun pick(position:Offset) {
                    val saturation=(position.x/size.width).coerceIn(0f,1f)
                    val value=(1f-position.y/size.height).coerceIn(0f,1f)
                    updateColor(Color.hsv(currentHue,saturation,value).toArgb() and 0xFFFFFF)
                }
                awaitEachGesture {
                    val down=awaitFirstDown()
                    pick(down.position)
                    down.consume()
                    do {
                        val change=awaitPointerEvent().changes.firstOrNull{it.id==down.id} ?: break
                        if(change.pressed)pick(change.position)
                        change.consume()
                    }while(change.pressed)
                }
            }
    ) {
        drawRect(Brush.horizontalGradient(listOf(Color.White,Color.hsv(hue,1f,1f))))
        drawRect(Brush.verticalGradient(listOf(Color.Transparent,Color.Black)))
        val point=Offset(size.width*hsv[1],size.height*(1f-hsv[2]))
        drawCircle(Color.Black,6.dp.toPx(),point)
        drawCircle(Color.White,4.dp.toPx(),point)
        drawCircle(rgb(color),2.5.dp.toPx(),point)
    }
    Text("色相")
    Slider(hue,{value->
        hue=value
        onColor(Color.hsv(value,hsv[1],hsv[2]).toArgb() and 0xFFFFFF)
    },valueRange=0f..359f,modifier=Modifier.semantics{contentDescription="色相"})
}
