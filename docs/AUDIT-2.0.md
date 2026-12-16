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

## 4. High · Large photo rounds retained extra data and could reuse the wrong notes

Even a solid grid was treated as transparent. Each JPEG needed another full-size bitmap and the canvas held on to its pixels. The final request clipped long notes, but the cache and in-progress results still held the original response for every part. Two different questions or file addresses could also share the same short string hash.

**Fixed.** Draw onto one opaque surface and detach the canvas before recycling its bitmap. Clip notes at 8,000 characters before retaining them. Keep at most 128 parts, enough for 500 photos even with only one four-photo grid per request. Match the question, service, model and ordered photo references using a length-prefixed digest.

**Evidence:** `PhotoGridSurfaceTest` checks the opaque image and release of the canvas after encoding and cancellation. `PhotoBatchReaderTest` covers matching string hashes, oversize notes, up to four grids at once for a 500-photo message and reusing 125 completed parts.

## 5. High · A revoked photo grant could close the app

Looking up an image name or type could block the main thread before copying began. A file provider that withdrew permission at that point threw an uncaught error.

**Fixed.** Read only name, size and type on a background thread. If the provider fails, explain how to retry without showing its internal error. Keep cancellation distinct from permission failure.

**Evidence:** `AttachmentMetadataTest` uses a local provider that fails the name and type queries separately. It verifies that failed lookups create no files and that valid images are copied without a main-thread lookup.

## 6. High · Rotation could interrupt a selection and Send could race it

The picker copied files from a screen-scoped coroutine. Recreating the screen cancelled the remaining files; sending during import could leave a second draft with the rest.

**Fixed.** Import one photo at a time in the chat’s retained state, bound to the original draft. Hand off shares even while saved chats load. Block partial sends. Clear, chat deletion and privacy reset cancel outstanding copies. Do not persist temporary access grants or restart a send after process loss.

**Evidence:** `PhotoRotationTest` recreates an activity during a 500-photo selection. `ChatDraftPersistenceTest` starts a fresh model and file store after interruption, switches chats, and covers simultaneous picks, rejected files and privacy cleanup. `ChatLayoutTest` checks Send at twice normal type size.

## 7. High · Some resized images still exceeded the upload budget

A one-pixel-wide screenshot could remain 4,000 pixels tall. A detailed photo at the intended dimensions still produced a 1,753,088-byte JPEG, more than the per-image budget.

**Fixed.** Scale both axes before applying orientation and lower JPEG quality only when the result exceeds 1,500,000 bytes. Reuse the decoded bitmap. Keep the saved original untouched.

**Evidence:** `PhotoEncodingTest` uses native JVM graphics to decode three narrow screenshots and encode a full-size textured photo within the budget.

## 8. High · A large service limit was not a phone memory budget

A setting of 100 images allowed about 200 MB of encoded data before counting temporary JSON and transport buffers, too much for a 192 MiB heap.

**Fixed.** Keep the smaller of the configured limit and a stable heap-based ceiling. Allow 16 MiB per encoded image for simultaneous representations and reserve 64 MiB for the screen, history and decoding. Group remaining photos into grids or extra reading parts. This is a planning bound, not a measurement of device peak memory.

**Evidence:** `ImageLimitsTest` checks ordered coverage of all 500 photos from 64 to 512 MiB heaps. `PreflightValidatorTest` checks that the same ten photos are estimated as eight transmitted images on a 192 MiB heap and ten on a 512 MiB heap. `PhotoBatchMemoryTest` generates 500 small JPEGs and runs the native graphics and payload paths. A local run with a 192 MiB JVM heap completed 16 parts, kept at most eight grids at a time and removed them all. It does not model a phone’s native heap or camera files.

## 9. Medium · Keep-alive traffic could keep a reply open forever

A read timeout only limits the gap between reads. Repeated heartbeats could leave the composer waiting indefinitely.

**Fixed.** Each routed chat attempt ends after ten minutes without new text, thinking or tool calls, and after an hour in any case, separate from socket timeouts. Heartbeats do not count as output. An expired request explains how to retry. Pressing Stop still cancels immediately. Photo batches get a separate budget per part.

**Evidence:** `OverloadRetryTest` simulates a never-finishing stream on every route with virtual time. It checks that cleanup drops expired callbacks, keeps the earlier partial answer, does not send twice and respects Stop before the deadline.

## 10. Medium · An offline photo batch kept trying every part

An offline phone could spend the rest of a large selection making requests that could not connect. Stop could also arrive while a completed grid was returning to the main thread, leaving no owner to discard the file.

**Fixed.** Stop on name, connection or secure-connection errors, and after two consecutive parts time out. Preserve successful parts for retry. Check cancellation between tiles, grids and requests, and remove unclaimed files.

**Evidence:** `PhotoBatchReaderTest` checks offline and repeated timeout request counts, including a non-suspending transport and a cancelled grid maker. `ImageEncodingRegressionTest` cancels the handoff after writing a real temporary file.
