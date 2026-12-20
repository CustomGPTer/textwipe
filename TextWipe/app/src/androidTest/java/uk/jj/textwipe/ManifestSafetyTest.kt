// SPDX-License-Identifier: GPL-3.0-only
// TextWipe – Copyright (C) 2026 Jonathan Jackson – torusapps.com
// Forks must keep the torusapps.com credit. See NOTICE.
package uk.jj.textwipe

import android.content.ComponentName
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Test
import uk.jj.textwipe.platform.ActionService
import uk.jj.textwipe.platform.SmsSentReceiver
import uk.jj.textwipe.platform.WipeCountdownActivity

class ManifestSafetyTest {
    @Suppress("DEPRECATION")
    @Test fun executionAndRadioCallbacksArePrivateAndInternetIsAbsent() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val pm = context.packageManager
        assertFalse(pm.getServiceInfo(ComponentName(context, ActionService::class.java), 0).exported)
        assertFalse(pm.getReceiverInfo(ComponentName(context, SmsSentReceiver::class.java), 0).exported)
        assertFalse(pm.getActivityInfo(ComponentName(context, WipeCountdownActivity::class.java), 0).exported)
        val permissions = pm.getPackageInfo(context.packageName, android.content.pm.PackageManager.GET_PERMISSIONS).requestedPermissions.orEmpty()
        assertFalse("android.permission.INTERNET" in permissions)
    }
}
