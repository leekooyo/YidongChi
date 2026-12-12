package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Path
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
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal=20.dp),verticalArrangement=Arrangement.spacedBy(12.dp)) {
        Text("十日推演",fontSize=20.sp,fontWeight=FontWeight.SemiBold)
        SearchBox(state,{state.select(it,workspace)},workspace)
        if(s==null){Panel {Text(state.errors[symbol]?:"正在读取该股票行情");Button(onClick={state.refreshStock(symbol)}){Text("重试")}};return@Column}
        SnapshotHeader(state,s)
        Panel {
            listOf(listOf("固定涨跌","连续涨停"),listOf("连续跌停","逐日路径")).forEach {row->
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    row.forEach {m->FilterChip(mode==m,{mode=m},modifier=Modifier.weight(1f),label={Text(m,fontSize=15.sp)})}
                }
            }
            if(mode=="固定涨跌"||mode=="逐日路径")OutlinedTextField(stockChange,{stockChange=it},Modifier.fillMaxWidth(),label={Text("个股每日涨跌幅（%）")},singleLine=true)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(flatIndex,{indexChange="0";indexPath=""},label={Text("指数不变")})
                TextButton(onClick={advanced=!advanced}){Text(if(advanced)"收起设置"else "更多条件")}
            }
            if(advanced||indexChange.toBigDecimalOrNull()?.signum()!=0) {
                OutlinedTextField(indexChange,{indexChange=it},Modifier.fillMaxWidth(),label={Text("指数每日涨跌幅（%）")},singleLine=true)
                Row {Checkbox(reset,{reset=it});Text("触发后模拟重置",Modifier.padding(top=12.dp))}
                Row {Checkbox(compare,{compare=it});Text("对比价格不变情景",Modifier.padding(top=12.dp))}
            }
            if(mode=="逐日路径") {
                OutlinedTextField(pathText,{pathText=it},Modifier.fillMaxWidth(),label={Text("个股路径：2,3,-1,0")})
                OutlinedTextField(indexPath,{indexPath=it},Modifier.fillMaxWidth(),label={Text("指数路径：0,0.2,-0.1")})
            }
        }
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
            Panel {
                if(days.size<10)Text("交易日历仅覆盖至 ${days.last().date}，本次只推演 ${days.size} 个交易日，后续日期未计算。",color=Amber)
                Pill(ThresholdCopy.forecastSummary(first?.date,days.map {it.analysis.status}),MaterialTheme.colorScheme.primary)
                Text("$mode · ${ForecastInputs.indexSummary(scenario.getOrThrow())}",fontWeight=FontWeight.SemiBold)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(20.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
                    listOf("首日收盘" to days.first(),"第${days.size}日收盘" to days.last()).distinctBy { it.second.date }.forEach {(label,d)->
                        Column { Note("$label · 较起点")
                            Text("${ForecastInputs.arrow(d.close,s.quote.price)} ${d.close.money()}",fontSize=28.sp,fontWeight=FontWeight.Bold,color=trendColor(d.close.compareTo(s.quote.price)))
                        }
                    }
                }
                val lineColor=trendColor(days.last().close.compareTo(s.quote.price))
                if(days.size>1)Canvas(Modifier.fillMaxWidth().height(70.dp)) {
                    val values=days.map{it.close.toFloat()};val low=values.min();val span=(values.max()-low).coerceAtLeast(.01f);val p=Path()
                    values.forEachIndexed{i,v->val x=i*size.width/(values.size-1);val y=size.height-(v-low)/span*(size.height-8);if(i==0)p.moveTo(x,y)else p.lineTo(x,y)}
                    drawPath(p,lineColor,style=androidx.compose.ui.graphics.drawscope.Stroke(4f))
                }
            }
            val b=if(compare)remember(s,resets){Projection.project(s.quote.stock,s.bars,s.indexBars,Scenario("情景B"),count=days.size,resets=resets)}else null
            days.forEachIndexed {i,d->
                var detail by remember(d.date){mutableStateOf(false)}
                Panel {
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        Text("第 ${i+1} 日 · ${d.date.toString().drop(5)}",fontWeight=FontWeight.Bold)
                        Text("情景收盘 ${d.close.money()}",fontWeight=FontWeight.Bold)
                    }
                    if(d.analysis.levels.isEmpty()||d.analysis.status==AnalysisStatus.PARTIAL)Text(ThresholdCopy.empty(d.analysis.status),color=Amber)
                    d.analysis.levels.filter{it.ruleId!="normal"}.groupBy{it.ruleId}.forEach {(_,ls)->
                        val up=ls.firstOrNull{it.direction==Direction.UP};val down=ls.firstOrNull{it.direction==Direction.DOWN}
                        Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                            Text(if(ls.first().ruleId=="severe10")"10日"else "30日")
                            Text("↑ ${up?.price?.money()?:"—"}",color=Up,fontWeight=FontWeight.SemiBold)
                            Text("↓ ${down?.price?.money()?:"—"}",color=Down,fontWeight=FontWeight.SemiBold)
                        }
                        if(ls.any{it.satisfied})Pill("情景达到${if(ls.first().ruleId=="severe10")"10日"else "30日"}价格条件",MaterialTheme.colorScheme.primary)
                    }
                    if(d.directions.triggered)Pill("达到同向多次条件",Up)
                    b?.getOrNull(i)?.let{other->Text("不变情景：${other.close.money()}")}
                    TextButton(onClick={detail=!detail}){Text(if(detail)"收起明细"else "明细")}
                    if(detail) {
                        Text("指数 ${d.indexClose.money()} · 昨收 ${d.analysis.previousClose.money()}")
                        d.analysis.levels.forEach {l->Text("${l.label}${if(l.direction==Direction.UP)"上行"else "下行"} ${l.price.money()} · ${if(l.reachable)"当日可达"else "当日不可达"} · 偏离 ${l.deviation.pct()}")}
                        Text("同向次数：上行 ${d.directions.up}/${d.directions.threshold}，下行 ${d.directions.down}/${d.directions.threshold}")
                        val previous=if(i==0)state.analysis(s)else days[i-1].analysis
                        d.analysis.levels.filter{it.direction==Direction.UP}.forEach{l->val old=previous.levels.firstOrNull{it.ruleId==l.ruleId&&it.direction==Direction.UP};if(old!=null&&old.start!=l.start)Text("${l.label}起点 ${old.start} → ${l.start}")}
                        if(d.afterHypotheticalTrigger)Text(if(reset)"包含假设重置"else "后续未计入未来公告重置",color=Amber)
                    }
                }
            }
        }
        TextButton(onClick={help=true}){Text("推演依据")}
        Spacer(Modifier.height(20.dp))
    }
    if(help)AlertDialog(onDismissRequest={help=false},title={Text("推演依据")},text={Text("未来结果取决于所选的股价、指数与重置情景。连续涨跌停按板块涨跌幅和报价单位逐日计算；未来停复牌、除权和正式公告仍会改变结果。")},confirmButton={TextButton(onClick={help=false}){Text("关闭")}})
}
