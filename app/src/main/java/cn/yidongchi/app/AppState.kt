package cn.yidongchi.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.*
import cn.yidongchi.core.*
import kotlinx.coroutines.*
import java.math.BigDecimal
import java.time.LocalDate

class AppState @JvmOverloads constructor(
    app:Application,
    private val poolHistory:PoolHistoryStore=SQLitePoolHistory(app),
    private val closeSource:AfterCloseSource=AfterCloseRepository(java.io.File(app.filesDir,"pool")),
    val marketNow:()->java.time.LocalDateTime={java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))}
):AndroidViewModel(app) {
    val store=LocalStore(app)
    val workspaces=StockWorkspaces(store::value,store::put)
    private val repository=MarketRepository()
    var watches by mutableStateOf(store.watchlist());private set
    val selected get()=workspaces.calculation.symbol
    val snapshots=mutableStateMapOf<String,MarketSnapshot>()
    val errors=mutableStateMapOf<String,String>()
    var busy by mutableStateOf(false);private set
    var message by mutableStateOf("")
    var events by mutableStateOf(store.events());private set
    val eventStatuses=mutableStateMapOf<String,String>()
    var alerts by mutableStateOf(emptyList<AlertItem>());private set
    var acrylic by mutableStateOf(store.acrylic());private set
    fun saveAcrylic(value:AcrylicAppearance) {
        store.saveAcrylic(value)
        acrylic=value
    }
    var theme by mutableStateOf(store.value("theme","system"));private set
    var large by mutableStateOf(store.value("large","false")=="true");private set
    var threshold by mutableStateOf(store.value("threshold","1"));private set
    var group by mutableStateOf(store.value("group","全部"))
    var sort by mutableStateOf(store.value("sort","置顶"))
    var filter by mutableStateOf("全部")
    var warningsAll by mutableStateOf(store.value("warnings-all","false")=="true");private set
    var active by mutableStateOf(true)
    private val pools=PoolController(viewModelScope,java.io.File(app.filesDir,"pool"),poolHistory,closeSource,marketNow,::resets)
    internal var poolBatch:PoolBatch?
        get()=pools.poolBatch
        set(value){ pools.poolBatch=value }
    val todayPoolBatch get()=pools.todayPoolBatch
    val todayPoolProgress get()=pools.todayPoolProgress
    val todayPoolError get()=pools.todayPoolError
    val poolUpdatingToday get()=pools.poolUpdatingToday
    val poolProgress get()=pools.poolProgress
    val poolRunning get()=pools.poolRunning
    val poolLoading get()=pools.poolLoading
    val poolError get()=pools.poolError
    private val loading=mutableSetOf<String>()
    private val eventsFetched=mutableSetOf<String>()
    private val searchJobs=mutableMapOf<String,Job>()
    private val eventsLoading=mutableSetOf<String>()
    init {
        workspaces.all.map { it.symbol }.distinct().forEach(::restoreLatest)
        viewModelScope.launch { refresh() }
    }

    fun startPool(newBatch:Boolean=false,rebuild:Boolean=false,today:Boolean=false) =
        pools.startPool(newBatch,rebuild,today)
    fun pausePool()=pools.pausePool()
    fun openPoolStock(symbol:String,today:Boolean=false) {
        select(symbol)
        workspaces.calculation.flag("next-day").value=!today
        workspaces.calculation.text("index","0","index-$symbol").value="0"
    }
    fun setting(key:String,value:String) {store.put(key,value);when(key){"theme"->theme=value;"large"->large=value=="true";"threshold"->threshold=value}}
    private fun restoreLatest(symbol:String) {
        if(symbol in snapshots)return
        viewModelScope.launch {
            val cached=withContext(Dispatchers.IO) { store.cached(symbol) }
            if(cached!=null && symbol !in snapshots)snapshots[symbol]=cached
        }
    }
    fun select(symbol:String,workspace:StockWorkspace=workspaces.calculation) {
        workspace.select(symbol)
        restoreLatest(symbol)
        viewModelScope.launch(MarketPriority.INTERACTIVE) {load(symbol)}
    }
    fun search(text:String,workspace:StockWorkspace=workspaces.calculation) {
        workspace.query(text);searchJobs[workspace.key]?.cancel()
        if(text.isBlank())return
        searchJobs[workspace.key]=viewModelScope.launch {delay(350);val result=try{repository.search(text)}catch(e:Exception){if(e is CancellationException)throw e;emptyList()};workspace.acceptResults(text,result)}
    }
    fun setWarningScope(all:Boolean){warningsAll=all;store.put("warnings-all",all.toString())}
    fun warningSymbols()=workspaces.warningSymbols(watches,warningsAll)
    fun ensureWarningData(symbols:List<String>) {viewModelScope.launch {
        refreshSymbols(symbols,setOf(workspaces.warnings.symbol)) { symbol ->
            if(symbol !in snapshots)load(symbol)
            else if("$symbol-${snapshots.getValue(symbol).quote.time.toLocalDate()}" !in eventsFetched)loadEvents(symbol)
        }
    }}
    fun refreshStock(symbol:String){viewModelScope.launch(MarketPriority.INTERACTIVE){load(symbol)}}
    fun add(stock:Stock) {watches=Watchlist.merge(watches,listOf(WatchItem(stock.symbol,stock.name)));store.saveWatchlist(watches);message="已加入自选"}
    fun update(item:WatchItem) {watches=watches.map {if(it.symbol==item.symbol)item else it};store.saveWatchlist(watches)}
    fun remove(symbol:String) {watches=watches.filter {it.symbol!=symbol};store.saveWatchlist(watches)}
    fun move(symbol:String,offset:Int) {val list=watches.toMutableList();val i=list.indexOfFirst {it.symbol==symbol};val j=i+offset;if(i>=0&&j in list.indices){val item=list.removeAt(i);list.add(j,item);watches=list;store.saveWatchlist(watches)}}
    suspend fun refresh() {
        if(busy)return
        busy=true
        try {
            val visible=workspaces.all.map { it.symbol }.toSet()
            refreshSymbols(visible.toList()+watches.map { it.symbol },visible,::load)
        } finally { busy=false }
    }
    fun refreshNow() {
        if(busy)return
        viewModelScope.launch {
            refresh()
            val symbols=workspaces.all.map{it.symbol}.toSet()+watches.map{it.symbol}
            val failed=symbols.count {it in errors}
            val dates=symbols.filterNot {it in errors}.mapNotNull {snapshots[it]?.quote?.time?.toLocalDate()}.distinct()
            val current=marketNow().toLocalDate()
            val last=QuoteQuality.lastSession(current)
            message=when {
                failed>0 -> "$failed 只行情读取失败，请重试"
                dates.isEmpty() -> "暂无可用行情"
                dates.size>1 -> "行情日期不一致，请核对个股时间"
                last!=null && dates.single()<last -> "行情源仅更新至 ${dates.single()}"
                last!=current && last!=null -> "休市 · 最新行情 ${dates.single()}"
                else -> "行情已刷新 · ${dates.single()}"
            }
        }
    }
    private suspend fun load(symbol:String) {
        if(!loading.add(symbol))return
        try {
            val date=marketNow().toLocalDate()
            val local=if(!TradingCalendar.isTradingDay(date))snapshots[symbol]?:withContext(Dispatchers.IO){store.cached(symbol)} else null
            val s=repository.load(symbol,local)
            snapshots[symbol]=s
            errors.remove(symbol)
            evaluate(s)
            try {
                withContext(Dispatchers.IO){store.snapshot(s)}
            } catch(e:CancellationException) {
                throw e
            } catch(_:Exception) {
                message="已获取行情，但未能保存本地快照"
            }
            if("$symbol-${s.quote.time.toLocalDate()}" !in eventsFetched)loadEvents(symbol)}
        catch(e:Exception) {if(e is CancellationException)throw e;errors[symbol]=if(e is EstimateInputError)e.message!! else "行情读取失败，请重试";restoreLatest(symbol);if(store.value("alert-data","true")=="true"){val day=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));alerts=Watchlist.mergeAlerts(alerts,listOf(AlertItem("missing-$symbol-$day",symbol,"${symbol.drop(2)} 数据缺失：${errors[symbol]}",day)))}}
        finally {loading.remove(symbol)}
    }
    fun resets(symbol:String)=ResetDates(store.value("normal-$symbol").takeIf {it.isNotBlank()}?.let(LocalDate::parse),store.value("severe-$symbol").takeIf {it.isNotBlank()}?.let(LocalDate::parse))
    fun setResets(normal:String,severe:String) {
        for(value in listOf(normal,severe))if(value.isNotBlank())LocalDate.parse(value)
        store.saveResets(selected,normal,severe)
        pools.invalidate()
        message="已保存重置起算日"
    }
    fun analysis(s:MarketSnapshot,indexChange:BigDecimal=BigDecimal.ZERO,resetOverride:ResetDates?=null)=PriceEngine.analyze(s.quote.stock,s.bars,s.indexBars,s.quote.time.toLocalDate(),s.indexQuote.price.multiply(BigDecimal.ONE.add(indexChange.movePointLeft(2))),resetOverride?:resets(s.quote.stock.symbol))
    private fun evaluate(s:MarketSnapshot) {
        if(watches.firstOrNull {it.symbol==s.quote.stock.symbol}?.muted==true)return
        val now=marketNow()
        val quality=QuoteQuality.state(s,now)
        if(quality!=QuoteState.LIVE) {
            if(quality!=QuoteState.CLOSED && store.value("alert-data","true")=="true") {
                val msg="${s.quote.stock.name} · ${quality.label}，暂停新增价格预警；个股 ${s.quote.time}，指数 ${s.indexQuote.time}"
                alerts=Watchlist.mergeAlerts(alerts,listOf(AlertItem("quality-$quality-${s.quote.stock.symbol}-${now.toLocalDate()}",s.quote.stock.symbol,msg,now.toLocalDate())))
            }
            return
        }
        if(store.value("alert-price","true")!="true")return
        val a=analysis(s)
        if(a.status!=AnalysisStatus.AVAILABLE)return
        val t=threshold.toBigDecimalOrNull()?:BigDecimal.ONE
        val hits=a.levels.filter {it.satisfied||it.reachable&&it.price.subtract(a.current).abs().ratio(a.current).movePointRight(2)<=t}
        val incoming=hits.map {val key="${s.quote.stock.symbol}-${it.ruleId}-${it.direction}-${it.end}-${it.start}";AlertItem(key,s.quote.stock.symbol,"${s.quote.stock.name} · ${it.label}${if(it.direction==Direction.UP)"上行" else "下行"}：${if(it.satisfied)"若按当前行情收盘满足条件" else "接近条件临界价"} ${it.price}",it.end,store.value("read-$key")==if(it.satisfied)"satisfied" else "true",satisfied=it.satisfied)}
        alerts=Watchlist.mergeAlerts(alerts,incoming)
    }
    fun readAlert(a:AlertItem){store.put("read-${a.key}",if(a.satisfied)"satisfied" else "true");alerts=alerts.map {if(it.key==a.key)it.copy(read=true) else it}}
    suspend fun loadEvents(symbol:String=selected) {
        val s=snapshots[symbol]?:return
        if(!eventsLoading.add(symbol))return
        val previousStatus=eventStatuses[symbol]?:"尚未加载记录"
        eventStatuses[symbol]="正在读取行情源记录"
        try {val incoming=repository.eventCandidates(s.quote.stock);events=EventLogic.merge(events,incoming);store.saveEvents(events);eventsFetched+="$symbol-${s.quote.time.toLocalDate()}";eventStatuses[symbol]="行情源候选记录已读取；不代表官方事件完整覆盖"
            if(store.value("alert-event","true")=="true"&&watches.firstOrNull{it.symbol==symbol}?.muted!=true){val hits=s.recent(events).filter {it.confirmed&&it.kind!="normal"}.map {AlertItem("event-${it.symbol}-${it.date}-${it.kind}",symbol,"${s.quote.stock.name} 存在近期已确认严重异动记录 ${it.date}",it.date)};alerts=Watchlist.mergeAlerts(alerts,hits)}
        }catch(e:Exception){if(e is CancellationException){eventStatuses[symbol]=previousStatus;throw e};eventStatuses[symbol]="事件源暂不可用；未读取到不能视为没有异动"}
        finally{eventsLoading.remove(symbol)}
    }
    fun addEvent(date:String,kind:String,direction:Direction,url:String,symbol:String=workspaces.warnings.symbol) {val d=LocalDate.parse(date);require(url.startsWith("https://")){"请填写原公告 HTTPS 链接"};events=events.filterNot {it.symbol==symbol&&it.date==d&&it.kind==kind}+OfficialEvent("$symbol-$d-$kind",symbol,d,kind,direction,url,true);store.saveEvents(events);message="已按你核对的原公告保存"}
    fun recent(s:MarketSnapshot)=s.recent(events)
    fun import(text:String) {val count=store.import(text);watches=store.watchlist();acrylic=store.acrylic();theme=store.value("theme","system");large=store.value("large","false")=="true";threshold=store.value("threshold","1");message="备份已合并，共 $count 只自选"}
    fun undoImport(){if(store.undoImport()){watches=store.watchlist();acrylic=store.acrylic();theme=store.value("theme","system");large=store.value("large","false")=="true";threshold=store.value("threshold","1");message="已恢复导入前自选与设置"}else message="暂无可恢复备份"}
    fun clearHistory(){workspaces.clearHistory()}
}
