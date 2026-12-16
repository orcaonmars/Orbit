# Orbit 2.0 · Android chat quality

Findings are ranked by what a person could lose. Verification uses local test doubles and JVM tests, not a phone or live service.

## 1. High · A comparison retry could send a different question

After a comparison failed, sending another message and tapping Retry on the old comparison asked the alternative model the **latest** question. Changing services could also redirect the retry. Removing the old answer first discarded any partial text.

**Fixed.** Retry now reads only the history through the original question and updates the answer in its original position. The service and protocol must match the saved request, and the comparison never inherits web search. Retrying the latest interrupted answer or regenerating it keeps the old text in Versions.

**Evidence:** `ComparisonRecoveryTest` checks the exact question and model sent, later turns and the primary model left intact, no dispatch after switching services, and a restored stream checkpoint followed by retry and regeneration.
