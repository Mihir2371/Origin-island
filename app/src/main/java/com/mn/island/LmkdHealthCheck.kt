package com.mn.island

import android.app.ActivityManager
import android.content.Context
import android.os.Debug
import android.os.Process

data class LmkdHealthSnapshot(
    val totalPssMb: Double,
    val withinBudget: Boolean,
    val oomTierLabel: String,
    val importanceCode: Int,
    val isProtectedTier: Boolean
)

/**
 * In-process memory & priority health check targeting <40 MB Total PSS.
 *
 * Honest Android/Linux boundary:
 * True writes to /proc/<pid>/oom_score_adj (-1000 / -800) and ro.lmk.* overrides require
 * root/kernel privileges. Non-root apps rely on the combined stack:
 *   specialUse ForegroundService + bound AccessibilityService overlay
 *   + bound NotificationListenerService + appops RUN_IN_BACKGROUND/RUN_ANY_IN_BACKGROUND
 *   + deviceidle whitelist + active standby bucket.
 */
object LmkdHealthCheck {
    const val MEMORY_BUDGET_MB = 40.0

    fun inspect(context: Context): LmkdHealthSnapshot {
        val memInfo = Debug.MemoryInfo()
        Debug.getMemoryInfo(memInfo)
        val pssMb = memInfo.totalPss / 1024.0

        val myPid = Process.myPid()
        val am = context.getSystemService(ActivityManager::class.java)
        val proc = am?.runningAppProcesses?.firstOrNull { it.pid == myPid }
        val importance = proc?.importance ?: ActivityManager.RunningAppProcessInfo.IMPORTANCE_CACHED

        val (tierLabel, protected) = when {
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND ->
                "FOREGROUND_APP (~0)" to true
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_FOREGROUND_SERVICE ->
                "FGS_VISIBLE (~100-200)" to true
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_PERCEPTIBLE ->
                "PERCEPTIBLE (~200)" to true
            importance <= ActivityManager.RunningAppProcessInfo.IMPORTANCE_SERVICE ->
                "SERVICE (~500)" to false
            else ->
                "CACHED (~900)" to false
        }

        return LmkdHealthSnapshot(
            totalPssMb = pssMb,
            withinBudget = pssMb < MEMORY_BUDGET_MB,
            oomTierLabel = tierLabel,
            importanceCode = importance,
            isProtectedTier = protected
        )
    }

    fun formatPss(mb: Double): String {
        val tenths = ((mb * 10.0).toInt()) / 10.0
        return "${tenths} MB / 40 MB"
    }
}
