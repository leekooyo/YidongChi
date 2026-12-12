package cn.yidongchi.app

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlin.coroutines.CoroutineContext

internal enum class MarketPriority : CoroutineContext.Element {
    INTERACTIVE, REFRESH, SCAN;
    companion object Key : CoroutineContext.Key<MarketPriority>
    override val key get() = Key
}

// Each waiter owns a slot from handoff until finally, even if cancelled before it resumes.
internal class RequestScheduler(private val limit:Int) {
    init { require(limit > 0) }
    private class Waiter(val priority:MarketPriority) {
        val ready=CompletableDeferred<Unit>()
    }
    private val queue=mutableListOf<Waiter>()
    private var running=0
    private var overtakes=0

    suspend fun <T> run(block:suspend ()->T):T {
        val context=currentCoroutineContext()
        context.ensureActive()
        val waiter=Waiter(context[MarketPriority]?:MarketPriority.REFRESH)
        val wait=synchronized(queue) {
            if(running<limit) { running++; false }
            else { queue.add(waiter); true }
        }
        try {
            if(wait)waiter.ready.await()
            context.ensureActive()
            return block()
        } finally {
            // Wake outside the monitor so an unconfined caller cannot execute under the lock.
            val next=synchronized(queue) {
                when {
                    wait && queue.remove(waiter) -> null
                    queue.isEmpty() -> { running--; overtakes=0; null }
                    else -> {
                        val first=if(overtakes>=5)queue.first() else queue.minBy { it.priority.ordinal }
                        overtakes=if(first===queue.first())0 else overtakes+1
                        queue.remove(first)
                        first
                    }
                }
            }
            next?.ready?.complete(Unit)
        }
    }
}

internal val MarketRequests=RequestScheduler(4)

/** Called on the owning scope's dispatcher. Only workers, not the full watchlist, are scheduled. */
internal suspend fun refreshSymbols(
    symbols:List<String>, visible:Set<String>, load:suspend (String)->Unit
)=kotlinx.coroutines.coroutineScope {
    val items=symbols.distinct().sortedBy { it !in visible }
    val index=java.util.concurrent.atomic.AtomicInteger()
    repeat(minOf(3,items.size)) {
        launch {
            while(true) {
                currentCoroutineContext().ensureActive()
                val symbol=items.getOrNull(index.getAndIncrement())?:break
                val priority=if(symbol in visible)MarketPriority.INTERACTIVE else MarketPriority.REFRESH
                kotlinx.coroutines.withContext(priority) { load(symbol) }
            }
        }
    }
}
