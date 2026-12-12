package cn.yidongchi.app

import cn.yidongchi.core.*
import java.time.LocalDateTime
import org.junit.Assert.*
import org.junit.Test

class AccuracyPresentationTest {
    private val now=LocalDateTime.parse("2026-12-10T10:00:00")
    @Test fun staleClockSkewAndFutureDoNotIssueNewPriceSignals() {
        assertEquals(QuoteState.LIVE,QuoteQuality.state(now.minusMinutes(5),now.minusMinutes(5),now))
        assertEquals(QuoteState.STALE,QuoteQuality.state(now.minusSeconds(301),now.minusSeconds(300),now))
        assertEquals(QuoteState.UNSYNCED,QuoteQuality.state(now.minusSeconds(61),now,now))
        assertEquals(QuoteState.LIVE,QuoteQuality.state(now.minusSeconds(60),now,now))
        assertEquals(QuoteState.UNSYNCED,QuoteQuality.state(now.plusSeconds(1),now,now))
        assertEquals(QuoteState.UNSYNCED,QuoteQuality.state(now.minusDays(1),now,now))
        assertEquals(QuoteState.CLOSED,QuoteQuality.state(now,now,now.withHour(17)))
        assertEquals(QuoteState.STALE,QuoteQuality.state(now.minusDays(1),now.minusDays(1),now.withHour(17)))
    }
    @Test fun restDayReusesOnlyMatchingPairedHistoryAndFreshFinalQuotes() {
        val date=java.time.LocalDate.parse("2026-12-11")
        val stock=Stock("sh600000","样本",Board.SH_MAIN)
        val q=Quote(stock,"10".bd(),"9".bd(),date.atTime(15,1),"11".bd(),"9".bd(),"11".bd(),"8".bd(),"25".bd())
        val iq=q.copy(stock=stock.copy(symbol=stock.board.indexSymbol))
        val bars=listOf(Bar(date.minusDays(1),"9".bd(),"8".bd()),Bar(date,"9.8".bd(),"9".bd()))
        val old=MarketSnapshot(q.copy(price="9.8".bd()),iq,bars,bars)
        val saturday=date.plusDays(1)
        assertNull(restDaySnapshot(q,iq,old,date))
        assertNull(restDaySnapshot(q.copy(previousClose="7".bd()),iq,old,saturday))
        assertNull(restDaySnapshot(q,iq.copy(time=date.atTime(14,59)),old,saturday))
        assertNull(restDaySnapshot(q,iq,old.copy(indexBars=bars.dropLast(1)),saturday))
        assertNull(restDaySnapshot(q,iq,old,saturday.plusWeeks(1)))
        val result=restDaySnapshot(q,iq,old,saturday)!!
        assertEquals(q,result.quote)
        assertEquals(q.price,result.bars.last().close)
        assertEquals(2,result.bars.size)
        assertEquals(QuoteState.CLOSED,QuoteQuality.state(result,saturday.atTime(12,0)))
    }
    @Test fun weekendRequiresLastSessionAndBothCloses() {
        val friday=LocalDateTime.parse("2026-12-11T15:00:00")
        for(off in listOf(friday.plusDays(1),friday.plusDays(2))) {
            assertEquals(QuoteState.CLOSED,QuoteQuality.state(friday,friday.plusHours(1),off))
            assertEquals(QuoteState.STALE,QuoteQuality.state(friday.minusMinutes(1),friday,off))
            assertEquals(QuoteState.STALE,QuoteQuality.state(friday.minusDays(1),friday.minusDays(1),off))
        }
    }
    @Test fun unverifiedOrCachedDataCannotBecomeLiveAlerts() {
        val stock=Stock("sh600000","样本",Board.SH_MAIN)
        val quote=Quote(stock,"10".bd(),"10".bd(),now,"10".bd(),"10".bd(),null,null)
        val raw=MarketSnapshot(quote,quote,emptyList(),emptyList())
        assertEquals(QuoteState.NO_TRADES,QuoteQuality.state(raw,now))
        val valid=raw.copy(quote=quote.copy(volume="1".bd()))
        assertEquals(QuoteState.CACHED,QuoteQuality.state(valid,now,cached=true))
        assertEquals(QuoteState.LIVE,QuoteQuality.state(valid,now))
        assertEquals(QuoteState.CLOSED,QuoteQuality.state(now,now,now.withHour(12)))
        assertTrue(QuoteQuality.needsReview(QuoteState.CACHED,AnalysisStatus.AVAILABLE))
        assertTrue(QuoteQuality.needsReview(QuoteState.LIVE,AnalysisStatus.PARTIAL))
        assertFalse(QuoteQuality.needsReview(QuoteState.LIVE,AnalysisStatus.AVAILABLE))
    }
    @Test fun mixedIndexIsNotAdvertisedAsFlatAndDirectionIsModeIndependent() {
        val path=ForecastInputs.scenario("逐日路径","0","0","-2,3","0,1",false)
        assertTrue(ForecastInputs.indexSummary(path).contains("逐日"))
        assertTrue(ForecastInputs.indexSummary(path).contains("1%"))
        assertEquals("指数不变",ForecastInputs.indexSummary(Scenario()))
        assertEquals("↓",ForecastInputs.arrow("9".bd(),"10".bd()))
        assertEquals("↑",ForecastInputs.arrow("11".bd(),"10".bd()))
        assertEquals("→",ForecastInputs.arrow("10".bd(),"10.0".bd()))
    }
    @Test fun percentagesKeepSnapshotAsOriginIncludingCrossedLevels() {
        val base="10".bd()
        assertEquals("+21.00%",ThresholdCopy.fromQuote("12.10".bd(),base))
        assertEquals("-5.00%",ThresholdCopy.fromQuote("9.5".bd(),base))
        assertEquals("0.00%",ThresholdCopy.fromQuote(base,base))
        assertEquals("+6.18%",ThresholdCopy.fromQuote("4.64".bd(),"4.37".bd()))
        assertEquals("-0.13%",ThresholdCopy.fromQuote("7.99".bd(),"8".bd()))
        assertEquals("—",ThresholdCopy.fromQuote(base,"0".bd()))
    }
    @Test fun currentAndProjectedStatusNameWhatWasMeasured() {
        val day=now.toLocalDate()
        val stock=Stock("sh600000","样本",Board.SH_MAIN)
        val level=PriceEngine.analyze(stock,listOf(Bar(day,"10".bd(),"10".bd())),listOf(Bar(day,"100".bd(),"100".bd())),day,"100".bd()).levels.first()
        assertTrue(ThresholdCopy.status(level.copy(satisfied=true),false).contains("按此价收盘"))
        assertTrue(ThresholdCopy.status(level.copy(satisfied=true),true).contains("情景"))
        assertEquals("未达 · 当日可达",ThresholdCopy.status(level.copy(satisfied=false,reachable=true),false))
        assertEquals("未达 · 当日不可达",ThresholdCopy.status(level.copy(satisfied=false,reachable=false),false))
        assertEquals("4.76%",ThresholdCopy.remaining("11".bd(),"10.50".bd()))
        assertTrue(ThresholdCopy.forecastSummary(null,listOf(AnalysisStatus.PARTIAL)).contains("不能排除"))
        assertTrue(ThresholdCopy.forecastSummary(day,listOf(AnalysisStatus.PARTIAL)).contains("可计算窗口"))
        assertTrue(ThresholdCopy.forecastSummary(null,listOf(AnalysisStatus.INAPPLICABLE)).contains("不适用"))
        assertTrue(ThresholdCopy.forecastSummary(null,listOf(AnalysisStatus.AVAILABLE)).startsWith("此情景未达"))
    }
}
