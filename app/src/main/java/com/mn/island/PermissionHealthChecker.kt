package com.mn.island

import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

enum class GrantState {
    GRANTED,
    MISSING,
    OEM_BLOCKED,
    NOT_APPLICABLE
}

data class PermissionHealthReport(
    val notifListener: GrantState,
    val accessibility: GrantState,
    val writeSecureSettings: GrantState,
    val dumpPermission: GrantState,
    val batteryWhitelisted: GrantState,
    val foregroundService: GrantState,
    val postNotifications: GrantState,
    val isOriginOsDevice: Boolean
)

/**
 * Reports active vs. missing vs. OriginOS/OEM-blocked grants honestly.
 * Note: ADB cannot grant signature permissions or inject into /system.
 */
object PermissionHealthChecker {
    fun check(context: Context): PermissionHealthReport {
        val pkg = context.packageName
        val isOriginOs = Build.MANUFACTURER.equals("vivo", ignoreCase = true) ||
            Build.BRAND.equals("vivo", ignoreCase = true) ||
            Build.BRAND.equals("iqoo", ignoreCase = true)

        val notifComp = ComponentName(pkg, IslandNotifListener::class.java.name).flattenToString()
        val enabledListeners = SettingsBridge.readString(
            context,
            SettingsBridge.Namespace.SECURE,
            "enabled_notification_listeners"
        ).orEmpty()
        val notifInSettings = enabledListeners.split(':')
            .any { it.equals(notifComp, ignoreCase = true) || it.contains("$pkg/.IslandNotifListener") }
        val notifState = when {
            IslandStateBus.notifListenerConnected -> GrantState.GRANTED
            notifInSettings && isOriginOs -> GrantState.OEM_BLOCKED
            notifInSettings -> GrantState.GRANTED
            else -> GrantState.MISSING
        }

        val a11yComp = ComponentName(pkg, IslandAccessibilityService::class.java.name).flattenToString()
        val enabledA11y = SettingsBridge.readString(
            context,
            SettingsBridge.Namespace.SECURE,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ).orEmpty()
        val a11yInSettings = enabledA11y.split(':')
            .any { it.equals(a11yComp, ignoreCase = true) || it.contains("$pkg/.IslandAccessibilityService") }
        val a11yState = when {
            IslandStateBus.accessibilityConnected -> GrantState.GRANTED
            a11yInSettings && isOriginOs -> GrantState.OEM_BLOCKED
            a11yInSettings -> GrantState.GRANTED
            else -> GrantState.MISSING
        }

        val writeSecure = if (
            context.checkSelfPermission(Manifest.permission.WRITE_SECURE_SETTINGS) ==
            PackageManager.PERMISSION_GRANTED
        ) GrantState.GRANTED else GrantState.MISSING

        val dump = if (
            context.checkSelfPermission(Manifest.permission.DUMP) ==
            PackageManager.PERMISSION_GRANTED
        ) GrantState.GRANTED else GrantState.MISSING

        val pm = context.getSystemService(PowerManager::class.java)
        val whitelisted = if (pm != null && pm.isIgnoringBatteryOptimizations(pkg)) {
            GrantState.GRANTED
        } else {
            GrantState.MISSING
        }

        val fgState = if (IslandStateBus.foregroundServiceRunning) {
            GrantState.GRANTED
        } else {
            GrantState.MISSING
        }

        val postNotif = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            if (context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
                PackageManager.PERMISSION_GRANTED
            ) GrantState.GRANTED else GrantState.MISSING
        } else {
            GrantState.NOT_APPLICABLE
        }

        return PermissionHealthReport(
            notifListener = notifState,
            accessibility = a11yState,
            writeSecureSettings = writeSecure,
            dumpPermission = dump,
            batteryWhitelisted = whitelisted,
            foregroundService = fgState,
            postNotifications = postNotif,
            isOriginOsDevice = isOriginOs
        )
    }
}
