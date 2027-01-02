package com.hydrogen.ai.desktop

/** One complete plan as Pagoda Desktop sends it, with invented content. */
internal const val LEAD_REPLY = """{"run":{"run":"run-1","phase":"plan-review","goal":"Add a receipt column","folder":"Observatory","commit":"0123456789ab","provider":"OpenAI","model":"gpt-5-mini","capUsd":2,"spentUsd":0.01,"parallel":2,"turns":20,"minutes":30,"full":false,"revision":"plan-1","tasks":[{"number":1,"name":"Write the column","scope":"src","after":[],"state":"waiting","attempt":0},{"number":2,"name":"Test the column","scope":"test","after":[1],"state":"waiting","attempt":0}],"log":[{"seq":1,"at":1000,"by":"owner","kind":"goal-set"},{"seq":2,"at":2000,"by":"lead","kind":"plan-drafted"}]}}"""

/** The same plan with a model chosen for each task, as a PC that shares the choices sends it. */
internal val LEAD_PICKS_REPLY = LEAD_REPLY
    .replace(""""tasks":[""", """"models":[{"provider":"LM Studio","model":"local/reader-7b","free":true},{"provider":"OpenAI","model":"gpt-5.5","effort":"high"}],"tasks":[""")
    .replace(""""number":1,""", """"number":1,"role":"build","model":1,"why":"Changes the export","estimateUsd":[0.16,3.6],""")
    .replace(""""number":2,""", """"number":2,"role":"test","model":0,"estimateUsd":[0,0],""")

/** A paired PC proposes a separately billed program for the first task. */
internal val PROGRAM_PLAN_REPLY = LEAD_PICKS_REPLY.replace("\"revision\":", "\"programCosts\":\"outside-cap\",\"revision\":")
        .replace("\"model\":1,\"why\"", "\"agent\":{\"name\":\"Local tool\"},\"done\":[\"Column exists\"],\"why\"")
        .replace(",\"estimateUsd\":[0.16,3.6]", "")
