package com.hydrogen.ai.desktop

/** A settings change that waits on the PC, with invented content. */
internal const val SETTINGS_REPLY = """{"proposal":{"id":"change-1","risk":"high","why":"You asked for a backup model","changes":[{"setting":"theme","before":"light","after":"dark"},{"setting":"relay","before":null,"after":["m1","m2"]}],"models":[{"id":"m1","name":"Writing","model":"gpt-5.5","here":false,"paid":true},{"id":"m2","name":"Reader","model":"local/reader-7b","here":true,"paid":false}]}}"""
/** A new order on a PC that already switches without asking. */
internal const val SETTINGS_ALONE = """{"proposal":{"id":"change-3","risk":"high","changes":[{"setting":"relay","before":null,"after":["m1","m2"]},{"setting":"relayAuto","before":true,"after":true},{"setting":"relayDailyUsd","before":null,"after":2.5}],"models":[{"id":"m1","name":"Writing","model":"gpt-5.5","here":false,"paid":true},{"id":"m2","name":"Reader","model":"local/reader-7b","here":true,"paid":false}]}}"""
/** More of each chat on a PC that already switches without asking. */
internal const val SETTINGS_CARRY = """{"proposal":{"id":"change-4","risk":"high","changes":[{"setting":"relayCarry","before":"light","after":"full"},{"setting":"relayAuto","before":true,"after":true}]}}"""
internal const val SETTINGS_MORE = """{"proposal":{"id":"change-5","risk":"high","changes":[{"setting":"blockedCommands","before":[],"after":["git push *","npm publish"]},{"setting":"tasksAtOnce","before":2,"after":4},{"setting":"codeSize","before":0,"after":15},{"setting":"ownName","before":"","after":"Captain"}]}}"""
internal const val SETTINGS_LOW = """{"proposal":{"id":"change-2","risk":"low","changes":[{"setting":"zoom","before":1,"after":1.1}]}}"""
