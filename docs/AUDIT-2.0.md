# Orbit 2.0 · Android chat quality

Findings are ranked by what a person could lose. Verification uses local test doubles and JVM tests, not a phone or live service.

## 1. High · A comparison retry could send a different question

After a comparison failed, sending another message and tapping Retry on the old comparison asked the alternative model the **latest** question. Changing services could also redirect the retry. Removing the old answer first discarded any partial text.

**Fixed.** Retry now reads only the history through the original question and updates the answer in its original position. The service and protocol must match the saved request, and the comparison never inherits web search. Retrying the latest interrupted answer or regenerating it keeps the old text in Versions.

**Evidence:** `ComparisonRecoveryTest` checks the exact question and model sent, later turns and the primary model left intact, no dispatch after switching services, and a restored stream checkpoint followed by retry and regeneration.

## 2. High · Late Stop cleanup could cancel the retry

A stopped reply with no text reused its local identity on Retry. If the first request was still winding down, its final callback and cleanup could change the new reply or take away its Stop control.

**Fixed.** Every attempt has a fresh local target. A retry of the same request still presents the same id to the server. Cancellation is checked before switching to any backup credential.

**Evidence:** `ChatViewModelPersistenceAndRetryTest` holds the cancelled callback until the retry is in flight, emits late text and verifies that only the new result makes it to disk.

## 3. High · Opening a sent batch decoded every thumbnail

The chat scrolls by message, so a single 500-photo message created 500 preview jobs and held the resulting bitmaps together. The composer already loaded its previews lazily, but sent messages did not.

**Fixed.** Messages with more than three photos now show a count and a horizontal list that composes only nearby cards. At most two previews decode at once. If memory is tight, the file name and original remain available without a preview.

**Evidence:** `BatchPhotoLayoutTest` renders 500 attachments at 320 dp and twice normal text size. It checks that distant previews aren't composed, scrolls to the last and back, and verifies that one photo needs no additional scrolling.

## 4. Medium · Keep-alive traffic could keep a reply open forever

A read timeout only limits the gap between reads. Repeated heartbeats could leave the composer waiting indefinitely.

**Fixed.** Each routed chat attempt has a ten-minute ceiling, separate from socket timeouts. An expired request explains how to retry. Pressing Stop still cancels immediately. Photo batches get a separate budget per part.

**Evidence:** `OverloadRetryTest` simulates a never-finishing stream on every route with virtual time. It checks that cleanup drops expired callbacks, keeps the earlier partial answer, does not send twice and respects Stop before the deadline.
