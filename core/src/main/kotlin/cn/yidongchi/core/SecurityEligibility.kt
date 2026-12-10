package cn.yidongchi.core

import java.time.LocalDate

object SecurityEligibility {
    fun initialExempt(stock:Stock,date:LocalDate):Boolean {
        val listed=stock.listedOn?:return false
        if(date<listed||date>listed.plusDays(20))return false
        TradingCalendar.requireKnown(date)
        if(!TradingCalendar.isTradingDay(date))return false
        // Do not ask for calendar dates beyond the date being classified.
        return generateSequence(listed){it.plusDays(1)}.takeWhile {it<=date}
            .onEach {TradingCalendar.requireKnown(it)}.filter {TradingCalendar.isTradingDay(it)}.take(6).count()<=5
    }
    fun eligible(stock:Stock,date:LocalDate)=!stock.excludedFromDeviation&&!initialExempt(stock,date)
    fun apply(stock:Stock,bars:List<Bar>)=bars.map {it.copy(eligible=it.eligible&&eligible(stock,it.date))}
}
