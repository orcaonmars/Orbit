package com.hydrogen.ai.diagnostics

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Build
import android.os.StrictMode
import android.os.strictmode.InstanceCountViolation
import android.os.strictmode.IntentReceiverLeakedViolation
import android.os.strictmode.LeakedClosableViolation
import android.os.strictmode.ServiceConnectionLeakedViolation
import android.os.strictmode.SqliteObjectLeakedViolation
import android.util.Log
import java.util.concurrent.Executor

/** Non-exported startup hook in the debug manifest only. It does not expose a data store. */
class DebugMonitor : ContentProvider() {
    override fun onCreate(): Boolean {
        StrictMode.setThreadPolicy(
            StrictMode.ThreadPolicy.Builder(StrictMode.getThreadPolicy())
                .detectDiskReads().detectDiskWrites().detectNetwork().penaltyLog().build()
        )
        val vm = StrictMode.VmPolicy.Builder(StrictMode.getVmPolicy())
            .detectActivityLeaks().detectLeakedClosableObjects().detectLeakedSqlLiteObjects()
            .detectLeakedRegistrationObjects().penaltyLog()
        if (Build.VERSION.SDK_INT >= 28) {
            vm.penaltyListener(Executor { it.run() }) { violation ->
                // No stack trace, path, URL, object description, or user data in the CI signal.
                when (violation) {
                    is InstanceCountViolation, is LeakedClosableViolation, is SqliteObjectLeakedViolation,
                    is IntentReceiverLeakedViolation, is ServiceConnectionLeakedViolation ->
                        Log.e(TAG, "leak:" + violation.javaClass.simpleName)
                }
            }
        }
        StrictMode.setVmPolicy(vm.build())
        Log.i(TAG, "ready")
        context?.let { ExitLedger.refresh(it.applicationContext) }
        return true
    }

    override fun query(uri: Uri, projection: Array<out String>?, selection: String?,
                       selectionArgs: Array<out String>?, sortOrder: String?): Cursor? = null
    override fun getType(uri: Uri): String? = null
    override fun insert(uri: Uri, values: ContentValues?): Uri? = null
    override fun update(uri: Uri, values: ContentValues?, selection: String?, selectionArgs: Array<out String>?): Int = 0
    override fun delete(uri: Uri, selection: String?, selectionArgs: Array<out String>?): Int = 0

    private companion object { const val TAG = "OrbitDebugLeaks" }
}
