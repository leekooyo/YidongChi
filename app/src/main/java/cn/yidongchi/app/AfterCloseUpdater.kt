package cn.yidongchi.app

import cn.yidongchi.core.*
import kotlinx.coroutines.*
import java.time.LocalDate
import java.time.LocalTime

data class CloseProgress(val stage:String,val batch:PoolBatch?=null,val requests:Int=0,val repairs:Int=0)

class AfterCloseUpdater(private val source:AfterCloseSource,private val store:PoolHistoryStore,
    private val now:()->java.time.LocalDateTime={java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))}) {
    suspend fun update(resets:(String)->ResetDates,force:Boolean=false,rebuild:Boolean=false,today:Boolean=false,onProgress:suspend (CloseProgress)->Unit):PoolBatch {
        var repairs=0
        var lastRepairReport:Long?=null
        val initialRequests=source.requestCount
        suspend fun progress(stage:String,batch:PoolBatch?=null){onProgress(CloseProgress(stage,batch,source.requestCount-initialRequests,repairs));currentCoroutineContext().ensureActive()}
        progress(if(today)"读取盘中行情" else "探测收盘日期")
        val checkedAt=now()
        val current=checkedAt.toLocalDate()
        val last=QuoteQuality.lastSession(current)
        val complete=store.complete()
        fun inputs(stocks:List<Stock>)=buildMap {
            for(stock in stocks) {
                val value=resets(stock.symbol)
                if(value.normal!=null||value.severe!=null)put(stock.symbol,value)
            }
        }
        val quotes=try { source.indexQuotes() } catch(e:java.io.IOException) {
            currentCoroutineContext().ensureActive()
            if(!today && !force && !rebuild && last!=null && last<current && complete?.complete==true &&
                complete.basis.time.toLocalDate()==last && complete.basis.time.toLocalTime()>=LocalTime.of(15,0) &&
                store.pending()==null && complete.resetInputs==inputs(complete.universe)) {
                progress("行情源不可用 · 显示本地收盘数据",complete)
                return complete
            }
            throw e
        }
        val dates=quotes.values.map{it.time.toLocalDate()}.distinct()
        require(dates.size==1&&quotes.size==4){"指数行情日期不一致，请稍后更新"}
        require(today||quotes.values.all{it.time.toLocalTime()>=LocalTime.of(15,0)}){"收盘行情尚未就绪，请稍后更新"}
        val date=dates.single()
        TradingCalendar.requireKnown(date)
        require(TradingCalendar.isTradingDay(date)){"行情源返回了非交易日数据"}
        if(!today)TradingCalendar.nextDays(date,1)
        else {
            TradingCalendar.requireKnown(current)
            require(date==QuoteQuality.lastSession(current)){"尚未取得最近交易日行情"}
            if(date!=current)require(quotes.values.all { IncrementalHistory.closed(it,date) }){"收盘行情尚未就绪，请稍后更新"}
        }
        fun candidates(batch:PoolBatch?):List<Stock>? {
            if(batch?.complete!=true)return null
            val closeDate=batch.basis.time.toLocalDate()
            if(closeDate>=date || TradingCalendar.nextDays(closeDate,1).single()!=date)return null
            return batch.rows.filter{it.targetDate==date}.map{it.stock}.distinctBy{it.symbol}
        }
        val intradayStocks=if(today) {
            candidates(complete) ?: store.metadata("previous-candidates")?.let { PoolCodec.candidates(it,date) }
                ?: throw EstimateInputError("缺少 ${date.toString().drop(5)} 的前收盘名单，请到明日池更新收盘数据")
        } else null
        val pending=if(today)null else store.pending()
        val resume=if(today||force||rebuild) null else pending?.takeIf { it.basis.time.toLocalDate()==date }
        val cached=if(today||force||rebuild||pending!=null) null else complete?.takeIf { it.basis.time.toLocalDate()==date }
        val previous=resume?:cached
        val rebuilding=rebuild||resume?.rebuilding==true
        val currentInputs=previous?.let { inputs(it.universe) }
        if(cached!=null && cached.resetInputs==currentInputs) {
            progress(if(last!=null && date<last)"行情源仅更新至 $date" else "已是最新收盘数据",cached)
            return cached
        }
        require(complete==null||date>=complete.basis.time.toLocalDate()){"行情源日期早于本地结果，请稍后重试"}
        val indexCache=mutableMapOf<Pair<String,String>,HistorySeries>()
        suspend fun index(symbol:String,provider:String):HistorySeries {
            val key=symbol to provider
            return indexCache.getOrPutSuspend(key) {
                val q=quotes.getValue(symbol)
                val old=store.history(symbol,provider)
                val plan=if(rebuilding)HistoryDecision.Repair else IncrementalHistory.plan(old,q,date,index=true,today=today)
                val write=if(plan is HistoryDecision.Write)plan.value else HistoryWrite(source.indexHistory(symbol,provider,date).let{it.copy(bars=MarketParser.withQuote(it.bars,q,true))},true)
                if(!today)store.write(listOf(write))
                IncrementalHistory.merge(old,write)
            }
        }
        var provider="tencent"
        val primary=if(today)emptyMap() else try {AfterCloseIndices.symbols.associateWith{index(it,provider).bars}}catch(e:Exception) {
            if(e is CancellationException)throw e
            provider="eastmoney"
            try {AfterCloseIndices.symbols.associateWith{index(it,provider).bars}}
            catch(e:java.io.IOException) {
                currentCoroutineContext().ensureActive()
                provider="sohu"
                AfterCloseIndices.symbols.associateWith{index(it,provider).bars}
            }
        }
        val basis=PoolBasis(quotes.values.maxOf{it.time},primary,AfterCloseIndices.label(provider))
        val stocks=intradayStocks?:previous?.universe?:run { progress("同步证券清单");source.universe() }
        val frozen=currentInputs?:inputs(stocks)
        val retained=if(previous?.resetInputs!=null && previous.basis.indices==basis.indices &&
            previous.basis.provider==basis.provider) {
            previous.retryFailures().outcomes.filterKeys { previous.resetInputs[it]==frozen[it] }
        } else emptyMap()
        var batch=PoolBatch(basis,stocks,retained,rebuilding,frozen)
        if(!today)store.begin(batch,clearQuotes=force||rebuild)
        val saved=if(today) mutableMapOf<String,String>() else store.quotes(date).toMutableMap()
        for(chunk in batch.universe.filter{it.symbol !in batch.outcomes}.chunked(100)) {
            progress("同步行情",batch)
            val missing=chunk.filter{it.symbol !in saved}
            if(missing.isNotEmpty()) {
                val incoming=source.quotes(missing)
                // Only stage usable current quotes (or explicit no-trade rows). Missing/stale active rows retry on the next update.
                if(!today) {
                    val reusable=incoming.filter{(symbol,raw)->runCatching{val q=MarketParser.quote(symbol,raw);q.volume.signum()==0||IncrementalHistory.closed(q,date)}.getOrDefault(noTrade(raw))}
                    store.saveQuotes(date,reusable)
                }
                saved.putAll(incoming)
            }
            progress("本地计算",batch)
            if(!today && (rebuilding || complete==null))source.prepareHistoryBatch(chunk.map { it.symbol })
            val outcomes=linkedMapOf<String,PoolOutcome>();val writes=mutableListOf<HistoryWrite>()
            for(stock in chunk) {
                currentCoroutineContext().ensureActive()
                val outcome=try {
                    if(stock.symbol=="sh600849"&&stock.name=="上药转换")throw PoolExcluded("历史转换代码，现证券代码为601607")
                    val raw=saved[stock.symbol]?:error("未取得个股报价")
                    if(noTrade(raw))throw PoolExcluded("停牌或暂无成交价")
                    val q=MarketParser.quote(stock.symbol,raw)
                    val iq=quotes.getValue(stock.board.indexSymbol)
                    if(today) {
                        val quality=QuoteQuality.state(q.time,iq.time,now())
                        if(quality==QuoteState.UNSYNCED || quality==QuoteState.STALE || quality==QuoteState.UNKNOWN_CALENDAR)
                            throw EstimateInputError("${quality.label}：个股 ${q.time}，板块指数 ${iq.time}；本次不计入")
                    }
                    val old=store.history(stock.symbol)
                    val checked=IncrementalHistory.plan(old,q,date,today=today)
                    if(checked is HistoryDecision.Excluded)throw PoolExcluded("停牌或当日无成交")
                    val plan=if(rebuilding)HistoryDecision.Repair else checked
                    val write=if(plan is HistoryDecision.Write)plan.value else {
                        repairs++
                        val stamp=System.nanoTime()
                        if(lastRepairReport?.let { stamp-it>=250_000_000L }!=false) {
                            progress("补齐历史",batch)
                            lastRepairReport=stamp
                        }
                        HistoryWrite(source.repair(old?.stock?:stock,q,date,today),true)
                    }
                    val series=IncrementalHistory.merge(old,write)
                    var ix=index(stock.board.indexSymbol,series.provider)
                    val oldest=series.bars.takeLast(29).first().date
                    if(ix.bars.first().date>oldest) {
                        ix=source.indexHistory(stock.board.indexSymbol,series.provider,date).let{it.copy(bars=MarketParser.withQuote(it.bars,quotes.getValue(stock.board.indexSymbol),true))}
                        if(!today)store.write(listOf(HistoryWrite(ix,true)))
                        indexCache[stock.board.indexSymbol to series.provider]=ix
                    }
                    val result=TomorrowPool.calculate(series.stock,series.bars,ix.bars,frozen[stock.symbol]?:ResetDates(),today=today)
                    writes+=write
                    if(result.excludedReason!=null)PoolOutcome(issue=result.excludedReason,excluded=true,provider=AfterCloseIndices.label(series.provider))
                    else PoolOutcome(result=result.takeIf{it.hits.isNotEmpty()},provider=AfterCloseIndices.label(series.provider),
                        stockTime=if(today)q.time else null,indexTime=if(today)iq.time else null)
                }catch(e:CancellationException){throw e}
                catch(e:PoolExcluded){PoolOutcome(issue=e.message,excluded=true)}
                catch(e:Exception){PoolOutcome(issue=e.message?:"更新失败")}
                outcomes[stock.symbol]=outcome
            }
            batch=batch.copy(outcomes=batch.outcomes+outcomes)
            if(!today)store.checkpoint(batch.copy(outcomes=outcomes),writes)
            progress("本地计算",batch)
        }
        if(today)progress(when {
            batch.universe.isEmpty() -> "上次收盘没有筛出今日候选"
            batch.complete -> "更新完成"
            else -> "部分行情未获取"
        },batch)
        else if(batch.complete) {
            currentCoroutineContext().ensureActive()
            check(inputs(stocks)==frozen) { "重置日期已修改，请继续更新" }
            batch=batch.copy(rebuilding=false)
            // Retain one small candidate list when the new close replaces its source batch.
            candidates(complete)?.let { store.metadata("previous-candidates",PoolCodec.candidates(date,it)) }
            store.finish(batch)
            progress("更新完成",batch)
        }
        else progress("部分失败，保留上次完整结果",batch)
        return batch
    }
    private suspend fun <K,V> MutableMap<K,V>.getOrPutSuspend(key:K,create:suspend ()->V):V=this[key]?:create().also{this[key]=it}
    private fun noTrade(raw:String):Boolean {
        val fields=raw.substringAfter("=\"").substringBefore('"').split('~')
        return fields.size>30&&fields[3].toBigDecimalOrNull()?.signum()==0&&fields[6].toBigDecimalOrNull()?.signum()==0
    }
}
