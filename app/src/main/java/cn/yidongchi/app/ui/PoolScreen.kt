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
@Composable fun WatchHome(state:AppState,onOpen:(String)->Unit,onPoolOpen:(String,Boolean)->Unit,onTodayVisible:(Boolean)->Unit={}) {
    var tab by remember{mutableIntStateOf(0)}
    SideEffect{onTodayVisible(tab==1)}
    val appearance=if(tab==1)state.acrylic else AcrylicAppearance()
    AcrylicTheme(appearance) {
        val backdrop=if(LocalAcrylic.current!=null)Modifier.acrylicBackdrop(appearance) else Modifier
        Column(Modifier.fillMaxSize().then(backdrop)) {
            FlowRow(Modifier.padding(horizontal=16.dp),horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(tab==0,{tab=0},label={Text("我的自选")})
                FilterChip(tab==1,{tab=1},label={Text("今日池")})
                FilterChip(tab==2,{tab=2},label={Text("明日池")})
            }
            Box(Modifier.weight(1f)) {
                if(tab==0)WatchScreen(state,onOpen)
                else key(tab){PoolScreen(state,today=tab==1){onPoolOpen(it,tab==1)}}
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
    var direction by remember{mutableStateOf(Direction.UP)}
    var rule by remember{mutableStateOf<String?>(null)}
    var onlyWatches by remember{mutableStateOf(false)}
    var ascending by remember{mutableStateOf(true)}
    var more by remember{mutableStateOf(false)}
    var details by remember{mutableStateOf(false)}
    var expanded by remember{mutableStateOf<String?>(null)}
    val rows=remember(batch,direction,rule,onlyWatches,state.watches,ascending) {
        TomorrowPool.filtered(batch?.rows?:emptyList(),direction,rule,if(onlyWatches)state.watches.map{it.symbol}.toSet()else null).let{if(ascending)it else it.reversed()}
    }
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=if(acrylic)14.dp else 20.dp).testTag("pool-list"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item {AcrylicPanel(prominent=true) {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Text(if(today)"今日可能异动" else "明日可能异动",Modifier.weight(1f),fontSize=21.sp,fontWeight=FontWeight.Bold)
                Pill("条件估算",warning)
            }
            if(today) {
                Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Column(Modifier.weight(1f)) {
                        Text("盘前候选",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)
                        Text((batch?.universe?.size ?: state.poolBatch?.rows?.size)?.toString() ?: "—",
                            fontSize=30.sp,fontWeight=FontWeight.Bold)
                    }
                    Column(Modifier.weight(1f)) {
                        Text("当前命中",color=MaterialTheme.colorScheme.onSurfaceVariant,fontSize=13.sp)
                        Text(batch?.rows?.size?.toString() ?: "—",fontSize=30.sp,fontWeight=FontWeight.Bold)
                    }
                }
            } else {
                FlowRow(horizontalArrangement=Arrangement.spacedBy(12.dp)) {
                    Text("全部沪深 A 股")
                    if(batch!=null)Text("${TradingCalendar.nextDays(batch.basis.time.toLocalDate(),1).first().toString().drop(5)} · 指数不变")
                }
            }
            if(batch!=null) {
                val time=batch.basis.time.format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
                Text(if(today)"列表行情 $time" else "收盘 $time",
                    color=MaterialTheme.colorScheme.onSurfaceVariant)
                if(today&&(running||error.isNotBlank()))Text("正在显示上次结果",color=warning)
                else if(!today&&!batch.complete||today&&batch.failures.isNotEmpty())Text("结果未完整",color=warning)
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
                    state.poolLoading -> "导入已有缓存"
                    today -> "更新盘中数据"
                    else -> "更新收盘数据"
                })}
                if(batch!=null)TextButton(onClick={details=true}) {Text(if(today)"更新详情" else "命中 ${batch.rows.size} · 详情")}
                if(!today)Box {
                    TextButton(onClick={more=true},enabled=!state.poolRunning&&!state.poolLoading){Text("更多")}
                    DropdownMenu(expanded=more,onDismissRequest={more=false}) {
                        DropdownMenuItem(text={Text("强制同步本日")},onClick={more=false;state.startPool(newBatch=true)})
                        DropdownMenuItem(text={Text("重建历史库")},onClick={more=false;state.startPool(newBatch=true,rebuild=true)})
                    }
                }
            }

        }}
        item {Column {
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                FilterChip(direction==Direction.UP,{direction=Direction.UP},label={Text("上行")})
                FilterChip(direction==Direction.DOWN,{direction=Direction.DOWN},label={Text("下行")})
                FilterChip(onlyWatches,{onlyWatches=!onlyWatches},label={Text("只看自选")})
            }
            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                listOf(null to "全部类型","severe10" to "10日","severe30" to "30日").forEach{(key,label)->FilterChip(rule==key,{rule=key},label={Text(label)})}
                TextButton(onClick={ascending=!ascending}){Text("所需幅度 ${if(ascending)"↑"else "↓"}")}
            }
        }}
        if(rows.isEmpty())item{AcrylicPanel{Text(when{batch==null->if(today)"更新盘中数据，查看今日候选" else "收盘后更新，查看明日候选";running->"正在更新";today&&batch.universe.isEmpty()->"没有待更新的候选股";!batch.complete->"更新尚未完成";else->"当前筛选下没有股票"},fontSize=17.sp)}}
        items(rows,key={it.stock.symbol}){row->
            val hit=row.hits.first();val color=if(direction==Direction.UP) {if(acrylic)GlassUp else Up} else {if(acrylic)GlassDown else Down}
            val watched=state.watches.any{it.symbol==row.stock.symbol}
            AcrylicPanel(Modifier.clickable{onOpen(row.stock.symbol)}.testTag("pool-${row.stock.symbol}")) {
                Row(verticalAlignment=Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)){Text(row.stock.name,fontWeight=FontWeight.Bold,fontSize=19.sp);Text(row.stock.code,color=MaterialTheme.colorScheme.onSurfaceVariant)}
                    Pill(if(hit.level.ruleId=="severe10")"10日"else "30日",color)
                    IconButton(onClick={if(watched)state.remove(row.stock.symbol)else state.add(row.stock)}){Icon(if(watched)Icons.Outlined.Star else Icons.Outlined.StarOutline,if(watched)"移出自选"else "加入自选")}
                }
                val required=if(hit.requiredChange.signum()==0) {
                    if(today)"当前已达" else "零涨跌已达"
                } else hit.requiredChange.pct()
                FlowRow(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement=Arrangement.spacedBy(16.dp),
                    verticalArrangement=Arrangement.spacedBy(8.dp)
                ) {
                    PoolNumber("现价",row.price.money(),if(state.large)24 else 18)
                    PoolNumber("触发价",hit.level.price.money(),if(state.large)34 else 27,color)
                    PoolNumber("所需涨跌幅",required,if(state.large)30 else 24,color)
                }
                if(row.hits.size>1) {
                    TextButton(onClick={expanded=if(expanded==row.stock.symbol)null else row.stock.symbol},contentPadding=PaddingValues(0.dp)){Text(if(expanded==row.stock.symbol)"收起其他条件"else "另有 ${row.hits.size-1} 项条件")}
                    if(expanded==row.stock.symbol)row.hits.drop(1).forEach{h->Text("${if(h.level.ruleId=="severe10")"10日"else "30日"} · ${h.level.price.money()} · ${if(h.requiredChange.signum()==0)if(today)"当前已达" else "零涨跌已达"else h.requiredChange.pct()}",color=color)}
                }
            }
        }
    }
    if(details&&batch!=null)AlertDialog(onDismissRequest={details=false},title={Text("更新详情")},text={
        LazyColumn(Modifier.heightIn(max=400.dp),verticalArrangement=Arrangement.spacedBy(8.dp)) {
            item{Text("本次请求 ${progress.requests} · 历史回补 ${progress.repairs}\n失败 ${progress.batch?.failures?.size?:batch.failures.size} · 排除 ${batch.exclusions.size}")}
            item{Text("${(batch.outcomes.values.mapNotNull{it.provider}+if(today)emptyList() else listOf(batch.basis.provider)).distinct().joinToString("\n")}\n${if(today)"按获取时的盘中指数估算" else "假设指数不变"}；公告重置与特殊状态未全面核实。\n排除和失败不等于没有异动。")}
            val detailBatch=progress.batch?:batch
            val issues=detailBatch.outcomes.filterValues{it.issue!=null}
            items(detailBatch.universe.filter{it.symbol in issues},key={it.symbol}){s->Text("${s.name} ${s.code} · ${if(issues.getValue(s.symbol).excluded)"排除"else "失败"}\n${issues.getValue(s.symbol).issue}")}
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
