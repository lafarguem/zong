package io.github.lafarguem.zong.library

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.cancel
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class UndoTest {
    @get:Rule val folder = TemporaryFolder()
    private val scope = CoroutineScope(Dispatchers.Unconfined)
    private val undo = Undo(scope)
    @After fun stop() = scope.cancel()

    @Test fun `what's deleted is only hidden while it can be undone`() {
        val takes = Takes(folder.root, undo::hides)
        val take = takes.begin(null, "Phone microphone")
        undo.delete("Take deleted", Held.Here(take.id)) { takes.delete(take.id) }
        assertEquals(emptyList<Take>(), takes.shown)
        assertTrue(folder.root.resolve(take.id).exists())  // it's still there

        undo.undo()
        assertEquals(listOf(take.id), takes.shown.map(Take::id))
        undo.settle()  // too late: there's nothing to be done with
        assertEquals(listOf(take.id), takes.shown.map(Take::id))
    }

    @Test fun `deleting something else is being done with what was before`() {
        val done = mutableListOf<String>()
        undo.delete("Take deleted", Held.Here("1")) { done += "1" }
        undo.delete("Take deleted", Held.Here("2")) { done += "2" }
        assertEquals(listOf("1"), done)
        assertTrue(undo.hides(Held.Here("2")) && !undo.hides(Held.Here("1")))
        undo.settle()
        assertEquals(listOf("1", "2"), done)
        assertNull(undo.gone)
    }

    @Test fun `what's replaced is put back, unless it's settled`() {
        val back = mutableListOf<String>()
        undo.replace("Lyrics replaced") { back += "1" }
        undo.settle()
        undo.undo()
        assertEquals(emptyList<String>(), back)
        undo.replace("Lyrics replaced") { back += "2" }
        undo.undo()
        assertEquals(listOf("2"), back)
        assertNull(undo.gone)
    }

    @Test fun `a song is shown without its take, its original or its tab until they're back`() {
        val library = folder.root.resolve("songs").apply { mkdirs() }
        library.resolve("songs.json").writeText("""[{"title": "Harbor Lights", "original": true}]""")
        val place = library.resolve(hashed("Harbor Lights")).apply { mkdirs() }
        place.resolve("takes.json").writeText("""{"takes": [{"file": "a.mp3", "number": 1, "recorded": "2026-06-01 20:00"}, {"file": "b.mp3", "number": 2, "recorded": "2026-06-02 20:00"}]}""")
        place.resolve("about.json").writeText(About("Harbor Lights", "Official", true, Tab("A tab", "1", "Voice", listOf("Voice"))).json().toString())
        val songs = Songs(library, folder.root.resolve("heard"), Later(folder.root.resolve("later.json")), Takes(folder.root.resolve("takes")), Originals(folder.root.resolve("originals")), undo::hides)
        fun song() = songs["Harbor Lights"]!!

        undo.delete("Take deleted", Held.Filed("Harbor Lights", "a.mp3")) {}
        assertEquals(listOf("b.mp3"), song().takes.map(Filed::file))
        undo.delete("Tab removed", Held.Tab("Harbor Lights")) {}
        assertEquals(2 to null, song().takes.size to song().original!!.tab)
        undo.delete("Original removed", Held.Original("Harbor Lights")) {}
        assertFalse(song().canSing)
        undo.undo()
        assertEquals("A tab", song().original!!.tab!!.name)
    }
}
