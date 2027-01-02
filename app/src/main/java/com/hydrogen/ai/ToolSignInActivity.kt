package com.hydrogen.ai

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import com.hydrogen.ai.mcp.start
import com.hydrogen.ai.network.OpenRouterReturn

/**
 * Where the browser returns after signing in to a tool server or OpenRouter. Any app or page can open this address, so
 * nothing is taken from it here: [com.hydrogen.ai.mcp.McpServers.finishSignIn] and the open OpenRouter sign-in each
 * ignore an answer that isn't to their own question.
 */
class ToolSignInActivity : Activity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val answer = intent?.dataString
        if (savedInstanceState == null && answer != null && answer.length <= MAX_ANSWER) {
            if (!OpenRouterReturn.offer(packageName, answer)) {
                (application as? OrbitApp)?.toolServers?.start { finishSignIn(answer) }
            }
            // Closes the browser tab above the chat and shows Pagoda as it was.
            startActivity(Intent(this, MainActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP))
        }
        finish()
    }

    private companion object { const val MAX_ANSWER = 16_384 }
}
