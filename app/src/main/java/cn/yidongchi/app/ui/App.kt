package cn.yidongchi.app.ui

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material3.*
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.*
import androidx.compose.ui.focus.onFocusChanged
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
import java.time.format.DateTimeFormatter

val Up:Color
    @Composable get()=if(LocalAcrylic.current!=null || MaterialTheme.colorScheme.surface.luminance()<.2f) GlassUp else Color(0xFFA2342B)
val Down:Color
    @Composable get()=if(LocalAcrylic.current!=null || MaterialTheme.colorScheme.surface.luminance()<.2f) GlassDown else Color(0xFF086650)
val Amber:Color
    @Composable get()=if(LocalAcrylic.current!=null || MaterialTheme.colorScheme.surface.luminance()<.2f) GlassWarning else Color(0xFF79530B)
val Accent:Color
    @Composable get()=if(LocalAcrylic.current!=null) MaterialTheme.colorScheme.primary else Color(0xFF226E65)
@Composable fun trendColor(sign:Int)=when {sign>0->Up;sign<0->Down;else->MaterialTheme.colorScheme.onSurface}
fun BigDecimal.money()=setScale(if(scale()>2)3 else 2,RoundingMode.HALF_UP).toPlainString()
fun BigDecimal.pct()=movePointRight(2).setScale(2,RoundingMode.HALF_UP).toPlainString()+"%"
fun openLink(context:Context,url:String){context.startActivity(Intent(Intent.ACTION_VIEW,Uri.parse(url)))}
fun copyText(context:Context,text:String){(context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager).setPrimaryClip(ClipData.newPlainText("异动尺",text))}

@OptIn(ExperimentalMaterial3Api::class)
@Composable fun YidongApp(state:AppState) {
    val dark=when(state.theme){"dark"->true;"light"->false;else->isSystemInDarkTheme()}
    val colors=if(dark)darkColorScheme(primary=Color(0xFFB8D989),primaryContainer=Color(0xFF294E48),secondary=Color(0xFF87BCB3),secondaryContainer=Color(0xFF29413D),background=Color(0xFF0D171E),surface=Color(0xFF1D2D38),outline=Color(0xFF819BAA),outlineVariant=Color(0xFF526D7D))
        else lightColorScheme(primary=Color(0xFF226E65),primaryContainer=Color(0xFFD9EEE6),secondary=Color(0xFF557B71),secondaryContainer=Color(0xFFD5EAE3),background=Color(0xFFF3F6F7),surface=Color.White,outline=Color(0xFF738995),outlineVariant=Color(0xFFABBDC7))
    MaterialTheme(colorScheme=colors) {
        AcrylicTheme(state.acrylic) {
        val acrylic=LocalAcrylic.current
        val backdrop=if(acrylic==null)Modifier else Modifier.acrylicBackdrop(acrylic)
        Box(Modifier.fillMaxSize().then(backdrop)) {
        val pages=rememberSaveableStateHolder()
        var page by rememberSaveable {mutableIntStateOf(0)}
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
                    val background=if(LocalAcrylic.current!=null)
                        Modifier.background(MaterialTheme.colorScheme.surface) else Modifier
                    Column(background.statusBarsPadding().padding(horizontal=20.dp,vertical=2.dp)) {
                        Row(verticalAlignment=Alignment.CenterVertically) {
                            Text("异动尺",Modifier.weight(1f),fontSize=22.sp,fontWeight=FontWeight.Bold)
                            IconButton(onClick={state.refreshNow()}){Icon(Icons.Outlined.Refresh,"刷新行情")}
                            IconButton(onClick={settings=true}){Icon(Icons.Outlined.Settings,"设置")}
                        }
                    }
            },
            snackbarHost={SnackbarHost(snackbar)},
            bottomBar={
                    NavigationBar(containerColor=MaterialTheme.colorScheme.surface) {
                        val labels=listOf("自选","计算","推演","预警","规则")
                        val icons=listOf(Icons.Outlined.StarOutline,Icons.Outlined.Calculate,
                            Icons.Outlined.Timeline,Icons.Outlined.NotificationsNone,Icons.Outlined.MenuBook)
                        labels.forEachIndexed {i,label->
                            NavigationBarItem(selected=page==i,onClick={page=i},
                                icon={Icon(icons[i],label)},label={Text(label)})
                        }
                    }
            }
        ) {padding->
            PullToRefreshBox(isRefreshing=state.busy,onRefresh={state.refreshNow()},modifier=Modifier.fillMaxSize().padding(padding)) { pages.SaveableStateProvider(page) { when(page){
                0->WatchHome(state,onOpen={state.select(it);page=1},onPoolOpen={symbol,today->state.openPoolStock(symbol,today);page=1})
                1->CalculationScreen(state)
                2->ForecastScreen(state)
                3->EventsScreen(state)
                4->RulesScreen()
            }}}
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
@Composable fun SearchBox(state:AppState,onOpen:(String)->Unit,workspace:StockWorkspace=state.workspaces.calculation) {
    var focused by remember { mutableStateOf(false) }
    Column {OutlinedTextField(workspace.searchText,{state.search(it,workspace)},Modifier.fillMaxWidth().onFocusChanged { focused=it.isFocused }.testTag("stock-search-${workspace.key}"),label={Text(when(workspace.key){"forecast"->"推演股票代码 / 名称";"warnings"->"预警股票代码 / 名称";else->"股票代码 / 名称 / 粘贴内容"})},leadingIcon={Icon(Icons.Outlined.Search,null)},singleLine=true,shape=RoundedCornerShape(16.dp))
        workspace.suggestions.forEach {s->Row(Modifier.fillMaxWidth().clickable {state.search("",workspace);onOpen(s.symbol)}.padding(12.dp),verticalAlignment=Alignment.CenterVertically){Text(s.name,Modifier.weight(1f));Text(s.code);IconButton(onClick={state.add(s)}){Icon(Icons.Outlined.Add,"加入自选")}}}
        if(focused&&workspace.searchText.isBlank()&&workspace.history.isNotEmpty()) Row(Modifier.horizontalScroll(rememberScrollState()),horizontalArrangement=Arrangement.spacedBy(6.dp)){workspace.history.forEach {s->SuggestionChip(onClick={onOpen(s)},label={Text(s.drop(2))})}}
    }
}
@Composable fun SnapshotHeader(state:AppState,s:MarketSnapshot) {
    Panel {Row(verticalAlignment=Alignment.CenterVertically){Column(Modifier.weight(1f)){Text(s.quote.stock.name,fontSize=21.sp,fontWeight=FontWeight.Bold);Note("${s.quote.stock.code} · ${s.quote.stock.board.label}")};IconButton(onClick={if(state.watches.any {it.symbol==s.quote.stock.symbol})state.remove(s.quote.stock.symbol) else state.add(s.quote.stock)}){Icon(if(state.watches.any {it.symbol==s.quote.stock.symbol})Icons.Outlined.Star else Icons.Outlined.StarOutline,"切换自选")}}
        val change=s.quote.price.ratio(s.quote.previousClose).subtract(BigDecimal.ONE)
        val trend=trendColor(change.signum())
        Row(verticalAlignment=Alignment.Bottom,horizontalArrangement=Arrangement.spacedBy(12.dp)){Text(s.quote.price.money(),fontSize=if(state.large)44.sp else 36.sp,fontWeight=FontWeight.Bold,color=trend);Text("${ForecastInputs.arrow(s.quote.price,s.quote.previousClose)} ${change.pct()}",color=trend,modifier=Modifier.padding(bottom=6.dp))}
        val now by produceState(state.marketNow(),state.active) {
            while(state.active){value=state.marketNow();delay(15_000)}
        }
        val quality=QuoteQuality.state(s,now,state.errors.containsKey(s.quote.stock.symbol))
        val fmt=DateTimeFormatter.ofPattern("MM-dd HH:mm:ss")
        Note("个股 ${s.quote.time.format(fmt)}  ·  指数 ${s.indexQuote.time.format(fmt)}")
        Pill("${quality.label} · 条件估算，非正式认定",Amber)
        if(s.quote.stock.board==Board.STAR)Note("科创板累计偏离与停牌窗口尚待逐例核对，请以交易所公告为准。",Amber)
        state.errors[s.quote.stock.symbol]?.let {Note(it,Amber)}
    }
}
