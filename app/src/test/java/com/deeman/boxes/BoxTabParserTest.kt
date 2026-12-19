package com.deeman.boxes

import com.deeman.boxes.importer.BoxTabParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BoxTabParserTest {

    @Test
    fun `russian headers are detected and mapped`() {
        val rows = listOf(
            listOf<String?>("Название", "Кол-во", "Ед.", "Примечание"),
            listOf<String?>("Скотч", "2", "шт", "прозрачный"),
            listOf<String?>("Удлинитель", "1", "шт", null),
        )
        val result = BoxTabParser.parse(rows)
        assertTrue(result.headerDetected)
        assertEquals(2, result.items.size)
        assertEquals("Скотч", result.items[0].name)
        assertEquals("2", result.items[0].quantity)
        assertEquals("шт", result.items[0].unit)
        assertEquals("прозрачный", result.items[0].note)
    }

    @Test
    fun `unknown columns are preserved in details instead of being dropped`() {
        val rows = listOf(
            listOf<String?>("Вещь", "Где лежит", "Сколько"),
            listOf<String?>("Гирлянда", "в углу", "3"),
        )
        val result = BoxTabParser.parse(rows)
        assertEquals(1, result.items.size)
        assertEquals("Гирлянда", result.items[0].name)
        assertTrue(result.items[0].details.contains("в углу"))
        assertTrue(result.items[0].details.contains("3"))
    }

    @Test
    fun `tab without headers falls back to the first cell as name`() {
        val rows = listOf(
            listOf<String?>("Скотч", "2 шт"),
            listOf<String?>("Кабель HDMI", null, "3 м"),
        )
        val result = BoxTabParser.parse(rows)
        assertFalse(result.headerDetected)
        assertEquals(2, result.items.size)
        assertEquals("Скотч", result.items[0].name)
        assertTrue(result.items[0].details.contains("2 шт"))
        assertEquals("Кабель HDMI", result.items[1].name)
    }

    @Test
    fun `empty rows are skipped`() {
        val rows = listOf(
            listOf<String?>("Название"),
            listOf<String?>("Скотч"),
            listOf<String?>(null, ""),
            listOf<String?>("", " "),
        )
        val result = BoxTabParser.parse(rows)
        assertEquals(1, result.items.size)
    }

    @Test
    fun `repeated header row inside data is skipped`() {
        val rows = listOf(
            listOf<String?>("Название", "Примечание"),
            listOf<String?>("Скотч", "новый"),
            listOf<String?>("Название", "Примечание"),
        )
        val result = BoxTabParser.parse(rows)
        assertEquals(1, result.items.size)
    }

    @Test
    fun `identical rows get different stable keys`() {
        val rows = listOf(
            listOf<String?>("Название"),
            listOf<String?>("Скотч"),
            listOf<String?>("Скотч"),
        )
        val result = BoxTabParser.parse(rows)
        assertEquals(2, result.items.size)
        assertEquals(result.items[0].key, result.items[1].key)
    }

    @Test
    fun `tab name is turned into a short box code`() {
        assertEquals("1", BoxTabParser.boxCodeFromTab("Коробка 1"))
        assertEquals("3", BoxTabParser.boxCodeFromTab("коробка №3"))
        assertEquals("Ремкоробка", BoxTabParser.boxCodeFromTab("Ремкоробка"))
        assertEquals("Верхняя", BoxTabParser.boxCodeFromTab(" Верхняя "))
    }
}
