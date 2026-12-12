package cn.yidongchi.app.ui

import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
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

@Composable fun WatchScreen(state:AppState,onOpen:(String)->Unit) {
    var editing by remember {mutableStateOf<WatchItem?>(null)}
    val groups=remember(state.watches) { (listOf("全部")+state.watches.map { it.group }).distinct() }
    var menu by remember { mutableStateOf(false) }
    LaunchedEffect(groups) {
        if(state.group !in groups) {
            state.group="全部"
            state.store.put("group","全部")
        }
    }
    val now by produceState(state.marketNow(),state.active) {
        while(state.active){value=state.marketNow();kotlinx.coroutines.delay(15_000)}
    }
    val list=state.watches.filter {state.group=="全部"||it.group==state.group}.let {items->when(state.sort){"名称"->items.sortedBy {it.name};"临界距离"->items.sortedBy {w->state.snapshots[w.symbol]?.let {s->state.analysis(s).levels.minOfOrNull {it.price.subtract(s.quote.price).abs().ratio(s.quote.price)}}};else->items.sortedByDescending {it.pinned}}}.filter {w->when(state.filter){"临界附近"->state.snapshots[w.symbol]?.let {s->state.analysis(s).levels.any {it.reachable&&it.price.subtract(s.quote.price).abs().ratio(s.quote.price)<".03".bd()}}?:false;"近期异动"->state.snapshots[w.symbol]?.let {state.recent(it).isNotEmpty()}?:false;"数据待核实"->state.snapshots[w.symbol]?.let {s->
            QuoteQuality.needsReview(QuoteQuality.state(s,now,w.symbol in state.errors),state.analysis(s).status)
        }?:true;else->true}}
    LazyColumn(Modifier.fillMaxSize().padding(horizontal=20.dp).testTag("watchlist"),verticalArrangement=Arrangement.spacedBy(12.dp),contentPadding=PaddingValues(bottom=24.dp)) {
        item { SearchBox(state,onOpen) }
        if(state.watches.isNotEmpty())item {
            Row(verticalAlignment=Alignment.CenterVertically) {
                Row(Modifier.weight(1f).horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                    listOf("全部","临界附近","近期异动","数据待核实").forEach { f ->
                        FilterChip(state.filter==f,{state.filter=f},label={Text(f)})
                    }
                }
                Box {
                    IconButton(onClick={menu=true}) { Icon(Icons.Outlined.Tune,"分组与排序") }
                    DropdownMenu(menu,{menu=false}) {
                        Text("排序",Modifier.padding(horizontal=16.dp),color=MaterialTheme.colorScheme.primary)
                        listOf("置顶","名称","临界距离").forEach { order ->
                            DropdownMenuItem(text={Text(order)},onClick={
                                state.sort=order
                                state.store.put("sort",order)
                                menu=false
                            },trailingIcon={if(state.sort==order)Icon(Icons.Outlined.Check,null)})
                        }
                        HorizontalDivider()
                        Text("分组",Modifier.padding(horizontal=16.dp,vertical=8.dp),color=MaterialTheme.colorScheme.primary)
                        groups.forEach { group ->
                            DropdownMenuItem(text={Text(group)},onClick={
                                state.group=group
                                state.store.put("group",group)
                                menu=false
                            },trailingIcon={if(state.group==group)Icon(Icons.Outlined.Check,null)})
                        }
                    }
                }
            }
            if(state.group!="全部" || state.sort!="置顶")Note("${state.group} · 按${state.sort}排序 · ${list.size} 只")
        }
        if(list.isEmpty())item {
            Column(Modifier.fillMaxWidth().padding(vertical=48.dp),horizontalAlignment=Alignment.CenterHorizontally,
                verticalArrangement=Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Outlined.StarOutline,null,Modifier.size(36.dp),tint=MaterialTheme.colorScheme.primary)
                Text(if(state.watches.isEmpty())"先关注一只股票" else "当前筛选下没有股票",fontSize=19.sp,fontWeight=FontWeight.SemiBold)
                if(state.watches.isEmpty())Note("搜索名称或代码，也可以从候选池点星号添加")
                else TextButton(onClick={state.filter="全部";state.group="全部";state.store.put("group","全部")}) { Text("清除筛选") }
            }
        }
        items(list,key={it.symbol}) {w->
            val s=state.snapshots[w.symbol]
            Panel(Modifier.clickable {onOpen(w.symbol)}) {
                Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(s?.quote?.stock?.name?:w.name,fontWeight=FontWeight.Bold,fontSize=18.sp);Note("${w.symbol.drop(2)} · ${w.group}${if(w.pinned)" · 置顶" else ""}")};if(s!=null)Text(s.quote.price.money(),fontWeight=FontWeight.Bold,fontSize=22.sp);IconButton(onClick={editing=w}){Icon(Icons.Outlined.MoreHoriz,"管理自选")}}
                if(s!=null){val a=state.analysis(s)
                    if(a.status!=AnalysisStatus.AVAILABLE)Note(ThresholdCopy.empty(a.status),Amber)
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.spacedBy(16.dp)) {
                        listOf("severe10" to "10日严重异动","severe30" to "30日严重异动").forEach{(rule,label)->Column(Modifier.weight(1f)) {
                            Text(label,fontSize=14.sp)
                            val up=a.levels.firstOrNull{it.ruleId==rule&&it.direction==Direction.UP}
                            val down=a.levels.firstOrNull{it.ruleId==rule&&it.direction==Direction.DOWN}
                            Text("↑ ${up?.price?.money()?:"—"}",color=Up,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
                            Text("↓ ${down?.price?.money()?:"—"}",color=Down,fontSize=18.sp,fontWeight=FontWeight.SemiBold)
                        }}
                    }
                    Row(Modifier.fillMaxWidth(),horizontalArrangement=Arrangement.SpaceBetween) {
                        val fmt=java.time.format.DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
                        Column(Modifier.weight(1f)){
                            Note(if(s.quote.time==s.indexQuote.time)"个股与指数 ${s.quote.time.format(fmt)}"
                                else "个股 ${s.quote.time.format(fmt)} · 指数 ${s.indexQuote.time.format(fmt)}")
                            Note(QuoteQuality.state(s,now,w.symbol in state.errors).label+if(w.muted)" · 静音"else "")
                        }
                        val recent=state.recent(s).size
                        if(recent>0)Pill("近期记录 $recent",Amber)
                    }
                }else Note(state.errors[w.symbol]?:"等待刷新行情",Amber)
            }
        }
    }
    editing?.let {w->var group by remember(w.symbol){mutableStateOf(w.group)}
        AlertDialog(onDismissRequest={editing=null},title={Text("管理 ${w.name}")},text={Column(verticalArrangement=Arrangement.spacedBy(8.dp)){OutlinedTextField(group,{group=it},label={Text("分组")});TextButton(onClick={state.update(w.copy(group=group.ifBlank {"默认"},pinned=!w.pinned));editing=null}){Text(if(w.pinned)"取消置顶" else "置顶")};TextButton(onClick={state.update(w.copy(group=group.ifBlank {"默认"},muted=!w.muted));editing=null}){Text(if(w.muted)"开启提醒" else "静音此股")};Row{TextButton(onClick={state.move(w.symbol,-1)}){Text("上移")};TextButton(onClick={state.move(w.symbol,1)}){Text("下移")}};TextButton(onClick={state.remove(w.symbol);editing=null}){Text("移出自选",color=Up)}}},confirmButton={TextButton(onClick={state.update(w.copy(group=group.ifBlank {"默认"}));editing=null}){Text("保存")}},dismissButton={TextButton(onClick={editing=null}){Text("取消")}})
    }
}
