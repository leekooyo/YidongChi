package cn.yidongchi.core

import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDate

object PriceEngine {
    private val one=BigDecimal.ONE
    fun deviation(bars:List<Bar>, index:List<Bar>):BigDecimal =
        (ExactRatio.growth(bars)-ExactRatio.growth(index)).decimal()

    fun growth(bars:List<Bar>):BigDecimal = ExactRatio.growth(bars).decimal()

    fun tick(value:BigDecimal,unit:BigDecimal,round:RoundingMode):BigDecimal = value.divide(unit,0,round).multiply(unit)

    fun threshold(base:BigDecimal,indexGrowth:BigDecimal,target:BigDecimal,unit:BigDecimal,direction:Direction):BigDecimal =
        tick(base.multiply(indexGrowth.add(target),MC),unit,if(direction==Direction.UP) RoundingMode.CEILING else RoundingMode.FLOOR)

    fun limits(stock:Stock,previous:BigDecimal):Pair<BigDecimal,BigDecimal> =
        tick(previous.multiply(one.subtract(stock.board.limit)),stock.tick,RoundingMode.HALF_UP).min(previous.subtract(stock.tick)).max(stock.tick) to
            tick(previous.multiply(one.add(stock.board.limit)),stock.tick,RoundingMode.HALF_UP).max(previous.add(stock.tick))

    fun analyze(stock:Stock,bars:List<Bar>,index:List<Bar>,targetDate:LocalDate,indexPrice:BigDecimal,resets:ResetDates=ResetDates()):Analysis {
        if(indexPrice.signum()<=0)throw EstimateInputError("指数点位必须大于零，请调整指数涨跌幅或核对行情")
        val sourceBar=bars.lastOrNull {it.date==targetDate}
        if(sourceBar==null) return Analysis(targetDate,BigDecimal.ZERO,BigDecimal.ZERO,indexPrice,emptyList(),BigDecimal.ZERO,BigDecimal.ZERO,status=AnalysisStatus.MISSING_DATA)
        val eligibleBars=try {SecurityEligibility.apply(stock,bars)} catch(e:CalendarUnavailable) {
            val (lower,upper)=limits(stock,sourceBar.previousClose)
            return Analysis(targetDate,sourceBar.close,sourceBar.previousClose,indexPrice,emptyList(),lower,upper,status=AnalysisStatus.CALENDAR_UNKNOWN)
        }
        val currentBar=eligibleBars.last {it.date==targetDate}
        val indexByDate=index.associateBy {it.date}
        val (lower,upper)=limits(stock,currentBar.previousClose)
        val status=when {
            stock.excludedFromDeviation || (!currentBar.eligible && stock.listedOn!=null && runCatching {SecurityEligibility.initialExempt(stock,targetDate)}.getOrDefault(false)) -> AnalysisStatus.INAPPLICABLE
            indexByDate[targetDate]==null -> AnalysisStatus.MISSING_DATA
            !currentBar.eligible -> AnalysisStatus.ELIGIBILITY_UNKNOWN
            else -> AnalysisStatus.AVAILABLE
        }
        if(status!=AnalysisStatus.AVAILABLE) return Analysis(targetDate,currentBar.close,currentBar.previousClose,indexPrice,emptyList(),lower,upper,status=status)
        val history=eligibleBars.filter {it.date<=targetDate}.sortedBy {it.date}
        val output=mutableListOf<PriceLevel>()
        val all=mutableListOf<PriceLevel>()
        var partial=false
        for((ruleId,days) in listOf("normal" to 3,"severe10" to 10,"severe30" to 30)) {
            val reset=(if(ruleId=="normal")resets.normal else resets.severe)?.takeIf {it<=targetDate}
            val candidates=mutableListOf<PriceLevel>()
            for(length in 1..minOf(days,history.size)) {
                val window=history.takeLast(length)
                if(window.any {!it.eligible} || (reset!=null&&window.first().date<reset)) continue
                if(window.any {it.date !in indexByDate}) {partial=true;continue}
                val ix=index.filter {it.date>=window.first().date&&it.date<=targetDate}.sortedBy {it.date}.toMutableList()
                ix[ix.lastIndex]=ix.last().copy(close=indexPrice)
                val beforeGrowth=ExactRatio.growth(window.dropLast(1))
                val base=ExactRatio.from(currentBar.previousClose)/beforeGrowth
                val indexGrowth=ExactRatio.growth(ix)
                val exactDeviation=ExactRatio.growth(window)-indexGrowth
                val deviation=exactDeviation.decimal()
                val up=when(ruleId) {"normal"->stock.board.normal;"severe10"->one;else->"2".bd()}
                val down=when(ruleId) {"normal"->stock.board.normal.negate();"severe10"->"-.50".bd();else->"-.70".bd()}
                for((direction,target) in listOf(Direction.UP to up,Direction.DOWN to down)) {
                    val raw=base*(indexGrowth+ExactRatio.from(target))
                    val price=raw.quote(stock.tick,direction)
                    if(price<stock.tick && direction==Direction.DOWN) continue
                    val reachable=if(direction==Direction.UP)price<=upper else price>=lower
                    val satisfied=if(direction==Direction.UP)exactDeviation>=ExactRatio.from(target) else exactDeviation<=ExactRatio.from(target)
                    candidates+=PriceLevel(ruleId,when(ruleId){"normal"->"3日异常";"severe10"->"10日严重异动";else->"30日严重异动"},direction,window.first().date,targetDate,length,price,raw.decimal(),deviation,target,reachable,satisfied,base.decimal(),ix.first().previousClose,indexPrice)
                }
            }
            all+=candidates
            for(direction in Direction.entries) {
                val filtered=candidates.filter {it.direction==direction}
                val best=if(direction==Direction.UP)filtered.sortedWith(compareBy<PriceLevel>{it.price}.thenBy{it.start}).firstOrNull()
                    else filtered.sortedWith(compareByDescending<PriceLevel>{it.price}.thenBy{it.start}).firstOrNull()
                best?.let(output::add)
            }
        }
        return Analysis(targetDate,currentBar.close,currentBar.previousClose,indexPrice,output,lower,upper,all,
            if(partial)AnalysisStatus.PARTIAL else AnalysisStatus.AVAILABLE)
    }
    fun replay(stock:Stock,bars:List<Bar>,index:List<Bar>,resets:ResetDates):List<Analysis> = bars.takeLast(10).mapNotNull {b->
        val ix=index.firstOrNull {it.date==b.date}?:return@mapNotNull null
        analyze(stock,bars.filter {it.date<=b.date},index.filter {it.date<=b.date},b.date,ix.close,resets)
    }
}
