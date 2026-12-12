package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.material.icons.outlined.ExpandMore
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yidongchi.app.*
import cn.yidongchi.core.*
import java.math.BigDecimal
import java.time.LocalDate
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

@OptIn(ExperimentalLayoutApi::class)
@Composable fun CalculationScreen(state:AppState) {
    val context=LocalContext.current
    val s=state.snapshots[state.selected]
    var nextDay by state.workspaces.calculation.flag("next-day")
    var indexChange by state.workspaces.calculation.text("index","0","index-${state.selected}")
    var expanded by remember {mutableStateOf<PriceLevel?>(null)}
    var resetEditor by remember {mutableStateOf(false)}
    var indexEditor by remember {mutableStateOf(false)}
    var ordinary by rememberSaveable {mutableStateOf(false)}
    var allWindows by rememberSaveable {mutableStateOf(false)}
    var history by rememberSaveable {mutableStateOf(false)}
    var replayDate by rememberSaveable(state.selected){mutableStateOf("")}
    val symbol=state.selected
    val date=replayDate
    var replay by remember(symbol,date){mutableStateOf<MarketSnapshot?>(null)}
    LaunchedEffect(symbol,date) {
        if(date.isNotBlank()) {
            val saved=withContext(Dispatchers.IO){state.store.cached(symbol,date)}
            if(saved==null) {
                replayDate=""
                state.message="该日期快照缺失或损坏，已返回最新行情"
            } else replay=saved
        }
    }
    val snapshot=if(date.isBlank())s else replay
    val resets=if(date.isNotBlank())snapshot?.recordedResets?:ResetDates() else state.resets(symbol)
    val outcome=remember(snapshot,nextDay,indexChange,resets) {
        runCatching {
            if(snapshot==null)return@runCatching null
            val change=indexChange.ifBlank{"0"}.bd()
            if(nextDay)Projection.project(snapshot.quote.stock,snapshot.bars,snapshot.indexBars,
                Scenario(dailyIndexPercent=change),1,resets).first().analysis
            else state.analysis(snapshot,change,resets)
        }
    }
    val a=outcome.getOrNull()
    AnalysisLayout(inputs={
        SearchBox(state,{state.select(it);replayDate=""})
        if(date.isNotBlank() && snapshot==null)Panel { Text("正在读取历史快照") }
        else if(snapshot==null)Panel {
            val error=state.errors[symbol]
            if(error==null)Text("正在获取行情")
            else { Note(error,Amber); Button(onClick={state.refreshStock(symbol)}){Text("重试")} }
        }
        else {
            SnapshotHeader(state,snapshot,date.isNotBlank())
            val firstDate=snapshot.quote.time.toLocalDate()
            val nextLabel=runCatching{TradingCalendar.nextDays(firstDate,1).single().toString().drop(5)}.getOrDefault("")
            Row(Modifier.fillMaxWidth(),verticalAlignment=androidx.compose.ui.Alignment.CenterVertically,
                horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                Box(Modifier.weight(1f)) {
                    Segments(listOf("当日 ${firstDate.toString().drop(5)}","次日 $nextLabel"),if(nextDay)1 else 0){nextDay=it==1}
                }
                val flat=indexChange.toBigDecimalOrNull()?.signum()==0
                FilterChip(flat,{indexEditor=true},modifier=Modifier.widthIn(max=116.dp),
                    label={Text(if(flat)"指数不变" else "指数 $indexChange%",fontSize=13.sp)},
                    trailingIcon={Icon(androidx.compose.material.icons.Icons.Outlined.ExpandMore,"调整指数",Modifier.size(16.dp))})
            }
            outcome.exceptionOrNull()?.let{Text(when(it){is NumberFormatException->"请输入有效指数幅度";is EstimateInputError->it.message!!;else->"数据缺失或行情无效，暂不能计算"},color=Amber)}
        }
    }) {
        if(snapshot!=null) {
            val origin=snapshot.quote.price
            if(a!=null) {
                val shown=a.levels.filter{ordinary||it.ruleId!="normal"}
                val projected=nextDay || indexChange.toBigDecimalOrNull()?.signum()!=0
                Panel {
                    Heading(if(ordinary)"异动临界价" else "严重异动临界价"){Pill("起点 ${origin.money()}")}
                    if(shown.isEmpty()||a.status==AnalysisStatus.PARTIAL)Note(ThresholdCopy.empty(a.status),Amber)
                    if(shown.isNotEmpty())LevelGrid(shown,origin,state.large,a.previousClose,projected){expanded=it}
                    RuleLine()
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        TextButton(onClick={ordinary=!ordinary}){Text(if(ordinary)"收起3日普通异动"else "3日普通异动")}
                        TextButton(onClick={allWindows=!allWindows}){Text(if(allWindows)"收起窗口"else "全部窗口")}
                    }
                }
                if(allWindows)Panel {
                    a.allLevels.filter{ordinary||it.ruleId!="normal"}.forEach{l->
                        Row(Modifier.fillMaxWidth().clickable{expanded=l}.padding(vertical=10.dp),
                            verticalAlignment=androidx.compose.ui.Alignment.CenterVertically) {
                            Text("${if(l.direction==Direction.UP)"↑" else "↓"} ${l.label.substringBefore("日")}日 · ${l.start.toString().drop(5)}",Modifier.weight(1.4f),fontSize=14.sp)
                            val up=l.direction==Direction.UP
                            NumberText(l.price.money(),16,if(up)Up else Down,Modifier.weight(1f))
                            NumberText(ThresholdCopy.fromQuote(l.price,origin),14,modifier=Modifier.weight(1f))
                        }
                    }
                }
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceEvenly) {
                    TextButton(onClick={
                        val summary=shown.joinToString("\n") {
                            "${it.label}${if(it.direction==Direction.UP)" ≥ "else " ≤ "}${it.price}（较起点 ${ThresholdCopy.fromQuote(it.price,origin)}）"
                        }
                        copyText(context,"${snapshot.quote.stock.name} ${snapshot.quote.stock.code}\n计算起点 ${origin.money()} · ${snapshot.quote.time}\n目标 ${a.targetDate} · 指数假设 ${a.indexPrice}\n$summary\n指数 ${snapshot.indexQuote.time} · 条件估算，以交易所公告为准")
                        state.message="已复制"
                    }){Text("复制结果")}
                    TextButton(onClick={resetEditor=true}){Text("数据与重置")}
                    TextButton(onClick={history=!history}){Text("历史回放")}
                }
            } else TextButton(onClick={history=!history}){Text("历史回放")}
            if(replayDate.isNotBlank())TextButton(onClick={replayDate=""}){Text("返回最新行情")}
            if(history) {
                val dates by produceState(emptyList<String>(),symbol,s?.quote?.time) {
                    value=withContext(Dispatchers.IO){state.store.savedDates(symbol)}
                }
                Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    FilterChip(replayDate.isBlank(),{replayDate=""},label={Text("最新")})
                    dates.forEach{d->FilterChip(replayDate==d,{replayDate=d},label={Text(d)})}
                }
            }
        }
        Spacer(Modifier.height(20.dp))
    }
    if(indexEditor)AlertDialog(onDismissRequest={indexEditor=false},title={Text("指数假设")},text={Column(verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Text("基准 ${snapshot?.quote?.stock?.board?.indexSymbol} · 最新 ${snapshot?.indexQuote?.price?.money()}")
        OutlinedTextField(indexChange,{indexChange=it;state.store.put("index-${state.selected}",it)},label={Text("较最新点位变化（%）")},singleLine=true)
    }},confirmButton={TextButton(onClick={indexEditor=false}){Text("确定")}},
        dismissButton={TextButton(onClick={indexChange="0";indexEditor=false}){Text("指数不变")}})
    expanded?.let{l->AlertDialog(onDismissRequest={expanded=null},title={Text(l.label)},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)) {
        Text("${l.start} 至 ${l.end} · ${l.sessions} 个记录")
        snapshot?.let{DataRow("较计算起点 ${it.quote.price.money()}",ThresholdCopy.fromQuote(l.price,it.quote.price))}
        a?.let{DataRow("较昨收 ${it.previousClose.money()}",ThresholdCopy.fromQuote(l.price,it.previousClose))}
        Text("门槛 ${l.threshold.pct()} · 条件偏离 ${l.deviation.pct()}")
        Text("基期价 ${l.basePrice.stripTrailingZeros().toPlainString()}")
        Text("指数 ${l.indexStart} → ${l.indexEnd}")
        Text("理论临界价 ${l.theoretical.stripTrailingZeros().toPlainString()}")
        Text("触发报价 ${l.price} · 最小单位 ${snapshot?.quote?.stock?.tick}")
        Text("上行向上、下行向下取整。已达标时，较起点仍显示实际价差。")
        snapshot?.let { Note(it.provider) }
        Text("条件估算，以交易所公告为准。")
    }},confirmButton={TextButton(onClick={expanded=null}){Text("关闭")}})}
    if(resetEditor) {
        val reset=state.resets(state.selected)
        var normal by remember{mutableStateOf(reset.normal?.toString()?:"")}
        var severe by remember{mutableStateOf(reset.severe?.toString()?:"")}
        var error by remember{mutableStateOf("")}
        AlertDialog(onDismissRequest={resetEditor=false},title={Text("数据与重置")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
            Text("按交易所公告填写重新起算日。")
            OutlinedTextField(normal,{normal=it},label={Text("普通异动（年-月-日）")})
            OutlinedTextField(severe,{severe=it},label={Text("严重异动（年-月-日）")})
            if(error.isNotBlank())Text(error,color=Up)
        }},confirmButton={TextButton(onClick={try{state.setResets(normal,severe);resetEditor=false}catch(e:Exception){error="日期格式应为 YYYY-MM-DD"}}){Text("保存")}},dismissButton={TextButton(onClick={resetEditor=false}){Text("关闭")}})
    }
}
