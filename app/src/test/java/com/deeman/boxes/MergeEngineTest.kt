package com.deeman.boxes

import com.deeman.boxes.data.db.BoxEntity
import com.deeman.boxes.data.db.ItemEntity
import com.deeman.boxes.remote.RemoteBox
import com.deeman.boxes.remote.RemoteItem
import com.deeman.boxes.sync.MergeEngine
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MergeEngineTest {

    private val boxId = "11111111-2222-3333-4444-555555555555"
    private val itemId = "11111111-2222-3333-4444-555555555556"
    private val now = 2_000L

    private fun localBox(
        id: String = boxId,
        name: String = "Инструменты",
        updatedAt: Long = 100L,
        syncedUpdatedAt: Long? = 100L,
        dirty: Boolean = false,
        deleted: Boolean = false,
        hasConflict: Boolean = false,
    ) = BoxEntity(
        id = id,
        code = "1",
        name = name,
        location = "Гараж",
        note = "",
        updatedAt = updatedAt,
        syncedUpdatedAt = syncedUpdatedAt,
        dirty = dirty,
        deleted = deleted,
        hasConflict = hasConflict,
    )

    private fun remoteBox(
        id: String = boxId,
        name: String = "Инструменты",
        updatedAt: Long? = 100L,
        rowNumber: Int = 2,
    ) = RemoteBox(
        id = id,
        code = "1",
        name = name,
        location = "Гараж",
        note = "",
        updatedAt = updatedAt,
        rowNumber = rowNumber,
    )

    private fun localItem(
        id: String = itemId,
        boxId: String = this.boxId,
        name: String = "Скотч",
        updatedAt: Long = 100L,
        syncedUpdatedAt: Long? = 100L,
        dirty: Boolean = false,
        deleted: Boolean = false,
    ) = ItemEntity(
        id = id,
        boxId = boxId,
        name = name,
        updatedAt = updatedAt,
        syncedUpdatedAt = syncedUpdatedAt,
        dirty = dirty,
        deleted = deleted,
    )

    private fun remoteItem(
        id: String = itemId,
        boxId: String = this.boxId,
        name: String = "Скотч",
        updatedAt: Long? = 100L,
        rowNumber: Int = 2,
    ) = RemoteItem(
        id = id,
        boxId = boxId,
        name = name,
        quantity = "",
        unit = "",
        details = "",
        note = "",
        updatedAt = updatedAt,
        rowNumber = rowNumber,
    )

    @Test
    fun `new sheet rows are inserted locally`() {
        val plan = MergeEngine.plan(emptyList(), emptyList(), listOf(remoteBox()), emptyList(), now)
        assertEquals(1, plan.insertBoxes.size)
        assertEquals("Инструменты", plan.insertBoxes.first().name)
        assertTrue(plan.conflicts.isEmpty())
    }

    @Test
    fun `remote change wins when nothing changed locally`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox()),
            localItems = emptyList(),
            remoteBoxes = listOf(remoteBox(name = "Инструменты 2", updatedAt = 150L)),
            remoteItems = emptyList(),
            now = now,
        )
        assertEquals(1, plan.updateBoxes.size)
        assertEquals("Инструменты 2", plan.updateBoxes.first().name)
        assertEquals(150L, plan.updateBoxes.first().syncedUpdatedAt)
    }

    @Test
    fun `local change is pushed when the sheet did not change`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(dirty = true, updatedAt = 200L)),
            localItems = emptyList(),
            remoteBoxes = listOf(remoteBox(updatedAt = 100L)),
            remoteItems = emptyList(),
            now = now,
        )
        assertTrue(plan.updateBoxes.isEmpty())
        assertTrue(plan.conflicts.isEmpty())
    }

    @Test
    fun `simultaneous change creates a conflict and is never overwritten`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(dirty = true, updatedAt = 200L)),
            localItems = emptyList(),
            remoteBoxes = listOf(remoteBox(name = "Из таблицы", updatedAt = 150L)),
            remoteItems = emptyList(),
            now = now,
        )
        assertEquals(1, plan.conflicts.size)
        assertEquals(MergeEngine.EntityType.BOX, plan.conflicts.first().entityType)
        assertEquals("Из таблицы", plan.conflicts.first().remotePayload["Название"])
        assertEquals("Инструменты", plan.conflicts.first().localPayload["Название"])
        assertTrue(plan.updateBoxes.isEmpty())
    }

    @Test
    fun `local version without a common base is pushed, not treated as a conflict`() {
        // State right after the user chose "оставить моё": no base to compare with.
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(id = "22222222-2222-3333-4444-555555555555", dirty = true, syncedUpdatedAt = null, updatedAt = 200L)),
            localItems = emptyList(),
            remoteBoxes = listOf(remoteBox(id = "22222222-2222-3333-4444-555555555555", name = "Из таблицы", updatedAt = 150L)),
            remoteItems = emptyList(),
            now = now,
        )
        assertTrue(plan.conflicts.isEmpty())
        assertTrue(plan.updateBoxes.isEmpty())
    }

    @Test
    fun `conflict is not duplicated while it is unresolved`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(dirty = true, updatedAt = 200L, hasConflict = true)),
            localItems = emptyList(),
            remoteBoxes = listOf(remoteBox(name = "Из таблицы", updatedAt = 150L)),
            remoteItems = emptyList(),
            now = now,
        )
        assertTrue(plan.conflicts.isEmpty())
        assertTrue(plan.updateBoxes.isEmpty())
    }

    @Test
    fun `box removed in the sheet disappears locally when untouched`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox()),
            localItems = emptyList(),
            remoteBoxes = emptyList(),
            remoteItems = emptyList(),
            now = now,
        )
        assertEquals(listOf(boxId), plan.deleteBoxIds)
    }

    @Test
    fun `box removed in the sheet stays when it still has items`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox()),
            localItems = listOf(localItem()),
            remoteBoxes = emptyList(),
            remoteItems = listOf(remoteItem()),
            now = now,
        )
        assertTrue(plan.deleteBoxIds.isEmpty())
    }

    @Test
    fun `unsynced local box is never deleted`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(updatedAt = 200L, syncedUpdatedAt = null, dirty = true)),
            localItems = emptyList(),
            remoteBoxes = emptyList(),
            remoteItems = emptyList(),
            now = now,
        )
        assertTrue(plan.deleteBoxIds.isEmpty())
    }

    @Test
    fun `item moved to another box in the sheet is updated locally`() {
        val otherBox = "99999999-2222-3333-4444-555555555555"
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(), localBox(id = otherBox, name = "Вторая")),
            localItems = listOf(localItem()),
            remoteBoxes = listOf(remoteBox(), remoteBox(id = otherBox, name = "Вторая", rowNumber = 3)),
            remoteItems = listOf(remoteItem(boxId = otherBox, updatedAt = 300L)),
            now = now,
        )
        assertEquals(1, plan.updateItems.size)
        assertEquals(otherBox, plan.updateItems.first().boxId)
    }

    @Test
    fun `items pointing to a missing box are preserved in a recovery box`() {
        val brokenBoxId = "aaaaaaaa-bbbb-cccc-dddd-eeeeeeeeeeee"
        val plan = MergeEngine.plan(
            localBoxes = emptyList(),
            localItems = emptyList(),
            remoteBoxes = emptyList(),
            remoteItems = listOf(remoteItem(boxId = brokenBoxId)),
            now = now,
        )
        assertEquals(1, plan.insertItems.size)
        assertEquals(MergeEngine.ORPHAN_BOX_ID, plan.insertItems.first().boxId)
        assertEquals(1, plan.insertBoxes.size)
        assertEquals(MergeEngine.ORPHAN_BOX_ID, plan.insertBoxes.first().id)
    }

    @Test
    fun `unreadable sheet timestamp is treated conservatively`() {
        val plan = MergeEngine.plan(
            localBoxes = listOf(localBox(dirty = true, updatedAt = 200L)),
            localItems = emptyList(),
            remoteBoxes = listOf(remoteBox(updatedAt = null)),
            remoteItems = emptyList(),
            now = now,
        )
        assertEquals(1, plan.conflicts.size)
    }

    @Test
    fun `invalid remote rows are counted, not inserted`() {
        val plan = MergeEngine.plan(
            localBoxes = emptyList(),
            localItems = emptyList(),
            remoteBoxes = emptyList(),
            remoteItems = emptyList(),
            now = now,
            ignoredBoxRows = 3,
            ignoredItemRows = 1,
        )
        assertEquals(3, plan.ignoredRemoteBoxRows)
        assertEquals(1, plan.ignoredRemoteItemRows)
        assertTrue(plan.isEmpty)
    }
}
