package cn.yidongchi.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.KeyboardArrowRight
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import cn.yidongchi.app.*
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private enum class SettingsPage(val label:String) {
    Main("设置"),Appearance("外观"),Alerts("提醒"),Data("数据管理"),About("关于")
}

@OptIn(ExperimentalLayoutApi::class)
@Composable fun SettingsDialog(state:AppState,onDismiss:()->Unit) {
    val context=LocalContext.current
    var page by remember{mutableStateOf(SettingsPage.Main)}
    var acrylicEditor by remember{mutableStateOf(false)}
    var pending by remember{mutableStateOf<String?>(null)}
    val version=remember{context.packageManager.getPackageInfo(context.packageName,0).versionName.orEmpty()}
    val export=rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")){uri->
        if(uri!=null) {
            val saved=runCatching {
                requireNotNull(context.contentResolver.openOutputStream(uri)).bufferedWriter().use{it.write(state.store.backup())}
            }
            state.message=if(saved.isSuccess)"备份已导出" else "无法保存备份"
        }
    }
    val import=rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()){uri->
        if(uri!=null)runCatching {
            val text=requireNotNull(context.contentResolver.openInputStream(uri)).bufferedReader().use{it.readText()}
            BackupCodec.decode(text)
            pending=text
        }.onFailure{state.message="无法读取备份，请选择有效的异动尺备份"}
    }
    AlertDialog(
        onDismissRequest={if(page==SettingsPage.Main)onDismiss() else page=SettingsPage.Main},
        title={Text(page.label)},
        text={
            key(page) {
                Column(Modifier.verticalScroll(rememberScrollState()),verticalArrangement=Arrangement.spacedBy(10.dp)) {
                    when(page) {
                        SettingsPage.Main -> {
                            SettingsEntry("外观",state.acrylic.preset.label){page=SettingsPage.Appearance}
                            SettingsEntry("提醒","价格与行情提醒"){page=SettingsPage.Alerts}
                            SettingsEntry("数据管理","自选与设置备份"){page=SettingsPage.Data}
                            SettingsEntry("关于","版本 $version"){page=SettingsPage.About}
                        }
                        SettingsPage.Appearance -> {
                            SettingsHeading("主题")
                            FlowRow(horizontalArrangement=Arrangement.spacedBy(8.dp)) {
                                listOf("system" to "跟随系统","light" to "浅色","dark" to "深色").forEach{(key,label)->
                                    FilterChip(state.theme==key,{state.setting("theme",key)},label={Text(label)})
                                }
                            }
                            SettingsEntry("亚克力外观 · ${state.acrylic.preset.label}","预设与自定义配色"){acrylicEditor=true}
                            SettingsSwitch("放大价格数字",state.large){state.setting("large",it.toString())}
                        }
                        SettingsPage.Alerts -> {
                            SettingsHeading("前台提醒")
                            listOf("alert-price" to "接近异动临界价","alert-event" to "近期严重异动",
                                "alert-data" to "行情过期或缺失").forEach{(key,label)->
                                var enabled by remember{mutableStateOf(state.store.value(key,"true")=="true")}
                                SettingsSwitch(label,enabled){enabled=it;state.setting(key,it.toString())}
                            }
                            OutlinedTextField(state.threshold,{value->
                                if(value.isBlank()||value.toBigDecimalOrNull()?.let{it.signum()>=0&&it<="100".toBigDecimal()}==true)
                                    state.setting("threshold",value)
                            },label={Text("临界价距离（%）")},singleLine=true,modifier=Modifier.fillMaxWidth())
                        }
                        SettingsPage.Data -> {
                            SettingsHeading("备份与恢复")
                            SettingsEntry("导出备份","自选与设置"){export.launch("异动尺自选备份.json")}
                            SettingsEntry("导入并合并备份"){import.launch(arrayOf("application/json","text/plain"))}
                            SettingsEntry("撤销上次导入"){state.undoImport()}
                            HorizontalDivider()
                            SettingsHeading("搜索记录")
                            SettingsEntry("清除最近搜索"){state.clearHistory();state.message="最近搜索已清除"}
                        }
                        SettingsPage.About -> AboutContent(version)
                    }
                }
            }
        },
        confirmButton={TextButton(onClick=onDismiss){Text("完成")}},
        dismissButton=if(page!=SettingsPage.Main){{TextButton(onClick={page=SettingsPage.Main}){Text("返回")}}}else null
    )
    if(acrylicEditor)AcrylicDialog(state.acrylic,{state.saveAcrylic(it);acrylicEditor=false},{acrylicEditor=false})
    pending?.let {text->
        val count=BackupCodec.decode(text).items.size
        AlertDialog(
            onDismissRequest={pending=null},
            title={Text("合并备份")},
            text={Text("导入 $count 只自选并应用备份设置。")},
            confirmButton={TextButton(onClick={state.import(text);pending=null}){Text("合并")}},
            dismissButton={TextButton(onClick={pending=null}){Text("取消")}}
        )
    }
}

@Composable private fun SettingsHeading(label:String) {
    Text(label,style=MaterialTheme.typography.labelLarge,color=MaterialTheme.colorScheme.primary)
}

@Composable private fun SettingsEntry(title:String,subtitle:String?=null,onClick:()->Unit) {
    Row(
        Modifier.fillMaxWidth().clickable(role=Role.Button,onClick=onClick).padding(vertical=8.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),
        verticalAlignment=Alignment.CenterVertically
    ) {
        Column(Modifier.weight(1f)) {
            Text(title,style=MaterialTheme.typography.bodyLarge,fontWeight=FontWeight.Medium)
            if(subtitle!=null)Text(subtitle,style=MaterialTheme.typography.bodySmall,color=MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Icon(Icons.AutoMirrored.Outlined.KeyboardArrowRight,null)
    }
}

@Composable private fun SettingsSwitch(label:String,enabled:Boolean,onChange:(Boolean)->Unit) {
    Row(Modifier.fillMaxWidth().toggleable(enabled,role=Role.Switch,onValueChange=onChange).padding(vertical=6.dp),
        horizontalArrangement=Arrangement.spacedBy(12.dp),verticalAlignment=Alignment.CenterVertically) {
        Text(label,Modifier.weight(1f),style=MaterialTheme.typography.bodyLarge)
        Switch(enabled,onCheckedChange=null)
    }
}

@Composable private fun AboutContent(version:String) {
    val context=LocalContext.current
    val scope=rememberCoroutineScope()
    var checking by remember{mutableStateOf(false)}
    var status by remember{mutableStateOf("")}
    var release by remember{mutableStateOf<AppRelease?>(null)}
    Text("异动尺",style=MaterialTheme.typography.headlineSmall,fontWeight=FontWeight.Bold)
    Text("版本 $version",color=MaterialTheme.colorScheme.onSurfaceVariant)
    SettingsEntry("GitHub","leekooyo/YidongChi"){openLink(context,PROJECT_URL)}
    TextButton(onClick={
        checking=true
        status=""
        release=null
        scope.launch {
            try {
                release=AppUpdates.check(version)
                status=release?.let{"发现新版本 ${it.version}"} ?: "当前已是最新版本"
            } catch(e:CancellationException) {
                throw e
            } catch(e:Exception) {
                status="暂时无法检查更新，请稍后重试"
            } finally {
                checking=false
            }
        }
    },enabled=!checking){Text(if(checking)"正在检查" else "检查更新")}
    if(status.isNotBlank())Text(status,color=MaterialTheme.colorScheme.onSurfaceVariant)
    release?.let{SettingsEntry("查看新版本"){openLink(context,it.url)}}
    SettingsEntry("查看发布记录"){openLink(context,"$PROJECT_URL/releases")}
}
