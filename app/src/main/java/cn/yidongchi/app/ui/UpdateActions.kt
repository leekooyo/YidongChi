package cn.yidongchi.app.ui

import android.content.ActivityNotFoundException
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import cn.yidongchi.app.*
import kotlinx.coroutines.*

@Composable
internal fun UpdateActions(release:AppRelease) {
    val context=LocalContext.current
    val installer=remember(context){ApkInstaller(context.applicationContext)}
    val scope=rememberCoroutineScope()
    DisposableEffect(installer){onDispose {installer.cancelTransfer()}}
    var task by remember {mutableStateOf<Job?>(null)}
    var busy by remember {mutableStateOf(false)}
    var ready by remember {mutableStateOf(false)}
    var cancelling by remember {mutableStateOf(false)}
    var wantPermission by remember {mutableStateOf(false)}
    var received by remember {mutableLongStateOf(0)}
    var message by remember {mutableStateOf("")}
    val permission=rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()){
        wantPermission=!installer.allowed()
        message=if(wantPermission)"尚未获准安装。可以稍后重试或手动下载。" else "已获准。点击安装更新，由系统确认。"
    }
    val size=release.asset?.size
    fun nice(n:Long)="%.1f MiB".format(java.util.Locale.ROOT,n/1048576.0)
    fun start(work:suspend ()->Unit) {
        if(busy)return
        busy=true;cancelling=false
        task=scope.launch {
            try {work()} catch(e:CancellationException){if(cancelling)message="已取消下载";throw e}
            catch(e:UpdateProblem){message=e.message.orEmpty()}
            catch(e:ActivityNotFoundException){message="这台设备没有可用的系统安装器或设置页面，请手动下载"}
            catch(e:Exception){message="未能完成更新。请检查网络、可用空间或系统安装设置，再重试。"}
            finally {if(cancelling)message="已取消下载";busy=false;cancelling=false}
        }
    }
    Column(verticalArrangement=Arrangement.spacedBy(6.dp)) {
        if(size!=null) {
            if(busy && !ready) {
                val completed=received.coerceIn(0L,size)
                LinearProgressIndicator(progress={completed.toFloat()/size},modifier=Modifier.fillMaxWidth())
                Text(if(completed==size)"正在校验安装包…" else "下载中：${nice(completed)} / ${nice(size)}")
                TextButton(enabled=!cancelling,onClick={cancelling=true;task?.cancel();installer.cancelTransfer()}){Text(if(cancelling)"正在取消…" else "取消下载")}
            } else if(!ready) {
                Button(onClick={
                    received=0;message=""
                    start {
                        // Only publishes counts while this screen and job are active.
                        val job=currentCoroutineContext().job
                        installer.prepare(release){n->if(job.isActive)scope.launch(Dispatchers.Main.immediate){if(job.isActive)received=n}}
                        ready=true
                        message="已校验安装包和签名。安装仍需系统确认。"
                    }
                },enabled=!busy){Text("下载更新（${nice(size)}）")}
            } else {
                Button(onClick={
                    message=""
                    if(!installer.allowed()){
                        wantPermission=true;message="Android 需要你允许异动尺安装此来源的更新。应用不能替你开启。"
                    } else start {
                        wantPermission=false
                        try {context.startActivity(installer.handoff(release))}
                        catch(e:UpdateProblem){ready=false;throw e}
                        message="已交给系统安装器，请在系统提示中确认。"
                    }
                },enabled=!busy){Text(if(busy)"正在核验…" else "安装更新")}
                if(wantPermission)OutlinedButton(onClick={
                    try{permission.launch(installer.permissionIntent())}
                    catch(e:Exception){message="无法打开此来源的系统设置，可手动下载"}
                }){Text("前往系统授权")}
            }
        } else Text("这个发布没有可核验的 APK 附件，请从发布页手动下载。")
        if(message.isNotBlank())Text(message,color=MaterialTheme.colorScheme.onSurfaceVariant)
        TextButton(onClick={
            try{openLink(context,release.url)}catch(e:Exception){message="没有可打开发布页的浏览器"}
        }){Text("前往 GitHub 手动下载")}
    }
}
