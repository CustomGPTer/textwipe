// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe.platform

import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import androidx.test.core.app.ApplicationProvider
import org.junit.Assert.*
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.Shadows.shadowOf
import org.robolectric.shadows.StorageVolumeBuilder
import uk.jj.textwipe.engine.ResetRoute

/** Android throws from hasGrantedPolicy when there is no active administrator. */
@Implements(DevicePolicyManager::class)
class InactiveAdminShadow {
    @Implementation fun isAdminActive(admin: ComponentName): Boolean = false.also { require(admin.packageName.isNotEmpty()) }
    @Implementation fun hasGrantedPolicy(admin: ComponentName, policy: Int): Boolean =
        throw SecurityException("No active admin $admin (policy $policy)")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [InactiveAdminShadow::class])
class InactiveAdminRegressionTest {
    private val context get() = ApplicationProvider.getApplicationContext<android.app.Application>()
    @Test fun phoneWithoutDeviceAdminCanReadItsPermissionDashboard() {
        val rows = AccessManager(context).items(false)
        assertFalse(rows.first { it.id == "admin" }.ready)
        assertFalse(rows.first { it.id == "reset" }.ready)
        assertTrue(rows.any { it.id == "sms" })
    }
    @Test fun resetCapabilityIsUnavailableWithoutQueryingAnInactivePolicy() {
        assertEquals(ResetRoute.UNAVAILABLE, CommandCapabilities.resetRoute(context))
    }
    @Test fun mountedPrimaryStorageDoesNotRequireDeviceAdminToOpenPermissions() {
        val shared = java.io.File(context.cacheDir, "regression-primary").apply { mkdirs() }
        val volume = StorageVolumeBuilder("primary", shared, "Primary storage", android.os.Process.myUserHandle(), android.os.Environment.MEDIA_MOUNTED)
            .setIsPrimary(true).setIsEmulated(true).build()
        shadowOf(context.getSystemService(android.os.storage.StorageManager::class.java)).addStorageVolume(volume)
        val rows = AccessManager(context).items(false)
        assertFalse(rows.first { it.id == "admin" }.ready)
        assertFalse(rows.first { it.id == "reset" }.ready)
    }
}

@Implements(DevicePolicyManager::class)
class RevokedAdminShadow {
    @Implementation fun isAdminActive(admin: ComponentName): Boolean = true.also { require(admin.packageName.isNotEmpty()) }
    @Implementation fun hasGrantedPolicy(admin: ComponentName, policy: Int): Boolean =
        throw SecurityException("Admin revoked during policy check: $admin / $policy")
}

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35], shadows = [RevokedAdminShadow::class])
class RevokedAdminRegressionTest {
    @Test fun revocationBetweenActiveCheckAndPolicyCheckDisablesResetWithoutCrashing() {
        val context = ApplicationProvider.getApplicationContext<android.app.Application>()
        assertEquals(ResetRoute.UNAVAILABLE, CommandCapabilities.resetRoute(context))
    }
}
