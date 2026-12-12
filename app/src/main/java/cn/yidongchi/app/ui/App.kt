package cn.yidongchi.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.automirrored.outlined.MenuBook
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.draw.clip
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Modifier
import androidx.compose.ui.Alignment
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.view.WindowCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import cn.yidongchi.app.*
import cn.yidongchi.core.*
import kotlinx.coroutines.delay
import java.math.BigDecimal
import java.math.RoundingMode
import java.time.LocalDateTime
import java.time.ZoneId

val Up:Color
    @Composable get()=if(LocalAcrylic.current!=null || MaterialTheme.colorScheme.surface.luminance()<.2f) GlassUp else Color(0xFFA2342B)
val Down:Color
    @Composable get()=if(LocalAcrylic.current!=null || MaterialTheme.colorScheme.surface.luminance()<.2f) GlassDown else Color(0xFF086650)
val Amber:Color
    @Composable get()=if(LocalAcrylic.current!=null || MaterialTheme.colorScheme.surface.luminance()<.2f) GlassWarning else Color(0xFF79530B)
val Accent:Color
    @Composable get()=MaterialTheme.colorScheme.primary
@Composable fun trendColor(sign:Int)=when {sign>0->Up;sign<0->Down;else->MaterialTheme.colorScheme.onSurface}
fun BigDecimal.money()=setScale(if(scale()>2)3 else 2,RoundingMode.HALF_UP).toPlainString()
fun BigDecimal.pct()=movePointRight(2).setScale(2,RoundingMode.HALF_UP).toPlainString()+"%"
fun openLink(context:Context,url:String){context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
fun copyText(context:Context,text:String){(context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("异动尺",text))}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun YidongApp(state:AppState) {
    val dark=when(state.theme){"dark"->true;"light"->false;else->isSystemInDarkTheme()}
    val colors=if(dark)darkColorScheme(
        primary=Color(0xFF83DFCA),onPrimary=Color(0xFF07372E),secondaryContainer=Color(0xFF24453F),
        background=Color(0xFF0C151A),surface=Color(0xFF172329),onSurface=Color(0xFFF1F6F7),
        onSurfaceVariant=Color(0xFFB1C3CA),outlineVariant=Color(0xFF3D5058))
    else lightColorScheme(
        primary=Color(0xFF006B5F),onPrimary=Color.White,secondaryContainer=Color(0xFFD7EFEA),
        background=Color(0xFFF2F5F7),surface=Color.White,onSurface=Color(0xFF142831),
        onSurfaceVariant=Color(0xFF506671),outline=Color(0xFF7E949E),outlineVariant=Color(0xFFCAD7DD),
        surfaceContainerHigh=Color.White)
    MaterialTheme(colorScheme=colors) {
        AcrylicTheme(state.acrylic) {
        val acrylic=LocalAcrylic.current
        val backdrop=if(acrylic==null)Modifier else Modifier.acrylicBackdrop(acrylic)
        Box(Modifier.fillMaxSize().then(backdrop)) {
        val pages=rememberSaveableStateHolder()
        var page by rememberSaveable {mutableIntStateOf(0)}
        var watchTab by rememberSaveable { mutableIntStateOf(0) }
        val poolPage=page==0 && watchTab!=0
        val refresh:()->Unit={
            if(page==4)Unit else if(poolPage)state.startPool(today=watchTab==1)
            else state.refreshNow()
        }
        var settings by remember {mutableStateOf(false)}
        var intro by remember {mutableStateOf(state.store.value("intro")!="done")}
        val snackbar=remember {SnackbarHostState()}
        val owner=LocalLifecycleOwner.current
        DisposableEffect(owner){val observer=LifecycleEventObserver {_,e->if(e==Lifecycle.Event.ON_START)state.active=true else if(e==Lifecycle.Event.ON_STOP){state.active=false;state.pausePool()}};owner.lifecycle.addObserver(observer);onDispose{owner.lifecycle.removeObserver(observer)}}
        LaunchedEffect(state.active){while(state.active){val now=LocalDateTime.now(ZoneId.of("Asia/Shanghai"));if(TradingCalendar.isTradingDay(now.toLocalDate())&&now.hour in 9..15)state.refresh();delay(15_000)}}
        LaunchedEffect(state.message){if(state.message.isNotBlank()){snackbar.showSnackbar(state.message);state.message=""}}
        val window=(LocalContext.current as? Activity)?.window
        SideEffect {
            window?.let {
                WindowCompat.getInsetsController(it,it.decorView).isAppearanceLightStatusBars=
                    !dark&&acrylic==null
            }
        }
        Scaffold(
            containerColor=if(acrylic==null)MaterialTheme.colorScheme.background else Color.Transparent,
            topBar={
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).statusBarsPadding()
                    .padding(start=Gutter,end=6.dp).heightIn(min=56.dp),verticalAlignment=Alignment.CenterVertically) {
                    Image(painterResource(cn.yidongchi.app.R.drawable.ic_launcher),null,Modifier.size(30.dp).clip(RoundedCornerShape(9.dp)))
                    Spacer(Modifier.width(10.dp))
                    Text(listOf("异动尺","异动计算","十日推演","异动与预警","交易规则")[page],
                        Modifier.weight(1f),fontSize=21.sp,fontWeight=FontWeight.Bold)
                    if(page!=4)IconButton(onClick=refresh,enabled=if(poolPage)!state.poolRunning&&!state.poolLoading else !state.busy) {
                        Icon(Icons.Outlined.Refresh,"刷新行情")
                    }
                    IconButton(onClick={settings=true}){Icon(Icons.Outlined.Settings,"设置")}
                }
            },
            snackbarHost={SnackbarHost(snackbar)},
            bottomBar={
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.surface).navigationBarsPadding()) {
                    val icons=listOf(Icons.Outlined.StarOutline,Icons.Outlined.Calculate,Icons.Outlined.Timeline,
                        Icons.Outlined.NotificationsNone,Icons.AutoMirrored.Outlined.MenuBook)
                    listOf("自选","计算","推演","预警","规则").forEachIndexed { i,label ->
                        val active=page==i
                        val tint=if(active)MaterialTheme.colorScheme.primary else muted
                        Column(Modifier.weight(1f).selectable(active,role=androidx.compose.ui.semantics.Role.Tab){page=i}.padding(bottom=7.dp),
                            horizontalAlignment=Alignment.CenterHorizontally) {
                            Box(Modifier.width(32.dp).height(3.dp).background(if(active)tint else Color.Transparent,RoundedCornerShape(2.dp)))
                            Spacer(Modifier.height(7.dp))
                            BadgedBox(badge={if(i==3&&state.alerts.any{!it.read})Badge()}) {
                                Icon(icons[i],null,tint=tint,modifier=Modifier.size(23.dp))
                            }
                            Text(label,color=tint,fontSize=13.sp,lineHeight=19.sp,fontWeight=if(active)FontWeight.Bold else FontWeight.Normal)
                        }
                    }
                }
            }
        ) {padding->
            Box(Modifier.fillMaxSize().padding(padding),contentAlignment=Alignment.TopCenter) {
                PullToRefreshBox(isRefreshing=!poolPage && state.busy && page!=4,onRefresh=refresh,
                    modifier=Modifier.widthIn(max=900.dp).fillMaxSize()) {
                    pages.SaveableStateProvider(page) {
                        when(page) {
                            0->WatchHome(state,watchTab,{watchTab=it},onOpen={state.select(it);page=1},
                                onPoolOpen={symbol,today->state.openPoolStock(symbol,today);page=1})
                            1->CalculationScreen(state)
                            2->ForecastScreen(state)
                            3->EventsScreen(state)
                            4->RulesScreen()
                        }
                    }
                }
            }
        }
        if(settings)SettingsDialog(state){settings=false}
        if(intro)AlertDialog(onDismissRequest={intro=false;state.store.put("intro","done")},title={Text("欢迎使用异动尺")},text={Text("搜索股票，点星号加入自选。点击临界价可查看计算依据。")},confirmButton={TextButton(onClick={intro=false;state.store.put("intro","done")}){Text("开始使用")}},dismissButton={TextButton(onClick={intro=false;state.store.put("intro","done")}){Text("跳过")}})
        }
        }
    }
}

@Composable fun Section(title:String,subtitle:String?=null,content:@Composable ColumnScope.()->Unit) {
    Column(Modifier.fillMaxWidth().padding(vertical=6.dp)) {Text(title,fontSize=19.sp,fontWeight=FontWeight.SemiBold);if(subtitle!=null)Text(subtitle,fontSize=14.sp,color=MaterialTheme.colorScheme.onSurfaceVariant);Spacer(Modifier.height(10.dp));content()}
}
@Composable fun Panel(modifier:Modifier=Modifier,content:@Composable ColumnScope.()->Unit) {
    AcrylicPanel(modifier,content=content)
}
@Composable fun Note(text:String,color:Color=MaterialTheme.colorScheme.onSurfaceVariant) {Text(text,fontSize=14.sp,color=color,lineHeight=21.sp)}
@Composable fun Pill(text:String,color:Color=MaterialTheme.colorScheme.primary) {Surface(shape=RoundedCornerShape(8.dp),color=color.copy(alpha=.12f)){Text(text,Modifier.padding(horizontal=8.dp,vertical=4.dp),fontSize=13.sp,color=color)}}
@Composable internal fun SearchField(value:String,change:(String)->Unit,hint:String,modifier:Modifier=Modifier) {
    val colors=MaterialTheme.colorScheme
    TextField(value,change,modifier.fillMaxWidth(),placeholder={Text(hint,color=muted,fontSize=15.sp)},
        leadingIcon={Icon(Icons.Outlined.Search,null,tint=muted)},
        trailingIcon={if(value.isNotEmpty())IconButton(onClick={change("")}){Icon(Icons.Outlined.Close,"清空搜索")}},
        singleLine=true,shape=RoundedCornerShape(14.dp),
        colors=TextFieldDefaults.colors(focusedContainerColor=colors.surface,unfocusedContainerColor=colors.surface,
            focusedIndicatorColor=Color.Transparent,unfocusedIndicatorColor=Color.Transparent))
}

@Composable fun SearchBox(state:AppState,onOpen:(String)->Unit,workspace:StockWorkspace=state.workspaces.calculation) {
    var focused by remember {mutableStateOf(false)}
    val focus=LocalFocusManager.current
    fun choose(symbol:String) {
        focus.clearFocus()
        state.search("",workspace)
        onOpen(symbol)
    }
    Column(Modifier.fillMaxWidth()) {
        SearchField(workspace.searchText,{state.search(it,workspace)},"搜索股票名称或代码",
            Modifier.onFocusChanged{focused=it.isFocused}.testTag("stock-search-${workspace.key}"))
        workspace.suggestions.forEach {stock->
            Row(Modifier.fillMaxWidth().clickable{choose(stock.symbol)}.padding(start=16.dp),verticalAlignment=Alignment.CenterVertically) {
                Text(stock.name,Modifier.weight(1f),fontWeight=FontWeight.SemiBold)
                if(stock.name!=stock.code)Text(stock.code,color=muted)
                IconButton(onClick={state.add(stock)}){Icon(Icons.Outlined.Add,"加入自选")}
            }
        }
        if(focused&&workspace.searchText.isBlank()&&workspace.history.isNotEmpty())
            Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)) {
                workspace.history.forEach {symbol->SuggestionChip(onClick={choose(symbol)},label={Text(symbol.drop(2))})}
            }
    }
}

@Composable fun SnapshotHeader(state:AppState,s:MarketSnapshot,replay:Boolean=false) {
    val q=s.quote
    val watched=state.watches.any{it.symbol==q.stock.symbol}
    val quality=QuoteQuality.state(s,marketClock(state),state.errors.containsKey(q.stock.symbol))
    val trend=trendColor(q.price.compareTo(q.previousClose))
    AcrylicPanel(prominent=true) {
        Row(Modifier.fillMaxWidth(),verticalAlignment=Alignment.CenterVertically,horizontalArrangement=Arrangement.spacedBy(6.dp)) {
            Column(Modifier.weight(1.3f)) {
                Text(q.stock.name,fontSize=19.sp,lineHeight=24.sp,fontWeight=FontWeight.Bold)
                Text("${q.stock.code} · ${q.stock.board.label}",fontSize=13.sp,lineHeight=19.sp,color=muted)
            }
            Column(Modifier.weight(1f),horizontalAlignment=Alignment.End) {
                NumberText(q.price.money(),if(state.large)30 else 24,trend)
                NumberText(ThresholdCopy.fromQuote(q.price,q.previousClose),14,trend)
            }
            IconButton(onClick={if(watched)state.remove(q.stock.symbol) else state.add(q.stock)}) {
                Icon(if(watched)Icons.Outlined.Star else Icons.Outlined.StarOutline,"切换自选",tint=if(watched)Amber else muted)
            }
        }
        RuleLine()
        Text(quoteTimes(q.time,s.indexQuote.time),color=muted,fontSize=13.sp,lineHeight=18.sp)
        if(!replay && quality==QuoteState.CLOSED && s.notes.startsWith("收盘报价已刷新"))Note("收盘报价已刷新 · 日线来自缓存")
        if(replay)Pill("历史回放",Amber)
        else if(quality!=QuoteState.LIVE && quality!=QuoteState.CLOSED)Note(quality.label,Amber)
        if(q.stock.board==Board.STAR)Note("科创板累计偏离及停牌窗口待核实",Amber)
        if(!replay)state.errors[q.stock.symbol]?.let {Note(it,Amber)}
    }
}
