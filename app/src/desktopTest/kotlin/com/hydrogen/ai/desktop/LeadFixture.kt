package com.hydrogen.ai.desktop

/** One complete plan as Orbit Desktop sends it, with invented content. */
internal const val LEAD_REPLY = """{"run":{"run":"run-1","phase":"plan-review","goal":"Add a receipt column","folder":"Observatory","commit":"0123456789ab","provider":"OpenAI","model":"gpt-5-mini","capUsd":2,"spentUsd":0.01,"parallel":2,"turns":20,"minutes":30,"full":false,"revision":"plan-1","tasks":[{"number":1,"name":"Write the column","scope":"src","after":[],"state":"waiting","attempt":0},{"number":2,"name":"Test the column","scope":"test","after":[1],"state":"waiting","attempt":0}],"log":[{"seq":1,"at":1000,"by":"owner","kind":"goal-set"},{"seq":2,"at":2000,"by":"lead","kind":"plan-drafted"}]}}"""
