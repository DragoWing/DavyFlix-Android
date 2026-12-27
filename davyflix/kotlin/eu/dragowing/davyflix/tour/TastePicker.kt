package eu.dragowing.davyflix.tour

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch

/**
 * The taste picker's state: the posters, what is picked, and saving. Existing
 * favourites count as picked, so a profile that already has some is done sooner.
 */
class TastePicker(private val api: TasteApi) {
    val items = mutableStateListOf<TasteItem>()
    var loading by mutableStateOf(false)
        private set
    var loadFailed by mutableStateOf(false)
        private set
    var saving by mutableStateOf(false)
        private set
    var saveFailed by mutableStateOf(false)
        private set

    private var favorites by mutableStateOf(emptySet<String>())
    /** The viewer's own changes: id to picked. */
    private val edits = mutableStateMapOf<String, Boolean>()
    private var cursor: String? = null
    private var endReached by mutableStateOf(false)

    val picked: Set<String>
        get() = favorites.filterTo(LinkedHashSet()) { edits[it] != false } + edits.filterValues { it }.keys

    /** How many picks are still needed; a tiny library never asks for more than it has. */
    val remaining: Int
        get() {
            val needed = if (endReached) minOf(MIN_PICKS, items.size) else MIN_PICKS
            return (needed - picked.size).coerceAtLeast(0)
        }

    val canSave: Boolean get() = !saving && remaining == 0 && (items.isNotEmpty() || endReached)

    suspend fun loadMore() {
        if (loading || endReached) return
        loading = true
        loadFailed = false
        try {
            coroutineScope {
                if (items.isEmpty()) {
                    launch {
                        try {
                            favorites = favorites + api.favoriteIds()
                        } catch (e: CancellationException) {
                            throw e
                        } catch (_: Exception) {
                            // The posters carry their own favourite flag.
                        }
                    }
                }
                // A page can hold no card this profile may see; read on until one does.
                val before = items.size
                while (items.size == before && !endReached) {
                    val page = api.page(cursor)
                    val known = items.mapTo(HashSet()) { it.id }
                    items += page.items.filter { known.add(it.id) }
                    favorites = favorites + page.items.filter { it.isFavorite }.map { it.id }
                    cursor = page.nextCursor
                    endReached = page.nextCursor == null
                }
            }
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            loadFailed = true
        } finally {
            loading = false
        }
    }

    fun isPicked(id: String): Boolean = edits[id] ?: (id in favorites)

    fun toggle(id: String) {
        if (saving) return
        val next = !isPicked(id)
        if (next == (id in favorites)) edits.remove(id) else edits[id] = next
    }

    /** True once every change is stored on the server. */
    suspend fun save(): Boolean {
        if (!canSave) return false
        saving = true
        saveFailed = false
        return try {
            val add = edits.filterValues { it }.keys.toList()
            if (add.isNotEmpty()) {
                api.add(add)
                favorites = favorites + add
                add.forEach { edits.remove(it) }
            }
            edits.filterValues { !it }.keys.toList().forEach { id ->
                api.remove(id)
                favorites = favorites - id
                edits.remove(id)
            }
            true
        } catch (e: CancellationException) {
            throw e
        } catch (_: Exception) {
            saveFailed = true
            false
        } finally {
            saving = false
        }
    }

    companion object {
        /** The website's picker asks for the same number. */
        const val MIN_PICKS = 3
    }
}
