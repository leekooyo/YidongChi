package cn.yidongchi.app

import cn.yidongchi.core.*
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.Duration
import java.time.LocalDateTime
import java.time.LocalTime

enum class QuoteState(val label:String) {
    LIVE("盘中行情"), CLOSED("非连续竞价时段"), STALE("行情已过期"), UNSYNCED("个股与指数不同步或时间异常"),
    UNKNOWN_CALENDAR("交易日历未收录"), NO_TRADES("暂无可核实的当日成交"), CACHED("缓存行情")
}

object QuoteQuality {
    private val maxAge=Duration.ofMinutes(5)
    private val maxSkew=Duration.ofSeconds(60)
    private val morning=LocalTime.of(9,30)..LocalTime.of(11,30)
    private val afternoon=LocalTime.of(13,0)..LocalTime.of(15,0)
    fun lastSession(date:java.time.LocalDate):java.time.LocalDate? {
        var last=date
        while(TradingCalendar.supported(last) && !TradingCalendar.isTradingDay(last))last=last.minusDays(1)
        return last.takeIf(TradingCalendar::supported)
    }

    fun state(stock:LocalDateTime,index:LocalDateTime,now:LocalDateTime):QuoteState {
        if(stock.toLocalDate()!=index.toLocalDate() || stock>now || index>now)return QuoteState.UNSYNCED
        // Providers timestamp final quotes separately. Require two actual closes on the latest session.
        if(stock.toLocalDate()<now.toLocalDate() && !TradingCalendar.isTradingDay(now.toLocalDate())) {
            val last=lastSession(now.toLocalDate())?:return QuoteState.UNKNOWN_CALENDAR
            return if(stock.toLocalDate()==last && minOf(stock,index).toLocalTime()>=afternoon.endInclusive)
                QuoteState.CLOSED else QuoteState.STALE
        }
        if(Duration.between(stock,index).abs()>maxSkew)return QuoteState.UNSYNCED
        if(!TradingCalendar.supported(now.toLocalDate()))return QuoteState.UNKNOWN_CALENDAR
        if(!TradingCalendar.isTradingDay(now.toLocalDate()) || (now.toLocalTime() !in morning && now.toLocalTime() !in afternoon)) {
            val date=if(now.toLocalTime()<morning.start)now.toLocalDate().minusDays(1) else now.toLocalDate()
            val last=lastSession(date)?:return QuoteState.UNKNOWN_CALENDAR
            return if(stock.toLocalDate()<last)QuoteState.STALE else QuoteState.CLOSED
        }
        return if(Duration.between(minOf(stock,index),now)>maxAge)QuoteState.STALE else QuoteState.LIVE
    }
    fun needsReview(quality:QuoteState,status:AnalysisStatus)=
        quality !in setOf(QuoteState.LIVE,QuoteState.CLOSED) || status !in setOf(AnalysisStatus.AVAILABLE,AnalysisStatus.INAPPLICABLE)
    fun state(s:MarketSnapshot,now:LocalDateTime,cached:Boolean=false)=when {
        cached || s.notes.startsWith("本地缓存") -> QuoteState.CACHED
        s.quote.volume.signum()<=0 -> QuoteState.NO_TRADES
        else -> state(s.quote.time,s.indexQuote.time,now)
    }
}

object ThresholdCopy {
    fun status(level:PriceLevel,projected:Boolean)=when {
        level.satisfied -> if(projected)"情景已达" else "按此价收盘可达标"
        level.reachable -> "未达 · 当日可达"
        else -> "未达 · 当日不可达"
    }
    fun forecastSummary(first:java.time.LocalDate?,statuses:List<AnalysisStatus>):String {
        val uncertain=statuses.any {it!=AnalysisStatus.AVAILABLE && it!=AnalysisStatus.INAPPLICABLE}
        return when {
            first!=null && uncertain -> "可计算窗口中首次达到条件：$first；其余窗口未核实"
            first!=null -> "按此情景首次达到价格或同向次数条件：$first"
            uncertain -> "数据不完整：已计算窗口未达，不能排除其余窗口"
            statuses.all {it==AnalysisStatus.INAPPLICABLE} -> "情景期间不适用价格指标"
            else -> "此情景未达严重异动条件"
        }
    }
    /** Signed change from the selected quote, even when a threshold has already been crossed. */
    fun fromQuote(target:BigDecimal,quote:BigDecimal):String {
        if(quote.signum()<=0)return "—"
        val percent=(target-quote).movePointRight(2).divide(quote,2,RoundingMode.HALF_UP)
        return (if(percent.signum()>0)"+" else "")+percent.toPlainString()+"%"
    }
    fun remaining(target:BigDecimal,current:BigDecimal)=target.subtract(current).ratio(current)
        .movePointRight(2).setScale(2,RoundingMode.HALF_UP).toPlainString()+"%"
    fun empty(status:AnalysisStatus)=when(status) {
        AnalysisStatus.PARTIAL -> "部分窗口缺指数数据，仅展示可核对窗口"
        AnalysisStatus.MISSING_DATA -> "数据缺失：目标日缺少个股或基准指数行情，无法判断"
        AnalysisStatus.INAPPLICABLE -> "该交易阶段不适用价格指标"
        AnalysisStatus.ELIGIBILITY_UNKNOWN -> "无涨跌幅限制或资格资料不足，暂不计算"
        AnalysisStatus.CALENDAR_UNKNOWN -> "所需交易日历未收录，暂不能确认计算资格"
        AnalysisStatus.AVAILABLE -> "没有可计算的价格窗口"
    }
}
