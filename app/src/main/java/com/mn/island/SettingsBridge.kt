package com.mn.island

import android.content.Context
import android.provider.Settings

/**
 * Safe Settings.Secure / Settings.Global reader and writer wrapped in runCatching.
 * Keeps in-memory snapshots so any experimental system tweak can be reverted cleanly.
 */
object SettingsBridge {
    enum class Namespace { SECURE, GLOBAL }

    data class Snapshot(
        val namespace: Namespace,
        val key: String,
        val previousValue: String?
    )

    fun readString(context: Context, namespace: Namespace, key: String): String? {
        return runCatching {
            val resolver = context.contentResolver
            when (namespace) {
                Namespace.SECURE -> Settings.Secure.getString(resolver, key)
                Namespace.GLOBAL -> Settings.Global.getString(resolver, key)
            }
        }.getOrNull()
    }

    fun snapshotAndWrite(
        context: Context,
        namespace: Namespace,
        key: String,
        value: String
    ): Result<Snapshot> {
        return runCatching {
            val previous = readString(context, namespace, key)
            val resolver = context.contentResolver
            val ok = when (namespace) {
                Namespace.SECURE -> Settings.Secure.putString(resolver, key, value)
                Namespace.GLOBAL -> Settings.Global.putString(resolver, key, value)
            }
            check(ok) { "Settings write rejected for $key" }
            Snapshot(namespace, key, previous)
        }
    }

    fun revert(context: Context, snapshot: Snapshot): Result<Boolean> {
        return runCatching {
            val resolver = context.contentResolver
            when (snapshot.namespace) {
                Namespace.SECURE -> Settings.Secure.putString(
                    resolver,
                    snapshot.key,
                    snapshot.previousValue
                )
                Namespace.GLOBAL -> Settings.Global.putString(
                    resolver,
                    snapshot.key,
                    snapshot.previousValue
                )
            }
        }
    }
}
