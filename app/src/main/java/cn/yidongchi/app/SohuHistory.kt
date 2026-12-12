package cn.yidongchi.app

import cn.yidongchi.core.*
import org.json.JSONArray
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/** Daily close and reported change, not a forward-adjusted close series. */
internal object SohuHistory {
    const val label="腾讯即时报价 / 搜狐历史行情"
    private val indices=Board.entries.map { it.indexSymbol }.toSet()
    private fun code(symbol:String)=(if(symbol in indices)"zs_" else "cn_")+symbol.drop(2)

    fun url(symbols:List<String>,date:LocalDate):String {
        val format=DateTimeFormatter.BASIC_ISO_DATE
        val days=if(symbols.all {it in indices})500L else 190L
        return "https://q.stock.sohu.com/hisHq?code=${symbols.joinToString(","){code(it)}}"+
            "&start=${date.minusDays(days).format(format)}&end=${date.format(format)}"
    }

    fun parse(text:String,symbol:String,date:LocalDate)=parse(JSONArray(text),symbol,date)
    fun parse(data:JSONArray,symbol:String,date:LocalDate):List<Bar> {
        val row=(0 until data.length()).map {data.getJSONObject(it)}.single {it.getString("code")==code(symbol)}
        require(row.getInt("status")==0){"历史行情不可用"}
        val entries=row.getJSONArray("hq")
        val bars=List(entries.length()) { i ->
            val f=entries.getJSONArray(i)
            val close=f.getString(2).bd()
            // Use the reported reference on ex-dividend days, not the preceding unadjusted close.
            val reference=close-f.getString(3).bd()
            require(close.signum()>0 && reference.signum()>0)
            Bar(LocalDate.parse(f.getString(0)),close,reference,f.getString(6).bd(),f.getString(5).bd())
        }.sortedBy {it.date}
        require(bars.isNotEmpty() && bars.zipWithNext().all { (a,b)->a.date<b.date }){"历史日期无效"}
        val last=bars.last().date
        require(last==date || last<date && TradingCalendar.nextDays(last,1).single()==date){"历史行情未衔接"}
        return bars.takeLast(if(symbol in indices)320 else 120)
    }
}
