package io.github.lafarguem.zong.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import io.github.lafarguem.zong.Zong
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A song's name, and who sings the original, in a drawer. */
@Composable fun EditDrawer(app: Zong, places: Places, title: String, below: Dp) {
    var open by remember { mutableStateOf(true) }
    var name by remember { mutableStateOf(title) }
    var picked by remember { mutableStateOf(title) }  // of the names suggested
    var before by remember { mutableStateOf<String?>(null) }  // the artist, once it's been read
    var artist by remember { mutableStateOf("") }
    var why by remember { mutableStateOf<String?>(null) }  // it can't be called that
    val focus = LocalFocusManager.current
    LaunchedEffect(Unit) { before = withContext(Dispatchers.IO) { app.songs.artist(title) }.orEmpty().also { artist = it } }
    fun save() {
        if (!open || before == null || name.isBlank()) return
        if (name.trim() != title || artist.trim() != before) why = app.edit(title, name, artist)
        if (why == null) { focus.clearFocus(); open = false }
    }
    Drawer(below, open, { places.editing = null }, { Slab("Save", Modifier.fillMaxWidth().padding(horizontal = EDGE, vertical = 12.dp), enabled = before != null && name.isNotBlank(), onClick = ::save) }) {
        Column(Modifier.fillMaxWidth().padding(horizontal = EDGE).padding(bottom = 16.dp), Arrangement.spacedBy(20.dp)) {
            Text("Edit song", Type.title)
            Column {
                Text("Song", Type.small, colors.dim)
                Field(name, "Song", ::save) { name = it; why = null }
                if (name != picked) Suggested(app, name) { name = it.title; picked = it.title; artist = it.artist; why = null }
                why?.let { Text(it, Type.small, colors.far, Modifier.padding(top = 10.dp)) }
            }
            Column {
                Text("Original artist", Type.small, colors.dim)
                Field(artist, "Not known", ::save, "Original artist") { artist = it }
            }
        }
    }
}
