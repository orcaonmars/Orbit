package com.hydrogen.ai.desktop

/** Replies as Pagoda Desktop builds them. */
internal const val PULLS_FIX = """{"mayAllow":true,"works":[{"id":"w1","folder":"Receipts","repo":"museum/receipts","kind":"fix","state":"review","at":0,"attempt":1,"attempts":2,"asks":"push","items":[{"number":12,"title":"Add a receipt","step":"review"}]}]}"""
internal const val PULLS_LIST = """{"mayAllow":true,"works":[{"id":"w2","folder":"Receipts","repo":"museum/receipts","kind":"list","state":"review","at":1,"asks":"merge","items":[{"number":12,"title":"Add a receipt","step":"merged"},{"number":13,"title":"Print a receipt","step":"asking"}]}]}"""
internal const val PULLS_PUSHING = """{"mayAllow":true,"works":[{"id":"w1","folder":"Receipts","repo":"museum/receipts","kind":"fix","state":"working","at":0,"attempt":1,"attempts":2,"items":[{"number":12,"title":"Add a receipt","step":"pushing"}]}]}"""
internal const val PULL_PUSH = """{"work":"w1","kind":"push","number":12,"title":"Add a receipt","repo":"museum/receipts","branch":"receipt","base":"main","from":"aaaaaaaaaaaa","commit":"bbbbbbbbbbbb","files":[{"path":"a.md","patch":"--- a/a.md\n+++ b/a.md\n@@ -1 +1 @@\n-wrong\n+right\n"}],"review":"push-review"}"""
internal const val PULL_MERGE = """{"work":"w2","kind":"merge","number":13,"title":"Print a receipt","repo":"museum/receipts","branch":"print","base":"main","commit":"cccccccccccc","method":"squash","checks":"passed","review":"merge-review"}"""
