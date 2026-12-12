package cn.yidongchi.app

import cn.yidongchi.core.*
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDate

interface AfterCloseSource {
    val requestCount:Int
    suspend fun indexQuotes():Map<String,Quote>
    suspend fun universe():List<Stock>
    suspend fun quotes(stocks:List<Stock>):Map<String,String>
    fun prepareHistoryBatch(symbols:List<String>) {}
    suspend fun repair(stock:Stock,quote:Quote,date:LocalDate,today:Boolean=false):HistorySeries
    suspend fun indexHistory(symbol:String,provider:String,date:LocalDate):HistorySeries
}

class AfterCloseRepository(directory:File,request:((String,Boolean)->String)?=null):AfterCloseSource {
    private val legacy=PoolRepository(directory,request)
    override val requestCount get()=legacy.requestCount
    internal val historyHealth=HistoryHealth()
    private val alternateHealth=HistoryHealth()
    private var backupSymbols=emptyList<String>()
    private val backupBars=mutableMapOf<String,List<Bar>>()
    private var backupRequestAt=0L

    override fun prepareHistoryBatch(symbols:List<String>) {
        backupSymbols=symbols
        backupBars.clear()
    }

    // One writer per pool. Only prefetch groups when bootstrapping or explicitly rebuilding.
    private suspend fun history(symbol:String,date:LocalDate,provider:String):List<Bar> {
        if(provider!="sohu")return legacy.history(symbol,date,AfterCloseIndices.label(provider),true)
        backupBars[symbol]?.let {return it}
        val group=when(symbol) {
            in AfterCloseIndices.symbols -> AfterCloseIndices.symbols
            in backupSymbols -> backupSymbols.dropWhile {it!=symbol}.take(8)
            else -> listOf(symbol)
        }
        delay((700L-(System.currentTimeMillis()-backupRequestAt)).coerceAtLeast(0L))
        backupRequestAt=System.currentTimeMillis()
        val text=legacy.fetch(SohuHistory.url(group,date))
        val data=org.json.JSONArray(text)
        for(code in group) {
            val bars=runCatching {SohuHistory.parse(data,code,date)}.getOrNull()
            if(bars!=null)backupBars[code]=bars
        }
        return backupBars[symbol]?:throw EstimateInputError("备用日线缺失或日期不完整")
    }

    override suspend fun indexQuotes():Map<String,Quote> = withContext(Dispatchers.IO) {
        prepareHistoryBatch(emptyList())
        val rows=splitQuotes(legacy.fetch("https://qt.gtimg.cn/q=${AfterCloseIndices.symbols.joinToString(",")}",true))
        AfterCloseIndices.symbols.associateWith{MarketParser.quote(it,rows.getValue(it))}
    }
    override suspend fun universe()=legacy.universe()
    override suspend fun quotes(stocks:List<Stock>):Map<String,String> = withContext(Dispatchers.IO) {
        require(stocks.size<=100)
        splitQuotes(legacy.fetch("https://qt.gtimg.cn/q=${stocks.joinToString(","){it.symbol}}",true))
    }
    override suspend fun repair(stock:Stock,quote:Quote,date:LocalDate,today:Boolean):HistorySeries = withContext(Dispatchers.IO) {
        var listing=stock.listedOn?.let{quote.stock.copy(listedOn=it)}
        suspend fun metadata():Stock {
            listing?.let{return it}
            val secid=(if(stock.symbol.startsWith("sh"))"1."else "0.")+stock.code
            return MarketParser.stockMetadata(quote.stock,legacy.fetch("https://push2.eastmoney.com/api/qt/stock/get?secid=$secid&fields=f189")).also{listing=it}
        }
        suspend fun daily(provider:String):List<Bar> {
            val bars=try{history(stock.symbol,date,provider)}catch(e:IllegalArgumentException) {
                // The daily parsers need a predecessor, so a verified IPO's first row produces no return bar.
                if(e.message=="日线数据为空"&&SecurityEligibility.initialExempt(metadata(),date))throw PoolExcluded("上市初期无涨跌幅限制，暂不推算")
                throw e
            }
            val last=bars.last()
            val previousSession= today && last.date<date && TradingCalendar.nextDays(last.date,1).single()==date &&
                last.close.compareTo(quote.previousClose)==0
            require(last.date==date||previousSession){"日线尚未更新，稍后重试历史回补"}
            return bars
        }
        val order=when {
            !historyHealth.available() && !alternateHealth.available() -> listOf("sohu","tencent","eastmoney")
            !historyHealth.available() -> listOf("eastmoney","tencent","sohu")
            else -> listOf("tencent","eastmoney","sohu")
        }
        suspend fun pairedHistory():Pair<String,List<Bar>> {
            for((i,provider) in order.withIndex()) {
                val health=when(provider){"tencent"->historyHealth;"eastmoney"->alternateHealth;else->null}
                try {
                    val bars=daily(provider)
                    health?.success()
                    return provider to bars
                } catch(e:Exception) {
                    if(e is CancellationException||e is PoolExcluded)throw e
                    currentCoroutineContext().ensureActive()
                    health?.failure(e)
                    if(i==order.lastIndex || order[i+1]=="sohu" && e !is java.io.IOException)throw e
                }
            }
            error("无历史行情")
        }
        val (provider,bars)=pairedHistory()
        val effective=if(bars.size>=35)quote.stock.copy(listedOn=stock.listedOn)else metadata()
        HistorySeries(effective,provider,MarketParser.withQuote(bars,quote.copy(stock=effective)))
    }
    override suspend fun indexHistory(symbol:String,provider:String,date:LocalDate):HistorySeries = withContext(Dispatchers.IO) {
        val health=when(provider){"tencent"->historyHealth;"eastmoney"->alternateHealth;else->null}
        try {
            val bars=history(symbol,date,provider)
            health?.success()
            HistorySeries(Stock(symbol,"基准指数",Watchlist.boardFor(symbol)),provider,bars)
        } catch(e:java.io.IOException) {
            health?.failure(e)
            throw e
        }
    }
    companion object {
        fun splitQuotes(text:String):Map<String,String> = text.split(';').mapNotNull{row->Regex("v_((?:sh|sz)\\d{6})=").find(row)?.groupValues?.get(1)?.let{it to "$row;"}}.toMap()
    }
}

// A stale listing or an incomplete series is specific to one symbol, not a service outage.
internal class HistoryHealth(private val clock:()->Long=System::nanoTime) {
    @Volatile private var failedAt:Long?=null
    fun available()=failedAt?.let { clock()-it>=60_000_000_000L }?:true
    fun success() { failedAt=null }
    fun failure(error:Exception) {
        if(error is java.io.IOException)failedAt=clock()
    }
}
