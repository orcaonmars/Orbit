package com.hydrogen.ai

import android.content.Context
import com.hydrogen.ai.update.UpdateCheck

/** Answers the first-run question about new versions with no, so it doesn't cover the screen under test. */
internal fun declineUpdateChecks(context: Context) {
    check(context.getSharedPreferences(UpdateCheck.PREFS, Context.MODE_PRIVATE).edit()
        .putBoolean(UpdateCheck.ALLOWED, false).commit())
}
