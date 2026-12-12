package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yidongchi.app.*
import cn.yidongchi.core.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable fun WatchHome(state:AppState,tab:Int,selectTab:(Int)->Unit,onOpen:(String)->Unit,onPoolOpen:(String,Boolean)->Unit) {
    val tabs=rememberSaveableStateHolder()
    Column(Modifier.fillMaxSize()) {
        Box(Modifier.padding(horizontal=Gutter,vertical=10.dp)) {
            val count=state.watches.size
            Segments(listOf(if(count==0)"我的自选" else "我的自选 $count","今日池","明日池"),tab,selectTab)
        }
        Box(Modifier.weight(1f)) {
            tabs.SaveableStateProvider(tab) {
                if(tab==0)WatchScreen(state,onOpen)
                else PoolScreen(state,today=tab==1,openClose={selectTab(2)}){onPoolOpen(it,tab==1)}
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun PoolScreen(state:AppState,today:Boolean=false,openClose:()->Unit={},onOpen:(String)->Unit) {
    val acrylic=LocalAcrylic.current!=null
    val warning=if(acrylic)GlassWarning else Amber
    val batch=if(today)state.todayPoolBatch else state.poolBatch
    val progress=if(today)state.todayPoolProgress else state.poolProgress
    val error=if(today)state.todayPoolError else state.poolError
    val running=state.poolRunning&&state.poolUpdatingToday==today
    var direction by rememberSaveable{mutableStateOf(Direction.UP)}
    var rule by rememberSaveable{mutableStateOf<String?>(null)}
    var onlyWatches by rememberSaveable{mutableStateOf(false)}
    var ascending by rememberSaveable{mutableStateOf(true)}
    var more by remember{mutableStateOf(false)}
    var details by remember{mutableStateOf(false)}
    var expanded by rememberSaveable{mutableStateOf<String?>(null)}
    val now=marketClock(state)
    val session=QuoteQuality.lastSession(now.toLocalDate())
    val closedDay=session!=null && session!=now.toLocalDate()
    val oldestQuote=remember(batch){batch?.outcomes?.values?.mapNotNull {out->
        out.stockTime?.let {t->out.indexTime?.let {minOf(t,it)}}
    }?.minOrNull()}
    val live=today && !running && error.isBlank() && oldestQuote!=null && QuoteQuality.state(oldestQuote,oldestQuote,now)==QuoteState.LIVE
    val rows=remember(batch,direction,rule,onlyWatches,state.watches,ascending) {
        TomorrowPool.filtered(batch?.rows?:emptyList(),direction,rule,if(onlyWatches)state.watches.map{it.symbol}.toSet()else null).let{if(ascending)it else it.reversed()}
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=Gutter).testTag("pool-list"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {AcrylicPanel(prominent=today) {
            PoolSummary(
                overview={
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if(today)if(closedDay)"最近交易日" else "今日可能异动" else "下一交易日",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
                    Pill("条件估算",warning)
                }
                if(today) {
                    val counts=remember(batch) {batch?.let {TomorrowPool.currentCounts(it.rows)}}

                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                        Metric("前收盘候选",batch?.universe?.size?.toString()?:"—",align=TextAlign.Start)
                        Metric(if(live||batch==null)"当前已达" else "快照已达",counts?.reached?.toString()?:"—",align=TextAlign.Center)
                        Metric("可达未达",counts?.reachableOnly?.toString()?:"—")
                    }
                } else {
                    FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                        Text("全部沪深 A 股")
                        if(batch!=null)Text(runCatching {TradingCalendar.nextDays(batch.basis.time.toLocalDate(),1).single().toString().drop(5)+" · 指数不变"}.getOrElse {it.message?:"交易日历未收录"})
                    }
                }
                },
                controls={
                if(batch!=null) {
                    val time=batch.basis.time.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                    Text(if(today)"指数批次 $time · ${if(live)"盘中快照" else "非实时快照"}" else "收盘 $time",
                        color=MaterialTheme.colorScheme.onSurfaceVariant)
                    if(today&&(running||error.isNotBlank()))Text("正在显示上次结果",color=warning)
                    else if(!today&&!batch.complete||today&&(batch.failures.isNotEmpty()||batch.processed<batch.universe.size))Text("结果未完整",color=warning)
                }
                if(closedDay)Note("休市 · 最近交易日 $session")
                val working=progress.batch
                if(error.isBlank()&&progress.stage.isNotBlank())Text("${progress.stage}${if(running&&working!=null)" ${working.processed}/${working.universe.size}"else ""}",color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(running) {
                    if(working==null)LinearProgressIndicator(modifier=Modifier.fillMaxWidth())
                    else LinearProgressIndicator(progress={working.processed.toFloat()/working.universe.size.coerceAtLeast(1)},modifier=Modifier.fillMaxWidth())
                }
                if(error.isNotBlank())Text(error,color=if(acrylic)MaterialTheme.colorScheme.error else Amber)
                FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    Button(
                        onClick={if(running)state.pausePool()else state.startPool(today=today)},
                        enabled=!state.poolLoading&&(!state.poolRunning||running)
                    ){Text(when {
                        running -> if(today)"停止更新" else "暂停更新"
                        state.poolLoading -> "读取历史行情"
                        today && closedDay -> "更新最近行情"
                        today -> "更新盘中数据"
                        else -> "更新收盘数据"
                    })}
                    if(today && error.startsWith("缺少"))TextButton(onClick=openClose){Text("前往明日池")}
                    if(batch!=null)TextButton(onClick={details=true}) {Text(if(today)"更新详情" else "候选 ${batch.rows.size} · 详情")}
                    if(!today)Box {
                        TextButton(onClick={more=true},enabled=!state.poolRunning&&!state.poolLoading){Text("更多")}
                        DropdownMenu(expanded=more,onDismissRequest={more=false}) {
                            DropdownMenuItem(text={Text("重新同步收盘数据")},onClick={more=false;state.startPool(newBatch=true)})
                            DropdownMenuItem(text={Text("重建历史库")},onClick={more=false;state.startPool(newBatch=true,rebuild=true)})
                        }
                    }
                }
                }
            )
        }}
        item {Column {
            var typeMenu by remember { mutableStateOf(false) }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                FilterChip(direction==Direction.UP,{direction=Direction.UP},label={Text("上行")})
                FilterChip(direction==Direction.DOWN,{direction=Direction.DOWN},label={Text("下行")})
                FilterChip(onlyWatches,{onlyWatches=!onlyWatches},label={Text("只看自选")})
                Box {
                    val types=listOf(null to "全部类型","severe10" to "10日","severe30" to "30日")
                    TextButton(onClick={typeMenu=true}) { Text(types.first { it.first==rule }.second+" ▾") }
                    DropdownMenu(typeMenu,{typeMenu=false}) {
                        types.forEach { (key,label) ->
                            DropdownMenuItem(text={Text(label)},onClick={rule=key;typeMenu=false})
                        }
                    }
                }
            }
            Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.SpaceBetween) {
                Text(if(batch==null)"等待更新" else "筛选结果  ${rows.size} 只",fontWeight=FontWeight.SemiBold)
                TextButton(onClick={ascending=!ascending}){Text("所需幅度 ${if(ascending)"↑"else "↓"}")}
            }
        }}
        if(rows.isEmpty())item{AcrylicPanel{Text(when{batch==null->if(today)"按前一交易日的候选名单更新" else "更新收盘数据后查看下一交易日候选";running->"正在更新";today&&batch.universe.isEmpty()->"没有待更新的候选股";!batch.complete->"更新尚未完成";else->"当前筛选下没有股票"},fontSize=17.sp)}}
        items(rows,key={it.stock.symbol}){row->
            val hit=row.hits.first();val color=if(direction==Direction.UP)Up else Down
            val watched=state.watches.any{it.symbol==row.stock.symbol}
            AcrylicPanel(Modifier.clickable{onOpen(row.stock.symbol)}.testTag("pool-${row.stock.symbol}")) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)){Text(row.stock.name,fontWeight=FontWeight.Bold,fontSize=19.sp);Text(row.stock.code,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Pill(if(hit.level.ruleId=="severe10")"10日"else "30日",color)
                    IconButton(onClick={if(watched)state.remove(row.stock.symbol)else state.add(row.stock)}){Icon(if(watched)Icons.Outlined.Star else Icons.Outlined.StarOutline,if(watched)"移出自选"else "加入自选")}
                }
                val required=if(hit.level.satisfied)"0.00%" else hit.requiredChange.pct()
                Text(if(today && hit.level.satisfied)if(live)"当前已达（收盘估算）"else"快照已达（非实时）" else ThresholdCopy.status(hit.level,!today),fontWeight=FontWeight.SemiBold)
                RuleLine()
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                    val size=if(state.large)26 else 21
                    Metric("现价",row.price.money(),size=size,align=TextAlign.Start)
                    Metric("触发价",hit.level.price.money(),color,size)
                    Metric("所需幅度",required,color,size,weight=1.15f)
                }
                if(today)batch?.outcomes?.get(row.stock.symbol)?.let {out->
                    if(out.stockTime!=null && out.indexTime!=null)Note(quoteTimes(out.stockTime,out.indexTime))
                }
                if(row.hits.size>1) {
                    TextButton(onClick={expanded=if(expanded==row.stock.symbol)null else row.stock.symbol},contentPadding=PaddingValues(0.dp)){Text(if(expanded==row.stock.symbol)"收起其他条件"else "另有 ${row.hits.size-1} 项条件")}
                    if(expanded==row.stock.symbol)row.hits.drop(1).forEach{h->Text("${if(h.level.ruleId=="severe10")"10日"else "30日"} · ${h.level.price.money()} · ${if(h.level.satisfied)ThresholdCopy.status(h.level,!today) else "较现价 "+h.requiredChange.pct()}",color=color)}
                }
            }
        }
    }
    if(details&&batch!=null)AlertDialog(onDismissRequest={details=false},title={Text("更新详情")},text={
        LazyColumn(Modifier.heightIn(max=400.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            val detailBatch=progress.batch?:batch
            item{Text("${if(detailBatch===batch)"显示批次"else"本次更新"}：失败 ${detailBatch.failures.size} · 排除 ${detailBatch.exclusions.size}")}
            item{Note(detailBatch.outcomes.values.mapNotNull{it.provider}.distinct().joinToString("、").ifBlank{detailBatch.basis.provider})}
            item{Text("${if(today)"按获取时的指数估算" else "假设指数不变"}；公告重置与特殊状态未全面核实。\n排除和失败不等于没有异动。")}
            val issues=detailBatch.outcomes.filterValues{it.issue!=null}
            items(detailBatch.universe.filter{it.symbol in issues},key={it.symbol}){s->Text("${s.name} ${s.code} · ${if(issues.getValue(s.symbol).excluded)"排除"else "失败"}\n${issues.getValue(s.symbol).issue?:"行情未能更新"}")}
        }
    },confirmButton={TextButton(onClick={details=false}){Text("关闭")}})
}

@Composable
private fun PoolSummary(overview:@Composable ColumnScope.()->Unit,controls:@Composable ColumnScope.()->Unit) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if(maxWidth>=640.dp) {
            Row(horizontalArrangement=Arrangement.spacedBy(24.dp),verticalAlignment=Alignment.CenterVertically) {
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp),content=overview)
                Column(Modifier.weight(1f),verticalArrangement=Arrangement.spacedBy(6.dp),content=controls)
            }
        } else {
            Column(verticalArrangement=Arrangement.spacedBy(8.dp)) {
                overview()
                controls()
            }
        }
    }
}
