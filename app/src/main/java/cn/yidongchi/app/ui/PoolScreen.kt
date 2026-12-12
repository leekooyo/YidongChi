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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import cn.yidongchi.app.*
import cn.yidongchi.core.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalLayoutApi::class)
@Composable fun WatchHome(state:AppState,onOpen:(String)->Unit,onPoolOpen:(String,Boolean)->Unit) {
    val tabs=rememberSaveableStateHolder()
    var tab by rememberSaveable { mutableIntStateOf(0) }
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal=16.dp,vertical=8.dp)
            .background(MaterialTheme.colorScheme.surface,androidx.compose.foundation.shape.RoundedCornerShape(16.dp))
            .padding(4.dp)) {
            listOf("我的自选","今日池","明日池").forEachIndexed { i,title ->
                val selected=tab==i
                Surface(onClick={tab=i},modifier=Modifier.weight(1f),
                    shape=androidx.compose.foundation.shape.RoundedCornerShape(12.dp),
                    color=if(selected)MaterialTheme.colorScheme.primary else androidx.compose.ui.graphics.Color.Transparent,
                    contentColor=if(selected)MaterialTheme.colorScheme.onPrimary else MaterialTheme.colorScheme.onSurfaceVariant) {
                    Row(Modifier.heightIn(min=44.dp),horizontalArrangement=Arrangement.Center,verticalAlignment=Alignment.CenterVertically) {
                        Text(title,fontWeight=if(selected)FontWeight.Bold else FontWeight.Medium,fontSize=15.sp)
                        if(i==0 && state.watches.isNotEmpty())Text(" ${state.watches.size}",fontSize=12.sp)
                    }
                }
            }
        }
        Box(Modifier.weight(1f)) {
            tabs.SaveableStateProvider(tab) {
                if(tab==0)WatchScreen(state,onOpen)
                else PoolScreen(state,today=tab==1){onPoolOpen(it,tab==1)}
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun PoolScreen(state:AppState,today:Boolean=false,onOpen:(String)->Unit) {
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
    val now by produceState(state.marketNow(),state.active) {
        while(state.active){value=state.marketNow();kotlinx.coroutines.delay(15_000)}
    }
    val oldestQuote=remember(batch){batch?.outcomes?.values?.mapNotNull {out->
        out.stockTime?.let {t->out.indexTime?.let {minOf(t,it)}}
    }?.minOrNull()}
    val live=today && !running && error.isBlank() && oldestQuote!=null && QuoteQuality.state(oldestQuote,oldestQuote,now)==QuoteState.LIVE
    val rows=remember(batch,direction,rule,onlyWatches,state.watches,ascending) {
        TomorrowPool.filtered(batch?.rows?:emptyList(),direction,rule,if(onlyWatches)state.watches.map{it.symbol}.toSet()else null).let{if(ascending)it else it.reversed()}
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=if(acrylic)14.dp else 20.dp).testTag("pool-list"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {AcrylicPanel(prominent=today) {
            PoolSummary(
                overview={
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Text(if(today)"今日可能异动" else "明日可能异动",Modifier.weight(1f),fontSize=18.sp,fontWeight=FontWeight.Bold)
                    Pill("条件估算",warning)
                }
                if(today) {
                    val counts=remember(batch) {batch?.let {TomorrowPool.currentCounts(it.rows)}}

                    FlowRow(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(20.dp),verticalArrangement=Arrangement.spacedBy(6.dp)) {
                        PoolNumber("前收盘候选",batch?.universe?.size?.toString()?:"—",22)
                        PoolNumber(if(live||batch==null)"当前已达" else "快照已达",counts?.reached?.toString()?:"—",26)
                        PoolNumber("可达未达",counts?.reachableOnly?.toString()?:"—",26)
                    }
                    Text("前收盘候选按股去重，不随筛选变化。收盘估算，非交易所认定。",fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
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
                val working=progress.batch
                if(progress.stage.isNotBlank()&&(!today||running||progress.stage=="已停止"||batch?.universe?.isEmpty()==true))Text("${progress.stage}${if(running&&working!=null)" ${working.processed}/${working.universe.size}"else ""}",color=MaterialTheme.colorScheme.onSurfaceVariant)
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
                        today -> "更新盘中数据"
                        else -> "更新收盘数据"
                    })}
                    if(batch!=null)TextButton(onClick={details=true}) {Text(if(today)"更新详情" else "候选 ${batch.rows.size} · 详情")}
                    if(!today)Box {
                        TextButton(onClick={more=true},enabled=!state.poolRunning&&!state.poolLoading){Text("更多")}
                        DropdownMenu(expanded=more,onDismissRequest={more=false}) {
                            DropdownMenuItem(text={Text("强制同步本日")},onClick={more=false;state.startPool(newBatch=true)})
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
        if(rows.isEmpty())item{AcrylicPanel{Text(when{batch==null->if(today)"更新盘中数据，查看上一交易日收盘筛出的候选" else "收盘后更新，查看明日候选";running->"正在更新";today&&batch.universe.isEmpty()->"没有待更新的候选股";!batch.complete->"更新尚未完成";else->"当前筛选下没有股票"},fontSize=17.sp)}}
        items(rows,key={it.stock.symbol}){row->
            val hit=row.hits.first();val color=if(direction==Direction.UP) {if(acrylic)GlassUp else Up} else {if(acrylic)GlassDown else Down}
            val watched=state.watches.any{it.symbol==row.stock.symbol}
            AcrylicPanel(Modifier.clickable{onOpen(row.stock.symbol)}.testTag("pool-${row.stock.symbol}")) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)){Text(row.stock.name,fontWeight=FontWeight.Bold,fontSize=19.sp);Text(row.stock.code,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Pill(if(hit.level.ruleId=="severe10")"10日"else "30日",color)
                    IconButton(onClick={if(watched)state.remove(row.stock.symbol)else state.add(row.stock)}){Icon(if(watched)Icons.Outlined.Star else Icons.Outlined.StarOutline,if(watched)"移出自选"else "加入自选")}
                }
                val required=if(hit.level.satisfied)"0.00%" else hit.requiredChange.pct()
                Text(if(today && hit.level.satisfied)if(live)"当前已达（收盘估算）"else"快照已达（非实时）" else ThresholdCopy.status(hit.level,!today),fontWeight=FontWeight.SemiBold)
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement=Arrangement.spacedBy(16.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)
                ) {
                    PoolNumber("触发价",hit.level.price.money(),if(state.large)34 else 27,color)
                    PoolNumber("距触发（较现价）",required,if(state.large)30 else 24,color)
                    PoolNumber("现价",row.price.money(),if(state.large)24 else 18)
                }
                if(today)batch?.outcomes?.get(row.stock.symbol)?.let {out->
                    if(out.stockTime!=null && out.indexTime!=null) {
                        val fmt=DateTimeFormatter.ofPattern("HH:mm:ss")
                        Note("个股 ${out.stockTime.format(fmt)} · 板块指数 ${out.indexTime.format(fmt)}")
                    }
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
            item{Text("${if(today)"按获取时的盘中指数估算" else "假设指数不变"}；公告重置与特殊状态未全面核实。\n排除和失败不等于没有异动。")}
            val issues=detailBatch.outcomes.filterValues{it.issue!=null}
            items(detailBatch.universe.filter{it.symbol in issues},key={it.symbol}){s->Text("${s.name} ${s.code} · ${if(issues.getValue(s.symbol).excluded)"排除"else "失败"}\n${issues.getValue(s.symbol).issue?:"行情未能更新"}")}
        }
    },confirmButton={TextButton(onClick={details=false}){Text("关闭")}})
}

@Composable
private fun PoolNumber(label:String,value:String,size:Int,color:androidx.compose.ui.graphics.Color=MaterialTheme.colorScheme.onSurface) {
    Column {
        Text(label,fontSize=13.sp,color=MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value,fontSize=size.sp,fontWeight=FontWeight.Bold,color=color,
            style=MaterialTheme.typography.bodyLarge.copy(fontFeatureSettings="tnum"))
    }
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
