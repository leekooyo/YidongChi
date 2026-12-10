package cn.yidongchi.app

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.compose.runtime.*
import cn.yidongchi.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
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
    private val poolDirectory=java.io.File(app.filesDir,"pool")
    var todayPoolBatch by mutableStateOf<PoolBatch?>(null);private set
    var todayPoolProgress by mutableStateOf(CloseProgress(""));private set
    var todayPoolError by mutableStateOf("");private set
    var poolUpdatingToday by mutableStateOf(false);private set
    var poolProgress by mutableStateOf(CloseProgress(""));private set
    var poolBatch by mutableStateOf<PoolBatch?>(null)
    var poolRunning by mutableStateOf(false);private set
    var poolLoading by mutableStateOf(true);private set
    var poolError by mutableStateOf("");private set
    private var poolJob:Job?=null
    private val loading=mutableSetOf<String>()
    private val eventsFetched=mutableSetOf<String>()
    private val searchJobs=mutableMapOf<String,Job>()
    private val eventsLoading=mutableSetOf<String>()
    init {
        workspaces.all.map{it.symbol}.distinct().forEach{symbol->store.cached(symbol)?.let{snapshots[symbol]=it}};viewModelScope.launch {refresh()}
        viewModelScope.launch {
            try {
                poolProgress=CloseProgress("导入已有缓存")
                val loaded=withContext(Dispatchers.IO) {
                    LegacyPoolImport(poolDirectory,poolHistory).restore {cached->withContext(Dispatchers.Main){poolBatch=cached}}
                    poolHistory.complete() to poolHistory.pending()
                }
                poolBatch=loaded.first?:loaded.second
                poolProgress=CloseProgress(if(loaded.second!=null)"有未完成更新"else "",loaded.second)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){poolError="暂时无法读取历史行情，更新时将重试"}
            finally{poolLoading=false}
        }
    }
    fun startPool(newBatch:Boolean=false,retry:Boolean=false,rebuild:Boolean=false,today:Boolean=false) {
        if(poolRunning||poolLoading)return
        poolUpdatingToday=today
        poolRunning=true
        if(today)todayPoolError="" else poolError=""
        fun reportError(message:String) {
            if(today)todayPoolError=message else poolError=message
        }
        poolJob=viewModelScope.launch {
            try {
                val result=withContext(Dispatchers.IO) {
                    LegacyPoolImport(poolDirectory,poolHistory).run()
                    AfterCloseUpdater(closeSource,poolHistory,marketNow).update(::resets,force=newBatch,rebuild=rebuild,today=today) {p->
                        withContext(Dispatchers.Main) {
                            if(today) {
                                todayPoolProgress=p

                            } else {
                                poolProgress=p
                                if(poolBatch?.complete!=true&&p.batch!=null)poolBatch=p.batch
                            }
                        }
                    }
                }
                if(today) {
                    // The displayed time and rows belong to one published snapshot.
                    if(result.failures.isEmpty()||todayPoolBatch==null)todayPoolBatch=result
                } else if(result.complete)poolBatch=result
                if(result.failures.isNotEmpty())reportError("${result.failures.size} 只更新失败，点击更新可重试")
            }catch(e:CancellationException){
                if(today)todayPoolProgress=todayPoolProgress.copy(stage="已停止")
                else poolProgress=poolProgress.copy(stage="已暂停，可继续更新")
                throw e
            }
            catch(e:Exception){reportError(if(e is CalendarUnavailable)e.message!! else when(e.message) {
                "缺少当天候选名单，请在收盘后更新明日池" -> e.message!!
                "收盘行情尚未就绪，请稍后更新" -> e.message!!
                else -> "行情更新失败，请稍后重试"
            })}
            finally{poolRunning=false}
        }
    }
    fun pausePool(){poolJob?.cancel()}
    fun openPoolStock(symbol:String,today:Boolean=false) {
        select(symbol)
        workspaces.calculation.flag("next-day").value=!today
        workspaces.calculation.text("index","0","index-$symbol").value="0"
    }
    fun setting(key:String,value:String) {store.put(key,value);when(key){"theme"->theme=value;"large"->large=value=="true";"threshold"->threshold=value}}
    fun select(symbol:String,workspace:StockWorkspace=workspaces.calculation) {
        workspace.select(symbol)
        if(symbol !in snapshots)store.cached(symbol)?.let {snapshots[symbol]=it}
        viewModelScope.launch {load(symbol)}
    }
    fun search(text:String,workspace:StockWorkspace=workspaces.calculation) {
        workspace.query(text);searchJobs[workspace.key]?.cancel()
        if(text.isBlank())return
        searchJobs[workspace.key]=viewModelScope.launch {delay(350);val result=try{repository.search(text)}catch(e:Exception){if(e is CancellationException)throw e;emptyList()};workspace.acceptResults(text,result)}
    }
    fun setWarningScope(all:Boolean){warningsAll=all;store.put("warnings-all",all.toString())}
    fun warningSymbols()=workspaces.warningSymbols(watches,warningsAll)
    fun ensureWarningData(symbols:List<String>) {viewModelScope.launch {
        val gate=Semaphore(3)
        coroutineScope{symbols.distinct().map{symbol->launch{gate.withPermit{
            if(symbol !in snapshots)load(symbol)
            else if("$symbol-${snapshots.getValue(symbol).quote.time.toLocalDate()}" !in eventsFetched)loadEvents(symbol)
        }}}.joinAll()}
    }}
    fun refreshStock(symbol:String){viewModelScope.launch{load(symbol)}}
    fun add(stock:Stock) {watches=Watchlist.merge(watches,listOf(WatchItem(stock.symbol,stock.name)));store.saveWatchlist(watches);message="已加入自选"}
    fun update(item:WatchItem) {watches=watches.map {if(it.symbol==item.symbol)item else it};store.saveWatchlist(watches)}
    fun remove(symbol:String) {watches=watches.filter {it.symbol!=symbol};store.saveWatchlist(watches)}
    fun move(symbol:String,offset:Int) {val list=watches.toMutableList();val i=list.indexOfFirst {it.symbol==symbol};val j=i+offset;if(i>=0&&j in list.indices){val item=list.removeAt(i);list.add(j,item);watches=list;store.saveWatchlist(watches)}}
    suspend fun refresh() {if(busy)return;busy=true;try {val gate=Semaphore(3);coroutineScope {(workspaces.all.map{it.symbol}+watches.map {it.symbol}).distinct().map {launch {gate.withPermit {load(it)}}}.joinAll()}} finally {busy=false}}
    fun refreshNow() {viewModelScope.launch {refresh()}}
    private suspend fun load(symbol:String) {
        if(!loading.add(symbol))return
        try {val s=repository.load(symbol);snapshots[symbol]=s;errors.remove(symbol);withContext(Dispatchers.IO){store.snapshot(s)};evaluate(s);if("$symbol-${s.quote.time.toLocalDate()}" !in eventsFetched)loadEvents(symbol)}
        catch(e:Exception) {if(e is CancellationException)throw e;errors[symbol]=if(e is EstimateInputError)e.message!! else "行情读取失败，请重试";if(symbol !in snapshots)store.cached(symbol)?.let {snapshots[symbol]=it};if(store.value("alert-data","true")=="true"){val day=java.time.LocalDate.now(java.time.ZoneId.of("Asia/Shanghai"));alerts=Watchlist.mergeAlerts(alerts,listOf(AlertItem("missing-$symbol-$day",symbol,"${symbol.drop(2)} 数据缺失：${errors[symbol]}",day)))}}
        finally {loading.remove(symbol)}
    }
    fun resets(symbol:String)=ResetDates(store.value("normal-$symbol").takeIf {it.isNotBlank()}?.let(LocalDate::parse),store.value("severe-$symbol").takeIf {it.isNotBlank()}?.let(LocalDate::parse))
    fun setResets(normal:String,severe:String) {for(s in listOf(normal,severe))if(s.isNotBlank())LocalDate.parse(s);store.put("normal-$selected",normal);store.put("severe-$selected",severe);message="已保存重置起算日；计算按此条件更新"}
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
        val incoming=hits.map {val key="${s.quote.stock.symbol}-${it.ruleId}-${it.direction}-${it.end}-${it.start}";AlertItem(key,s.quote.stock.symbol,"${s.quote.stock.name} · ${it.label}${if(it.direction==Direction.UP)"上行" else "下行"}：${if(it.satisfied)"若按当前行情收盘满足条件" else "接近条件临界价"} ${it.price}",it.end,store.value("read-$key")=="true")}
        alerts=Watchlist.mergeAlerts(alerts,incoming)
    }
    fun readAlert(a:AlertItem){store.put("read-${a.key}","true");alerts=alerts.map {if(it.key==a.key)it.copy(read=true) else it}}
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
    fun historySnapshot(date:String):MarketSnapshot?=store.cached(selected,date)
    fun clearHistory(){workspaces.clearHistory()}
}
