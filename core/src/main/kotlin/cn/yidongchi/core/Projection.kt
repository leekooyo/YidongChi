package cn.yidongchi.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

object Projection {
    fun project(stock:Stock,bars:List<Bar>,index:List<Bar>,scenario:Scenario,count:Int=10,resets:ResetDates=ResetDates(),events:List<OfficialEvent> = emptyList()):List<ProjectionDay> {
        if(stock.excludedFromDeviation) throw EstimateInputError("该特殊交易阶段不参与本工具异动推演")
        if(bars.isEmpty()||index.isEmpty()||bars.last().date!=index.last().date) throw EstimateInputError("数据缺失：个股与指数缺少同日行情，暂不能推演")
        if(!bars.last().eligible&&!SecurityEligibility.initialExempt(stock,bars.last().date)) throw EstimateInputError("当前为无涨跌幅限制或资格未确认阶段，不能推断未来适用状态")
        val history=bars.toMutableList();val ix=index.toMutableList();val days=TradingCalendar.nextDays(history.last().date,count)
        val results=mutableListOf<ProjectionDay>();var seen=false;var state=resets;var normalReset=resets.normal
        val scenarioEvents=events.toMutableList()
        for((i,date) in days.withIndex()) {
            val prev=history.last().close;val indexPrev=ix.last().close
            val stockPct=scenario.stockPath.getOrNull(i)?:scenario.dailyStockPercent
            val indexPct=scenario.indexPath.getOrNull(i)?:scenario.dailyIndexPercent
            val eligible=SecurityEligibility.eligible(stock,date)
            if(scenario.limitPath!=0&&!eligible) throw EstimateInputError("第 ${i+1} 日（$date）无涨跌幅限制，不能使用连续涨跌停情景")
            val close=when(scenario.limitPath) {1->PriceEngine.limits(stock,prev).second;-1->PriceEngine.limits(stock,prev).first;else->PriceEngine.tick(prev.multiply(BigDecimal.ONE.add(stockPct.movePointLeft(2))),stock.tick,RoundingMode.HALF_UP)}
            val descriptor="第 ${i+1} 日（$date）"
            if(eligible && scenario.limitPath==0) {
                val (low,high)=PriceEngine.limits(stock,prev)
                if(close<low || close>high) throw EstimateInputError("$descriptor 情景收盘价 ${close.toPlainString()} 超出可报价范围 ${low.toPlainString()} 至 ${high.toPlainString()}；请调整个股涨跌幅")
            }
            if(close.signum()<=0) throw EstimateInputError("$descriptor 个股收盘价必须大于零")
            if(indexPct <= "-100".bd()) throw EstimateInputError("$descriptor 指数点位必须大于零；请调整指数涨跌幅")
            val indexClose=indexPrev.multiply(BigDecimal.ONE.add(indexPct.movePointLeft(2)),MC)
            history+=Bar(date,close,prev,eligible=eligible);ix+=Bar(date,indexClose,indexPrev)
            val analysis=PriceEngine.analyze(stock,history,ix,date,indexClose,state)
            val hit=analysis.levels.any {it.satisfied}
            // 仅在独立的“假设次日重置”路径内构造非重叠事件；永不写入正式事件库。
            if(scenario.simulateReset) {
                val ordinary=PriceEngine.analyze(stock,history,ix,date,indexClose,ResetDates(normalReset,state.severe)).levels.firstOrNull {it.ruleId=="normal"&&it.satisfied}
                if(ordinary!=null) {scenarioEvents+=OfficialEvent("scenario-$date",stock.symbol,date,"normal",ordinary.direction,"scenario",true);normalReset=days.getOrNull(i+1)}
            }
            val directions=EventLogic.directionCounts(scenarioEvents,ix.map {it.date},date,stock.board,state.severe)
            results+=ProjectionDay(date,close,indexClose,analysis,hit&&!seen,seen,directions)
            if(scenario.simulateReset&&hit&&i<days.lastIndex) {
                val next=days[i+1]
                state=ResetDates(if(analysis.levels.any {it.ruleId=="normal"&&it.satisfied})next else state.normal,if(analysis.levels.any {it.ruleId!="normal"&&it.satisfied})next else state.severe)
            }
            seen=seen||hit
        }
        return results
    }
    fun recentEvents(events:List<OfficialEvent>,calendar:List<LocalDate>,asOf:LocalDate):List<OfficialEvent> {
        val dates=calendar.filter {it<=asOf}.distinct().sorted().takeLast(10).toSet()
        return events.filter {it.date in dates}.distinctBy {it.id}.sortedByDescending {it.date}
    }
}
