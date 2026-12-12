package cn.yidongchi.app

import androidx.compose.runtime.*
import cn.yidongchi.core.*
import kotlinx.coroutines.*
import java.io.File
import java.time.LocalDateTime

/** One lifecycle owner, one active writer for both candidate pools. */
internal class PoolController(
    private val scope:CoroutineScope,
    private val poolDirectory:File,
    private val poolHistory:PoolHistoryStore,
    private val closeSource:AfterCloseSource,
    private val marketNow:()->LocalDateTime,
    private val resets:(String)->ResetDates
) {
    var todayPoolBatch by mutableStateOf<PoolBatch?>(null);private set
    var todayPoolProgress by mutableStateOf(CloseProgress(""));private set
    var todayPoolError by mutableStateOf("");private set
    var poolUpdatingToday by mutableStateOf(false);private set
    var poolProgress by mutableStateOf(CloseProgress(""));private set
    var poolBatch by mutableStateOf<PoolBatch?>(null)
    var poolRunning by mutableStateOf(false);private set
    var poolLoading by mutableStateOf(true);private set
    var poolError by mutableStateOf("");private set
    private var poolJob:Job?=null

    fun invalidate() {
        if(poolBatch!=null)poolError="重置日期已修改，请更新明日池"
        if(todayPoolBatch!=null)todayPoolError="重置日期已修改，请更新今日池"
    }

    init {
        scope.launch {
            try {
                poolProgress=CloseProgress("导入已有缓存")
                val loaded=withContext(Dispatchers.IO) {
                    LegacyPoolImport(poolDirectory,poolHistory).restore {cached->withContext(Dispatchers.Main){poolBatch=cached}}
                    poolHistory.complete() to poolHistory.pending()
                }
                poolBatch=loaded.first?:loaded.second
                poolProgress=CloseProgress(if(loaded.second!=null)"有未完成更新"else "",loaded.second)
            }catch(e:CancellationException){throw e}
            catch(e:Exception){poolError="暂时无法读取历史行情，更新时将重试"}
            finally{poolLoading=false}
        }
    }
    fun startPool(newBatch:Boolean=false,rebuild:Boolean=false,today:Boolean=false) {
        if(poolRunning||poolLoading)return
        poolUpdatingToday=today
        poolRunning=true
        if(today)todayPoolError="" else poolError=""
        fun reportError(message:String) {
            if(today)todayPoolError=message else poolError=message
        }
        poolJob=scope.launch {
            try {
                val priority=if(today)MarketPriority.REFRESH else MarketPriority.SCAN
                val result=withContext(Dispatchers.IO + priority) {
                    LegacyPoolImport(poolDirectory,poolHistory).run()
                    AfterCloseUpdater(closeSource,poolHistory,marketNow).update(resets,force=newBatch,rebuild=rebuild,today=today) {p->
                        withContext(Dispatchers.Main) {
                            if(today) {
                                todayPoolProgress=p

                            } else {
                                poolProgress=p
                                if(poolBatch?.complete!=true&&p.batch!=null)poolBatch=p.batch
                            }
                        }
                    }
                }
                if(today) {
                    // The displayed time and rows belong to one published snapshot.
                    if(result.failures.isEmpty()||todayPoolBatch==null)todayPoolBatch=result
                } else if(result.complete)poolBatch=result
                if(result.failures.isNotEmpty())reportError("${result.failures.size} 只更新失败，点击更新可重试")
            }catch(e:CancellationException){
                if(today)todayPoolProgress=todayPoolProgress.copy(stage="已停止")
                else poolProgress=poolProgress.copy(stage="已暂停，可继续更新")
                throw e
            }
            catch(e:Exception){reportError(if(e is EstimateInputError)e.message!! else when(e.message) {
                "行情源返回了非交易日数据", "尚未取得最近交易日行情",
                "行情源日期早于本地结果，请稍后重试", "指数行情日期不一致，请稍后更新" -> e.message!!
                "重置日期已修改，请继续更新", "收盘行情尚未就绪，请稍后更新" -> e.message!!
                else -> "行情更新失败，请稍后重试"
            })}
            finally{poolRunning=false}
        }
    }
    fun pausePool(){poolJob?.cancel()}
}
