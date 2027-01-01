package com.hydrogen.ai.model

import org.junit.rules.ExternalResource

/** Opt in only for tests that exercise a PC from the Android emulator. */
class EmulatorHostRule : ExternalResource() {
    private lateinit var previousHost: String

    override fun before() {
        previousHost = LocalServerPresets.pcHost
        LocalServerPresets.pcHost = LocalServerPresets.EMULATOR_HOST
    }

    override fun after() {
        LocalServerPresets.pcHost = previousHost
    }
}
