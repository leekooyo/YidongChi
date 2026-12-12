package cn.yidongchi.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.yidongchi.core.*
import kotlinx.coroutines.runBlocking
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith

/** 外部服务集成验证；与离线单元测试分开，断网时允许明确失败。 */
@RunWith(AndroidJUnit4::class)
class LiveMarketTest {
    @Test fun allFourBoardsAndBShareSourcesProduceAlignedSnapshots()=runBlocking {
        val repository=MarketRepository()
        for(symbol in listOf("sh600000","sz000001","sh688981","sz300750","sh900901","sz200012")) {
            val s=repository.load(symbol)
            assertEquals(symbol,s.quote.stock.symbol)
            assertEquals(s.quote.time.toLocalDate(),s.indexQuote.time.toLocalDate())
            assertTrue("$symbol has historical bars",s.bars.size>=30)
            val a=PriceEngine.analyze(s.quote.stock,s.bars,s.indexBars,s.quote.time.toLocalDate(),s.indexQuote.price)
            assertEquals(6,a.levels.size)
            println("LIVE $symbol ${s.quote.stock.name} ${s.quote.time} ${s.quote.price} index=${s.quote.stock.board.indexSymbol} levels=${a.levels.size}")
        }
    }

    @Test fun latestCloseRefreshesOnRestDayAndRepeatsWithoutNewBars()=runBlocking {
        val now=java.time.LocalDateTime.now(java.time.ZoneId.of("Asia/Shanghai"))
        val expected=QuoteQuality.lastSession(now.toLocalDate())
        org.junit.Assume.assumeTrue(expected!=null && expected!=now.toLocalDate())
        val context=androidx.test.platform.app.InstrumentationRegistry.getInstrumentation().targetContext
        val name="rest-day-${System.nanoTime()}.db"
        val db=SQLitePoolHistory(context,name)
        try {
            val repository=AfterCloseRepository(context.cacheDir)
            val sample=listOf("sh600000","sz000001","sh688981","sz300750").map {Stock(it,it,Watchlist.boardFor(it))}
            val source=object:AfterCloseSource by repository {
                override suspend fun universe()=sample
            }
            val updater=AfterCloseUpdater(source,db){now}
            val batch=updater.update({ResetDates()}){}
            assertTrue(batch.failures.toString(),batch.complete)
            assertEquals(expected,batch.basis.time.toLocalDate())
            val requests=source.requestCount
            val again=updater.update({ResetDates()}){}
            assertEquals(1,source.requestCount-requests)
            assertTrue(again.complete)
            for(stock in sample) {
                val bars=db.history(stock.symbol)!!.bars
                assertEquals(expected,bars.last().date)
                assertEquals(1,bars.count{it.date==expected})
            }
        } finally {
            db.close()
            context.deleteDatabase(name)
        }
    }
}
