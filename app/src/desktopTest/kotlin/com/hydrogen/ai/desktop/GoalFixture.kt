package com.hydrogen.ai.desktop

/** Where a goal can start, as Pagoda Desktop sends it, with invented content. */
internal const val GOAL_OFFER = """{"projects":[{"folder":"f1","name":"Observatory","use":{"lead":{"provider":"OpenAI","model":"gpt-5.5","effort":"high"},"workers":[{"provider":"LM Studio","model":"local/reader-7b","local":true},{"provider":"OpenAI","model":"gpt-5-mini"}],"preset":"balanced","localFirst":true,"paid":true},"choice":"choice-1"},{"folder":"f2","name":"Greenhouse"}],"capUsd":{"min":0.01,"max":1000},"goalLength":1000}"""

/** The same, with a finished run whose copies a new goal would delete. */
internal val GOAL_OFFER_LAST = GOAL_OFFER.dropLast(1) +
    ""","last":{"clear":"clear-1","phase":"stopped","branch":"orbit/receipts","copies":[{"task":1,"name":"Write the column","files":["src/receipt.ts"],"count":3},{"task":2,"name":"Test the column"}]}}"""

/** The same from a PC that takes screenshots. The first worker reads them. */
internal val GOAL_OFFER_LOOK = GOAL_OFFER.replace(""""choice":"choice-1"""", """"choice":"choice-1","look":{"provider":"LM Studio","model":"local/reader-7b","local":true}""")
