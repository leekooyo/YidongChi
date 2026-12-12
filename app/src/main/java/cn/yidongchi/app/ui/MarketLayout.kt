package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yidongchi.app.*
import cn.yidongchi.core.*
import java.math.BigDecimal
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import kotlinx.coroutines.delay

internal val Gutter=16.dp
internal val muted:Color @Composable get()=MaterialTheme.colorScheme.onSurfaceVariant

@Composable internal fun marketClock(state:AppState):LocalDateTime {
    val now by produceState(state.marketNow(),state.active) {
        while(state.active){ value=state.marketNow(); delay(15_000) }
    }
    return now
}

private val stamp=DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
private val clock=DateTimeFormatter.ofPattern("HH:mm:ss")
internal fun quoteTimes(stock:LocalDateTime,index:LocalDateTime)=when {
    stock==index -> stock.format(stamp)
    stock.toLocalDate()==index.toLocalDate() -> "个股 ${stock.format(stamp)}  ·  指数 ${index.format(clock)}"
    else -> "个股 ${stock.format(stamp)}  ·  指数 ${index.format(stamp)}"
}

@Composable internal fun Segments(labels:List<String>,selected:Int,onSelect:(Int)->Unit) {
    val colors=MaterialTheme.colorScheme
    val shape=RoundedCornerShape(10.dp)
    Row(Modifier.fillMaxWidth().selectableGroup()
        .background(colors.primary.copy(alpha=.09f),RoundedCornerShape(13.dp)).padding(3.dp)) {
        labels.forEachIndexed { i,title ->
            val active=i==selected
            Box(Modifier.weight(1f).clip(shape)
                .background(if(active)colors.primary else Color.Transparent)
                .selectable(active,role=Role.Tab){onSelect(i)}
                .heightIn(min=42.dp).padding(vertical=6.dp,horizontal=2.dp),contentAlignment=Alignment.Center) {
                Text(title,color=if(active)colors.onPrimary else colors.onSurfaceVariant,
                    fontSize=14.sp,lineHeight=19.sp,textAlign=TextAlign.Center,
                    fontWeight=if(active)FontWeight.Bold else FontWeight.Medium)
            }
        }
    }
}

@Composable internal fun Heading(title:String,action:@Composable ()->Unit={}) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
        Text(title,Modifier.weight(1f),fontSize=18.sp,lineHeight=24.sp,fontWeight=FontWeight.Bold)
        action()
    }
}

@Composable internal fun NumberText(value:String,size:Int,color:Color=MaterialTheme.colorScheme.onSurface,
    modifier:Modifier=Modifier,align:TextAlign=TextAlign.End) {
    BoxWithConstraints(modifier.semantics(mergeDescendants=true){}) {
        val units=value.fold(0f) { n,c -> n+when(c){'.'->.30f; '%'->.92f; else->.60f} }
        val fit=maxWidth.value / LocalDensity.current.fontScale / units.coerceAtLeast(1f)
        Text(value,Modifier.fillMaxWidth(),textAlign=align,fontSize=minOf(size.toFloat(),fit).sp,
            lineHeight=(size+5).sp,fontWeight=FontWeight.SemiBold,color=color,maxLines=1,
            style=MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings="tnum",letterSpacing=0.sp))
    }
}

@Composable internal fun RowScope.Metric(label:String,value:String,color:Color=MaterialTheme.colorScheme.onSurface,
    size:Int=22,align:TextAlign=TextAlign.End,weight:Float=1f) {
    Column(Modifier.weight(weight),verticalArrangement=Arrangement.spacedBy(3.dp)) {
        Text(label,Modifier.fillMaxWidth(),color=muted,fontSize=13.sp,lineHeight=18.sp,textAlign=align)
        NumberText(value,size,color,align=align)
    }
}

@Composable internal fun DataRow(label:String,value:String,color:Color=MaterialTheme.colorScheme.onSurface) {
    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(10.dp)) {
        Text(label,fontSize=14.sp,color=muted)
        Text(value,Modifier.weight(1f),textAlign=TextAlign.End,color=color,fontWeight=FontWeight.Medium)
    }
}

@Composable internal fun RuleLine() {
    HorizontalDivider(color=MaterialTheme.colorScheme.outlineVariant.copy(alpha=.55f))
}

@Composable internal fun LevelGrid(
    levels:List<PriceLevel>,origin:BigDecimal,large:Boolean,previous:BigDecimal?=null,
    projected:Boolean=true,open:((PriceLevel)->Unit)?=null
) {
    val detailed=previous!=null
    val showPrevious=previous!=null && previous.compareTo(origin)!=0
    val labelWidth=if(detailed)60.dp else 50.dp
    val space=Arrangement.spacedBy(8.dp)
    Row(Modifier.fillMaxWidth(),horizontalArrangement=space,verticalAlignment=Alignment.CenterVertically) {
        Text("窗口",Modifier.width(labelWidth),fontSize=13.sp,color=muted)
        listOf("上行 ≥" to Up,"下行 ≤" to Down).forEach { (title,color) ->
            Text(title,Modifier.weight(1f),textAlign=TextAlign.End,fontSize=14.sp,fontWeight=FontWeight.SemiBold,color=color)
        }
    }
    val groups=levels.groupBy{it.ruleId}
    for((id,window) in listOf("severe10" to "10日","severe30" to "30日","normal" to "3日")) {
        val group=groups[id]?:continue
        RuleLine()
        val size=if(detailed)if(large)30 else 23 else if(large)23 else 18
        Row(Modifier.fillMaxWidth(),horizontalArrangement=space) {
            Column(Modifier.width(labelWidth),verticalArrangement=Arrangement.spacedBy(3.dp)) {
                Text(window,fontWeight=FontWeight.Bold,fontSize=16.sp,lineHeight=(size+5).sp)
                Text("较起点",fontSize=13.sp,lineHeight=20.sp,color=muted)
                if(detailed) {
                    if(showPrevious)Text("较昨收",fontSize=13.sp,lineHeight=20.sp,color=muted)
                    Text("状态",fontSize=13.sp,lineHeight=20.sp,color=muted)
                }
            }
            for(direction in Direction.entries) {
                val level=group.firstOrNull {it.direction==direction}
                val tone=if(direction==Direction.UP)Up else Down
                val click=if(open!=null && level!=null)Modifier.clickable(onClickLabel="查看计算依据"){open(level)} else Modifier
                Column(Modifier.weight(1f).then(click),horizontalAlignment=Alignment.End,verticalArrangement=Arrangement.spacedBy(3.dp)) {
                    NumberText(level?.price?.money()?:"—",size,tone)
                    NumberText(level?.let{ThresholdCopy.fromQuote(it.price,origin)}?:"—",15)
                    if(previous!=null) {
                        if(showPrevious)NumberText(level?.let{ThresholdCopy.fromQuote(it.price,previous)}?:"—",15,muted)
                        val status=when {
                            level==null -> "—"
                            level.satisfied -> if(projected)"情景已达" else "收盘可达标"
                            level.reachable -> "当日可达"
                            else -> "当日不可达"
                        }
                        Text(status,fontSize=13.sp,lineHeight=20.sp,textAlign=TextAlign.End,
                            color=if(level?.satisfied==true)tone else muted)
                    }
                }
            }
        }
    }
}

/** Keep controls and results independently scrollable when both fit at readable widths. */
@Composable internal fun AnalysisLayout(
    inputs:@Composable ColumnScope.()->Unit,
    results:@Composable ColumnScope.()->Unit
) {
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal=Gutter)) {
        val spacing=Arrangement.spacedBy(10.dp)
        val scroll=rememberScrollState()
        val sheet=Modifier.verticalScroll(scroll).padding(vertical=12.dp)
        if(maxWidth.value/LocalDensity.current.fontScale>=680f) {
            Row(Modifier.fillMaxSize(),horizontalArrangement=spacing) {
                Column(Modifier.weight(.95f).then(sheet),verticalArrangement=spacing,content=inputs)
                Column(Modifier.weight(1.05f).verticalScroll(rememberScrollState()).padding(vertical=12.dp),
                    verticalArrangement=spacing,content=results)
            }
        } else {
            Column(Modifier.fillMaxWidth().then(sheet),verticalArrangement=spacing) {
                inputs()
                results()
            }
        }
    }
}
