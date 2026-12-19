package com.deeman.boxes

import com.deeman.boxes.core.Timestamps
import com.deeman.boxes.remote.SheetSchema
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SheetSchemaTest {

    @Test
    fun `box row is parsed with stable id and timestamp`() {
        val row = listOf(
            "11111111-2222-3333-4444-555555555555",
            "1",
            "Инструменты",
            "Гараж",
            "полка 2",
            "2024-12-01T10:00:00Z",
        )
        val parsed = SheetSchema.parseBoxRow(row, rowNumber = 2)
        assertNotNull(parsed)
        assertEquals("11111111-2222-3333-4444-555555555555", parsed!!.id)
        assertEquals("1", parsed.code)
        assertEquals("Инструменты", parsed.name)
        assertEquals("Гараж", parsed.location)
        assertEquals(2, parsed.rowNumber)
        assertEquals(Timestamps.parse("2024-12-01T10:00:00Z"), parsed.updatedAt)
    }

    @Test
    fun `header row is not treated as data`() {
        val header = SheetSchema.BOX_HEADERS.map { it as String? }
        assertTrue(SheetSchema.isHeaderRow(header))
        assertNull(SheetSchema.parseBoxRow(header, 1))
    }

    @Test
    fun `rows without a valid id are skipped instead of corrupting the database`() {
        assertNull(SheetSchema.parseBoxRow(listOf("", "1", "Коробка"), 2))
        assertNull(SheetSchema.parseBoxRow(listOf("ID", "1", "Коробка"), 2))
        assertNull(SheetSchema.parseBoxRow(listOf("случайный текст", "1"), 2))
    }

    @Test
    fun `item row keeps all optional fields`() {
        val row = listOf(
            "11111111-2222-3333-4444-555555555556",
            "11111111-2222-3333-4444-555555555555",
            "Скотч",
            "2",
            "шт",
            "прозрачный 48 мм",
            "лежит сверху",
            "2025-01-02T03:04:05Z",
        )
        val parsed = SheetSchema.parseItemRow(row, rowNumber = 7)
        assertNotNull(parsed)
        assertEquals("Скотч", parsed!!.name)
        assertEquals("2", parsed.quantity)
        assertEquals("шт", parsed.unit)
        assertEquals("прозрачный 48 мм", parsed.details)
        assertEquals("лежит сверху", parsed.note)
        assertEquals(7, parsed.rowNumber)
    }

    @Test
    fun `missing timestamp does not fail and is reported as unknown`() {
        val row = listOf("11111111-2222-3333-4444-555555555555", "1", "Коробка", "", "", "")
        val parsed = SheetSchema.parseBoxRow(row, 2)
        assertNotNull(parsed)
        assertNull(parsed!!.updatedAt)
    }

    @Test
    fun `writing a box produces the documented column order`() {
        val box = SheetSchema.newBox("id-1", "12", "Ёлка", "Кладовка", "гирлянды", 1_700_000_000_000)
        val values = SheetSchema.boxValues(box)
        assertEquals(SheetSchema.BOX_HEADERS.size, values.size)
        assertEquals("id-1", values[0])
        assertEquals("12", values[1])
        assertEquals("Ёлка", values[2])
        assertEquals("Кладовка", values[3])
        assertEquals("гирлянды", values[4])
        assertEquals(Timestamps.toIso(1_700_000_000_000), values[5])
    }

    @Test
    fun `item and box ids from the app are accepted by the parser`() {
        assertTrue(SheetSchema.isDataId("11111111-2222-3333-4444-555555555555"))
        assertTrue(SheetSchema.isDataId("00000000-0000-4000-8000-000000000000"))
    }
}
