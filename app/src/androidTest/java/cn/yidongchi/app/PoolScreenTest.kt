package cn.yidongchi.app

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.activity.compose.setContent
import cn.yidongchi.app.ui.PoolScreen
import cn.yidongchi.app.ui.YidongApp
import androidx.compose.ui.graphics.asAndroidBitmap
import android.graphics.Bitmap
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.semantics.SemanticsActions
import kotlinx.coroutines.CompletableDeferred
import androidx.lifecycle.ViewModelProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import cn.yidongchi.core.*
import java.time.LocalDate
import java.time.LocalDateTime
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import java.io.File

@RunWith(AndroidJUnit4::class)
class PoolScreenTest {
    @get:Rule val ui=createAndroidComposeRule<MainActivity>()
    @Test fun tomorrowPoolEntryAndScanActionAreVisible() {
        ui.waitForIdle()
        if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())ui.onNodeWithText("开始使用").performClick()
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(35_000){!state.busy}
        ui.runOnIdle{state.active=false}
        ui.onNodeWithText("明日池").performClick()
        ui.onNodeWithText("更新收盘数据").assertExists()
        ui.onNodeWithText("全部沪深 A 股").assertExists()
    }
    @Test fun filterAddWatchAndOpenNextDayWithFlatIndex() {
        ui.waitForIdle()
        if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())ui.onNodeWithText("开始使用").performClick()
        val state=ViewModelProvider(ui.activity)[AppState::class.java]
        ui.waitUntil(35_000){!state.busy&&!state.poolLoading}
        val stock=Stock("sz002086","候选东方海洋",Board.SZ_MAIN)
        val down=Stock("sh600000","候选下行股",Board.SH_MAIN)
        val day=LocalDate.parse("2026-11-06")
        val index=listOf(Bar(day,"100".bd(),"100".bd()))
        val upResult=TomorrowPool.calculate(stock,listOf(Bar(day,"19".bd(),"10".bd())),index)
        val downResult=TomorrowPool.calculate(down,listOf(Bar(day,"5.3".bd(),"10".bd())),index)
        var wasWatched=false
        ui.runOnIdle {
            state.active=false
            // The calculation controls require a snapshot. Keep navigation independent of live HTTP and prior installs.
            val quote=Quote(stock,"19".bd(),"10".bd(),day.atTime(15,0),"19".bd(),"10".bd(),"11".bd(),"9".bd())
            val benchmark=quote.copy(stock=Stock("sz399107","指数",Board.SZ_MAIN),price="100".bd(),previousClose="100".bd())
            state.snapshots[stock.symbol]=MarketSnapshot(quote,benchmark,listOf(Bar(day,"19".bd(),"10".bd())),index)
            wasWatched=state.watches.any{it.symbol==stock.symbol}
            state.poolBatch=PoolBatch(PoolBasis(LocalDateTime.parse("2026-11-06T15:00:00"),mapOf("sz399107" to index,"sh000002" to index)),listOf(stock,down),mapOf(stock.symbol to PoolOutcome(upResult),down.symbol to PoolOutcome(downResult)))
        }
        ui.onNodeWithText("明日池").performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasTestTag("pool-${stock.symbol}"))
        ui.onNodeWithText("候选东方海洋").assertExists()
        ui.onNodeWithText("候选下行股").assertDoesNotExist()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasText("下行"))
        ui.onNodeWithText("下行").performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasTestTag("pool-${down.symbol}"))
        ui.onNodeWithText("候选下行股").assertExists()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasText("上行"))
        ui.onNodeWithText("上行").performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasTestTag("pool-${stock.symbol}"))
        if(!wasWatched)ui.onNode(hasContentDescription("加入自选") and hasAnyAncestor(hasTestTag("pool-${stock.symbol}"))).performScrollTo().performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasText("只看自选"))
        ui.onNodeWithText("只看自选").performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasTestTag("pool-${stock.symbol}"))
        ui.onNodeWithText("候选东方海洋").assertExists()
        ui.onNodeWithTag("pool-${stock.symbol}").performClick()
        ui.onNodeWithText("次日",substring=true).performScrollTo().assertIsSelected()
        ui.onNodeWithText("指数不变").assertIsSelected()
        ui.runOnIdle{if(!wasWatched)state.remove(stock.symbol)}
    }
    @Test fun sqliteUpdateCanPauseAndContinueWithoutResettingProgress()=checkPoolUpdate(today=false)
    @Test fun todayPoolRefreshesBeforeClose()=checkPoolUpdate(today=true)

    private fun checkPoolUpdate(today:Boolean) {
        val context=InstrumentationRegistry.getInstrumentation().targetContext
        val name="pool-resume-${System.nanoTime()}.db"
        val db=SQLitePoolHistory(context,name)
        val day=LocalDate.parse("2026-11-09")
        val stocks=(1..300).map{Stock("sh60"+it.toString().padStart(4,'0'),if(today&&it<=2)listOf("候选样本甲","候选样本乙")[it-1] else "测试股$it",Board.SH_MAIN,LocalDate.parse("2000-01-01"))}
        val indices=AfterCloseIndices.symbols.map{Stock(it,"指数",Watchlist.boardFor(it))}
        db.metadata("legacy-import","done")
        db.write((stocks+indices).map{s->HistoryWrite(HistorySeries(s,"tencent",listOf(Bar(day.minusDays(3),"4".bd(),
            if(today&&s in stocks.take(2))"2.1".bd() else "4".bd()))),true)})
        val close=if(today) {
            val previous=day.minusDays(3)
            val candidates=stocks.take(2).associate { stock->
                stock.symbol to TomorrowPool.calculate(stock,listOf(Bar(previous,"8.1".bd(),"4".bd())),
                    listOf(Bar(previous,"4".bd(),"4".bd())))
            }
            PoolBatch(PoolBasis(previous.atTime(15,1),emptyMap()),stocks,stocks.associate {
                it.symbol to PoolOutcome(candidates[it.symbol])
            }).also{db.begin(it);db.finish(it)}
        } else null
        val continueQuotes=CompletableDeferred<Unit>()
        val failureGate=CompletableDeferred<Unit>()
        val source=object:AfterCloseSource {
            override var requestCount=0
            var batches=0
            val historyGroups=mutableListOf<List<String>>()
            override fun prepareHistoryBatch(symbols:List<String>) { historyGroups+=symbols }
            override suspend fun indexQuotes():Map<String,Quote>{requestCount++;return indices.associate{s->s.symbol to Quote(s,"4".bd(),"4".bd(),day.atTime(if(today)14 else 15,1),"4".bd(),"4".bd(),null,null)}}
            override suspend fun universe():List<Stock>{
                check(!today){"intraday update must not load the market universe"}
                requestCount++
                return stocks
            }
            override suspend fun quotes(stocks:List<Stock>):Map<String,String> {
                if(today)check(stocks.map{it.symbol}==listOf("sh600001","sh600002"))
                requestCount++;batches++
                if(today&&batches>1) {
                    failureGate.await()
                    error("测试行情连接失败")
                }
                if(!today&&batches>1)continueQuotes.await()
                return stocks.associate{s->
                    val f=MutableList(60){"0"};f[1]=s.name;f[3]="4.1";f[4]="4";f[6]="100";f[30]=if(today)"20261109140100" else "20261109150100";f[33]="4.1";f[34]="4";f[47]="4.4";f[48]="3.6"
                    s.symbol to "v_${s.symbol}=\"${f.joinToString("~")}\";"
                }
            }
            override suspend fun repair(stock:Stock,quote:Quote,date:LocalDate,today:Boolean):HistorySeries=error("normal stocks must not repair")
            override suspend fun indexHistory(symbol:String,provider:String,date:LocalDate):HistorySeries=error("normal indices must not repair")
        }
        lateinit var state:AppState
        ui.runOnIdle {
            state=AppState(ui.activity.application,db,source){day.atTime(if(today)14 else 15,1)};state.active=false
            ui.activity.setContent {
                if(today)YidongApp(state)
                else PoolScreen(state){}
            }
        }
        ui.waitUntil(35_000){!state.poolLoading}
        try {
            if(today) {
                if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())
                    ui.onNodeWithText("开始使用").performClick()
                val initial=state.acrylic
                val initialLarge=state.large
                try {
                    ui.runOnIdle{state.saveAcrylic(AcrylicAppearance());state.setting("large","false")}
                    ui.onNodeWithText("今日池").performClick()
                    poolAction("更新盘中数据")
                    ui.waitUntil(35_000){state.todayPoolBatch?.complete==true||state.todayPoolError.isNotBlank()}
                    assertEquals("",state.todayPoolError)
                    assertTrue(source.historyGroups.isEmpty())
                    assertEquals(2,state.todayPoolBatch!!.processed)
                    assertEquals(2,state.todayPoolBatch!!.rows.size)
                    ui.onNodeWithText("当前已达").assertExists()
                    ui.onNodeWithText("可达未达").assertExists()
                    ui.onNodeWithText("当前命中").assertDoesNotExist()
                    assertEquals(close,db.complete())
                    assertNull(db.pending())

                    chooseAppearance("高饱和彩色")
                    screenshot(context,"acrylic-colorful.png")
                    chooseAppearance("深蓝青绿")
                    screenshot(context,"acrylic-ocean.png")

                    openAppearance()
                    ui.onNodeWithTag("acrylic-color-plane").performScrollTo().performTouchInput{
                        click(Offset(width*.62f,height*.24f))
                    }
                    screenshot(context,"acrylic-picker.png")
                    ui.onNodeWithText("渐变辅助色").performScrollTo().performClick()
                    ui.onNodeWithText("色值").performScrollTo().performTextReplacement("FFFFFF")
                    ui.onNodeWithTag("acrylic-transparency").performScrollTo()
                        .performSemanticsAction(SemanticsActions.SetProgress){it(62f)}
                    ui.onNodeWithText("保存").performClick()
                    ui.onNodeWithText("完成").performClick()
                    val custom=state.acrylic
                    assertNotEquals(AcrylicPreset.Ocean.defaults().primary,custom.palette.primary)
                    assertEquals(0xFFFFFF,custom.palette.secondary)
                    assertEquals(38,custom.palette.opacity)
                    assertEquals(custom,LocalStore(context).acrylic())
                    screenshot(context,"acrylic-custom.png")
                    ui.runOnIdle{state.setting("large","true")}
                    ui.onNodeWithTag("pool-list").performScrollToNode(hasTestTag("pool-sh600001"))
                    ui.onNode(hasText("4.20") and hasAnyAncestor(hasTestTag("pool-sh600001")),useUnmergedTree=true).performScrollTo().assertIsDisplayed()
                    screenshot(context,"acrylic-large.png")
                    ui.onNodeWithTag("pool-list").performScrollToIndex(0)
                    ui.runOnIdle{state.setting("large","false")}

                    chooseAppearance("原有外观")
                    assertEquals(AcrylicPreset.Original,state.acrylic.preset)
                    assertEquals(custom.palette,state.acrylic.copy(preset=AcrylicPreset.Ocean).palette)
                    chooseAppearance("深蓝青绿")
                    assertEquals(custom,state.acrylic)
                    openAppearance()
                    ui.onNodeWithText("恢复预设默认值").performScrollTo().performClick()
                    ui.onNodeWithText("保存").performClick()
                    ui.onNodeWithText("完成").performClick()
                    assertEquals(AcrylicPreset.Ocean.defaults(),state.acrylic.palette)

                    val shown=state.todayPoolBatch
                    poolAction("更新盘中数据")
                    ui.waitUntil(10_000){state.poolRunning}
                    ui.onNodeWithText("正在显示上次结果").assertExists()
                    assertSame(shown,state.todayPoolBatch)
                    screenshot(context,"acrylic-updating.png")
                    failureGate.complete(Unit)
                    ui.waitUntil(10_000){!state.poolRunning}
                    ui.onNodeWithText("行情更新失败，请稍后重试").assertExists()
                    ui.onNodeWithText("正在显示上次结果").assertExists()
                    assertSame(shown,state.todayPoolBatch)
                    screenshot(context,"acrylic-failed.png")

                    poolAction("下行")
                    ui.onNodeWithTag("pool-list").performScrollToNode(hasText("当前筛选下没有股票"))
                    ui.onNodeWithText("当前筛选下没有股票").assertExists()
                    poolAction("上行")
                    poolAction("所需幅度 ↑")
                    ui.onNodeWithText("所需幅度 ↓").assertExists()
                    ui.onNodeWithTag("pool-list").performScrollToNode(hasTestTag("pool-sh600001"))
                    val add=hasContentDescription("加入自选") and hasAnyAncestor(hasTestTag("pool-sh600001"))
                    if(ui.onAllNodes(add).fetchSemanticsNodes().isNotEmpty()) {
                        ui.onNode(add).performScrollTo().performClick()
                        assertTrue(state.watches.any{it.symbol=="sh600001"})
                        ui.runOnIdle{state.remove("sh600001")}
                    }
                    ui.onNodeWithTag("pool-sh600001").performClick()
                    ui.onNodeWithTag("stock-search-calculation").assertExists()
                    assertEquals("sh600001",state.selected)
                } finally {
                    ui.runOnIdle{state.saveAcrylic(initial);state.setting("large",initialLarge.toString())}
                }
                return
            }
            ui.runOnIdle{state.startPool()}
            ui.waitUntil(35_000){(state.poolProgress.batch?.processed?:0)>=100||state.poolError.isNotBlank()}
            assertEquals("",state.poolError)
            ui.onNodeWithTag("pool-list").performScrollToNode(hasText("暂停更新"))
            ui.onNodeWithText("暂停更新").performScrollTo().performClick()
            ui.waitUntil(35_000){!state.poolRunning}
            assertEquals(100,state.poolProgress.batch!!.processed)
            assertEquals(100,db.pending()!!.processed)
            assertEquals(100,db.quotes(day).size)
            ui.onNodeWithText("更新收盘数据").performScrollTo().performClick()
            continueQuotes.complete(Unit)
            ui.waitUntil(35_000){!state.poolRunning}
            assertEquals("",state.poolError);assertTrue(state.poolBatch!!.complete)
            assertEquals(300,state.poolBatch!!.processed);assertNull(db.pending())
            assertEquals(stocks.map {it.symbol},source.historyGroups.flatten())
        }finally {
            ui.runOnIdle{state.pausePool()}
            ui.waitUntil(35_000){!state.poolRunning}
            db.close();context.deleteDatabase(name)
        }
    }

    private fun poolAction(label:String) {
        ui.onNodeWithTag("pool-list").performScrollToNode(hasText(label))
        ui.onNodeWithText(label).performScrollTo().performClick()
    }

    private fun openAppearance() {
        ui.onNodeWithContentDescription("设置").performClick()
        ui.onNodeWithText("外观",substring=false).performClick()
        ui.onNodeWithText("亚克力外观 ·",substring=true).performScrollTo().performClick()
    }

    private fun chooseAppearance(label:String) {
        openAppearance()
        ui.onNodeWithText(label).performScrollTo().performClick()
        ui.onNodeWithText("保存").performClick()
        ui.onNodeWithText("完成").performClick()
    }

    private fun screenshot(context:android.content.Context,name:String) {
        File(context.getExternalFilesDir(null),name).outputStream().use {
            ui.waitForIdle()
            Thread.sleep(400) // Wait for the Android window transition, outside the Compose clock.
            InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot()
                .compress(Bitmap.CompressFormat.PNG,100,it)
        }
    }

    @Test fun poolFiltersStayIndependentAcrossNavigation() {
        ui.waitForIdle()
        if(ui.onAllNodesWithText("开始使用").fetchSemanticsNodes().isNotEmpty())
            ui.onNodeWithText("开始使用").performClick()
        ui.onNodeWithText("明日池").performClick()
        poolAction("下行")
        poolAction("只看自选")
        ui.onNodeWithText("今日池").performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasText("上行"))
        ui.onNodeWithText("上行").assertIsSelected()
        ui.onNodeWithText("只看自选").assertIsNotSelected()
        ui.onNodeWithText("明日池").performClick()
        ui.onNodeWithText("规则").performClick()
        ui.onNodeWithText("自选").performClick()
        ui.onNodeWithTag("pool-list").performScrollToNode(hasText("下行"))
        ui.onNodeWithText("下行").assertIsSelected()
        ui.onNodeWithText("只看自选").assertIsSelected()
    }
}
