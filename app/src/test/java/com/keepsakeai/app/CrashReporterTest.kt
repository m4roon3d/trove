package com.keepsakeai.app

import com.keepsakeai.app.diag.CrashReporter
import org.junit.Assert.assertTrue
import org.junit.Test

class CrashReporterTest {
    @Test fun reportNamesTheErrorAndWhereItHappened() {
        val r = CrashReporter.report("main", IllegalStateException("boom"))
        assertTrue(r.startsWith("trove crash report"))
        assertTrue(r.contains("Thread: main"))
        assertTrue(r.contains("java.lang.IllegalStateException: boom"))
        assertTrue(r.contains("CrashReporterTest"))
    }

    @Test fun longTracesAreCut() {
        fun deep(n: Int): Nothing = if (n == 0) throw RuntimeException("deep") else deep(n - 1)
        val e = runCatching { deep(300) }.exceptionOrNull()!!
        assertTrue(CrashReporter.report("main", e).lines().size <= 90)
    }

    @Test fun androidRecordedExitsWorthReporting() {
        assertTrue(CrashReporter.exitReason(13, "MemoryLimiter:AnonSwap")!!.contains("memory limiter"))
        assertTrue(CrashReporter.exitReason(6, null)!!.contains("ANR"))
        assertTrue(CrashReporter.exitReason(5, null)!!.contains("native"))
        assertTrue(CrashReporter.exitReason(10, "user swiped away") == null) // REASON_USER_REQUESTED
        assertTrue(CrashReporter.exitReason(4, null) == null)              // REASON_CRASH: our own handler has it
        assertTrue(CrashReporter.exitReason(3, "low memory", importance = 400) == null) // cleared from the background
        assertTrue(CrashReporter.exitReason(3, "low memory", importance = 100)!!.contains("while you were using it"))
        assertTrue(CrashReporter.exitReason(3, "low memory", importance = 125)!!.contains("behind another app")) // a service kept it alive
        assertTrue(CrashReporter.importanceLabel(100) == "on screen")
        assertTrue(CrashReporter.importanceLabel(400) == "in the background")
    }
}
