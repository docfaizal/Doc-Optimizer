package com.poco.opthelper.next.core

import com.poco.opthelper.next.core.atlas.SafetyPolicy
import org.junit.Assert.assertTrue
import org.junit.Test

class SafetyPolicyTest {
    @Test
    fun blocksForbiddenPathsAndTraversal() {
        val blocked = listOf(
            "/system/build.prop",
            "/vendor/etc/fstab.mt6899",
            "/product/overlay/test.apk",
            "/dev/block/by-name/vbmeta",
            "/proc/sys/vm/drop_caches",
            "/data/local/../system/x"
        )
        for (p in blocked) {
            assertTrue("Should block $p", SafetyPolicy.checkPath(p) is SafetyPolicy.Verdict.Blocked)
        }
        assertTrue(SafetyPolicy.checkPath("/proc/sys/vm/swappiness") is SafetyPolicy.Verdict.Allowed)
        assertTrue(SafetyPolicy.checkPath("/proc/sys/vm/page-cluster") is SafetyPolicy.Verdict.Allowed)
    }

    @Test
    fun blocksDangerousCommands() {
        val bad = listOf(
            "mount -o rw,remount /system",
            "dd if=/dev/zero of=/dev/block/by-name/boot",
            "echo 3 > /proc/sys/vm/drop_caches",
            "settings put global wfc_ims_mode=0",
            "swapoff /dev/block/zram0"
        )
        for (c in bad) {
            assertTrue("Should block $c", SafetyPolicy.checkCommand(c) is SafetyPolicy.Verdict.Blocked)
        }
        assertTrue(SafetyPolicy.checkCommand("echo 0 > /proc/sys/vm/page-cluster") is SafetyPolicy.Verdict.Allowed)
    }

    @Test
    fun protectsSystemAndKsuManagerPackages() {
        assertTrue(SafetyPolicy.checkPackageMutation("kqvdie.zeykvw.hpbcyd") is SafetyPolicy.Verdict.Blocked)
        assertTrue(SafetyPolicy.checkPackageMutation("com.android.systemui") is SafetyPolicy.Verdict.Blocked)
        assertTrue(SafetyPolicy.checkPackageMutation("com.mi.android.globallauncher") is SafetyPolicy.Verdict.Blocked)
        assertTrue(SafetyPolicy.checkPackageMutation("bad;rm -rf /") is SafetyPolicy.Verdict.Blocked)
        assertTrue(SafetyPolicy.checkPackageMutation("com.example.userapp") is SafetyPolicy.Verdict.Allowed)
    }
}
