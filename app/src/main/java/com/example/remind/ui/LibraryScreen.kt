package com.example.remind.ui

import com.example.remind.tr

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Sort
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.CloudUpload
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.School
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.SearchOff
import androidx.compose.material.icons.filled.Star
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.AnnotatedString
import android.content.Intent
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider.AndroidViewModelFactory.Companion.APPLICATION_KEY
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.createSavedStateHandle
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.lifecycle.viewmodel.initializer
import androidx.lifecycle.viewmodel.viewModelFactory
import com.example.remind.RemindApp
import com.example.remind.sync.DeckShare
import kotlinx.coroutines.launch
import com.example.remind.data.NoteWithAttachments
import com.example.remind.data.Repository
import com.example.remind.data.today
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn

sealed interface LibraryFilter {
    data object All : LibraryFilter
    data object Starred : LibraryFilter
    data object Due : LibraryFilter
    data object Mastered : LibraryFilter
    data class Deck(val subject: String) : LibraryFilter
}

/** How the list is ordered. DEFAULT = newest first, or the reading order inside a deck. */
enum class LibrarySort(val hinglish: String, val english: String) {
    DEFAULT("Default", "Default"),
    NEWEST("Naye pehle", "Newest first"),
    OLDEST("Purane pehle", "Oldest first"),
    TITLE("Naam (A-Z)", "Title (A-Z)"),
    DUE("Jo jaldi due hai", "Due soonest"),
}

data class LibraryState(
    val loaded: Boolean = false,
    val notes: List<NoteWithAttachments> = emptyList(),
    val decks: List<String> = emptyList(),
    /** Notes still waiting in each deck's walkthrough. */
    val fresh: Map<String, Int> = emptyMap(),
    val filter: LibraryFilter = LibraryFilter.All,
    val query: String = "",
    val today: Long = 0,
    val sort: LibrarySort = LibrarySort.DEFAULT,
)

sealed interface ShareState {
    data object Idle : ShareState
    data object Sharing : ShareState
    data class Done(val url: String, val count: Int) : ShareState
    data class Failed(val message: String) : ShareState
}

class LibraryViewModel(val repo: Repository, private val app: RemindApp, state: SavedStateHandle) : ViewModel() {
    private val initial: LibraryFilter = run {
        val deck: String? = state["deck"]
        val starred: Boolean = state["starred"] ?: false
        when {
            starred -> LibraryFilter.Starred
            deck != null -> LibraryFilter.Deck(deck)
            else -> LibraryFilter.All
        }
    }
    private val filter = MutableStateFlow(initial)
    private val query = MutableStateFlow("")
    private val sort = MutableStateFlow(LibrarySort.DEFAULT)

    fun setSort(value: LibrarySort) {
        sort.value = value
    }

    fun setFilter(value: LibraryFilter) {
        filter.value = value
    }

    fun setQuery(value: String) {
        query.value = value
    }

    var share by mutableStateOf<ShareState>(ShareState.Idle)
        private set

    /** Posts this deck's note list to the server and gets a read-only link to hand to an LLM. */
    fun shareDeck(deck: String) {
        if (share == ShareState.Sharing) return
        share = ShareState.Sharing
        viewModelScope.launch {
            share = DeckShare.share(app, deck).fold(
                onSuccess = { ShareState.Done(it.url, it.count) },
                onFailure = { ShareState.Failed(it.message ?: it.javaClass.simpleName) },
            )
        }
    }

    fun dismissShare() {
        if (share != ShareState.Sharing) share = ShareState.Idle
    }

    val state = combine(repo.observeAll(), repo.observeDecks(today()), filter, query, sort) { all, decks, f, q, order ->
        val day = today()
        val terms = q.trim().lowercase()
        val list = all.filter { item ->
            val n = item.note
            val matchesFilter = when (f) {
                LibraryFilter.All -> true
                LibraryFilter.Starred -> n.starred
                LibraryFilter.Due -> !n.mastered && n.introduced && n.nextDueDay <= day
                LibraryFilter.Mastered -> n.mastered
                is LibraryFilter.Deck -> n.subject == f.subject
            }
            val matchesQuery = terms.isEmpty() ||
                n.title.lowercase().contains(terms) ||
                RichNotes.plain(n.body).lowercase().contains(terms) ||
                n.subject.lowercase().contains(terms) ||
                n.keywords.any { it.lowercase().contains(terms) }
            matchesFilter && matchesQuery
        }.let { found ->
            // Inside a deck, the sender's reading order (then oldest first).
            when (order) {
                LibrarySort.DEFAULT ->
                    if (f is LibraryFilter.Deck) found.sortedWith(compareBy<NoteWithAttachments>({ it.note.position ?: Int.MAX_VALUE }, { it.note.createdAt })) else found
                LibrarySort.NEWEST -> found.sortedByDescending { it.note.createdAt }
                LibrarySort.OLDEST -> found.sortedBy { it.note.createdAt }
                LibrarySort.TITLE -> found.sortedBy { it.note.title.lowercase() }
                LibrarySort.DUE -> found.sortedWith(compareBy<NoteWithAttachments>({ it.note.mastered }, { it.note.nextDueDay }))
            }
        }
        LibraryState(true, list, decks.map { it.subject }, decks.associate { it.subject to it.fresh }, f, q, day, order)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), LibraryState(filter = initial))

    companion object {
        val Factory = viewModelFactory {
            initializer {
                val app = this[APPLICATION_KEY] as RemindApp
                LibraryViewModel(app.repository, app, createSavedStateHandle())
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    onBack: () -> Unit,
    onOpenNote: (Long) -> Unit,
    onPractice: (deck: String?, starred: Boolean) -> Unit,
    onMock: (deck: String) -> Unit,
    onLearn: (deck: String) -> Unit,
    vm: LibraryViewModel = viewModel(factory = LibraryViewModel.Factory),
) {
    val state by vm.state.collectAsStateWithLifecycle()
    val filter = state.filter

    val title = when (filter) {
        LibraryFilter.All -> "Library"
        LibraryFilter.Starred -> "Starred"
        LibraryFilter.Due -> "Due notes"
        LibraryFilter.Mastered -> "Mastered"
        is LibraryFilter.Deck -> deckName(filter.subject)
    }
    val canPractice = (filter is LibraryFilter.Deck || filter == LibraryFilter.Starred) && state.notes.isNotEmpty()
    var menu by remember { mutableStateOf(false) }
    var sortMenu by remember { mutableStateOf(false) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(title) },
                navigationIcon = {
                    IconButton(onClick = onBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back") }
                },
                actions = {
                    Box {
                        IconButton(onClick = { sortMenu = true }) {
                            Icon(Icons.AutoMirrored.Filled.Sort, contentDescription = tr("Sort", "Sort"))
                        }
                        DropdownMenu(expanded = sortMenu, onDismissRequest = { sortMenu = false }) {
                            LibrarySort.entries.forEach { option ->
                                DropdownMenuItem(
                                    text = { Text(tr(option.hinglish, option.english)) },
                                    trailingIcon = { if (state.sort == option) Icon(Icons.Default.Check, null) },
                                    onClick = { sortMenu = false; vm.setSort(option) },
                                )
                            }
                        }
                    }
                    if (filter is LibraryFilter.Deck) {
                        val fresh = state.fresh[filter.subject] ?: 0
                        if (fresh > 0) {
                            TextButton(onClick = { onLearn(filter.subject) }) {
                                Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(tr("  Seekho ($fresh)", "  Learn ($fresh)"))
                            }
                        }
                        Box {
                            IconButton(onClick = { menu = true }) { Icon(Icons.Default.MoreVert, contentDescription = "More") }
                            DropdownMenu(expanded = menu, onDismissRequest = { menu = false }) {
                                if (canPractice) {
                                    DropdownMenuItem(
                                        text = { Text("Practice") },
                                        leadingIcon = { Icon(Icons.Default.School, null) },
                                        onClick = { menu = false; onPractice(filter.subject, false) },
                                    )
                                    DropdownMenuItem(
                                        text = { Text(tr("Mock interview (2 min/sawaal)", "Mock interview (2 min each)")) },
                                        leadingIcon = { Icon(Icons.Default.Timer, null) },
                                        onClick = { menu = false; onMock(filter.subject) },
                                    )
                                }
                                DropdownMenuItem(
                                    text = { Text(tr("Deck ki list share karo (LLM ke liye)", "Share deck list (for an LLM)")) },
                                    leadingIcon = { Icon(Icons.Default.CloudUpload, null) },
                                    onClick = { menu = false; vm.shareDeck(filter.subject) },
                                )
                            }
                        }
                    } else if (canPractice) {
                        TextButton(onClick = { onPractice(null, true) }) {
                            Icon(Icons.Default.School, contentDescription = null, modifier = Modifier.size(18.dp))
                            Text("  Practice")
                        }
                    }
                },
            )
        },
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding),
        ) {
            OutlinedTextField(
                value = state.query,
                onValueChange = vm::setQuery,
                placeholder = { Text(tr("Title, keyword ya notes me search…", "Search titles, keywords or notes…")) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                trailingIcon = {
                    if (state.query.isNotEmpty()) {
                        IconButton(onClick = { vm.setQuery("") }) { Icon(Icons.Default.Clear, contentDescription = "Clear") }
                    }
                },
                singleLine = true,
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp),
            )
            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                item { FilterOption(tr("Sab", "All"), filter == LibraryFilter.All) { vm.setFilter(LibraryFilter.All) } }
                item {
                    FilterOption("Starred", filter == LibraryFilter.Starred, leading = {
                        Icon(Icons.Default.Star, null, tint = StarColor, modifier = Modifier.size(18.dp))
                    }) { vm.setFilter(LibraryFilter.Starred) }
                }
                item { FilterOption("Due", filter == LibraryFilter.Due) { vm.setFilter(LibraryFilter.Due) } }
                item { FilterOption("Mastered", filter == LibraryFilter.Mastered) { vm.setFilter(LibraryFilter.Mastered) } }
                items(state.decks, key = { "deck-$it" }) { subject ->
                    val selected = filter is LibraryFilter.Deck && filter.subject == subject
                    FilterOption(deckName(subject), selected, leading = {
                        Icon(Icons.Default.Folder, null, modifier = Modifier.size(18.dp))
                    }) { vm.setFilter(LibraryFilter.Deck(subject)) }
                }
            }

            if (state.loaded && state.notes.isEmpty()) {
                Column(
                    Modifier
                        .fillMaxSize()
                        .padding(32.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    Icon(Icons.Default.SearchOff, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant, modifier = Modifier.size(48.dp))
                    Spacer(Modifier.height(12.dp))
                    Text(tr("Kuch nahi mila", "Nothing found"), style = MaterialTheme.typography.titleMedium)
                    Text(
                        if (state.query.isNotEmpty()) tr("Dusra keyword try karo", "Try another keyword") else tr("Is filter me abhi koi note nahi hai", "No notes in this filter yet"),
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            } else {
                LazyColumn(
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item(key = "count") {
                        Text(
                            "${state.notes.size} ${if (state.notes.size == 1) "note" else "notes"}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                    items(state.notes, key = { it.note.id }) { item ->
                        NoteCard(item, state.today, vm.repo.store, onClick = { onOpenNote(item.note.id) }, modifier = Modifier.animateItem(), showCreated = true)
                    }
                }
            }
        }
    }

    ShareDialog(vm.share, onDismiss = vm::dismissShare)
}

/** Progress, then the share link with copy / share buttons. */
@Composable
private fun ShareDialog(state: ShareState, onDismiss: () -> Unit) {
    if (state == ShareState.Idle) return
    val clipboard = LocalClipboardManager.current
    val context = LocalContext.current
    var copied by remember(state) { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(tr("Deck ki list", "Deck list")) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                when (state) {
                    ShareState.Sharing -> Row(verticalAlignment = Alignment.CenterVertically) {
                        CircularProgressIndicator(modifier = Modifier.size(24.dp))
                        Text(tr("   Server pe bhej rahe hain…", "   Sending to the server…"))
                    }
                    is ShareState.Failed -> Text(state.message, color = MaterialTheme.colorScheme.error)
                    is ShareState.Done -> {
                        Text(
                            tr(
                                "${state.count} notes ki list ready hai. Ye link LLM ko do aur bolo: \"is deck me jo nahi hai, wo naye notes likho.\" Dobara share karne pe purana link band ho jayega.",
                                "A list of ${state.count} notes is ready. Give this link to an LLM and ask it to write notes for what's missing. Sharing again retires this link.",
                            ),
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        Text(state.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            TextButton(onClick = {
                                clipboard.setText(AnnotatedString(state.url))
                                copied = true
                            }) {
                                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text(if (copied) tr("  Copy ho gaya", "  Copied") else "  Copy")
                            }
                            TextButton(onClick = {
                                val send = Intent(Intent.ACTION_SEND).setType("text/plain").putExtra(Intent.EXTRA_TEXT, state.url)
                                context.startActivity(Intent.createChooser(send, null))
                            }) {
                                Icon(Icons.Default.Share, contentDescription = null, modifier = Modifier.size(18.dp))
                                Text("  Share")
                            }
                        }
                    }
                    ShareState.Idle -> Unit
                }
            }
        },
        confirmButton = {
            if (state != ShareState.Sharing) TextButton(onClick = onDismiss) { Text("OK") }
        },
    )
}

@Composable
private fun FilterOption(label: String, selected: Boolean, leading: (@Composable () -> Unit)? = null, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = leading,
        colors = FilterChipDefaults.filterChipColors(),
    )
}
