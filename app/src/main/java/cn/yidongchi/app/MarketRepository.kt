package cn.yidongchi.app

import cn.yidongchi.core.*
import kotlinx.coroutines.*
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.nio.charset.Charset
import java.time.LocalDate

/** Refresh both prices on a rest day without downloading the same daily history again. */
internal fun restDaySnapshot(q:Quote,iq:Quote,old:MarketSnapshot,current:LocalDate):MarketSnapshot? {
    val date=q.time.toLocalDate()
    if(date>=current || date!=QuoteQuality.lastSession(current) || TradingCalendar.isTradingDay(current))return null
    if(!IncrementalHistory.closed(q,date)||!IncrementalHistory.closed(iq,date)||q.volume.signum()<=0)return null
    fun matches(previous:Quote,bars:List<Bar>,fresh:Quote)=
        previous.stock.symbol==fresh.stock.symbol && previous.time.toLocalDate()==date &&
            bars.lastOrNull()?.date==date && bars.last().previousClose.compareTo(fresh.previousClose)==0
    if(!matches(old.quote,old.bars,q)||!matches(old.indexQuote,old.indexBars,iq))return null
    val stock=q.stock.copy(listedOn=old.quote.stock.listedOn)
    val quote=q.copy(stock=stock)
    return MarketSnapshot(quote,iq,MarketParser.withQuote(old.bars,quote),MarketParser.withQuote(old.indexBars,iq,true),
        old.provider,notes="收盘报价已刷新，沿用同日历史日线")
}

class MarketRepository {
    private val historyLocks=Array(64) { Mutex() }
    private val historyCache=java.util.concurrent.ConcurrentHashMap<String,Pair<Long,List<Bar>>>()
    private val metadataCache=java.util.concurrent.ConcurrentHashMap<String,Stock>()
    internal suspend fun get(url:String,gbk:Boolean=false,request:((String,Boolean)->String)?=null):String =
        MarketRequests.run {
            suspendCancellableCoroutine { continuation ->
                val connection=java.util.concurrent.atomic.AtomicReference<HttpURLConnection?>()
                continuation.invokeOnCancellation { connection.get()?.disconnect() }
                try {
                    if(!continuation.isActive)return@suspendCancellableCoroutine
                    val text=request?.invoke(url,gbk)?:read(url,gbk) { opened ->
                        connection.set(opened)
                        if(!continuation.isActive)throw CancellationException("行情请求已取消")
                    }
                    continuation.resumeWith(Result.success(text))
                } catch(e:Exception) {
                    continuation.resumeWith(Result.failure(e))
                }
            }
        }

    private fun read(url:String,gbk:Boolean,onOpened:(HttpURLConnection)->Unit):String {
        val conn=URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout=12_000;conn.readTimeout=15_000
        conn.setRequestProperty("User-Agent","Mozilla/5.0")
        if(conn.url.host.endsWith(".gtimg.cn"))conn.setRequestProperty("Referer","https://gu.qq.com/")
        return try {onOpened(conn);conn.inputStream.use {String(it.readBytes(),if(gbk)Charset.forName("GBK") else Charsets.UTF_8)}} finally {conn.disconnect()}
    }
    suspend fun load(symbol:String,local:MarketSnapshot?=null):MarketSnapshot=withContext(Dispatchers.IO) {
        val index=Watchlist.boardFor(symbol).indexSymbol
        val quotes=get("https://qt.gtimg.cn/q=$symbol,$index",true).split(';').filter {it.contains("~")}
        val rawQuote=MarketParser.quote(symbol,quotes.first {it.contains("v_$symbol=")})
        val iq=MarketParser.quote(index,quotes.first {it.contains("v_$index=")})
        if(local!=null)restDaySnapshot(rawQuote,iq,local,LocalDate.now(java.time.ZoneId.of("Asia/Shanghai")))?.let {
            return@withContext it
        }
        val stock=metadataCache[symbol]?:try {
            val secid=(if(symbol.startsWith("sh"))"1." else "0.")+symbol.drop(2)
            MarketParser.stockMetadata(rawQuote.stock,get("https://push2.eastmoney.com/api/qt/stock/get?secid=$secid&fields=f189")).also {metadataCache[symbol]=it}
        }catch(e:Exception) {if(e is CancellationException)throw e;rawQuote.stock}
        val q=rawQuote.copy(stock=stock.copy(name=rawQuote.stock.name,excludedFromDeviation=rawQuote.stock.excludedFromDeviation))
        if(q.time.toLocalDate()!=iq.time.toLocalDate()) throw EstimateInputError("行情不同步：个股 ${q.time}，指数 ${iq.time}，本次不计算")
        suspend fun history(s:String):List<Bar> = historyLocks[s.hashCode() and 63].withLock {
            val now=System.nanoTime()
            historyCache[s]?.let { if(now-it.first<300_000_000_000L)return@withLock it.second }
            val bars=MarketParser.daily(s,get("https://web.ifzq.gtimg.cn/appstock/app/fqkline/get?param=$s,day,,,120,qfq"))
            historyCache[s]=System.nanoTime() to bars
            bars
        }
        var provider="腾讯公开行情"
        val pair=try {coroutineScope {val a=async {history(symbol)};val b=async {history(index)};a.await() to b.await()}}
        catch(e:Exception) {
            if(e is CancellationException)throw e
            provider="腾讯即时报价 / 东方财富前复权日线"
            try {
                coroutineScope {
                    fun daily(s:String)=async {val secid=(if(s.startsWith("sh"))"1." else "0.")+s.drop(2)
                        MarketParser.eastDaily(s,get("https://push2his.eastmoney.com/api/qt/stock/kline/get?secid=$secid&klt=101&fqt=1&beg=20260101&end=20500101&fields1=f1,f2,f3,f4,f5,f6&fields2=f51,f52,f53,f54,f55,f56,f57,f58,f59,f60,f61"))}
                    val a=daily(symbol);val b=daily(index);a.await() to b.await()
                }
            } catch(alternate:Exception) {
                if(alternate is CancellationException)throw alternate
                currentCoroutineContext().ensureActive()
                val date=q.time.toLocalDate()
                val text=get(SohuHistory.url(listOf(symbol,index),date))
                provider=SohuHistory.label
                fun series(symbol:String,quote:Quote):List<Bar> {
                    val data=SohuHistory.parse(text,symbol,date)
                    val last=data.last()
                    require(last.date==date || last.close.compareTo(quote.previousClose)==0){"历史行情未衔接"}
                    return data
                }
                series(symbol,q) to series(index,iq)
            }
        }
        val bars=MarketParser.withQuote(pair.first,q).let {history->
            if(stock.listedOn==null&&history.size<35)history.map {it.copy(eligible=false)} else history
        };val ix=MarketParser.withQuote(pair.second,iq,true)
        require(bars.size>=2&&ix.size>=2){"历史日线不足，暂时不能推算"}
        // 不补造停牌日；有历史停牌或参考价不全时维持条件估算标记。
        if(provider==SohuHistory.label)MarketSnapshot(q,iq,bars,ix,provider,notes="历史按搜狐收盘价和涨跌额估算")
        else MarketSnapshot(q,iq,bars,ix,provider)
    }
    suspend fun search(text:String):List<Stock> = withContext(Dispatchers.IO + MarketPriority.INTERACTIVE) {
        Watchlist.symbolFrom(text)?.let {return@withContext listOf(Stock(it,it.drop(2),Watchlist.boardFor(it)))}
        val raw=get("https://smartbox.gtimg.cn/s3/?q=${URLEncoder.encode(text,"UTF-8")}&t=all",true).substringAfter("=\"").substringBefore('"')
        val body=Regex("\\\\u([0-9a-fA-F]{4})").replace(raw){it.groupValues[1].toInt(16).toChar().toString()}
        body.split('^').mapNotNull {row->val f=row.split('~');if(f.size>=3&&(f[0]=="sh"||f[0]=="sz")) {
            val symbol=Watchlist.symbolFrom(f[0]+f[1]);symbol?.let {Stock(it,f[2],Watchlist.boardFor(it))}
        }else null}.take(8)
    }
    suspend fun eventCandidates(stock:Stock):List<OfficialEvent> = withContext(Dispatchers.IO) {
        val code=stock.code
        val filter=URLEncoder.encode("(SECURITY_CODE=\"$code\")","UTF-8")
        val data=JSONObject(get("https://datacenter-web.eastmoney.com/api/data/v1/get?reportName=RPT_DAILYBILLBOARD_DETAILS&columns=ALL&filter=$filter&pageSize=100&sortColumns=TRADE_DATE&sortTypes=-1")).optJSONObject("result")?.optJSONArray("data")?:return@withContext emptyList()
        (0 until data.length()).mapNotNull {
            val r=data.getJSONObject(it);val reason=r.optString("EXPLANATION")
            val kind=MarketParser.eventKind(reason)?:return@mapNotNull null
            val date=LocalDate.parse(r.getString("TRADE_DATE").take(10))
            OfficialEvent("$code-$date-$kind",stock.symbol,date,kind,null,"https://data.eastmoney.com/stock/lhb,$date,$code.html",confirmed=false)
        }.distinctBy {it.id}
    }
}
