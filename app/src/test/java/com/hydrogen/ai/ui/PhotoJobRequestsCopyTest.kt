package com.hydrogen.ai.ui

import java.io.File
import org.junit.Assert.assertTrue
import org.junit.Test

class PhotoJobRequestsCopyTest {
    private fun requestsLine(path: String): String =
        Regex("""<string name="photo_job_requests">([^<]*)</string>""").find(File(path).readText())!!.groupValues[1]

    @Test
    fun theRequestCountIsThePlanAndMentionsAutomaticResends() {
        // PhotoBatchReader retries a busy part with a new request, so the count is the plan, not a limit.
        val english = requestsLine("src/main/res/values/strings.xml")
        assertTrue(english, english.contains("take %2\$d requests") && english.contains("send a part again by itself"))
        val chinese = requestsLine("src/main/res/values-zh-rCN/strings.xml")
        assertTrue(chinese, chinese.contains("需要 %2\$d 次请求") && chinese.contains("自动重新发送"))
    }
}
