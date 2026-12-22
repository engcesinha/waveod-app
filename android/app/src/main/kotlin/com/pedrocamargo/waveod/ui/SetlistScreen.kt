package com.pedrocamargo.waveod.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.pedrocamargo.waveod.core.protocol.SetlistCodec
import com.pedrocamargo.waveod.core.protocol.SetlistCodec.Song
import com.pedrocamargo.waveod.i18n.t
import com.pedrocamargo.waveod.i18n.tr
import com.pedrocamargo.waveod.app.session.PedalSession
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** the pedal's 8 setlists and its repertoire (protocol 25, SetlistCodec) */
@Composable
fun SetlistScreen(session: PedalSession, state: PedalState) {
    val scope = rememberCoroutineScope()
    val lists = remember { mutableStateListOf<SetlistCodec.Setlist?>() }
    var repertoire by remember { mutableStateOf<List<Song>>(emptyList()) }
    var loaded by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<Int?>(null) }      // 0..7 a setlist, 8 the repertoire
    var error by remember { mutableStateOf<String?>(null) }
    val can = (state.status?.protocol ?: 0) >= 25

    suspend fun reload() {
        try {
            val got = withContext(Dispatchers.IO) {
                val l = (0 until SetlistCodec.SETLISTS).map { k ->
                    val d = session.setlistGet(k)
                    if (d.isEmpty()) null else runCatching { SetlistCodec.decodeSetlist(d) }.getOrNull()
                }
                val rd = session.setlistGet(SetlistCodec.KEY_REPERTOIRE)
                val r = if (rd.isEmpty()) emptyList() else runCatching { SetlistCodec.decodeRepertoire(rd) }
                    .getOrDefault(emptyList())
                l to r
            }
            lists.clear(); lists.addAll(got.first); repertoire = got.second; loaded = true
        } catch (e: Exception) {
            error = e.message ?: e.toString()
        }
    }
    LaunchedEffect(can) { if (can && !loaded) reload() }

    Column(Modifier.fillMaxSize()) {
        ScreenHeader(t("title.setlist"), tr("As 8 listas de músicas e o repertório do pedal")) {
            if (can) OutlinedButton(onClick = { scope.launch { reload() } }) { Text(tr("Atualizar")) }
        }
        val k = editing
        when {
            !can -> Box(Modifier.fillMaxSize().padding(20.dp)) {
                Text(tr("O pedal não tem listas de músicas (protocolo %d).").format(state.status?.protocol ?: 0),
                    color = Wv.label, style = MaterialTheme.typography.bodyMedium)
            }
            !loaded -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                CircularProgressIndicator(color = Wv.accent)
            }
            k != null -> SetlistEditor(
                key = k,
                startName = if (k < SetlistCodec.SETLISTS) lists[k]?.name.orEmpty() else tr("Repertório"),
                start = if (k < SetlistCodec.SETLISTS) lists[k]?.songs.orEmpty() else repertoire,
                onBack = { editing = null },
                onSave = { name, songs ->
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                if (k < SetlistCodec.SETLISTS) {
                                    session.setlistPut(k, if (songs.isEmpty() && name.isBlank()) ByteArray(0)
                                        else SetlistCodec.encodeSetlist(SetlistCodec.Setlist(name, songs)))
                                } else {
                                    session.setlistPut(k, SetlistCodec.encodeRepertoire(songs))
                                }
                            }
                            editing = null
                            reload()
                        } catch (e: Exception) {
                            error = e.message ?: e.toString()
                        }
                    }
                },
                onDelete = if (k < SetlistCodec.SETLISTS) ({
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { session.setlistPut(k, ByteArray(0)) }
                            editing = null
                            reload()
                        } catch (e: Exception) {
                            error = e.message ?: e.toString()
                        }
                    }
                }) else null,
            )
            else -> LazyColumn(Modifier.fillMaxSize()) {
                itemsIndexed((0..SetlistCodec.SETLISTS).toList()) { _, i ->
                    val rep = i == SetlistCodec.SETLISTS
                    val sl = if (rep) null else lists[i]
                    val n = if (rep) repertoire.size else sl?.songs?.size ?: 0
                    Row(
                        Modifier.fillMaxWidth().clickable { editing = i }.padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(if (rep) "REP" else "%02d".format(i + 1), color = Wv.label,
                            style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(48.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                if (rep) tr("Repertório") else sl?.name?.ifBlank { tr("Lista %d").format(i + 1) }
                                    ?: tr("vazia"),
                                color = if (rep || sl != null) Wv.text else Wv.off,
                                style = MaterialTheme.typography.titleMedium)
                            Text(tr("%d músicas").format(n), color = Wv.label, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                    HorizontalDivider(color = Wv.line.copy(alpha = 0.45f))
                }
            }
        }
    }
    error?.let {
        AlertDialog(onDismissRequest = { error = null }, title = { Text(t("title.setlist")) }, text = { Text(it) },
            confirmButton = { TextButton(onClick = { error = null }) { Text(t("common.close")) } },
            containerColor = Wv.surface, textContentColor = Wv.text, titleContentColor = Wv.text)
    }
}

@Composable
private fun SetlistEditor(
    key: Int, startName: String, start: List<Song>, onBack: () -> Unit,
    onSave: (String, List<Song>) -> Unit, onDelete: (() -> Unit)?,
) {
    val rep = key >= SetlistCodec.SETLISTS
    val max = if (rep) SetlistCodec.REP_SONGS else SetlistCodec.SETLIST_SONGS
    var name by remember(key) { mutableStateOf(startName) }
    val songs = remember(key) { mutableStateListOf<Song>().also { it.addAll(start) } }
    var dialog by remember { mutableStateOf<Int?>(null) }       // the song being edited; -1 a new one
    Column(Modifier.fillMaxSize()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onBack) { Text(tr("Voltar")) }
            Spacer(Modifier.weight(1f))
            if (onDelete != null) OutlinedButton(onClick = onDelete) { Text(tr("Apagar lista")) }
            Button(onClick = { onSave(name, songs.toList()) },
                colors = ButtonDefaults.buttonColors(containerColor = Wv.accent, contentColor = Wv.accentInk)) {
                Text(tr("Gravar no pedal"))
            }
        }
        if (!rep) {
            OutlinedTextField(
                value = name, onValueChange = { name = SetlistCodec.cut(it) }, singleLine = true,
                label = { Text(tr("Nome da lista")) },
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            )
        }
        Row(Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(tr("%d de %d músicas").format(songs.size, max), color = Wv.label,
                style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f))
            OutlinedButton(onClick = { dialog = -1 }, enabled = songs.size < max) { Text(tr("Nova música")) }
        }
        LazyColumn(Modifier.fillMaxSize()) {
            itemsIndexed(songs.toList()) { i, s ->
                Row(Modifier.fillMaxWidth().clickable { dialog = i }.padding(start = 16.dp, end = 4.dp, top = 6.dp, bottom = 6.dp),
                    verticalAlignment = Alignment.CenterVertically) {
                    Text("%02d".format(i + 1), color = Wv.label, style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.width(36.dp))
                    Column(Modifier.weight(1f)) {
                        Text(s.name.ifBlank { tr("(sem nome)") }, color = Wv.text,
                            style = MaterialTheme.typography.titleMedium)
                        val bits = buildList {
                            add(s.keyName)
                            add("A-D".substring(s.scene, s.scene + 1).let { "Cena $it" })
                            if (s.bpm > 0) add("${s.bpm} BPM")
                            if (s.preset >= 0) add("Preset ${s.preset + 1}")
                            if (s.pad) add("Pad")
                        }
                        Text(bits.joinToString(" · "), color = Wv.label, style = MaterialTheme.typography.bodySmall)
                    }
                    TextButton(enabled = i > 0, onClick = { songs.add(i - 1, songs.removeAt(i)) }) { Text("▲") }
                    TextButton(enabled = i < songs.size - 1, onClick = { songs.add(i + 1, songs.removeAt(i)) }) { Text("▼") }
                    TextButton(onClick = { songs.removeAt(i) }) { Text("✕") }
                }
                HorizontalDivider(color = Wv.line.copy(alpha = 0.45f))
            }
        }
    }
    dialog?.let { at ->
        SongDialog(
            start = if (at >= 0) songs[at] else Song(),
            onClose = { dialog = null },
            onOk = { s ->
                if (at >= 0) songs[at] = s else songs.add(s)
                dialog = null
            },
        )
    }
}

@Composable
private fun SongDialog(start: Song, onClose: () -> Unit, onOk: (Song) -> Unit) {
    var name by remember { mutableStateOf(start.name) }
    var key by remember { mutableStateOf(start.key) }
    var minor by remember { mutableStateOf(start.minor) }
    var pad by remember { mutableStateOf(start.pad) }
    var scene by remember { mutableStateOf(start.scene) }
    var bpm by remember { mutableStateOf(if (start.bpm > 0) start.bpm.toString() else "") }
    var preset by remember { mutableStateOf(if (start.preset >= 0) (start.preset + 1).toString() else "") }
    var keyMenu by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onClose,
        title = { Text(tr("Música")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                OutlinedTextField(value = name, onValueChange = { name = SetlistCodec.cut(it) }, singleLine = true,
                    label = { Text(tr("Nome")) })
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box {
                        OutlinedButton(onClick = { keyMenu = true }) { Text(tr("Tom") + " " + SetlistCodec.KEYS[key]) }
                        DropdownMenu(expanded = keyMenu, onDismissRequest = { keyMenu = false }, containerColor = Wv.raised) {
                            SetlistCodec.KEYS.forEachIndexed { i, k ->
                                DropdownMenuItem(text = { Text(k) }, onClick = { key = i; keyMenu = false })
                            }
                        }
                    }
                    Text(tr("menor"), color = Wv.label)
                    Switch(checked = minor, onCheckedChange = { minor = it })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Pad ligado"), color = Wv.label, modifier = Modifier.weight(1f))
                    Switch(checked = pad, onCheckedChange = { pad = it })
                }
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(tr("Cena"), color = Wv.label, modifier = Modifier.width(56.dp))
                    "ABCD".forEachIndexed { i, c ->
                        if (scene == i) {
                            Button(onClick = { scene = i }, colors = ButtonDefaults.buttonColors(
                                containerColor = Wv.accent, contentColor = Wv.accentInk)) { Text("$c") }
                        } else {
                            OutlinedButton(onClick = { scene = i }) { Text("$c") }
                        }
                    }
                }
                OutlinedTextField(value = bpm, onValueChange = { bpm = it.filter(Char::isDigit).take(3) },
                    singleLine = true, label = { Text(tr("BPM (40 a 300, vazio = nenhum)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                OutlinedTextField(value = preset, onValueChange = { preset = it.filter(Char::isDigit).take(3) },
                    singleLine = true, label = { Text(tr("Preset (1 a 240, vazio = nenhum)")) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
            }
        },
        confirmButton = {
            TextButton(onClick = {
                onOk(Song(name, key, minor, pad, scene, bpm.toIntOrNull() ?: 0,
                    (preset.toIntOrNull() ?: 0) - 1, start.flags).clean())
            }) { Text(tr("Ok")) }
        },
        dismissButton = { TextButton(onClick = onClose) { Text(tr("Cancelar")) } },
        containerColor = Wv.surface, textContentColor = Wv.text, titleContentColor = Wv.text,
    )
}
