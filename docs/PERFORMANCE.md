# Android performance budgets

The debug JVM tests count **work**, not milliseconds on a shared CI runner. A budget failure fails Android verification on pushes and pull requests. No phone, emulator, account or provider is needed. The verification artifact contains JUnit XML and `ci-results/jvm-results.json`. CI also fails if a required budget case is missing or skipped.

Run all four budgets with `./gradlew :app:testDebugUnitTest --tests '*PerformanceBudgetTest'`, then `python3 .github/scripts/check_test_results.py app/build/test-results/testDebugUnitTest --require-performance`.

## Startup and draft restoration

`StartupPerformanceBudgetTest` starts a new chat view model with 2,000 saved chats, 50 messages per chat, a draft in each, and one unmatched draft. Half the chats are archived. The test checks which drafts are visible and which stay in storage, not just how fast loading ends.

| Work | Before | Budget |
| --- | ---: | ---: |
| History loads | 1 | 1 |
| Message reads while restoring intact chats | 300,000 | ≤100,000 |
| Message reads while saving three successive edits | 300,000 | 0 |
| Rewrites of intact history | 0 | 0 |

Run `./gradlew :app:testDebugUnitTest --tests '*StartupPerformanceBudgetTest'`. The fixture measures work between loading decoded history and settling the draft observer. A genuinely interrupted reply, pending send or changed message list still needs recovery. File decoding has a separate 102,000-message round trip in `ConversationLargeHistoryTest`; its host timings are not a phone baseline.

**Phone check:** Use a test profile and synthetic chats. On the same build type and phone, compare ten cold launches with the same history after stopping the app between launches. Record median and slowest time to an editable composer, confirm the active draft, then type while other chats have saved drafts. Compare with a fresh profile separately. Record OS, build, device, thermal state and dataset size with the result.

## Long-chat scrolling

`ScrollPerformanceBudgetTest` renders the production chat body with 2,000 alternating messages in a 320 × 568 dp window at 200% text size. It jumps to rows 1,500, 1,000, 500, 0 and 1,200 and verifies the destination is actually visible. **Budget: at most 512 message-list reads per jump**, including the lazy list's key lookups. This leaves room for prefetch but rules out even one full rescan.

| Native Compose fixture | Before | After |
| --- | ---: | ---: |
| First layout, message reads | 12,147 | 2,146 |
| Five jumps, message reads | 12,270 / 10,270 / 8,270 / 6,172 / 11,056 | 248 / 248 / 248 / 151 / 234 |

The same edit check now runs inside the menu instead of during scrolling. A separate assertion keeps the menu open across changes to sending, import and read-only state, including a duplicate ID. The action itself still checks the current conversation. Run `./gradlew :app:testDebugUnitTest --tests '*ScrollPerformanceBudgetTest'`.

**Phone check:** Use the same long synthetic chat at normal and 200% text. Fling in both directions, jump to the end and open Edit on an earlier question. Compare frame deadlines missed and the 95th-percentile frame duration from matching system traces. The CI counter measures list work, not frame rate.

## Photo batches

`PhotoBenchmarkTest` sends 10 to 200 synthetic photos through import, batching, sending and saving, with a stand-in service that takes 8 images per request. CI fails if a limit is passed.

| Work | 50 photos | 200 photos | Limit |
| --- | ---: | ---: | --- |
| Requests | 3 | 8 | Exactly the number shown before sending |
| Requests at once | 1 | 1 | 1 |
| Images in one request | 8 | 8 | The service's limit |
| Temporary grid files at once | 6 | 8 | The service's limit |
| Temporary grid files left at the end | 0 | 0 | 0 |

Between 100 and 200 photos, the largest request stayed near 1.3 MB with these simple pictures; real photos are larger. `PhotoBatchMemoryTest` does the same for 500 files with a 192 MB heap setting. See [the photo benchmark](PHOTO-BENCHMARK.md) to run it or to score a model.

**Phone check:** Peak memory, battery and heat aren't measured here. On a phone, send the 50, 100 and 200 sets, record peak memory from a system trace, time to the first round and to the answer, battery used and thermal state. Stop during a round and confirm that no further request starts.

## Paired idle work

`PairedIdlePerformanceBudgetTest` drives the normal phone controller with a virtual coroutine clock and an encrypted loopback peer. A separate synthetic source checks the opt-in notification watch. Run `./gradlew :app:testDebugUnitTest --tests '*PairedIdlePerformanceBudgetTest'`.

| State | Budget |
| --- | --- |
| Connected, tasks list idle | No scheduled roster reads; one heartbeat every 30 seconds |
| Fleet open | One immediate read, then one snapshot per five idle seconds |
| Fleet closed | No further scheduled Fleet reads |
| Disconnected, watch off | No live controller jobs or requests for an hour of virtual time |
| Explicit notification watch | Up to 180 successful scheduled snapshots per uninterrupted hour at zero response cost; 20 seconds between reads |

The peer checks the order of every request, including a Fleet visit shorter than five seconds. Opening and closing a panel cause explicit roster reads; they are not periodic polls. The watch fixture uses its production deadline and poll delay. Each watch snapshot reads Fleet and project rosters and asks once whether the PC is in use; normal heartbeats, user refreshes and network reconnects are separate. The notification watch is opt-in, not part of the default disconnected state.

**Phone check:** Compare a paired but closed session, an open task list, an open Fleet view and a separate watch with the screen off. Use the same Wi-Fi, display brightness and build for each trial. Record app network transfers, wakeups and battery use per hour in a system power trace. Confirm closing the panel drops its socket and Stop ends the watch. The CI figures describe request schedules, **not** hardware wakeups, radio use or battery drain.
