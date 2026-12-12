package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.yidongchi.app.*
import cn.yidongchi.core.*
import org.json.JSONArray
import kotlinx.coroutines.launch
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.time.LocalDate

@Composable fun EventsScreen(state:AppState) {
    val workspace=state.workspaces.warnings
    val symbols=state.warningSymbols()
    val visibleAlerts=state.alerts.filter{it.symbol in symbols}
    var recordSymbol by remember{mutableStateOf<String?>(null)}
    LaunchedEffect(symbols){state.ensureWarningData(symbols)}
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=Gutter).testTag("warning-list"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(top=12.dp,bottom=24.dp)) {
        item {
            Segments(listOf("当前股票","全部自选"),if(state.warningsAll)1 else 0){state.setWarningScope(it==1)}
        }
        if(!state.warningsAll)item {SearchBox(state,{state.select(it,workspace)},workspace)}
        item {Panel {
            Heading("应用内提醒"){Pill("前台 · ≤ ${state.threshold.ifBlank{"1"}}%")}
            if(visibleAlerts.isEmpty())Note("暂无提醒")
            visibleAlerts.reversed().forEach{a->TextButton(onClick={state.readAlert(a)}){Text("${if(a.read)"已读"else "●"} ${a.text}",color=if(a.read)MaterialTheme.colorScheme.onSurfaceVariant else Amber)}}
        }}
        if(symbols.isEmpty())item{Panel{Text("暂无自选股票")}}
        items(symbols,key={it}) {symbol->EventStockSection(state,symbol){recordSymbol=symbol}}
    }
    recordSymbol?.let {target->key(target){
        var date by remember{mutableStateOf(state.snapshots[target]?.quote?.time?.toLocalDate()?.toString()?:"")}
        var kind by remember{mutableStateOf("severe10")};var direction by remember{mutableStateOf(Direction.UP)};var url by remember{mutableStateOf("")};var error by remember{mutableStateOf("")}
        AlertDialog(onDismissRequest={recordSymbol=null},title={Text("补充已核对事件 · ${target.drop(2)}")},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(8.dp)){
            Note("请核对交易所公告后再保存。")
            OutlinedTextField(date,{date=it},label={Text("事件日期（年-月-日）")})
            listOf("normal" to "普通异动","severe10" to "10日严重异动","severe30" to "30日严重异动").forEach {(k,t)->FilterChip(kind==k,{kind=k},label={Text(t)})}
            Row{FilterChip(direction==Direction.UP,{direction=Direction.UP},label={Text("上行")});FilterChip(direction==Direction.DOWN,{direction=Direction.DOWN},label={Text("下行")})}
            OutlinedTextField(url,{url=it},label={Text("原公告 HTTPS 链接")});if(error.isNotBlank())Note(error,Up)
        }},confirmButton={TextButton(onClick={try{state.addEvent(date,kind,direction,url,symbol=target);recordSymbol=null}catch(e:Exception){error="请检查日期和公告链接"}}){Text("保存记录")}},dismissButton={TextButton(onClick={recordSymbol=null}){Text("取消")}})
    }}
}

@Composable private fun EventStockSection(state:AppState,symbol:String,onRecord:()->Unit) {
    val s=state.snapshots[symbol]
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    if(s==null) {
        Panel(Modifier.testTag("warning-stock-$symbol")) {
            Text("${state.watches.firstOrNull{it.symbol==symbol}?.name?:symbol.drop(2)} · ${symbol.drop(2)}",fontWeight=FontWeight.Bold)
            Text(state.errors[symbol]?:"正在读取该股票行情")
            TextButton(onClick={state.refreshStock(symbol)}){Text("重试行情")}
        }
        return
    }
    val status=state.eventStatuses[symbol]?:"尚未加载记录"
    val recent=state.recent(s)
    val resets=state.resets(symbol)
    val replayAnalyses by produceState<List<Analysis>?>(null,s,resets) {
        value=null
        value=withContext(Dispatchers.Default){PriceEngine.replay(s.quote.stock,s.bars,s.indexBars,resets)}
    }
    Column(Modifier.fillMaxWidth().testTag("warning-stock-$symbol"),verticalArrangement=Arrangement.spacedBy(10.dp)) {
        Panel {
            Heading(s.quote.stock.name){Note(s.quote.stock.code)}
            Note("近10个交易日 · 截至 ${s.indexQuote.time.toLocalDate()}${if(symbol in state.errors)" · 缓存"else ""}")
            RuleLine()
            val counts=EventLogic.directionCounts(recent,s.indexBars.map{it.date},s.quote.time.toLocalDate(),s.quote.stock.board,resets.severe)
            Text("已确认普通异动",fontWeight=FontWeight.SemiBold)
            Row(Modifier.fillMaxWidth()) {
                Metric("上行次数","${counts.up} / ${counts.threshold}",Up,align=TextAlign.Start)
                Metric("下行次数","${counts.down} / ${counts.threshold}",Down)
            }
            if(counts.triggered)Pill("已满足同向多次条件",Up)
            Note(when {
                status.contains("不可用")->"事件源不可用，记录可能不全"
                status.contains("正在")->"正在读取记录"
                else->"行情源记录需核对公告"
            },Amber)
            Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween){
                TextButton(onClick={scope.launch{state.loadEvents(symbol)}}){Text("刷新事件源")}
                TextButton(onClick=onRecord){Text("按原公告补充确认记录")}
            }
        }
        if(recent.isEmpty())Panel{Text("暂无事件记录")}
        recent.forEach{e->Panel {
            Text("${e.date} · ${when(e.kind){"severe10"->"10日严重异动";"severe30"->"30日严重异动";else->"普通异动"}}",fontWeight=FontWeight.SemiBold)
            Pill(if(e.confirmed)"用户依据原公告确认"else "行情源候选 · 待核对",if(e.confirmed)Accent else Amber)
            TextButton(onClick={openLink(context,e.sourceUrl)}){Text("查看记录来源")}
        }}
        Panel {
            Heading("近期条件复算"){ Pill("条件估算") }
            val analyses=replayAnalyses
            if(analyses==null)Text("正在复算")else {
                val hits=analyses.map{it.targetDate to it.levels.filter{l->l.ruleId!="normal"&&l.satisfied}}.filter{it.second.isNotEmpty()}
                val valid=analyses.count {it.status==AnalysisStatus.AVAILABLE}
                if(hits.isEmpty())Text(if(valid==0)"没有可完整复算的目标日，无法判断"else"可完整复算的 ${valid} 日中未达 10/30 日价格条件")
                val partial=analyses.count {it.status!=AnalysisStatus.AVAILABLE}
                if(partial>0)Note("$partial 个目标日不适用、资格未核实或数据不完整。",Amber)
                hits.forEach{(date,levels)->Text("$date · ${levels.map{it.label}.distinct().joinToString("、")}")}
                val missing=s.bars.takeLast(10).size-analyses.size
                if(missing>0)Note("$missing 个目标日缺少对应指数，已跳过复算。",Amber)
            }
        }
    }
}

@Composable fun RulesScreen() {
    val context=LocalContext.current
    val rows=remember {val a=JSONArray(context.assets.open("rules.json").bufferedReader().use{it.readText()});(0 until a.length()).map {a.getJSONObject(it)}}
    var query by rememberSaveable {mutableStateOf("")};var exchange by rememberSaveable {mutableStateOf("全部")};var selectedRule by remember{mutableStateOf<org.json.JSONObject?>(null)}
    val exchanges=listOf("全部","上交所","深交所")
    val filtered=remember(query,exchange){rows.filter {
        (exchange=="全部"||it.optString("exchange")==exchange) &&
            (query.isBlank()||it.toString().contains(query.trim(),ignoreCase=true))
    }}
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=Gutter),verticalArrangement=Arrangement.spacedBy(10.dp),
        contentPadding=PaddingValues(top=12.dp,bottom=24.dp)) {
        item {SearchField(query,{query=it},"搜索板块、条款或关键字")}
        item {Segments(exchanges,exchanges.indexOf(exchange)){exchange=exchanges[it]}}
        item {Note(if(filtered.isEmpty())"没有匹配的规则" else "共 ${filtered.size} 条")}
        items(filtered) {r->
            Panel(Modifier.clickable(onClickLabel="查看条款"){selectedRule=r}) {
                Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically) {
                    Text(r.optString("exchange"),Modifier.weight(1f),color=Accent,fontWeight=FontWeight.SemiBold)
                    Note(r.optString("category"))
                    Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null,tint=muted)
                }
                Text(r.getString("title"),fontWeight=FontWeight.Bold)
                Text(r.getString("summary"),color=muted,maxLines=2,overflow=androidx.compose.ui.text.style.TextOverflow.Ellipsis)
            }
        }
    }
    selectedRule?.let{r->AlertDialog(onDismissRequest={selectedRule=null},title={Text(r.getString("title"))},text={Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)){Text(r.getString("summary"));Text(r.optString("article"));Text("生效 ${r.optString("effectiveDate")}")}},confirmButton={TextButton(onClick={openLink(context,r.getString("sourceUrl"))}){Text("官方原文")}},dismissButton={TextButton(onClick={selectedRule=null}){Text("关闭")}})}

}
