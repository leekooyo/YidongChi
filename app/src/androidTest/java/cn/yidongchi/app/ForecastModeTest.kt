package cn.yidongchi.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import cn.yidongchi.core.*
import java.time.LocalDateTime
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ForecastModeTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()

    @Test fun clearingFixedInputDoesNotDisableLimitUpOrLimitDown() {
        ui.waitForIdle()
        if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())ui.onNodeWithText("开始使用").performClick()
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(35_000){!state.busy}
        ui.runOnIdle {
            state.active=false
            val symbol=state.workspaces.forecast.symbol
            val stock=Stock(symbol,"测试股票",Watchlist.boardFor(symbol))
            val dates=TradingCalendar.nextDays(java.time.LocalDate.parse("2026-09-21"),31)
            val bars=dates.map {Bar(it,"10".bd(),"10".bd())}
            val index=dates.map {Bar(it,"100".bd(),"100".bd())}
            val q=Quote(stock,"10".bd(),"10".bd(),LocalDateTime.of(dates.last(),java.time.LocalTime.of(15,0)),"10".bd(),"10".bd(),"11".bd(),"9".bd())
            state.snapshots[symbol]=MarketSnapshot(q,q.copy(price="100".bd(),previousClose="100".bd()),bars,index)
            state.workspaces.forecast.text("stock","0").value="0"
            state.workspaces.forecast.text("index","0").value="0"
            state.workspaces.forecast.text("mode","固定涨跌").value="固定涨跌"
        }
        ui.onNodeWithText("推演").performClick()
        ui.onNode(hasSetTextAction() and hasText("个股每日涨跌幅（%）")).performScrollTo().performTextClearance()
        ui.onNodeWithText("连续涨停").performScrollTo().performClick()
        ui.onNodeWithText("情景收盘 11.00").assertExists()
        ui.onNodeWithTag("close-delta-0").assertTextEquals("+10.00%")
        ui.onNodeWithTag("close-delta-1").assertTextEquals("+21.00%")
        ui.onNode(hasText("+100.00%") and hasAnyAncestor(hasTestTag("projection-0"))).assertExists()
        ui.onNodeWithText("连续跌停").performScrollTo().performClick()
        ui.onNodeWithText("情景收盘 9.00").assertExists()
        ui.onNodeWithTag("close-delta-1").assertTextEquals("-19.00%")
    }

    @Test fun lastKnownDayShortensBothScenariosThenStops() {
        ui.waitForIdle()
        if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithText("开始使用").performClick()
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(35_000){!state.busy}
        fun show(day:Int)=ui.runOnIdle {
            state.active=false
            val workspace=state.workspaces.forecast
            workspace.flag("compare").value=true
            workspace.text("mode","固定涨跌").value="固定涨跌"
            val stock=Stock(workspace.symbol,"跨年测试",Watchlist.boardFor(workspace.symbol))
            val date=java.time.LocalDate.of(2026,12,day)
            val dates=generateSequence(date){it.minusDays(1)}.filter(TradingCalendar::isTradingDay).take(31).toList().reversed()
            val quote=Quote(stock,"10".bd(),"10".bd(),date.atTime(15,0),"10".bd(),"10".bd(),"11".bd(),"9".bd())
            state.snapshots[workspace.symbol]=MarketSnapshot(quote,quote.copy(price="100".bd(),previousClose="100".bd()),
                dates.map { Bar(it,"10".bd(),"10".bd()) },dates.map { Bar(it,"100".bd(),"100".bd()) })
        }
        show(30)
        ui.onNodeWithText("推演").performClick()
        ui.onNodeWithText("本次只推演 1 个交易日",substring=true).assertExists()
        ui.onNodeWithText("不变情景：10.00").assertExists()
        ui.onNodeWithText("第10日收盘",substring=true).assertDoesNotExist()
        show(31)
        ui.onNodeWithText("尚未收录 2027",substring=true).assertExists()
        ui.onNodeWithText("不变情景：10.00").assertDoesNotExist()
    }
}
