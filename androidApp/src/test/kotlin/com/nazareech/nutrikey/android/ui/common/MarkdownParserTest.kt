package com.nazareech.nutrikey.android.ui.common

import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MarkdownParserTest {

    @Test
    fun parsesHeadingsNestedBulletsNumberedListsDividersAndParagraphs() {
        val sample = """
            # Тижневий огляд
            ## Підсумок
            ### Деталі

            * **Калорії:** 804 ккал
              * *Разом:* ~275 ккал
            - Вода: 2200 мл

            1. Додайте більше білка
            2. Підтримуйте водний баланс

            ---

            Чудова динаміка за тиждень!
        """.trimIndent()

        val blocks = parseMarkdownBlocks(sample)
        assertEquals(
            listOf(
                MarkdownBlock.Heading(1, "Тижневий огляд"),
                MarkdownBlock.Heading(2, "Підсумок"),
                MarkdownBlock.Heading(3, "Деталі"),
                MarkdownBlock.BulletItem(0, "**Калорії:** 804 ккал"),
                MarkdownBlock.BulletItem(1, "*Разом:* ~275 ккал"),
                MarkdownBlock.BulletItem(0, "Вода: 2200 мл"),
                MarkdownBlock.NumberedItem(0, "1", "Додайте більше білка"),
                MarkdownBlock.NumberedItem(0, "2", "Підтримуйте водний баланс"),
                MarkdownBlock.Divider,
                MarkdownBlock.Paragraph("Чудова динаміка за тиждень!"),
            ),
            blocks,
        )
    }

    @Test
    fun parsesInlineBoldItalicBoldItalicCodeAndCombinations() {
        val boldLabel = parseMarkdownInline("**Калорії:** 804 ккал")
        assertEquals("Калорії: 804 ккал", boldLabel.text)
        assertTrue(
            boldLabel.spanStyles.any {
                it.start == 0 && it.end == 8 && it.item.fontWeight == FontWeight.Bold
            },
        )

        val italicLabel = parseMarkdownInline("*Разом:* ~275 ккал")
        assertEquals("Разом: ~275 ккал", italicLabel.text)
        assertTrue(
            italicLabel.spanStyles.any {
                it.start == 0 && it.end == 6 && it.item.fontStyle == FontStyle.Italic
            },
        )

        val combined = parseMarkdownInline("__Жирний__ і _курсив_ та ***обидва*** плюс `log_meal`")
        assertEquals("Жирний і курсив та обидва плюс log_meal", combined.text)
        assertTrue(combined.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(combined.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
        assertTrue(
            combined.spanStyles.any {
                it.item.fontWeight == FontWeight.Bold && it.item.fontStyle == FontStyle.Italic
            },
        )
        assertTrue(combined.spanStyles.any { it.item.fontFamily == FontFamily.Monospace })

        val nestedTrailing = parseMarkdownInline("**Разом: *~275***")
        assertEquals("Разом: ~275", nestedTrailing.text)
        assertTrue(nestedTrailing.spanStyles.any { it.item.fontWeight == FontWeight.Bold })
        assertTrue(nestedTrailing.spanStyles.any { it.item.fontStyle == FontStyle.Italic })
    }

    @Test
    fun fallsBackSafelyOnUnclosedMarkersAndSnakeCaseIdentifiers() {
        val unclosed = parseMarkdownInline("Ціна 5 * 3 = 15 і **незакритий та `код")
        assertEquals("Ціна 5 * 3 = 15 і **незакритий та `код", unclosed.text)
        assertTrue(unclosed.spanStyles.isEmpty())

        val snakeCase = parseMarkdownInline("Викликано tool_call_name для user_profile")
        assertEquals("Викликано tool_call_name для user_profile", snakeCase.text)
        assertTrue(snakeCase.spanStyles.isEmpty())
    }
}
