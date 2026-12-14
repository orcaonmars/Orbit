package com.hydrogen.ai.network

import org.junit.Assert.assertEquals
import org.junit.Test

class SecretRedactorUserInfoTest {

    @Test
    fun hidesPasswordInUrlUserInfo() {
        assertEquals(
            "proxy https://admin:[hidden]@proxy.example.invalid:8443/v1 failed",
            SecretRedactor.redact("proxy https://admin:s3cretPass@proxy.example.invalid:8443/v1 failed")
        )
    }

    @Test
    fun leavesPortsAndPasswordlessUserInfoAlone() {
        val text = "http://localhost:8080/v1 and http://user@example.invalid/x"
        assertEquals(text, SecretRedactor.redact(text))
    }
}
