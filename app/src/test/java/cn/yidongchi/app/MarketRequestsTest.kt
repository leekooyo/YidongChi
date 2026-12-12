package cn.yidongchi.app

import kotlinx.coroutines.*
import org.junit.Assert.*
import org.junit.Test

class MarketRequestsTest {
    @Test fun priorityFifoAndBoundedOvertaking()=runBlocking {
        val gate=RequestScheduler(1)
        val order=mutableListOf<Int>()
        val tasks=mutableListOf<Job>()
        gate.run {
            fun enqueue(value:Int,p:MarketPriority) {
                tasks+=launch(p,start=CoroutineStart.UNDISPATCHED) { gate.run { order.add(value) } }
            }
            enqueue(0,MarketPriority.SCAN)
            enqueue(1,MarketPriority.REFRESH)
            for(i in 2..8)enqueue(i,MarketPriority.INTERACTIVE)
        }
        tasks.joinAll()
        assertEquals(listOf(2,3,4,5,6,0,7,8,1),order)
    }

    @Test fun cancellationAfterHandoffAndFailureDoNotLeakSlots()=runBlocking {
        val gate=RequestScheduler(1)
        lateinit var task:Job
        gate.run {
            task=launch(start=CoroutineStart.UNDISPATCHED) { gate.run { fail("cancelled request ran") } }
        }
        task.cancelAndJoin()
        withTimeout(2000) {
            assertTrue(runCatching { gate.run<Unit> { error("offline") } }.isFailure)
            assertEquals(5,gate.run { 5 })
        }
    }

    @Test fun visibleSymbolsLeadAndWorkersAreBounded()=runBlocking {
        var active=0
        var peak=0
        val seen=mutableListOf<String>()
        refreshSymbols((1..200).map { it.toString() }+"99",setOf("99","101")) {
            seen+=it
            active++
            peak=maxOf(peak,active)
            yield()
            active--
        }
        assertEquals(listOf("99","101"),seen.take(2))
        assertEquals(3,peak)
        assertEquals(200,seen.size)
    }
}
