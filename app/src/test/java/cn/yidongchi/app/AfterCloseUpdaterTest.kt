package cn.yidongchi.app

import cn.yidongchi.core.*
import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class AfterCloseUpdaterTest {
    private var day=LocalDate.parse("2026-11-09")
    private val stock=Stock("sz002086","东方海洋",Board.SZ_MAIN,LocalDate.parse("2007-02-05"))
    private fun raw(s:Stock,day:LocalDate,previous:String="4") :String {
        val f=MutableList(60){"0"};f[1]=s.name;f[3]="4.1";f[4]=previous;f[6]="100";f[30]=day.toString().replace("-","")+"150100";f[33]="4.2";f[34]="3.9";f[47]="4.4";f[48]="3.6"
        return "v_${s.symbol}=\"${f.joinToString("~")}\";"
    }
    private inner class Source(val stocks:List<Stock> = listOf(stock)):AfterCloseSource {
        override var requestCount=0
        var repairs=0;var batches=0;var universes=0;var fail=false;var afterQuotes:(suspend ()->Unit)?=null
        var quoteOverride:String?=null
        val quotedSymbols=mutableListOf<String>()
        var offline=false
        var quoteHour=15
        override suspend fun indexQuotes():Map<String,Quote>{requestCount++;if(offline)throw java.io.IOException();return AfterCloseIndices.symbols.associateWith{val s=Stock(it,"指数",Watchlist.boardFor(it));Quote(s,"100".bd(),"100".bd(),day.atTime(quoteHour,1),"100".bd(),"100".bd(),null,null)}}
        override suspend fun universe():List<Stock>{universes++;requestCount++;return stocks}
        override suspend fun quotes(stocks:List<Stock>):Map<String,String>{batches++;requestCount++;quotedSymbols.addAll(stocks.map{it.symbol});if(fail)error("报价失败");val rows=stocks.associate{it.symbol to (quoteOverride?:raw(it,day))};afterQuotes?.invoke();return rows}
        override suspend fun repair(stock:Stock,quote:Quote,date:LocalDate,today:Boolean):HistorySeries {repairs++;return HistorySeries(stock.copy(listedOn=this@AfterCloseUpdaterTest.stock.listedOn),"tencent",listOf(Bar(day.minusDays(3),"4".bd(),"4".bd()),Bar(day,"4.1".bd(),"4".bd())))}
        override suspend fun indexHistory(symbol:String,provider:String,date:LocalDate)=HistorySeries(Stock(symbol,"指数",Watchlist.boardFor(symbol)),provider,listOf(Bar(day.minusDays(3),"100".bd(),"100".bd()),Bar(day,"100".bd(),"100".bd())))
    }
    private fun seed(stocks:List<Stock> = listOf(stock))=MemoryHistoryStore().also{store->
        val series=stocks.map{HistorySeries(it,"tencent",listOf(Bar(day.minusDays(3),"4".bd(),"4".bd())))}+AfterCloseIndices.symbols.map{HistorySeries(Stock(it,"指数",Watchlist.boardFor(it)),"tencent",listOf(Bar(day.minusDays(3),"100".bd(),"100".bd())))}
        store.write(series.map{HistoryWrite(it,true)})
    }
    @Test fun saturdayRefreshUsesFridayCloseWithoutInventingSaturdayBars()=runBlocking {
        day=LocalDate.parse("2026-12-11")
        val source=Source().apply { quoteOverride=raw(stock,day).replace("~4.1~","~8.1~") }
        val store=seed()
        val thursday=day.minusDays(1)
        store.write(store.histories.values.map { series ->
            HistoryWrite(series.copy(bars=series.bars.map { it.copy(date=thursday) }),true)
        })
        val candidate=TomorrowPool.calculate(stock,listOf(Bar(thursday,"8.1".bd(),"4".bd())),listOf(Bar(thursday,"100".bd(),"100".bd())))
        val close=PoolBatch(PoolBasis(thursday.atTime(15,1),emptyMap()),listOf(stock),mapOf(stock.symbol to PoolOutcome(candidate)))
        store.begin(close);store.finish(close)
        val updater=AfterCloseUpdater(source,store){day.plusDays(1).atTime(10,0)}
        val friday=updater.update({ResetDates()},today=true){}
        assertTrue(friday.failures.toString(),friday.complete)
        assertEquals(day,friday.rows.single().targetDate)
        assertEquals(close,store.complete())
        val monday=updater.update({ResetDates()}){}
        assertTrue(monday.complete)
        assertEquals(day.plusDays(3),monday.rows.single().targetDate)
        assertEquals(day,store.history(stock.symbol)!!.bars.last().date)
        val again=updater.update({ResetDates()},today=true){}
        assertEquals(friday.rows,again.rows)
        assertEquals(monday,store.complete())
        source.quoteOverride=raw(stock,day).replace("150100","143000")
        assertEquals(1,updater.update({ResetDates()},today=true){}.failures.size)
        source.offline=true
        var stage=""
        assertEquals(monday,updater.update({ResetDates()}){stage=it.stage})
        assertTrue(stage.contains("本地"))
        assertTrue(runCatching{updater.update({ResetDates()},force=true){}}.isFailure)
        source.offline=false
        val later=AfterCloseUpdater(source,store){day.plusDays(8).atTime(10,0)}
        assertTrue(runCatching{later.update({ResetDates()},today=true){}}.isFailure)
    }

    @Test fun todayRefreshUsesIntradayQuotesAndLeavesCloseCheckpointAlone()=runBlocking {
        val outsider=stock.copy(symbol="sz002242",name="九阳")
        val source=Source(listOf(stock,outsider)).apply {
            quoteHour=14
            quoteOverride=raw(stock,day).replace("150100","140100").replace("~4.1~","~8.1~")
        }
        val store=seed(source.stocks)
        val previous=day.minusDays(3)
        val candidate=TomorrowPool.calculate(stock,listOf(Bar(previous,"8.1".bd(),"4".bd())),listOf(Bar(previous,"100".bd(),"100".bd())))
        val close=PoolBatch(PoolBasis(previous.atTime(15,1),emptyMap()),source.stocks,
            mapOf(stock.symbol to PoolOutcome(candidate),outsider.symbol to PoolOutcome()))
        store.begin(close);store.finish(close)
        val pending=PoolBatch(PoolBasis(day.atTime(15,1),emptyMap()),listOf(stock))
        store.begin(pending)
        val updater=AfterCloseUpdater(source,store){day.atTime(14,1)}
        val first=updater.update({ResetDates()},today=true){}
        assertTrue(first.complete)
        assertEquals(day,first.rows.single().targetDate)
        assertEquals("8.1".bd(),first.rows.single().price)
        assertTrue(first.rows.single().hits.any{it.level.ruleId=="severe10"&&it.level.satisfied})
        source.quoteOverride=raw(stock,day).replace("150100","140500")
        val unsynced=updater.update({ResetDates()},today=true){}
        assertTrue(unsynced.rows.isEmpty())
        assertEquals(1,unsynced.failures.size)
        assertTrue(unsynced.failures.getValue(stock.symbol).issue!!.contains("不同步"))
        assertEquals(2,source.batches)
        assertEquals(listOf(stock.symbol,stock.symbol),source.quotedSymbols)
        assertEquals(0,source.universes)
        assertEquals(0,source.repairs)
        assertEquals(day.minusDays(3),store.history(stock.symbol)!!.bars.last().date)
        assertEquals(pending,store.pending())
        assertEquals(close,store.complete())
        assertTrue(store.quotes(day).isEmpty())
    }
    @Test fun normalNextCloseUsesBatchQuoteAndNoStockHistoryThenSameDayOnlyProbes()=runBlocking {
        val source=Source();val store=seed();val updater=AfterCloseUpdater(source,store)
        val result=updater.update({ResetDates()}){}
        assertTrue(result.complete);assertEquals(0,source.repairs);assertEquals(1,source.batches);assertEquals(2,store.history(stock.symbol)!!.bars.size)
        val requests=source.requestCount
        assertEquals(result,updater.update({ResetDates()}){})
        assertEquals(1,source.requestCount-requests);assertEquals(1,source.universes)
        assertEquals(2,store.history(stock.symbol)!!.bars.size)
    }
    @Test fun gapsRepairOnlyAffectedStocksAndComputeAllStocks()=runBlocking {
        val second=stock.copy(symbol="sz002242",name="九阳")
        val source=Source(listOf(stock,second));val store=seed(source.stocks)
        store.write(listOf(HistoryWrite(HistorySeries(second,"tencent",listOf(Bar(day.minusDays(4),"4".bd(),"4".bd()))),true)))
        val result=AfterCloseUpdater(source,store).update({ResetDates()}){}
        assertTrue(result.complete);assertEquals(2,result.processed);assertEquals(1,source.repairs)
    }
    @Test fun failedUpdatePreservesLastCompleteAndRetryUsesSavedQuotes()=runBlocking {
        val source=Source();val store=seed()
        val previous=PoolBatch(PoolBasis(day.minusDays(3).atTime(15,1),emptyMap()),listOf(stock),mapOf(stock.symbol to PoolOutcome(excluded=true)))
        store.begin(previous);store.finish(previous)
        source.fail=true
        try{AfterCloseUpdater(source,store).update({ResetDates()}){};fail("failure") }catch(e:IllegalStateException){assertEquals("报价失败",e.message)}
        assertEquals(previous,store.complete());assertNotNull(store.pending())
        source.fail=false
        val result=AfterCloseUpdater(source,store).update({ResetDates()}){}
        assertTrue(result.complete);assertEquals(result,store.complete())
    }
    @Test fun cancellationAfterQuoteCheckpointResumesWithoutDownloadingChunk()=runBlocking {
        val source=Source();val store=seed()
        val job=launch {AfterCloseUpdater(source,store).update({ResetDates()}){p->if(p.stage=="本地计算")cancel()}}
        job.join();assertTrue(job.isCancelled)
        assertEquals(1,source.batches);assertEquals(1,store.quotes(day).size)
        val result=AfterCloseUpdater(source,store).update({ResetDates()}){}
        assertTrue(result.complete);assertEquals(1,source.batches)
    }
    @Test fun forceRefreshReplacesSameDayWithoutDuplicates()=runBlocking {
        val source=Source();val store=seed();val updater=AfterCloseUpdater(source,store)
        updater.update({ResetDates()}){}
        updater.update({ResetDates()},force=true){}
        assertEquals(2,source.batches);assertEquals(2,store.history(stock.symbol)!!.bars.size);assertEquals(0,source.repairs)
    }
    @Test fun unfinishedQuotesAreNeitherStagedNorPublishedEvenDuringRebuild()=runBlocking {
        for(rebuild in listOf(false,true)) {
            val source=Source();val store=seed()
            source.quoteOverride=raw(stock,day).replace("150100","143000")
            val result=AfterCloseUpdater(source,store).update({ResetDates()},rebuild=rebuild){}
            assertFalse(result.complete);assertEquals(1,result.failures.size)
            assertTrue(store.quotes(day).isEmpty());assertEquals(0,source.repairs)
        }
    }
    @Test fun rebuildingStillExcludesSuspendedStockWithoutCreatingBar()=runBlocking {
        val source=Source();val store=seed()
        source.quoteOverride=raw(stock,day).replace("~100~","~0~")
        val result=AfterCloseUpdater(source,store).update({ResetDates()},rebuild=true){}
        assertTrue(result.complete);assertEquals(1,result.exclusions.size);assertEquals(0,source.repairs)
        assertEquals(day.minusDays(3),store.history(stock.symbol)!!.bars.last().date)
    }

    @Test fun changedResetRecalculatesWithoutDownloadingSameDayQuotes()=runBlocking {
        val source=Source().apply { quoteOverride=raw(stock,day).replace("~4.1~","~8.1~") }
        val updater=AfterCloseUpdater(source,seed())
        assertEquals(1,updater.update({ResetDates()}){}.rows.size)
        val reset=ResetDates(severe=TradingCalendar.nextDays(day,1).single())
        val changed=updater.update({reset}){}
        assertTrue(changed.complete)
        assertTrue(changed.rows.isEmpty())
        assertEquals(1,source.batches)
        assertEquals(1,source.universes)
        assertEquals(reset,PoolCodec.decode(PoolCodec.encode(changed)).resetInputs?.get(stock.symbol))
        assertEquals(1,updater.update({ResetDates()}){}.rows.size)
    }

    @Test fun pausedRebuildRetainsModeAcrossRestart()=runBlocking {
        val source=Source()
        val store=seed()
        val job=launch {
            AfterCloseUpdater(source,store).update({ResetDates()},force=true,rebuild=true) {
                if(it.stage=="本地计算")cancel()
            }
        }
        job.join()
        assertTrue(job.isCancelled)
        assertTrue(PoolCodec.decode(PoolCodec.encode(store.pending()!!)).rebuilding)
        val result=AfterCloseUpdater(source,store).update({ResetDates()}){}
        assertTrue(result.complete)
        assertEquals(1,source.repairs)
        assertEquals(1,source.batches)
        assertFalse(result.rebuilding)
    }

    @Test fun resetChangeDuringCalculationCannotPublishMixedBatch()=runBlocking {
        val source=Source()
        val store=seed()
        val updater=AfterCloseUpdater(source,store)
        var reset=ResetDates()
        val initial=updater.update({reset}){}
        source.afterQuotes={ reset=ResetDates(severe=day) }
        val failure=runCatching { updater.update({reset},force=true){} }.exceptionOrNull()
        assertEquals("重置日期已修改，请继续更新",failure?.message)
        assertEquals(initial,store.complete())
        assertNotNull(store.pending())
        val resumed=updater.update({reset}){}
        assertEquals(reset,resumed.resetInputs?.get(stock.symbol))
        assertEquals(2,source.batches)
        assertNull(store.pending())
    }
    @Test fun oldCacheWithUnknownInputsIsRecalculatedOnlyOnce()=runBlocking {
        val source=Source()
        val store=seed()
        val updater=AfterCloseUpdater(source,store)
        val batch=updater.update({ResetDates()}){}
        val legacy=org.json.JSONObject(PoolCodec.encode(batch))
        legacy.remove("resetInputs")
        legacy.remove("rebuilding")
        val restored=PoolCodec.decode(legacy.toString())
        assertNull(restored.resetInputs)
        store.begin(restored)
        store.finish(restored)
        val newBatch=updater.update({ResetDates()}){}
        assertTrue(newBatch.resetInputs!!.isEmpty())
        assertEquals(1,source.batches)
        assertEquals(newBatch,updater.update({ResetDates()}){})
    }

    @Test fun fullSizeOfflineScanKeepsCheckpointsAndReusesSameDayQuotes()=runBlocking {
        val stocks=(1..5563).map { stock.copy(symbol="sz"+it.toString().padStart(6,'0')) }
        val source=Source(stocks)
        val store=seed(stocks)
        val dates=TradingCalendar.nextDays(LocalDate.parse("2026-09-01"),60).filter { it<day }
        store.write(store.histories.values.map { series ->
            val price=series.bars.last().close
            HistoryWrite(series.copy(bars=dates.map { Bar(it,price,price) }),true)
        })
        val updater=AfterCloseUpdater(source,store)
        var first:PoolBatch?=null
        val started=System.nanoTime()
        val result=updater.update({ResetDates()}) { progress ->
            if(first==null && progress.batch?.processed==100)first=progress.batch
        }
        val elapsed=(System.nanoTime()-started)/1_000_000
        println("offline market: stocks=${result.processed}, batches=${source.batches}, repairs=${source.repairs}, ms=$elapsed")
        assertEquals(100,first!!.processed)
        assertTrue(result.complete)
        assertEquals(5563,result.processed)
        assertEquals(56,source.batches)
        assertEquals(0,source.repairs)
        assertEquals(result,updater.update({ResetDates()}){})
        assertEquals(56,source.batches)
    }
}
