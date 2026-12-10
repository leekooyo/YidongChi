package cn.yidongchi.core

import java.math.BigDecimal
import java.time.LocalDate

data class PoolHit(val level:PriceLevel,val requiredChange:BigDecimal)
data class PoolStock(val stock:Stock,val targetDate:LocalDate,val price:BigDecimal,val hits:List<PoolHit>,val excludedReason:String?=null)

object TomorrowPool {
    fun calculate(stock:Stock,bars:List<Bar>,index:List<Bar>,resets:ResetDates=ResetDates(),today:Boolean=false):PoolStock {
        val current=bars.last()
        require(index.last().date==current.date){"个股与基准指数日期不一致"}
        val target=if(today)current.date else TradingCalendar.nextDays(current.date,1).single()
        val excluded=when {
            stock.excludedFromDeviation->"特殊交易阶段"
            !current.eligible->"无涨跌幅限制或资格未确认"
            !SecurityEligibility.eligible(stock,target)->"目标日不参与偏离计算"
            else->null
        }
        if(excluded!=null)return PoolStock(stock,target,current.close,emptyList(),excluded)
        val relevant=SecurityEligibility.apply(stock,bars).takeLastWhile{it.eligible}.takeLast(if(today)30 else 29)
            .filter{resets.severe==null||resets.severe>target||it.date>=resets.severe}
        val indexDates=index.map{it.date}.toSet()
        if(relevant.isNotEmpty()) {
            val first=relevant.first().date
            (first.year..current.date.year).forEach { TradingCalendar.requireKnown(LocalDate.of(it,1,1)) }
            val expected=generateSequence(first){it.plusDays(1)}.takeWhile{it<=current.date}.filter{TradingCalendar.isTradingDay(it)}
            require(relevant.all{it.date in indexDates}&&expected.all{it in indexDates}){"指数日期不完整，暂不能计算"}
        }
        val analysis=if(today)PriceEngine.analyze(stock,bars,index,target,index.last().close,resets)
            else Projection.project(stock,bars,index,Scenario(),1,resets).single().analysis
        val hits=analysis.levels.filter {it.ruleId!="normal"&&(it.satisfied||it.reachable)}.map {
            PoolHit(it,if(it.satisfied)BigDecimal.ZERO else it.price.subtract(current.close).ratio(current.close))
        }
        return PoolStock(stock,target,current.close,hits)
    }

    data class CurrentCounts(val reached:Int,val reachableOnly:Int)
    fun currentCounts(rows:List<PoolStock>):CurrentCounts {
        val bySymbol=rows.groupBy {it.stock.symbol}.values.map {group->group.flatMap {it.hits}}
        return CurrentCounts(bySymbol.count {hits->hits.any {it.level.satisfied}},
            bySymbol.count {hits->hits.none {it.level.satisfied} && hits.any {it.level.reachable}})
    }

    fun filtered(rows:List<PoolStock>,direction:Direction,rule:String?=null,symbols:Set<String>?=null):List<PoolStock> =
        rows.asSequence().filter {symbols==null||it.stock.symbol in symbols}
            .map {row->row.copy(hits=row.hits.filter {it.level.direction==direction&&(rule==null||it.level.ruleId==rule)}.sortedBy {it.requiredChange.abs()})}
            .filter {it.hits.isNotEmpty()}.sortedWith(compareBy<PoolStock>{it.hits.first().requiredChange.abs()}.thenBy{it.stock.symbol}).toList()
}
