package com.hydrogen.ai.desktop

/** A settings change that waits on the PC, with invented content. */
internal const val SETTINGS_REPLY = """{"proposal":{"id":"change-1","risk":"high","why":"You asked for a backup model","changes":[{"setting":"theme","before":"light","after":"dark"},{"setting":"relay","before":null,"after":["m1","m2"]}],"models":[{"id":"m1","name":"Writing","model":"gpt-5.5","here":false,"paid":true},{"id":"m2","name":"Reader","model":"local/reader-7b","here":true,"paid":false}]}}"""
internal const val SETTINGS_LOW = """{"proposal":{"id":"change-2","risk":"low","changes":[{"setting":"zoom","before":1,"after":1.1}]}}"""
