package com.copyacgn.ui.reader

import kotlin.test.Test
import kotlin.test.assertEquals

class ChineseConverterTest {
    @Test
    fun convertsCommonTraditionalNovelPhrases() {
        assertEquals("头发", ChineseConverter.toSimplified("頭髮"))
        assertEquals("发展", ChineseConverter.toSimplified("發展"))
        assertEquals("后台", ChineseConverter.toSimplified("後臺"))
        assertEquals("轻小说", ChineseConverter.toSimplified("輕小說"))
        assertEquals("这里有一本漫画", ChineseConverter.toSimplified("這裡有一本漫畫"))
    }

    @Test
    fun preservesTextLengthSoReadingAnchorsRemainValid() {
        val source = "頭髮與發展，這裡的內容會保留原始字元位置。"
        val converted = ChineseConverter.toSimplified(source)
        assertEquals(source.length, converted.length)
    }

    @Test
    fun disabledConversionReturnsOriginalText() {
        val source = "這是繁體中文"
        assertEquals(source, ChineseConverter.toSimplified(source, enabled = false))
    }

    @Test
    fun convertsCharactersOutsidePhraseTable() {
        assertEquals("考试", ChineseConverter.toSimplified("考試"))
        assertEquals("面临", ChineseConverter.toSimplified("面臨"))
        assertEquals("线索", ChineseConverter.toSimplified("線索"))
    }

    @Test
    fun usesStandardOpenCcPhraseAndCharacterPriority() {
        assertEquals("头发", ChineseConverter.toSimplified("頭髮"))
        assertEquals("发展", ChineseConverter.toSimplified("發展"))
        assertEquals("干净", ChineseConverter.toSimplified("乾淨"))
        assertEquals("乾坤", ChineseConverter.toSimplified("乾坤"))
        assertEquals("台湾平台", ChineseConverter.toSimplified("臺灣平臺"))
        assertEquals("了解", ChineseConverter.toSimplified("瞭解"))
    }

    @Test
    fun lengthPreservingNovelConversionDoesNotMoveUtf16Anchors() {
        val source = "頭髮與乾淨的臺灣故事"
        val converted = ChineseConverter.toSimplified(source, preserveUtf16Length = true)
        assertEquals(source.length, converted.length)
        assertEquals("头发与干净的台湾故事", converted)
    }

}
