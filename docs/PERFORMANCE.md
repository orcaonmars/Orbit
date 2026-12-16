# Android performance budgets

The debug JVM tests count **work**, not milliseconds on a shared CI runner. A budget failure fails Android verification on pushes and pull requests. No phone, emulator, account or provider is needed. Test output is in the verification artifact's JUnit XML.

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
