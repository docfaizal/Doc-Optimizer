package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.atlas.CapabilityProber
import com.poco.opthelper.next.core.atlas.ControlRegistry
import com.poco.opthelper.next.core.atlas.NodeProbeBackend
import com.poco.opthelper.next.core.hardware.ApplyResult
import com.poco.opthelper.next.core.hardware.HardwareControlArbiter
import com.poco.opthelper.next.core.root.RootCommandResult
import com.poco.opthelper.next.core.root.RootExecutor
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class HardwareControlArbiterTest {
    private class FakeProbe(private val writable: Set<String>) : NodeProbeBackend {
        override fun exists(path: String) = path in writable
        override fun readable(path: String) = path in writable
        override fun writable(path: String) = path in writable
    }

    private class FakeRoot(private val responder: (String) -> RootCommandResult) : RootExecutor {
        val calls = mutableListOf<String>()
        override suspend fun isRootAvailable() = true
        override suspend fun runScript(script: String, timeoutSeconds: Long): RootCommandResult {
            calls.add(script)
            return responder(script)
        }
    }

    @Test
    fun reportsAppliedAndRecordsOriginalAndAudit() = runBlocking {
        val root = FakeRoot {
            RootCommandResult(0, "PREV=100\nOBS=60\nRC=0\n", false, 5L)
        }
        val arbiter = HardwareControlArbiter(root, CapabilityProber(FakeProbe(setOf("/proc/sys/vm/swappiness"))))
        val res = arbiter.applyControl(ControlRegistry.VM_SWAPPINESS, "60")
        assertTrue(res is ApplyResult.Applied)
        assertEquals("100", arbiter.originalValue(ControlRegistry.VM_SWAPPINESS.key))
        assertEquals("APPLIED", arbiter.recentAudit().first().outcome)
        // Must skip chmod for /proc/sys/vm/*
        assertTrue(root.calls.first().contains("chmod").not())
    }

    @Test
    fun reportsHalOwnedWhenCpuCapSnapsBack() = runBlocking {
        val root = FakeRoot {
            RootCommandResult(0, "PREV=3250000\nOBS=3250000\nRC=0\n", false, 4L)
        }
        val arbiter = HardwareControlArbiter(
            root,
            CapabilityProber(FakeProbe(setOf(ControlRegistry.CPU_POLICY7_MAX.target)))
        )
        val res = arbiter.applyControl(
            ControlRegistry.CPU_POLICY7_MAX,
            "2860000",
            halOwnedKeys = setOf(ControlRegistry.CPU_POLICY7_MAX.key)
        )
        assertTrue(res is ApplyResult.HalOwned)
        assertEquals("HAL_OWNED", arbiter.recentAudit().first().outcome)
    }

    @Test
    fun reportsUnsupportedWhenNodeMissing() = runBlocking {
        val root = FakeRoot { RootCommandResult(0, "", false, 1L) }
        val arbiter = HardwareControlArbiter(root, CapabilityProber(FakeProbe(emptySet())))
        val res = arbiter.applyControl(ControlRegistry.VM_PAGE_CLUSTER, "0")
        assertTrue(res is ApplyResult.Unsupported)
        assertTrue(root.calls.isEmpty())
    }

    @Test
    fun blocksProtectedPackageSuspend() = runBlocking {
        val root = FakeRoot { RootCommandResult(0, "", false, 1L) }
        val arbiter = HardwareControlArbiter(root, CapabilityProber(FakeProbe(emptySet())))
        val res = arbiter.setPackageSuspended("kqvdie.zeykvw.hpbcyd", suspend = true)
        assertTrue(res is ApplyResult.Blocked)
        assertTrue(root.calls.isEmpty())
    }
}
