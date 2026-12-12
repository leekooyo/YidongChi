package cn.yidongchi.core

import org.junit.Assert.*
import org.junit.Test
import java.math.BigDecimal
import java.time.LocalDate

class PriceEngineTest {
    private val day = LocalDate.parse("2026-11-09")
    private val stock = Stock("sh600000", "浦发银行", Board.SH_MAIN)
    private fun bar(offset: Long, close: String, prev: String) = Bar(day.plusDays(offset), close.bd(), prev.bd())

    @Test fun endpointReturnIsNotSumOfDailyReturns() {
        val bars = listOf(bar(-1, "11", "10"), bar(0, "12.1", "11"))
        assertEquals(0, PriceEngine.deviation(bars, listOf(bar(-1,"100","100"),bar(0,"101","100"))).compareTo("0.20".bd()))
    }
    @Test fun upperThresholdRoundsToFirstTriggeringTick() {
        assertEquals("12.11", PriceEngine.threshold("10".bd(), "1.0105".bd(), ".20".bd(), ".01".bd(), Direction.UP).toPlainString())
    }
    @Test fun lowerThresholdRoundsDownAndEqualityTriggers() {
        assertEquals("8.10", PriceEngine.threshold("10".bd(), "1.0105".bd(), "-.20".bd(), ".01".bd(), Direction.DOWN).toPlainString())
    }
    @Test fun windowIncludesTwoDayTriggerAndIndependentSevereReset() {
        val bars = listOf(bar(-2,"10","10"),bar(-1,"11","10"),bar(0,"12.1","11"))
        val ix = bars.map { it.copy(close="100".bd(), previousClose="100".bd()) }
        val a = PriceEngine.analyze(stock,bars,ix,day,"100".bd(),ResetDates(normal=day.minusDays(1)))
        val normal = a.levels.first { it.ruleId=="normal" && it.direction==Direction.UP }
        assertEquals(day.minusDays(1),normal.start)
        assertEquals("12.00",normal.price.toPlainString())
        assertEquals(day.minusDays(2),a.levels.first { it.ruleId=="severe10" && it.direction==Direction.UP }.start)
    }
    @Test fun indexMissingDateDoesNotSilentlyShortenWindow() {
        val bars=listOf(bar(-1,"11","10"),bar(0,"12","11"))
        val a=PriceEngine.analyze(stock,bars,listOf(bar(0,"101","100")),day,"101".bd())
        assertEquals(AnalysisStatus.PARTIAL,a.status)
        assertTrue(a.levels.all { it.start==day })
    }
    @Test fun bShareTickRemainsIndependent() {
        assertEquals("1.211", PriceEngine.threshold("1".bd(),"1.0105".bd(),".20".bd(),".001".bd(),Direction.UP).toPlainString())
    }
    @Test fun exDividendUsesReferenceRatherThanYesterdayRawClose() {
        val bars=listOf(bar(-1,"10","10"),bar(0,"9.9","9"))
        val ix=bars.map { it.copy(close="100".bd(),previousClose="100".bd()) }
        assertEquals(0,PriceEngine.deviation(bars,ix).compareTo(".1".bd()))
    }
    @Test fun noLimitDayBreaksCandidateWindow() {
        val bars=listOf(bar(-1,"11","10").copy(eligible=false),bar(0,"12","11"))
        val ix=bars.map { it.copy(close="100".bd(),previousClose="100".bd()) }
        assertTrue(PriceEngine.analyze(stock,bars,ix,day,"100".bd()).levels.all {it.start==day})
    }
    @Test fun upperThresholdBelowTodayFloorMeansAlreadySatisfiedThroughoutRange() {
        val bars=listOf(bar(-1,"15","10"),bar(0,"15","15"))
        val ix=bars.map { it.copy(close="100".bd(),previousClose="100".bd()) }
        val level=PriceEngine.analyze(stock,bars,ix,day,"100".bd()).levels.first {it.ruleId=="normal"&&it.direction==Direction.UP}
        assertTrue(level.satisfied)
        assertTrue(level.reachable)
    }
    @Test fun intervalIndexIncludesSuspensionGapSessions() {
        val bars=listOf(bar(-2,"11","10"),bar(0,"12","11"))
        val ix=listOf(bar(-2,"100","100"),bar(-1,"110","100"),bar(0,"110","110"))
        val a=PriceEngine.analyze(stock,bars,ix,day,"110".bd())
        assertEquals("13.00",a.levels.first{it.ruleId=="normal"&&it.direction==Direction.UP}.price.toPlainString())
    }
    @Test fun limitDiffCannotBeSmallerThanOneTick() {
        assertEquals("0.02",PriceEngine.limits(stock,".01".bd()).second.toPlainString())
    }
    @Test fun recurringDivisionCannotMoveTriggerByOneTick() {
        val bars=listOf(bar(-1,"5.11","5.05"),bar(0,"5.11","5.11"))
        val ix=bars.map {it.copy(close="100".bd(),previousClose="100".bd())}
        val a=PriceEngine.analyze(stock,bars,ix,day,"100".bd())
        assertEquals("6.06",a.levels.first{it.ruleId=="normal"&&it.direction==Direction.UP}.price.toPlainString())
    }

    @Test fun rollingProductsMatchDirectFractionsAcrossSuspensionsAndResets() {
        val dates=TradingCalendar.nextDays(LocalDate.parse("2026-06-01"),45)
        val bars=dates.mapIndexedNotNull { i,d ->
            if(i%7==0)null else Bar(d,(901+i*3).toBigDecimal(),(899+i*3).toBigDecimal())
        }
        val index=dates.mapIndexed { i,d -> Bar(d,(3000+i*2).toBigDecimal(),(2999+i*2).toBigDecimal()) }
        val projected="3141.59".bd()
        for(reset in listOf(ResetDates(),ResetDates(dates[43],dates[24]))) {
            val result=PriceEngine.analyze(stock,bars.reversed(),index.reversed(),dates.last(),projected,reset)
            assertTrue(result.allLevels.isNotEmpty())
            for(level in result.allLevels) {
                val window=bars.takeLast(level.sessions)
                val ix=index.filter { it.date>=level.start }.map { if(it.date==dates.last())it.copy(close=projected) else it }
                val base=ExactRatio.from(bars.last().previousClose)/ExactRatio.growth(window.dropLast(1))
                val raw=base*(ExactRatio.growth(ix)+ExactRatio.from(level.threshold))
                assertEquals(raw.quote(stock.tick,level.direction),level.price)
                assertEquals(base.decimal(),level.basePrice)
                assertEquals(ix.first().previousClose,level.indexStart)
                assertEquals(PriceEngine.deviation(window,ix),level.deviation)
            }
        }
    }
}
