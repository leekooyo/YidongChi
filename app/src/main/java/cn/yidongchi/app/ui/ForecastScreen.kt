package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yidongchi.app.*
import cn.yidongchi.core.*

@OptIn(ExperimentalLayoutApi::class)
@Composable fun ForecastScreen(state:AppState) {
    val workspace=state.workspaces.forecast
    val symbol=workspace.symbol
    val s=state.snapshots[symbol]
    var stockChange by workspace.text("stock","0","scenario-stock-$symbol")
    var indexChange by workspace.text("index","0","scenario-index-$symbol")
    var pathText by workspace.text("path")
    var indexPath by workspace.text("index-path")
    var mode by workspace.text("mode","固定涨跌")
    var reset by workspace.flag("reset")
    var compare by workspace.flag("compare")
    var advanced by rememberSaveable {mutableStateOf(false)}
    var help by remember {mutableStateOf(false)}
    val scenario=remember(mode,stockChange,indexChange,pathText,indexPath,reset) {
        runCatching {ForecastInputs.scenario(mode,stockChange,indexChange,pathText,indexPath,reset)}
    }
    val flatIndex=scenario.getOrNull()?.let {ForecastInputs.indexSummary(it)=="指数不变"}==true
    AnalysisLayout(inputs={
        SearchBox(state,{state.select(it,workspace)},workspace)
        if(s==null){Panel {Text(state.errors[symbol]?:"正在读取该股票行情");Button(onClick={state.refreshStock(symbol)}){Text("重试")}};return@AnalysisLayout}
        SnapshotHeader(state,s)
        Panel {
            val modes=listOf("固定涨跌","连续涨停","连续跌停","逐日路径")
            BoxWithConstraints {
                val rows=if(maxWidth.value/androidx.compose.ui.platform.LocalDensity.current.fontScale<280)2 else 4
                Column(verticalArrangement=Arrangement.spacedBy(4.dp)) {
                    modes.chunked(rows).forEach { options ->
                        Segments(options,options.indexOf(mode)){mode=options[it]}
                    }
                }
            }
            if(mode=="固定涨跌"||mode=="逐日路径")OutlinedTextField(stockChange,{stockChange=it},Modifier.fillMaxWidth(),label={Text("个股每日涨跌幅（%）")},singleLine=true)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween,verticalAlignment=Alignment.CenterVertically) {
                FilterChip(flatIndex,{indexChange="0";indexPath=""},label={Text("指数不变")})
                TextButton(onClick={advanced=!advanced}){Text(if(advanced)"收起设置"else "更多条件")}
            }
            if(advanced||indexChange.toBigDecimalOrNull()?.signum()!=0) {
                OutlinedTextField(indexChange,{indexChange=it},Modifier.fillMaxWidth(),label={Text("指数每日涨跌幅（%）")},singleLine=true)
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(reset,{reset=it});Text("触发后模拟重置")}
                Row(verticalAlignment=Alignment.CenterVertically){Checkbox(compare,{compare=it});Text("对比价格不变情景")}
            }
            if(mode=="逐日路径") {
                OutlinedTextField(pathText,{pathText=it},Modifier.fillMaxWidth(),label={Text("个股路径（如 2,3,-1,0）")})
                OutlinedTextField(indexPath,{indexPath=it},Modifier.fillMaxWidth(),label={Text("指数路径（如 0,0.2,-0.1）")})
            }
        }
    }) {
        if(s==null)return@AnalysisLayout
        val resets=state.resets(symbol)
        val events=state.events.filter{it.symbol==symbol}
        val result=remember(s,mode,stockChange,indexChange,pathText,indexPath,reset,resets,events) {
            runCatching {
                val count=TradingCalendar.forecastDays(s.quote.time.toLocalDate()).size
                Projection.project(s.quote.stock,s.bars,s.indexBars,scenario.getOrThrow(),count,resets,events)
            }
        }
        val days=result.getOrNull()
        if(days==null)Panel {Text(when(val e=result.exceptionOrNull()){is NumberFormatException->"请输入有效涨跌幅";is EstimateInputError->e.message!!;else->"数据缺失或行情无效，暂不能推演"},color=Amber)}
        else {
            val first=days.firstOrNull {it.analysis.levels.any {l->l.ruleId!="normal"&&l.satisfied}||it.directions.triggered}
            val origin=s.quote.price
            Panel {
                Heading("未来 ${days.size} 个交易日"){TextButton(onClick={help=true}){Text("推演依据")}}
                if(days.size<10)Note("交易日历截至 ${days.last().date}，本次只推演 ${days.size} 个交易日",Amber)
                Text(ThresholdCopy.forecastSummary(first?.date,days.map{it.analysis.status}),
                    fontWeight=FontWeight.SemiBold,color=if(first!=null)Amber else Accent)
                val inputs=scenario.getOrThrow()
                if(inputs.indexPath.isNotEmpty()||inputs.dailyIndexPercent.signum()!=0)Note(ForecastInputs.indexSummary(inputs))
                val last=days.last()
                val tone=trendColor(last.close.compareTo(origin))
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(10.dp)) {
                    Metric("起点",origin.money(),size=20,align=TextAlign.Start)
                    Metric("第${days.size}日收盘",last.close.money(),tone,20)
                    Metric("较起点",ThresholdCopy.fromQuote(last.close,origin),tone,20,weight=1.15f)
                }
                ForecastChart(listOf(origin.toFloat())+days.map{it.close.toFloat()},tone)
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                    Note(s.quote.time.toLocalDate().toString().drop(5))
                    Note(last.date.toString().drop(5))
                }
            }
            val b=if(compare)remember(s,resets){Projection.project(s.quote.stock,s.bars,s.indexBars,Scenario("情景B"),count=days.size,resets=resets)}else null
            days.forEachIndexed {i,d->
                var detail by remember(symbol,d.date){mutableStateOf(false)}
                Panel(Modifier.testTag("projection-$i")) {
                    Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                        Text(d.date.toString().drop(5),fontWeight=FontWeight.Bold)
                        Text("情景收盘 ${d.close.money()}",Modifier.weight(1.5f),textAlign=TextAlign.End,fontWeight=FontWeight.SemiBold,fontSize=15.sp)
                        NumberText(ThresholdCopy.fromQuote(d.close,origin),16,trendColor(d.close.compareTo(origin)),Modifier.weight(1f).testTag("close-delta-$i"))
                    }
                    val severe=d.analysis.levels.filter{it.ruleId!="normal"}
                    if(severe.isEmpty()||d.analysis.status==AnalysisStatus.PARTIAL)Note(ThresholdCopy.empty(d.analysis.status),Amber)
                    if(severe.isNotEmpty())LevelGrid(severe,origin,state.large)
                    severe.filter{it.satisfied}.forEach{Pill("情景达到${it.label}价格条件",Accent)}
                    if(d.directions.triggered)Pill("达到同向多次条件",Up)
                    Row(verticalAlignment=Alignment.CenterVertically) {
                        Box(Modifier.weight(1f)) { b?.getOrNull(i)?.let {other->Text("不变情景：${other.close.money()}")} }
                        TextButton(onClick={detail=!detail}){Text(if(detail)"收起明细"else "明细")}
                    }
                    if(detail) {
                        DataRow("指数",d.indexClose.money())
                        DataRow("昨收",d.analysis.previousClose.money())
                        d.analysis.levels.forEach {l->Text("${l.label}${if(l.direction==Direction.UP)"上行"else "下行"} ${l.price.money()}（较起点 ${ThresholdCopy.fromQuote(l.price,origin)}） · ${if(l.reachable)"当日可达"else "当日不可达"} · 偏离 ${l.deviation.pct()}")}
                        Text("同向次数：上行 ${d.directions.up}/${d.directions.threshold}，下行 ${d.directions.down}/${d.directions.threshold}")
                        val previous=if(i==0)state.analysis(s)else days[i-1].analysis
                        d.analysis.levels.filter{it.direction==Direction.UP}.forEach{l->val old=previous.levels.firstOrNull{it.ruleId==l.ruleId&&it.direction==Direction.UP};if(old!=null&&old.start!=l.start)Text("${l.label}起点 ${old.start} → ${l.start}")}
                        if(d.afterHypotheticalTrigger)Text(if(reset)"包含假设重置"else "后续未计入未来公告重置",color=Amber)
                    }
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
    if(help)AlertDialog(onDismissRequest={help=false},title={Text("推演依据")},text={Text("较起点按情景收盘价或临界价相对计算时报价的变化计算。连续涨跌停按板块涨跌幅和报价单位逐日计算；未来停复牌、除权和正式公告仍会改变结果。")},confirmButton={TextButton(onClick={help=false}){Text("关闭")}})
}

@Composable private fun ForecastChart(values:List<Float>,tone:androidx.compose.ui.graphics.Color) {
    val grid=muted.copy(alpha=.30f)
    Canvas(Modifier.fillMaxWidth().height(86.dp).padding(4.dp)) {
        val low=values.min()
        val span=values.max()-low
        val points=values.mapIndexed { i,v->
            Offset(i*size.width/values.lastIndex,if(span==0f)size.height/2 else size.height*(.94f-.88f*(v-low)/span))
        }
        val line=Path().apply {
            moveTo(points.first().x,points.first().y)
            points.drop(1).forEach { lineTo(it.x,it.y) }
        }
        val area=Path().apply {addPath(line);lineTo(size.width,size.height);lineTo(0f,size.height);close()}
        drawPath(area,Brush.verticalGradient(listOf(tone.copy(alpha=.19f),tone.copy(alpha=.01f))))
        drawLine(grid,points.first(),Offset(size.width,points.first().y),1.dp.toPx())
        drawPath(line,tone,style=Stroke(width=2.dp.toPx()))
        points.forEach { drawCircle(tone,2.5.dp.toPx(),it) }
    }
}
