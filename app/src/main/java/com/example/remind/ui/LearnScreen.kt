package com.example.remind.ui

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.remind.RemindApp
import com.example.remind.data.NoteWithAttachments
import com.example.remind.data.Repository
import com.example.remind.tr
import kotlinx.coroutines.launch

/**
 * Guided walkthrough of a deck ("Seekho"): the notes it has not shown yet, one at a time, in the
 * order the sender gave. "Samajh gaya" marks a note as read, and from then on it is revised on
 * the normal schedule (first review after the first gap).
 */
class LearnViewModel(private val repo: Repository, state: SavedStateHandle) : ViewModel() {
    val deck: String = state["deck"] ?: ""

    /** The walkthrough as loaded when the screen opened, or null while loading. */
    var notes by mutableStateOf<List<NoteWithAttachments>?>(null)
        private set
    var index by mutableIntStateOf(0)
        private set
    private var busy = false

    val store get() = repo.store
    val total get() = notes?.size ?: 0
    val current get() = notes?.getOrNull(index)
    val finished get() = notes?.let { index >= it.size } ?: false

    init {
        viewModelScope.launch { notes = repo.freshInDeck(deck) }
    }

    fun understood() {
        val item = current ?: return
        if (busy) return
        busy = true
        viewModelScope.launch {
            repo.introduce(item.note)
            index++
            busy = false
        }
    }

    fun back() {
        if (index > 0) index--
    }

    suspend fun relatedNotes(keys: List<String>) = repo.notesByKeys(keys)

    companion object {
        val Factory = viewModelFactory {
            initializer {
                LearnViewModel((this[APPLICATION_KEY] as RemindApp).repository, createSavedStateHandle())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LearnScreen(
    onClose: () -> Unit,
    onOpenNote: (Long) -> Unit,
    vm: LearnViewModel = viewModel(factory = LearnViewModel.Factory),
) {
    val total = vm.total
    val progress by animateFloatAsState(
        targetValue = if (total == 0) 0f else vm.index.coerceAtMost(total).toFloat() / total,
        animationSpec = tween(400),
        label = "progress",
    )

    Scaffold(
        topBar = {
            Column {
                TopAppBar(
                    title = { Text(tr("Seekho: ", "Learn: ") + deckName(vm.deck)) },
                    navigationIcon = {
                        IconButton(onClick = onClose) { Icon(Icons.Default.Close, contentDescription = "Close") }
                    },
                    actions = {
                        if (total > 0 && !vm.finished) {
                            Text("${vm.index + 1}/$total", style = MaterialTheme.typography.labelLarge)
                            Spacer(Modifier.width(16.dp))
                        }
                    },
                )
                LinearProgressIndicator(progress = { progress }, modifier = Modifier.fillMaxWidth(), drawStopIndicator = {})
            }
        },
        bottomBar = {
            if (vm.current != null && !vm.finished) {
                Surface(tonalElevation = 3.dp) {
                    Row(
                        Modifier
                            .navigationBarsPadding()
                            .padding(16.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        if (vm.index > 0) {
                            OutlinedButton(onClick = vm::back, modifier = Modifier.heightIn(min = 56.dp)) {
                                Text(tr("Pichhla", "Back"))
                            }
                        }
                        Button(onClick = vm::understood, modifier = Modifier.weight(1f).heightIn(min = 56.dp)) {
                            Text(tr("Samajh gaya, aage", "Got it, next"))
                            Spacer(Modifier.width(8.dp))
                            Icon(Icons.AutoMirrored.Filled.ArrowForward, contentDescription = null)
                        }
                    }
                }
            }
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            when {
                vm.notes == null -> Unit
                total == 0 -> LearnMessage(
                    done = false,
                    title = tr("Is deck me seekhne ko kuch naya nahi", "Nothing new to learn in this deck"),
                    detail = tr("Naye notes aate hi yahan dikhenge.", "New notes will show up here when they arrive."),
                    onClose = onClose,
                )
                vm.finished -> LearnMessage(
                    done = true,
                    title = tr("Shabash! Sab padh liya", "Well done! All read"),
                    detail = tr("Ye notes ab revision schedule me hain. Pehla revision kal aayega.", "These notes are now on the revision schedule. The first review comes tomorrow."),
                    onClose = onClose,
                )
                else -> AnimatedContent(
                    targetState = vm.current,
                    contentKey = { it?.note?.id },
                    transitionSpec = {
                        (slideInHorizontally(tween(300)) { it / 2 } + fadeIn(tween(300))) togetherWith
                            (slideOutHorizontally(tween(250)) { -it / 2 } + fadeOut(tween(200)))
                    },
                    label = "learn",
                ) { item ->
                    if (item != null) LearnCard(item, vm, onOpenNote)
                }
            }
        }
    }
}

@Composable
private fun LearnCard(item: NoteWithAttachments, vm: LearnViewModel, onOpenNote: (Long) -> Unit) {
    val note = item.note
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(20.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Row(verticalAlignment = Alignment.Top) {
            Text(note.title, style = MaterialTheme.typography.headlineSmall, modifier = Modifier.weight(1f))
            SpeakButton { speechTextOfNote(note.title, note.body) }
        }
        KeywordChips(note.keywords)
        if (note.body.isNotBlank()) NotesText(note.body, style = MaterialTheme.typography.bodyLarge)
        if (item.attachments.isNotEmpty()) {
            AttachmentGallery(item.attachments.map { vm.store.file(it.fileName) to it.type })
        }
        RelatedNotes(note.related, lookup = { vm.relatedNotes(it) }, onOpen = onOpenNote)
        Spacer(Modifier.height(8.dp))
    }
}

@Composable
private fun LearnMessage(done: Boolean, title: String, detail: String, onClose: () -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            if (done) Icons.Default.TaskAlt else Icons.AutoMirrored.Filled.MenuBook,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(64.dp),
        )
        Spacer(Modifier.height(16.dp))
        Text(title, style = MaterialTheme.typography.titleLarge, textAlign = TextAlign.Center)
        Spacer(Modifier.height(8.dp))
        Text(detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant, textAlign = TextAlign.Center)
        Spacer(Modifier.height(20.dp))
        Button(onClick = onClose) { Text(tr("Wapas jao", "Go back")) }
    }
}
