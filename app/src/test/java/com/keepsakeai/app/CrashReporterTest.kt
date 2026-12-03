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
}
