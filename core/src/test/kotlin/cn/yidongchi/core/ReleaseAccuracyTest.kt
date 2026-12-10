package cn.yidongchi.core

import java.time.LocalDate
import org.junit.Assert.*
import org.junit.Test

class ReleaseAccuracyTest {
    private val day=LocalDate.parse("2026-11-06")
    private val stock=Stock("sh600000","测试",Board.SH_MAIN)
    private fun project(scenario:Scenario, count:Int=1, security:Stock=stock, basis:LocalDate=day) =
        Projection.project(security,listOf(Bar(basis,"10".bd(),"10".bd())),listOf(Bar(basis,"100".bd(),"100".bd())),scenario,count)
    @Test fun unknownWeekdayIsNotInventedAndForecastsExplainUnknownYear() {
        assertFalse(TradingCalendar.isTradingDay(LocalDate.parse("2027-01-04")))
        for(count in listOf(1,10)) {
            val e=assertThrows(IllegalArgumentException::class.java){project(Scenario(),count,basis=LocalDate.parse("2026-12-31"))}
            assertTrue(e.message.orEmpty().contains("2027"))
        }
    }
    @Test fun ipoEligibilityOnKnownLastSessionDoesNotDependOnNextYear() {
        val date=LocalDate.parse("2026-12-31")
        assertTrue(SecurityEligibility.initialExempt(stock.copy(listedOn=date.minusDays(1)),date))
    }
    @Test fun currentDayIndexScenarioCannotProduceNonPositivePoints() {
        val bars=listOf(Bar(day,"10".bd(),"10".bd()))
        val index=listOf(Bar(day,"100".bd(),"100".bd()))
        for(value in listOf("0","-0.01")){
            val e=assertThrows(EstimateInputError::class.java){PriceEngine.analyze(stock,bars,index,day,value.bd())}
            assertTrue(e.message!!.contains("指数点位必须大于零"))
        }
        assertEquals(AnalysisStatus.AVAILABLE,PriceEngine.analyze(stock,bars,index,day,"1".bd()).status)
    }
    @Test fun fixedChangeCannotExceedMainboardTicks() {
        val e=assertThrows(IllegalArgumentException::class.java){project(Scenario(dailyStockPercent="30".bd()))}
        for(s in listOf("第 1 日","2026-11-09","9.00","11.00"))assertTrue(e.message,e.message.orEmpty().contains(s))
    }
    @Test fun tickBoundaryNotNominalPercentControlsLowPrices() {
        val bars=listOf(Bar(day,"0.04".bd(),"0.04".bd()))
        val index=listOf(Bar(day,"100".bd(),"100".bd()))
        assertEquals("0.05",Projection.project(stock,bars,index,Scenario(dailyStockPercent="25".bd()),1).single().close.toPlainString())
        assertThrows(IllegalArgumentException::class.java){ Projection.project(stock,bars,index,Scenario(dailyStockPercent="50".bd()),1) }
        assertThrows(IllegalArgumentException::class.java){ project(Scenario(dailyIndexPercent="-100".bd())) }
    }
    @Test fun pathBoundsUsePreviousSimulatedCloseAndReportFirstInvalidDay() {
        val e=assertThrows(IllegalArgumentException::class.java){project(Scenario(stockPath=listOf("10".bd(),"-11".bd())),2)}
        for(s in listOf("第 2 日","2026-11-10","9.90","12.10"))assertTrue(e.message,e.message.orEmpty().contains(s))
    }
    @Test fun poolCountsSymbolsNotConditionsAndPrefersSatisfied() {
        fun row(symbol:String,price:String):PoolStock {
            val s=stock.copy(symbol=symbol)
            return TomorrowPool.calculate(s,listOf(Bar(day,price.bd(),"10".bd())),listOf(Bar(day,"100".bd(),"100".bd())))
        }
        val mixed=row("sh600001","29")
        val reachable=row("sh600002","19")
        val counts=TomorrowPool.currentCounts(listOf(mixed,reachable,mixed,row("sh600003","10")))
        assertEquals(1,counts.reached)
        assertEquals(1,counts.reachableOnly)
    }
    @Test fun missingTargetIndexIsNotAnIneligiblePhase() {
        fun analyze(s:Stock,index:List<Bar>)=PriceEngine.analyze(s,listOf(Bar(day,"10".bd(),"10".bd())),index,day,"100".bd())
        assertEquals(AnalysisStatus.MISSING_DATA,analyze(stock,emptyList()).status)
        assertEquals(AnalysisStatus.INAPPLICABLE,analyze(stock.copy(excludedFromDeviation=true),listOf(Bar(day,"100".bd(),"100".bd()))).status)
    }
    @Test fun historicalCrossYearAndLastDayResetAreUsable() {
        assertEquals(LocalDate.parse("2026-01-05"),TradingCalendar.nextDays(LocalDate.parse("2025-12-31"),1).single())
        val date=LocalDate.parse("2026-12-30")
        val bars=listOf(Bar(date,"19".bd(),"10".bd()))
        val index=listOf(Bar(date,"100".bd(),"100".bd()))
        assertEquals(date.plusDays(1),Projection.project(stock,bars,index,Scenario(simulateReset=true),1).single().date)
    }
    @Test fun roundedExactLimitAndExemptPositiveScenarioRemainUsable() {
        assertEquals("11.00",project(Scenario(dailyStockPercent="10".bd())).single().close.toPlainString())
        assertEquals("12.00",project(Scenario(dailyStockPercent="20".bd()),security=stock.copy(board=Board.STAR)).single().close.toPlainString())
        val ipo=stock.copy(listedOn=day)
        assertEquals("13.00",project(Scenario(dailyStockPercent="30".bd()),security=ipo).single().close.toPlainString())
        assertThrows(IllegalArgumentException::class.java){project(Scenario(dailyStockPercent="-101".bd()),security=ipo)}
    }
}
