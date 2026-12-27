package eu.dragowing.davyflix.tour

import kotlinx.coroutines.test.runTest
import org.siloserver.silo.model.onboarding.OnboardingState
import java.io.IOException
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class DavyFlixTourTest {
    private fun state(done: Boolean, lastStep: String? = null) =
        OnboardingState(tourId = "core", lastStep = lastStep, done = done)

    @Test
    fun `the tour opens only when undone and the picker only until it is done`() {
        assertEquals(DavyFlixTour.Next.TOUR, DavyFlixTour.nextFor(state(false), tasteOffered = true, isTv = true))
        assertEquals(DavyFlixTour.Next.NOTHING, DavyFlixTour.nextFor(state(false), tasteOffered = true, isTv = false))
        assertEquals(DavyFlixTour.Next.TASTE, DavyFlixTour.nextFor(state(true, "handoff-taste"), tasteOffered = true, isTv = false))
        assertEquals(DavyFlixTour.Next.NOTHING, DavyFlixTour.nextFor(state(true), tasteOffered = false, isTv = true))
        assertEquals(
            DavyFlixTour.Next.NOTHING,
            DavyFlixTour.nextFor(state(true, DavyFlixTour.TASTE_DONE), tasteOffered = true, isTv = true),
        )
    }

    private class FakeApi(
        private val pages: List<List<TasteItem>>,
        private val favorites: Set<String> = emptySet(),
        var failAdd: Boolean = false,
    ) : TasteApi {
        val added = mutableListOf<String>()
        val removed = mutableListOf<String>()

        override suspend fun page(cursor: String?): TastePage {
            val index = cursor?.toInt() ?: 0
            return TastePage(pages[index], (index + 1).takeIf { it < pages.size }?.toString())
        }

        override suspend fun favoriteIds() = favorites
        override suspend fun add(ids: List<String>) {
            if (failAdd) throw IOException()
            added += ids
        }
        override suspend fun remove(id: String) {
            removed += id
        }
    }

    private fun item(id: String, favorite: Boolean = false) = TasteItem(id, id, 2020, null, favorite)

    @Test
    fun `existing favourites count and only changes are saved`() = runTest {
        val api = FakeApi(listOf(listOf(item("a", favorite = true), item("b"), item("c"), item("d"))), favorites = setOf("x"))
        val picker = TastePicker(api)
        picker.loadMore()
        assertEquals(1, picker.remaining)
        picker.toggle("b")
        assertTrue(picker.canSave)
        picker.toggle("a")
        assertFalse(picker.canSave)
        picker.toggle("c")
        assertTrue(picker.save())
        assertEquals(listOf("b", "c"), api.added.sorted())
        assertEquals(listOf("a"), api.removed)
    }

    @Test
    fun `an empty page reads on and a tiny library asks for no more than it has`() = runTest {
        val picker = TastePicker(FakeApi(listOf(emptyList(), listOf(item("a")))))
        picker.loadMore()
        assertEquals(1, picker.remaining)
        picker.toggle("a")
        assertTrue(picker.canSave)
    }

    @Test
    fun `a failed save keeps the picks for another try`() = runTest {
        val api = FakeApi(listOf(listOf(item("a"), item("b"), item("c"))), failAdd = true)
        val picker = TastePicker(api)
        picker.loadMore()
        listOf("a", "b", "c").forEach(picker::toggle)
        assertFalse(picker.save())
        assertTrue(picker.saveFailed)
        api.failAdd = false
        assertTrue(picker.save())
        assertEquals(3, api.added.size)
    }
}
