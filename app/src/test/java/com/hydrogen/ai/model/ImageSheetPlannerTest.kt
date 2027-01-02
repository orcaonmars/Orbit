package com.hydrogen.ai.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

/** Exact plans, grid geometry and wording for photos that don't fit one request. */
class ImageSheetPlannerTest {

    @Test fun negativeSlotsDropEverything() {
        val plan = ImageSheetPlanner.plan(listOf("a", "b"), -1)
        assertTrue(plan.singles.isEmpty())
        assertTrue(plan.sheets.isEmpty())
        assertEquals(listOf("a", "b"), plan.dropped)
        assertEquals(0, plan.sentCount)
    }

    @Test fun noPhotosGiveAnEmptyPlan() {
        val plan = ImageSheetPlanner.plan(emptyList<Int>(), 3)
        assertTrue(plan.singles.isEmpty())
        assertTrue(plan.sheets.isEmpty())
        assertTrue(plan.dropped.isEmpty())
        assertEquals(0, plan.sentCount)
    }

    @Test fun oneSlotTakesASingleFourTileSheet() {
        val plan = ImageSheetPlanner.plan((1..4).toList(), 1)
        assertTrue(plan.singles.isEmpty())
        assertEquals(listOf((1..4).toList()), plan.sheets)
        assertTrue(plan.dropped.isEmpty())
        assertEquals(1, plan.sentCount)
    }

    @Test fun oneSlotStepsUpToSixTilesForFivePhotos() {
        val plan = ImageSheetPlanner.plan((1..5).toList(), 1)
        assertTrue(plan.singles.isEmpty())
        assertEquals(listOf((1..5).toList()), plan.sheets)
        assertTrue(plan.dropped.isEmpty())
    }

    @Test fun oneSlotDropsWhatANineTileSheetCannotHold() {
        val plan = ImageSheetPlanner.plan((1..10).toList(), 1)
        assertTrue(plan.singles.isEmpty())
        assertEquals(listOf((1..9).toList()), plan.sheets)
        assertEquals(listOf(10), plan.dropped)
        assertEquals(1, plan.sentCount)
    }

    @Test fun sheetsAreFilledEvenlyWithLargerOnesFirst() {
        val plan = ImageSheetPlanner.plan((1..11).toList(), 3)
        assertTrue(plan.singles.isEmpty())
        assertEquals(listOf(listOf(1, 2, 3, 4), listOf(5, 6, 7, 8), listOf(9, 10, 11)), plan.sheets)
        assertTrue(plan.dropped.isEmpty())
    }

    @Test fun leftoverSlotsStillCarryPhotosAsTheyAre() {
        val plan = ImageSheetPlanner.plan((1..6).toList(), 4)
        assertEquals(listOf(1, 2, 3), plan.singles)
        assertEquals(listOf(listOf(4, 5, 6)), plan.sheets)
        assertTrue(plan.dropped.isEmpty())
        assertEquals(4, plan.sentCount)
    }

    @Test fun sixTileSheetsLeaveRoomForOneSingle() {
        val plan = ImageSheetPlanner.plan((1..40).toList(), 8)
        assertEquals(listOf(1), plan.singles)
        assertEquals(
            listOf((2..7).toList(), (8..13).toList(), (14..19).toList(), (20..25).toList(),
                (26..30).toList(), (31..35).toList(), (36..40).toList()),
            plan.sheets
        )
        assertTrue(plan.dropped.isEmpty())
        assertEquals(8, plan.sentCount)
    }

    @Test fun planWorksForAnyItemType() {
        val plan = ImageSheetPlanner.plan(listOf("a", "b", "c"), 2)
        assertEquals(listOf("a"), plan.singles)
        assertEquals(listOf(listOf("b", "c")), plan.sheets)
    }

    @Test fun oneTileFillsTheWholeSheetInsideTheGap() {
        val layout = ImageSheetPlanner.layout(1)
        assertEquals(1, layout.columns)
        assertEquals(1, layout.rows)
        assertEquals(1568, layout.width)
        assertEquals(1568, layout.height)
        assertEquals(listOf(ImageSheetPlanner.Cell(8, 8, 1552, 1552)), layout.cells)
    }

    @Test fun zeroTilesIsTreatedAsOne() {
        assertEquals(ImageSheetPlanner.layout(1), ImageSheetPlanner.layout(0))
    }

    @Test fun fourTilesSitInATwoByTwoGrid() {
        val layout = ImageSheetPlanner.layout(4)
        assertEquals(1568, layout.width)
        assertEquals(1568, layout.height)
        assertEquals(
            listOf(
                ImageSheetPlanner.Cell(8, 8, 772, 772),
                ImageSheetPlanner.Cell(788, 8, 772, 772),
                ImageSheetPlanner.Cell(8, 788, 772, 772),
                ImageSheetPlanner.Cell(788, 788, 772, 772)
            ),
            layout.cells
        )
    }

    @Test fun fiveTilesUseThreeColumnsAndAShorterSheet() {
        val layout = ImageSheetPlanner.layout(5)
        assertEquals(3, layout.columns)
        assertEquals(2, layout.rows)
        assertEquals(1568, layout.width)
        assertEquals(1048, layout.height)
        assertEquals(5, layout.cells.size)
        assertEquals(ImageSheetPlanner.Cell(528, 528, 512, 512), layout.cells[4])
    }

    @Test fun noGapPacksTilesEdgeToEdge() {
        val layout = ImageSheetPlanner.layout(count = 3, maxEdge = 100, gap = 0)
        assertEquals(2, layout.columns)
        assertEquals(2, layout.rows)
        assertEquals(100, layout.width)
        assertEquals(100, layout.height)
        assertEquals(
            listOf(
                ImageSheetPlanner.Cell(0, 0, 50, 50),
                ImageSheetPlanner.Cell(50, 0, 50, 50),
                ImageSheetPlanner.Cell(0, 50, 50, 50)
            ),
            layout.cells
        )
    }

    @Test fun aNegativeGapIsRejected() {
        try {
            ImageSheetPlanner.layout(count = 4, gap = -1)
            fail("expected IllegalArgumentException")
        } catch (expected: IllegalArgumentException) {
        }
    }

    @Test fun fitInsideCentresAWideImageVertically() {
        val cell = ImageSheetPlanner.Cell(8, 8, 100, 100)
        assertEquals(ImageSheetPlanner.Cell(8, 33, 100, 50), ImageSheetPlanner.fitInside(200, 100, cell))
    }

    @Test fun fitInsideScalesASmallImageUpToTheCell() {
        val cell = ImageSheetPlanner.Cell(8, 8, 100, 100)
        assertEquals(ImageSheetPlanner.Cell(33, 8, 50, 100), ImageSheetPlanner.fitInside(10, 20, cell))
    }

    @Test fun fitInsideKeepsAVeryThinImageAtLeastOnePixel() {
        val cell = ImageSheetPlanner.Cell(0, 0, 100, 100)
        assertEquals(ImageSheetPlanner.Cell(0, 49, 100, 1), ImageSheetPlanner.fitInside(400, 1, cell))
    }

    @Test fun fitInsideReturnsTheCellForUnknownSizes() {
        val cell = ImageSheetPlanner.Cell(4, 6, 80, 60)
        assertEquals(cell, ImageSheetPlanner.fitInside(0, 100, cell))
        assertEquals(cell, ImageSheetPlanner.fitInside(100, -1, cell))
    }

    @Test fun noteIsEmptyWhenNothingIsCombinedOrLeftOut() {
        assertEquals("", ImageSheetPlanner.note(totalPhotos = 5, singles = 5, sheetSizes = emptyList(), droppedCount = 0))
    }

    @Test fun noteSpellsOutEveryRangeExactly() {
        val expected = "[Pagoda note: Photos 1 to 7 are attached as they are. The other photos are combined into " +
            "numbered grid images, to stay within this service's image limit: photos 8 to 9. Each grid tile shows " +
            "its photo number in the corner.]"
        assertEquals(expected, ImageSheetPlanner.note(totalPhotos = 9, singles = 7, sheetSizes = listOf(2), droppedCount = 0))
    }

    @Test fun aOnePhotoSheetIsNamedInTheSingular() {
        val note = ImageSheetPlanner.note(totalPhotos = 3, singles = 1, sheetSizes = listOf(1, 1), droppedCount = 0)
        assertTrue(note, note.startsWith("[Pagoda note: Photo 1 is attached as it is. "))
        assertTrue(note, note.contains("image limit: photo 2; photo 3. Each grid tile"))
    }

    @Test fun withNoSinglesTheNoteStartsWithTheGrids() {
        val expected = "[Pagoda note: The other photos are combined into numbered grid images, to stay within this " +
            "service's image limit: photos 11 to 14; photos 15 to 17. Each grid tile shows its photo number in " +
            "the corner.]"
        assertEquals(expected, ImageSheetPlanner.note(30, 0, listOf(4, 3), 0, firstNumber = 11))
    }

    @Test fun aNoteForOnlyLeftOutPhotosSaysHowMany() {
        assertEquals("[Pagoda note: 28 more of the 100 photos could not be included.]",
            ImageSheetPlanner.note(totalPhotos = 100, singles = 8, sheetSizes = emptyList(), droppedCount = 28))
        assertEquals("[Pagoda note: The last 3 of the 10 photos aren't attached again; the notes above cover them.]",
            ImageSheetPlanner.note(10, 7, emptyList(), 3, notesCoverAll = true))
    }

    @Test fun gridsAndLeftOutPhotosShareOneNote() {
        val note = ImageSheetPlanner.note(100, 0, listOf(9), 3, notesCoverAll = true)
        assertTrue(note, note.endsWith(
            "in the corner. The last 3 of the 100 photos aren't attached again; the notes above cover them.]"))
        assertEquals(1, Regex("""\[Pagoda note:""").findAll(note).count())
    }
}
