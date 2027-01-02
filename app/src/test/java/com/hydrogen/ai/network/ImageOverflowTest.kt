package com.hydrogen.ai.network

import com.hydrogen.ai.data.ImageSendSizing
import com.hydrogen.ai.model.AttachmentManifestItem
import com.hydrogen.ai.model.ChatMessage
import com.hydrogen.ai.model.ImageLimits
import com.hydrogen.ai.model.ImageSheetPlanner
import com.hydrogen.ai.model.MessageRole
import com.hydrogen.ai.model.ProviderRoute
import com.hydrogen.ai.model.RelayConfig
import com.hydrogen.ai.ui.stagedOverLimitText
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test

/** More photos than a provider allows: per-provider limits, grid planning, shrinking and the packed request. */
class ImageOverflowTest {

    private fun image(i: Int) = AttachmentManifestItem("p$i", "p$i.jpg", "image/jpeg", 100L, "file:/tmp/p$i.jpg")

    private fun user(id: String, text: String, photos: List<AttachmentManifestItem>) =
        ChatMessage(id = id, correlationId = "c", role = MessageRole.USER, content = text, createdAtEpochMs = 1L,
            attachments = photos)

    private fun relay(url: String, model: String = "m", images: Int = ImageLimits.AUTOMATIC) =
        RelayConfig(route = ProviderRoute.GEMINI_HYDROGEN_RELAY, baseUrl = url, modelId = model, maxImagesPerRequest = images)

    // Provider limits

    @Test fun automaticUsesEachProvidersDocumentedLimit() {
        assertEquals(8, ImageLimits.effectiveCap(relay("https://api.mistral.ai/v1")))
        assertEquals(3, ImageLimits.effectiveCap(relay("https://api.groq.com/openai/v1", "qwen/qwen3.8-27b")))
        assertEquals(20, ImageLimits.effectiveCap(relay("https://api.openai.com/v1")))
        assertEquals(20, ImageLimits.effectiveCap(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude")))
        assertEquals(20, ImageLimits.effectiveCap(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)))
        assertEquals(8, ImageLimits.effectiveCap(relay("http://10.0.2.2:1234/v1")))
    }

    @Test fun groqFollowsEachVisionModelsDocumentedLimit() {
        assertEquals(5, ImageLimits.effectiveCap(relay("https://api.groq.com/openai/v1", "meta-models/muse-spark-open")))
        assertEquals(5, ImageLimits.effectiveCap(relay("https://api.groq.com/openai/v1", "meta-llama/llama-4-scout-17b")))
        // An unknown model gets the smaller documented number, since going over fails the whole request.
        assertEquals(3, ImageLimits.effectiveCap(relay("https://api.groq.com/openai/v1", "some-new-model")))
    }

    @Test fun largeProvidersTakeMorePhotosWhenTheContextBudgetAllows() {
        fun anthropic(budget: Int) = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude",
            maxContextTokensBudget = budget)
        fun openAi(budget: Int) = relay("https://api.openai.com/v1").copy(maxContextTokensBudget = budget)
        // The default budget keeps the long-standing 20.
        assertEquals(20, ImageLimits.effectiveCap(anthropic(120_000)))
        assertEquals(20, ImageLimits.effectiveCap(openAi(120_000)))
        assertEquals(20, ImageLimits.effectiveCap(anthropic(4_000)))
        assertEquals(33, ImageLimits.effectiveCap(anthropic(200_000)))
        // Long-context models: bounded by request size, not the documented 100 or 1,500.
        assertEquals(60, ImageLimits.effectiveCap(anthropic(1_000_000)))
        assertEquals(ImageLimits.MAX_SETTING, ImageLimits.effectiveCap(openAi(1_000_000)))
        // Gemini's inline images share one 20 MB request, whatever the budget.
        assertEquals(20, ImageLimits.effectiveCap(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT,
            maxContextTokensBudget = 1_000_000)))
        // Another service speaking Anthropic's format keeps the cautious default.
        assertEquals(8, ImageLimits.effectiveCap(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES,
            baseUrl = "https://api.example.com", modelId = "x", maxContextTokensBudget = 1_000_000)))
    }

    @Test fun eachPhotoIsCountedAtItsProvidersDocumentedCost() {
        assertEquals(2_400, ImageLimits.tokensPerPhoto(RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, modelId = "claude")))
        assertEquals(2_200, ImageLimits.tokensPerPhoto(relay("https://api.openai.com/v1")))
        assertEquals(1_100, ImageLimits.tokensPerPhoto(RelayConfig(route = ProviderRoute.GOOGLE_AI_STUDIO_DIRECT)))
        assertEquals(1_100, ImageLimits.tokensPerPhoto(relay("https://generativelanguage.googleapis.com/v1beta/openai")))
        assertEquals(2_300, ImageLimits.tokensPerPhoto(relay("https://api.mistral.ai/v1")))
        assertEquals(2_200, ImageLimits.tokensPerPhoto(relay("https://openrouter.ai/api/v1", "openai/gpt-5.5")))
        assertEquals(1_100, ImageLimits.tokensPerPhoto(relay("https://openrouter.ai/api/v1", "google/gemini-3-pro")))
        // Local and unknown servers: most open vision models use 28 pixel patches, like Anthropic.
        assertEquals(2_400, ImageLimits.tokensPerPhoto(relay("http://10.0.2.2:1234/v1")))
        assertEquals(2_400, ImageLimits.tokensPerPhoto(relay("https://api.groq.com/openai/v1", "meta-models/muse-spark-open")))
    }

    @Test fun openRouterFollowsTheModelFamily() {
        assertEquals(20, ImageLimits.effectiveCap(relay("https://openrouter.ai/api/v1", "anthropic/claude-sonnet")))
        assertEquals(20, ImageLimits.effectiveCap(relay("https://openrouter.ai/api/v1", "google/gemini-2.5-flash")))
        assertEquals(8, ImageLimits.effectiveCap(relay("https://openrouter.ai/api/v1", "mistralai/pixtral")))
        assertEquals(8, ImageLimits.effectiveCap(relay("https://openrouter.ai/api/v1", "openrouter/free")))
    }

    @Test fun anOwnersNumberWinsOverTheProviderDefault() {
        assertEquals(3, ImageLimits.effectiveCap(relay("https://api.openai.com/v1", images = 3)))
        assertEquals(30, ImageLimits.effectiveCap(relay("https://api.mistral.ai/v1", images = 30)))
        assertEquals(ImageLimits.MAX_SETTING, ImageLimits.effectiveCap(relay("https://x.example", images = 5000)))
    }

    @Test fun lookAlikeHostsDoNotGetALargeProvidersLimit() {
        assertEquals(8, ImageLimits.effectiveCap(relay("https://notopenai.com/v1")))
        assertEquals(20, ImageLimits.effectiveCap(relay("https://eu.api.openai.com/v1")))
    }

    @Test fun anAnthropicCompatibleServiceElsewhereIsNotGivenAnthropicsLimit() {
        val other = RelayConfig(route = ProviderRoute.ANTHROPIC_MESSAGES, baseUrl = "https://api.example.com", modelId = "x")
        assertEquals(8, ImageLimits.effectiveCap(other))
    }

    // Planning

    @Test fun photosThatFitAreSentAsTheyAre() {
        val plan = ImageSheetPlanner.plan((1..8).toList(), 8)
        assertEquals((1..8).toList(), plan.singles)
        assertTrue(plan.sheets.isEmpty())
        assertTrue(plan.dropped.isEmpty())
    }

    @Test fun nineOnEightCombinesOnlyTheLastTwo() {
        val plan = ImageSheetPlanner.plan((1..9).toList(), 8)
        assertEquals((1..7).toList(), plan.singles)
        assertEquals(listOf(listOf(8, 9)), plan.sheets)
        assertEquals(8, plan.sentCount)
    }

    @Test fun twentyOnEightUsesFourTileGridsAndKeepsOrder() {
        val plan = ImageSheetPlanner.plan((1..20).toList(), 8)
        assertEquals(8, plan.sentCount)
        assertTrue(plan.sheets.all { it.size <= 4 })
        assertTrue(plan.dropped.isEmpty())
        assertEquals((1..20).toList(), plan.singles + plan.sheets.flatten())
    }

    @Test fun aVeryLargeBatchStepsUpToNineTilesThenDropsTheRest() {
        val fortyFive = ImageSheetPlanner.plan((1..45).toList(), 5)
        assertEquals(5, fortyFive.sentCount)
        assertTrue(fortyFive.sheets.all { it.size <= 9 })
        assertTrue(fortyFive.dropped.isEmpty())
        assertEquals((1..45).toList(), fortyFive.singles + fortyFive.sheets.flatten())

        val tooMany = ImageSheetPlanner.plan((1..50).toList(), 5)
        assertEquals(45, tooMany.singles.size + tooMany.sheets.sumOf { it.size })
        assertEquals((46..50).toList(), tooMany.dropped)
    }

    @Test fun noSlotsMeansNothingIsSent() {
        val plan = ImageSheetPlanner.plan(listOf(1, 2), 0)
        assertEquals(0, plan.sentCount)
        assertEquals(listOf(1, 2), plan.dropped)
    }

    @Test fun gridLayoutStaysWithinTheEdgeAndCellsDoNotOverlap() {
        for (n in 1..9) {
            val layout = ImageSheetPlanner.layout(n)
            assertTrue(layout.width <= ImageSheetPlanner.MAX_EDGE_PX && layout.height <= ImageSheetPlanner.MAX_EDGE_PX)
            assertEquals(n, layout.cells.size)
            for (a in layout.cells.indices) for (b in a + 1 until layout.cells.size) {
                val p = layout.cells[a]
                val q = layout.cells[b]
                val overlap = p.x < q.x + q.width && q.x < p.x + p.width && p.y < q.y + q.height && q.y < p.y + p.height
                assertFalse("cells $a and $b overlap for $n", overlap)
            }
            layout.cells.forEach { c -> assertTrue(c.x + c.width <= layout.width && c.y + c.height <= layout.height) }
        }
        assertEquals(2, ImageSheetPlanner.layout(4).columns)
        assertEquals(3, ImageSheetPlanner.layout(6).columns)
        assertEquals(2, ImageSheetPlanner.layout(6).rows)
    }

    @Test fun gridLayoutNeverExceedsARequestedSmallEdge() {
        val grid = ImageSheetPlanner.layout(count = 4, maxEdge = 32, gap = 8)
        assertEquals(32, grid.width)
        assertEquals(32, grid.height)
        assertEquals(4, grid.cells.size)
        assertTrue(grid.cells.all { it.width == 4 && it.height == 4 })
        val tight = ImageSheetPlanner.layout(count = 4, maxEdge = 26, gap = 8)
        assertEquals(26, tight.width)
        assertTrue(tight.cells.all { it.width == 1 && it.height == 1 })
    }

    @Test fun gridRejectsImpossibleSizesAndOverflowingGaps() {
        for ((edge, gap) in listOf(25 to 8, 32 to -1, Int.MAX_VALUE to Int.MAX_VALUE)) {
            assertTrue(
                "edge=$edge gap=$gap",
                runCatching { ImageSheetPlanner.layout(count = 4, maxEdge = edge, gap = gap) }
                    .exceptionOrNull() is IllegalArgumentException
            )
        }
    }

    @Test fun fitInsideCentresWithoutStretching() {
        val cell = ImageSheetPlanner.Cell(10, 10, 100, 100)
        val wide = ImageSheetPlanner.fitInside(400, 200, cell)
        assertEquals(100, wide.width)
        assertEquals(50, wide.height)
        assertEquals(35, wide.y)
        val tall = ImageSheetPlanner.fitInside(100, 400, cell)
        assertEquals(25, tall.width)
        assertEquals(47, tall.x)
    }

    @Test fun theNoteNamesWhichPhotosAreInEachGrid() {
        val note = ImageSheetPlanner.note(totalPhotos = 9, singles = 7, sheetSizes = listOf(2), droppedCount = 0)
        assertTrue(note.contains("Photos 1 to 7 are attached as they are"))
        assertTrue(note.contains("photos 8 to 9"))
        assertEquals("", ImageSheetPlanner.note(3, 3, emptyList(), 0))
        assertTrue(ImageSheetPlanner.note(4, 1, listOf(3), 0).startsWith("[Pagoda note: Photo 1 is attached as it is."))
    }

    @Test fun aPartOfALargerSetIsNumberedFromWhereItStarts() {
        val note = ImageSheetPlanner.note(totalPhotos = 20, singles = 4, sheetSizes = listOf(4, 4), droppedCount = 0,
            firstNumber = 21)
        assertTrue(note.contains("Photos 21 to 24 are attached as they are"))
        assertTrue(note.contains("photos 25 to 28; photos 29 to 32"))
        assertTrue(ImageSheetPlanner.note(5, 1, listOf(4), 0, firstNumber = 41).contains("Photo 41 is attached as it is."))
    }

    @Test fun leftOutPhotosAreCoveredWhenNotesCameFirst() {
        val covered = ImageSheetPlanner.note(100, 0, List(8) { 9 }, 28, notesCoverAll = true)
        assertTrue(covered.contains("The last 28 of the 100 photos aren't attached again; the notes above cover them."))
        assertFalse(covered.contains("could not be included"))
        assertTrue(ImageSheetPlanner.note(100, 0, List(8) { 9 }, 28).contains("28 more of the 100 photos could not be included."))
    }

    @Test fun trayTextExplainsTheGridsInPlainWords() {
        assertEquals(
            "12 photos. Each request fits up to 8, so photos 5 to 12 will go in 4 numbered grids.",
            stagedOverLimitText(12, 8, 4, 4, 0)
        )
        assertTrue(stagedOverLimitText(50, 5, 0, 5, 5).contains("5 more won't fit"))
        listOf(stagedOverLimitText(12, 8, 4, 4, 0), stagedOverLimitText(50, 5, 0, 5, 5)).forEach { text ->
            assertFalse(text.contains("!") || text.contains("—") || text.contains("–") || text.contains("·"))
        }
    }

    // Shrinking before sending

    @Test fun largeOrSidewaysOrUnusualPhotosAreShrunkButSmallOnesGoUnchanged() {
        assertFalse(ImageSendSizing.needsReencode(400_000, 1080, 1440, "image/jpeg", rotatedOrFlipped = false))
        assertFalse(ImageSendSizing.needsReencode(900_000, 1080, 1568, "image/png", rotatedOrFlipped = false))
        assertTrue(ImageSendSizing.needsReencode(4_000_000, 4000, 3000, "image/jpeg", rotatedOrFlipped = false))
        assertTrue(ImageSendSizing.needsReencode(400_000, 1600, 1200, "image/jpeg", rotatedOrFlipped = false))
        assertTrue(ImageSendSizing.needsReencode(400_000, 800, 600, "image/jpeg", rotatedOrFlipped = true))
        assertTrue(ImageSendSizing.needsReencode(400_000, 800, 600, "image/heic", rotatedOrFlipped = false))
        // Unreadable size: send the original rather than fail.
        assertFalse(ImageSendSizing.needsReencode(4_000_000, 0, 0, "image/jpeg", rotatedOrFlipped = false))
    }

    @Test fun fitWithinKeepsAspectAndNeverEnlarges() {
        assertEquals(1568 to 1176, ImageSendSizing.fitWithin(4000, 3000))
        assertEquals(882 to 1568, ImageSendSizing.fitWithin(2250, 4000))
        assertEquals(800 to 600, ImageSendSizing.fitWithin(800, 600))
    }

    // The packed request

    private class FakeComposer(
        private val onCompose: ((callIndex: Int) -> Unit)? = null
    ) : ImageSheetComposer {
        val made = mutableListOf<Pair<List<String>, Int>>()
        val discarded = mutableListOf<String>()
        override suspend fun compose(
            items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
        ): AttachmentManifestItem {
            onCompose?.invoke(made.size + 1)
            made += items.map { it.id } to firstNumber
            return AttachmentManifestItem("sheet${made.size}", "grid", "image/jpeg", 1L, "file:/cache/sheet${made.size}.jpg")
        }
        override fun discard(item: AttachmentManifestItem) { discarded += item.id }
    }

    private fun request(messages: List<ChatMessage>, omitted: Set<String> = emptySet()) = ChatDispatchRequest(
        correlationId = "c", messages = messages, attachments = messages.flatMap { it.attachments }
            .filter { it.id !in omitted }, omittedAttachmentIds = omitted
    )

    @Test fun overflowPhotosGoIntoNumberedGridsAndTheModelIsTold() = runTest {
        val composer = FakeComposer()
        val photos = (1..10).map(::image)
        val packed = DispatchImagePacker(composer).pack(request(listOf(user("u", "Compare these", photos))), 8)
        val sent = packed.request.messages.single()
        assertEquals(listOf("p1", "p2", "p3", "p4", "p5", "p6", "p7", "sheet1"), sent.attachments.map { it.id })
        assertEquals(listOf(listOf("p8", "p9", "p10") to 8), composer.made)
        assertTrue(sent.content.startsWith("Compare these\n\n[Pagoda note:"))
        assertTrue(sent.content.contains("photos 8 to 10."))
        assertEquals(sent.attachments.map { it.id }, packed.request.attachments.map { it.id })
        assertTrue(packed.request.omittedAttachmentIds.isEmpty())
        DispatchImagePacker(composer).discard(packed)
        assertEquals(listOf("sheet1"), composer.discarded)
    }

    @Test fun earlierPhotosMakeRoomBeforeTheSentMessageIsCombined() = runTest {
        val composer = FakeComposer()
        val history = listOf(user("old", "Before", (1..3).map(::image)), user("u", "Now", (4..9).map(::image)))
        val packed = DispatchImagePacker(composer).pack(request(history), 8)
        // 3 earlier + 6 new = 9 > 8: the oldest earlier photo makes room, and nothing new is combined.
        assertTrue(composer.made.isEmpty())
        assertEquals(setOf("p1"), packed.request.omittedAttachmentIds)
        assertEquals((4..9).map { "p$it" }, packed.request.messages.last().attachments.map { it.id })
        assertEquals("Now", packed.request.messages.last().content)
    }

    @Test fun aRequestWithinTheLimitIsUntouched() = runTest {
        val composer = FakeComposer()
        val original = request(listOf(user("u", "Hi", (1..3).map(::image))))
        val packed = DispatchImagePacker(composer).pack(original, 8)
        assertTrue(packed.request === original)
        assertTrue(packed.temporary.isEmpty())
    }

    @Test fun aFailedGridIsReportedInsteadOfMisnumbered() = runTest {
        val failing = object : ImageSheetComposer {
            override suspend fun compose(
                items: List<AttachmentManifestItem>, firstNumber: Int, onUnreadable: (String) -> Unit
            ): AttachmentManifestItem? = null
            override fun discard(item: AttachmentManifestItem) = Unit
        }
        val packed = DispatchImagePacker(failing).pack(request(listOf(user("u", "", (1..9).map(::image)))), 8)
        val sent = packed.request.messages.single()
        assertEquals((1..7).map { "p$it" }, sent.attachments.map { it.id })
        assertEquals("[Pagoda note: photos 8 to 9 could not be attached. Do not guess at missing photos.]", sent.content)
        assertEquals(setOf("p8", "p9"), packed.request.omittedAttachmentIds)
    }

    @Test fun textOnlyFollowUpDoesNotRepackEarlierMessageWithOverflowPhotos() = runTest {
        val composer = FakeComposer()
        val history = listOf(
            user("old", "Compare these", (1..10).map(::image)),
            user("followUp", "Which one is sharpest?", emptyList())
        )
        val packed = DispatchImagePacker(composer).pack(request(history), 8)
        assertTrue(composer.made.isEmpty())
        assertTrue(packed.temporary.isEmpty())
        assertEquals("Compare these", packed.request.messages[0].content)
        assertEquals("Which one is sharpest?", packed.request.messages[1].content)
        assertEquals(setOf("p1", "p2"), packed.request.omittedAttachmentIds)
        assertEquals((3..10).map { "p$it" }, packed.request.attachments.map { it.id })
        assertTrue(packed.request.attachments.size <= 8)
    }

    @Test fun textOnlyFollowUpDropsOldestAcrossMultipleEarlierMessages() = runTest {
        val composer = FakeComposer()
        val history = listOf(
            user("old1", "Batch 1", (1..5).map(::image)),
            user("old2", "Batch 2", (6..11).map(::image)),
            user("followUp", "Summarize all", emptyList())
        )
        val packed = DispatchImagePacker(composer).pack(request(history), 8)
        assertTrue(composer.made.isEmpty())
        assertTrue(packed.temporary.isEmpty())
        assertEquals("Batch 1", packed.request.messages[0].content)
        assertEquals("Batch 2", packed.request.messages[1].content)
        assertEquals("Summarize all", packed.request.messages[2].content)
        assertEquals(setOf("p1", "p2", "p3"), packed.request.omittedAttachmentIds)
        assertEquals((4..11).map { "p$it" }, packed.request.attachments.map { it.id })
        assertTrue(packed.request.attachments.size <= 8)
    }

    @Test fun cancellationDuringSecondGridDiscardsFirstGridAndRethrowsSameCancellation() = runTest {
        val cancellation = CancellationException("user stopped send")
        val composer = FakeComposer { call -> if (call == 2) throw cancellation }
        val photos = (1..12).map(::image)
        val original = request(listOf(user("u", "Compare these", photos)))
        val thrown = try {
            DispatchImagePacker(composer).pack(original, 8)
            null
        } catch (e: CancellationException) {
            e
        }
        assertSame(cancellation, thrown)
        assertEquals(listOf("sheet1"), composer.discarded)
        assertEquals((1..12).map { "p$it" }, original.messages.single().attachments.map { it.id })
        assertEquals((1..12).map { "p$it" }, original.attachments.map { it.id })
    }

    @Test fun unexpectedFailureDuringSecondGridDiscardsFirstGridAndRethrows() = runTest {
        val failure = IllegalStateException("compose failed")
        val composer = FakeComposer { call -> if (call == 2) throw failure }
        val photos = (1..12).map(::image)
        val original = request(listOf(user("u", "Compare these", photos)))
        val thrown = try {
            DispatchImagePacker(composer).pack(original, 8)
            null
        } catch (e: IllegalStateException) {
            e
        }
        assertSame(failure, thrown)
        assertEquals(listOf("sheet1"), composer.discarded)
        assertEquals((1..12).map { "p$it" }, original.messages.single().attachments.map { it.id })
        assertEquals((1..12).map { "p$it" }, original.attachments.map { it.id })
    }
}
