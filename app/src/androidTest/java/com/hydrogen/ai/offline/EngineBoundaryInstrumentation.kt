package com.hydrogen.ai.offline

import android.app.Activity
import android.app.Instrumentation
import android.os.Build
import android.os.Bundle

class EngineBoundaryInstrumentation : Instrumentation() {
    private var enabled = false
    override fun onCreate(arguments: Bundle?) {
        super.onCreate(arguments)
        enabled = arguments?.getString("disposableSynthetic") == "true"
        start()
    }
    override fun onStart() {
        val result = runCatching {
            check(enabled && targetContext.packageName == "io.github.orcaonmars.orbit.debug")
            check(Build.HARDWARE == "ranchu" || Build.HARDWARE == "goldfish")
            EngineBoundaryProbe(targetContext).use { it.verifyIsolation() }
        }
        finish(if (result.isSuccess) Activity.RESULT_OK else Activity.RESULT_CANCELED, Bundle().apply {
            putString("result", result.exceptionOrNull()?.stackTraceToString() ?: "engine-private-storage-denied")
        })
    }
}
