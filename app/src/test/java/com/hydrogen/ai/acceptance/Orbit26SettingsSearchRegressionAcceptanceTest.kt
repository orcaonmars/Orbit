package com.hydrogen.ai.acceptance

import com.hydrogen.ai.model.SettingsSearch
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class Orbit26SettingsSearchRegressionAcceptanceTest {

    /** Each row is one settings destination: title, description, section. Results keep catalog order. */
    private fun visibleTitles(query: String, rows: List<List<String>>): List<String> =
        rows.filter { SettingsSearch.matches(query, *it.toTypedArray()) }.map { it.first() }

    @Test
    fun hangulWordQueriesMatchSettingsLabelsAndRejectSharedFirstSyllableWord() {
        assertTrue(SettingsSearch.matches("설정", "앱 설정"))
        assertTrue(SettingsSearch.matches("앱 설정", "앱 설정"))
        assertTrue(SettingsSearch.matches("앱설정", "앱 설정"))
        // 설정 (settings) and 설명 (description) share 설 but diverge after its final consonant.
        assertFalse(SettingsSearch.matches("설정", "설명"))
        assertFalse(SettingsSearch.matches("설명", "앱 설정"))
    }

    @Test
    fun hangulImeCompositionStagesNarrowCatalogInOrder() {
        val labels = listOf("화면", "설정", "설명", "선택")
        fun shown(query: String) = labels.filter {
            SettingsSearch.matchesComposing(query, 0, query.length, it)
        }

        // Active composition is explicit; plain String queries represent committed text.
        // Stages a Korean IME displays while typing 설정: ㅅ, 서, 설, 설ㅈ, 설저, 설정.
        assertEquals(listOf("설정", "설명", "선택"), shown("\u3145"))
        assertEquals(listOf("설정", "설명", "선택"), shown("서"))
        assertEquals(listOf("설정", "설명"), shown("설"))
        assertEquals(listOf("설정"), shown("설\u3148"))
        assertEquals(listOf("설정"), shown("설저"))
        assertEquals(listOf("설정"), shown("설정"))
    }

    @Test
    fun conjoiningJamoInputAndPrecomposedHangulAreInterchangeable() {
        val seoljeongJamo = "\u1109\u1165\u11AF\u110C\u1165\u11BC"
        val aepJamo = "\u110B\u1162\u11B8"
        val seolmyeongJamo = "\u1109\u1165\u11AF\u1106\u1167\u11BC"

        assertTrue(SettingsSearch.matches(seoljeongJamo, "앱 설정"))
        assertTrue(SettingsSearch.matches("설정", "$aepJamo $seoljeongJamo"))
        assertFalse(SettingsSearch.matches(seolmyeongJamo, "설정"))
    }

    @Test
    fun hangulSyllableMissingFinalConsonantInsideWordDoesNotMatch() {
        assertTrue(SettingsSearch.matches("설", "설정"))
        assertTrue(SettingsSearch.matches("정", "설정"))
        assertFalse(SettingsSearch.matches("서정", "설정"))
        assertFalse(SettingsSearch.matches("선", "설정"))
        assertFalse(SettingsSearch.matches("정설", "설정"))
    }

    @Test
    fun koreanCatalogResolvesCompoundSectionsAndFullwidthApiQueriesInCatalogOrder() {
        val rows = listOf(
            listOf("화면", "테마와 글자 크기", "환경설정"),
            listOf("앱 설정", "알림과 언어", "일반"),
            listOf("API 키", "모델 연결", "연결"),
            listOf("설명", "도움말", "정보")
        )

        assertEquals(listOf("화면", "앱 설정"), visibleTitles("설정", rows))
        assertEquals(listOf("API 키"), visibleTitles("\uFF21\uFF30\uFF29\u3000키", rows))
        assertEquals(listOf("API 키"), visibleTitles("api키", rows))
        assertEquals(listOf("API 키"), visibleTitles("연결 모델", rows))
        assertEquals(listOf("설명"), visibleTitles("정보", rows))
        assertEquals(visibleTitles("설정", rows), visibleTitles("설정", rows))
    }

    @Test
    fun katakanaMiddleDotLabelMatchesQueriesWithDotSpaceOrNothing() {
        val label = "テキスト・読み上げ"

        assertTrue(SettingsSearch.matches("テキスト・読み上げ", label))
        assertTrue(SettingsSearch.matches("テキスト\uFF65読み上げ", label))
        assertTrue(SettingsSearch.matches("テキスト 読み上げ", label))
        assertTrue(SettingsSearch.matches("テキスト読み上げ", label))
        assertTrue(SettingsSearch.matches("読み上げ", label))
        assertFalse(SettingsSearch.matches("テキスト読み上げ", "読み上げ速度"))
    }

    @Test
    fun mathematicalBoldQueryFoldsToPlainLatinSettingsLabel() {
        val boldApi = "\uD835\uDC00\uD835\uDC0F\uD835\uDC08"
        val boldKeys = "\uD835\uDC24\uD835\uDC1E\uD835\uDC32\uD835\uDC2C"

        assertTrue(SettingsSearch.matches(boldApi, "Connections", "Models and API keys"))
        assertTrue(SettingsSearch.matches("$boldApi $boldKeys", "Connections", "Models and API keys"))
        assertFalse(SettingsSearch.matches(boldApi, "Appearance", "Theme and text size"))
    }
}
