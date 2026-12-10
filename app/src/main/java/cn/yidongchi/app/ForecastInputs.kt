package cn.yidongchi.app

import cn.yidongchi.core.Scenario
import cn.yidongchi.core.bd
import java.math.BigDecimal

object ForecastInputs {
    fun arrow(value:BigDecimal,base:BigDecimal)=when(value.compareTo(base)) {1->"↑";-1->"↓";else->"→"}
    fun indexSummary(s:Scenario):String {
        fun pct(n:BigDecimal)=n.stripTrailingZeros().toPlainString()+"%"
        if(s.indexPath.isNotEmpty())return "指数逐日："+s.indexPath.joinToString("、"){pct(it)}+
            (if(s.indexPath.size<10)"；其余每日 "+pct(s.dailyIndexPercent) else "")
        return if(s.dailyIndexPercent.signum()==0)"指数不变" else "指数每日 "+pct(s.dailyIndexPercent)
    }
    fun scenario(mode:String,stock:String,index:String,stockPath:String,indexPath:String,reset:Boolean):Scenario {
        fun number(value:String)=value.trim().ifEmpty {"0"}.bd()
        fun path(value:String):List<BigDecimal> {
            if(value.isBlank())return emptyList()
            val parts=value.replace('，',',').split(',')
            if(parts.size>10 || parts.any {it.isBlank()}) throw cn.yidongchi.core.EstimateInputError("逐日路径请填写 1 至 10 个数值，以逗号分隔")
            return parts.map {number(it)}
        }
        val limit=when(mode){"连续涨停"->1;"连续跌停"->-1;else->0}
        return Scenario("情景A",if(limit==0)number(stock)else BigDecimal.ZERO,number(index),
            if(mode=="逐日路径")path(stockPath)else emptyList(),if(mode=="逐日路径")path(indexPath)else emptyList(),limit,reset)
    }
}
