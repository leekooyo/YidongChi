package cn.yidongchi.core

import java.time.DayOfWeek
import java.time.LocalDate

open class EstimateInputError(message:String):IllegalArgumentException(message)
class CalendarUnavailable(val year:Int):EstimateInputError("尚未收录 ${year} 年沪深交易所日历，不按工作日推算")

object TradingCalendar {
    // See docs/估算边界.md for official SSE/SZSE notices. A missing year is not a weekdays-only calendar.
    private val holidays=mapOf(
        2025 to listOf("01-01" to "01-01","01-28" to "02-04","04-04" to "04-06","05-01" to "05-05","05-31" to "06-02","10-01" to "10-08"),
        2026 to listOf("01-01" to "01-03","02-15" to "02-23","04-04" to "04-06","05-01" to "05-05","06-19" to "06-21","09-25" to "09-27","10-01" to "10-07")
    ).mapValues { (year,ranges) -> ranges.flatMap { (start,end) ->
        generateSequence(LocalDate.parse("$year-$start")){it.plusDays(1)}.takeWhile { it<=LocalDate.parse("$year-$end") }.toList()
    }.toSet() }
    fun supported(date:LocalDate)=date.year in holidays
    fun requireKnown(date:LocalDate) { if(!supported(date)) throw CalendarUnavailable(date.year) }
    fun isTradingDay(date:LocalDate)=supported(date) && date.dayOfWeek!=DayOfWeek.SATURDAY &&
            date.dayOfWeek!=DayOfWeek.SUNDAY && date !in holidays.getValue(date.year)
    /** Only the forecast UI may display a shorter horizon. Exact-date callers stay strict. */
    fun forecastDays(after:LocalDate,count:Int=10):List<LocalDate> {
        require(count>0)
        requireKnown(after)
        val days=mutableListOf<LocalDate>()
        var date=after
        while(days.size<count) {
            date=date.plusDays(1)
            if(!supported(date) && days.isNotEmpty())break
            requireKnown(date)
            if(isTradingDay(date))days+=date
        }
        return days
    }
    fun nextDays(after:LocalDate,count:Int):List<LocalDate> {
        require(count>=0)
        val result=mutableListOf<LocalDate>();var d=after
        while(result.size<count) {d=d.plusDays(1);requireKnown(d);if(isTradingDay(d))result+=d}
        return result
    }
}
