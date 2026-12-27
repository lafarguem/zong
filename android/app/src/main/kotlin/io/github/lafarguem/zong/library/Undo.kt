package io.github.lafarguem.zong.library

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/** What can be deleted, then brought back. */
sealed interface Held {
    data class Here(val id: String) : Held  // a take of this phone's
    data class Filed(val song: String, val file: String) : Held  // one of the Mac's
    data class Original(val song: String) : Held
    data class Coming(val song: String) : Held  // an original on its way
    data class Tab(val song: String) : Held
    data object Token : Held
}

/** What was just deleted, for as long as that can be undone: until then it's only hidden, so nothing is lost if the app is cut short. One thing at a time: deleting
 * another is being done with the one before. The Mac does the same (desktop.py). Used from the main thread. */
class Undo(private val scope: CoroutineScope) {
    class Gone(val said: String, val what: Held?, val settle: () -> Unit, val back: () -> Unit = {})
    var gone by mutableStateOf<Gone?>(null); private set

    fun hides(what: Held) = gone?.what == what

    fun delete(said: String, what: Held, really: () -> Unit) = offer(Gone(said, what, really))

    /** What was there is replaced already: `back` puts it back. */
    fun replace(said: String, back: () -> Unit) = offer(Gone(said, null, {}, back))

    private fun offer(now: Gone) {
        settle()
        gone = now
        scope.launch {
            delay(LONG)
            if (gone === now) settle()
        }
    }

    fun undo() {
        val last = gone ?: return
        gone = null
        last.back()
    }

    /** It's deleted, for good. */
    fun settle() {
        val last = gone ?: return
        gone = null
        last.settle()
    }

    private companion object { const val LONG = 7000L }
}
