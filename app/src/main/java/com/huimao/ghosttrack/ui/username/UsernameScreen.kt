package com.huimao.ghosttrack.ui.username

import android.app.Application
import android.content.ClipData
import android.content.Intent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Help
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalClipboardManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import com.huimao.ghosttrack.R
import com.huimao.ghosttrack.data.username.CheckIssue
import com.huimao.ghosttrack.data.username.CheckStatus
import com.huimao.ghosttrack.data.username.POPULAR_SITE_NAMES
import com.huimao.ghosttrack.data.username.PosterArtifact
import com.huimao.ghosttrack.data.username.SiteResult
import com.huimao.ghosttrack.data.username.UsernameChecker
import com.huimao.ghosttrack.data.username.UsernamePoster
import com.huimao.ghosttrack.data.username.UsernameSite
import com.huimao.ghosttrack.data.username.UsernameSiteLoader
import com.huimao.ghosttrack.data.username.csvReport
import com.huimao.ghosttrack.data.username.foundLinks
import com.huimao.ghosttrack.data.username.jsonReport
import com.huimao.ghosttrack.data.username.textReport
import com.huimao.ghosttrack.ui.components.openUrl
import com.huimao.ghosttrack.ui.components.shareText
import com.huimao.ghosttrack.ui.theme.LocalDarkTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private const val CATEGORY_POPULAR = "_popular"

private enum class ResultFilter { ALL, FOUND, UNKNOWN, NOT_FOUND, SKIPPED }

data class UsernameUiState(
    val searching: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val results: List<SiteResult> = emptyList(),
    val searchedName: String = "",
    val searchedCategory: String? = null,
)

class UsernameViewModel(application: Application) : AndroidViewModel(application) {
    var sites by mutableStateOf<List<UsernameSite>>(emptyList())
        private set

    var uiState by mutableStateOf(UsernameUiState())
        private set

    private val checker = UsernameChecker()
    private var searchJob: Job? = null
    private var siteOrder: Map<String, Int> = emptyMap()

    init {
        viewModelScope.launch {
            val loaded = withContext(Dispatchers.IO) {
                UsernameSiteLoader.loadCached(application.assets)
            }
            sites = loaded
            siteOrder = loaded.withIndex().associate { (i, site) -> site.name to i }
            if (!uiState.searching && uiState.results.isEmpty()) {
                uiState = uiState.copy(total = loaded.size)
            }
        }
    }

    fun sitesForCategory(category: String?): List<UsernameSite> = when (category) {
        null -> sites
        CATEGORY_POPULAR -> sites.filter { it.name in POPULAR_SITE_NAMES }
        else -> sites.filter { it.category == category }
    }

    fun search(username: String, category: String?) {
        val name = username.trim()
        if (name.isEmpty() || uiState.searching) return
        val selectedSites = sitesForCategory(category)
        if (selectedSites.isEmpty()) return

        searchJob?.cancel()
        uiState = UsernameUiState(
            searching = true,
            total = selectedSites.size,
            searchedName = name,
            searchedCategory = category,
        )
        runCheck(name = name, targetSites = selectedSites, existingResults = emptyMap())
    }

    fun retryUnknown() {
        val current = uiState
        if (current.searching || current.searchedName.isEmpty()) return
        val unknownSites = current.results
            .filter { it.status == CheckStatus.UNKNOWN }
            .map { it.site }
        if (unknownSites.isEmpty()) return

        val preserved = current.results
            .filter { it.status != CheckStatus.UNKNOWN }
            .associateBy { it.site.name }
        searchJob?.cancel()
        uiState = current.copy(
            searching = true,
            done = preserved.size,
            total = preserved.size + unknownSites.size,
        )
        runCheck(
            name = current.searchedName,
            targetSites = unknownSites,
            existingResults = preserved,
        )
    }

    private fun runCheck(
        name: String,
        targetSites: List<UsernameSite>,
        existingResults: Map<String, SiteResult>,
    ) {
        searchJob = viewModelScope.launch {
            val collected = LinkedHashMap<String, SiteResult>(existingResults)
            var dirty = false
            val lock = Any()

            suspend fun emitSnapshot(stillSearching: Boolean) {
                val snapshot = synchronized(lock) {
                    dirty = false
                    collected.values.toList()
                }
                val sorted = withContext(Dispatchers.Default) {
                    snapshot.sortedBy { siteOrder[it.site.name] ?: Int.MAX_VALUE }
                }
                uiState = uiState.copy(
                    searching = stillSearching,
                    done = sorted.size,
                    results = sorted,
                )
            }

            // 在当前 searchJob 作用域内定时批量刷新 UI，取消时自动停止，杜绝竞态与过期覆写
            val ticker = launch {
                while (isActive) {
                    delay(350)
                    val shouldEmit = synchronized(lock) { dirty }
                    if (shouldEmit) {
                        emitSnapshot(stillSearching = true)
                    }
                }
            }

            try {
                checker.checkAll(name, targetSites) { result ->
                    synchronized(lock) {
                        collected[result.site.name] = result
                        dirty = true
                    }
                }
            } finally {
                ticker.cancel()
            }
            emitSnapshot(stillSearching = false)
        }
    }

    fun cancelSearch() {
        searchJob?.cancel()
        searchJob = null
        uiState = uiState.copy(searching = false)
    }

    fun clearResults() {
        if (!uiState.searching) uiState = UsernameUiState(total = sites.size)
    }
}

private data class StatusStyle(val icon: ImageVector, val color: Color, val labelRes: Int)

@Composable
private fun categoryLabel(category: String?): String = when (category) {
    null -> stringResource(R.string.username_category_all)
    CATEGORY_POPULAR -> stringResource(R.string.username_category_popular)
    "social" -> stringResource(R.string.username_category_social)
    "developer" -> stringResource(R.string.username_category_developer)
    "video" -> stringResource(R.string.username_category_video)
    "messaging" -> stringResource(R.string.username_category_messaging)
    "blogging" -> stringResource(R.string.username_category_blogging)
    "design" -> stringResource(R.string.username_category_design)
    "audio" -> stringResource(R.string.username_category_audio)
    "knowledge" -> stringResource(R.string.username_category_knowledge)
    "professional" -> stringResource(R.string.username_category_professional)
    "gaming" -> stringResource(R.string.username_category_gaming)
    else -> category
}

@Composable
private fun issueText(result: SiteResult): String? = when (result.issue) {
    CheckIssue.TIMEOUT -> stringResource(R.string.username_issue_timeout)
    CheckIssue.DNS -> stringResource(R.string.username_issue_dns)
    CheckIssue.TLS -> stringResource(R.string.username_issue_tls)
    CheckIssue.BLOCKED -> stringResource(R.string.username_issue_blocked)
    CheckIssue.RATE_LIMITED -> stringResource(R.string.username_issue_rate_limited)
    CheckIssue.HTTP_ERROR -> stringResource(
        R.string.username_issue_http,
        result.httpCode ?: 0,
    )
    CheckIssue.NETWORK -> stringResource(R.string.username_issue_network)
    CheckIssue.INVALID_USERNAME -> stringResource(R.string.username_issue_invalid_format)
    null -> null
}

@Composable
private fun statusStyle(status: CheckStatus): StatusStyle {
    val darkTheme = LocalDarkTheme.current
    val foundColor = if (darkTheme) Color(0xFF81C995) else Color(0xFF188038)
    val notFoundColor = if (darkTheme) Color(0xFFF28B82) else Color(0xFFD93025)
    val unknownColor = if (darkTheme) Color(0xFFFDD663) else Color(0xFFF29900)
    return when (status) {
        CheckStatus.FOUND -> StatusStyle(
            Icons.Filled.CheckCircle,
            foundColor,
            R.string.status_found,
        )
        CheckStatus.NOT_FOUND -> StatusStyle(
            Icons.Filled.Cancel,
            notFoundColor,
            R.string.status_not_found,
        )
        CheckStatus.UNKNOWN -> StatusStyle(
            Icons.AutoMirrored.Filled.Help,
            unknownColor,
            R.string.status_unknown,
        )
        CheckStatus.SKIPPED -> StatusStyle(
            Icons.AutoMirrored.Filled.Help,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.status_skipped,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsernameScreen(
    modifier: Modifier = Modifier,
    pendingQuery: String? = null,
    onConsumePendingQuery: () -> Unit = {},
    vm: UsernameViewModel = viewModel(),
) {
    var input by rememberSaveable { mutableStateOf("") }
    var activeFilter by rememberSaveable { mutableStateOf(ResultFilter.ALL) }
    var resultFilterQuery by rememberSaveable { mutableStateOf("") }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(CATEGORY_POPULAR) }
    val sites = vm.sites
    val popularCount = remember(sites) { sites.count { it.name in POPULAR_SITE_NAMES } }
    val categories = remember(sites, popularCount) {
        buildList {
            add(null)
            if (popularCount > 0) add(CATEGORY_POPULAR)
            addAll(sites.map { it.category }.distinct())
        }
    }
    val selectedSites = remember(sites, selectedCategory) {
        vm.sitesForCategory(selectedCategory)
    }
    val state = vm.uiState
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val keyboard = LocalSoftwareKeyboardController.current
    val uiScope = rememberCoroutineScope()
    val snackbarHostState = remember { SnackbarHostState() }
    val copiedMessage = stringResource(R.string.copied)
    val exportSuccessMessage = stringResource(R.string.export_success)

    var pendingExport by remember { mutableStateOf("") }
    var poster by remember { mutableStateOf<PosterArtifact?>(null) }

    LaunchedEffect(pendingQuery, sites.isNotEmpty()) {
        val query = pendingQuery ?: return@LaunchedEffect
        if (sites.isEmpty()) return@LaunchedEffect
        input = query
        activeFilter = ResultFilter.ALL
        resultFilterQuery = ""
        vm.search(query, selectedCategory)
        onConsumePendingQuery()
    }

    val posterLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val source = poster?.file ?: return@rememberLauncherForActivityResult
        if (uri == null) return@rememberLauncherForActivityResult
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.use { output ->
                        source.inputStream().use { inputStream -> inputStream.copyTo(output) }
                    } ?: error("Cannot open output stream")
                }
            }
            val msg = if (saved.isSuccess) {
                exportSuccessMessage
            } else {
                context.getString(R.string.export_failed, saved.exceptionOrNull()?.message ?: "?")
            }
            snackbarHostState.showSnackbar(msg)
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val content = pendingExport
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                        writer.write(content)
                    } ?: error("Cannot open output stream")
                }
            }
            val msg = if (saved.isSuccess) {
                exportSuccessMessage
            } else {
                context.getString(R.string.export_failed, saved.exceptionOrNull()?.message ?: "?")
            }
            snackbarHostState.showSnackbar(msg)
        }
    }
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val content = pendingExport
        uiScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use { writer ->
                        writer.write(content)
                    } ?: error("Cannot open output stream")
                }
            }
            val msg = if (saved.isSuccess) {
                exportSuccessMessage
            } else {
                context.getString(R.string.export_failed, saved.exceptionOrNull()?.message ?: "?")
            }
            snackbarHostState.showSnackbar(msg)
        }
    }

    val foundCount = remember(state.results) { state.results.count { it.status == CheckStatus.FOUND } }
    val unknownCount = remember(state.results) { state.results.count { it.status == CheckStatus.UNKNOWN } }
    val notFoundCount = remember(state.results) { state.results.count { it.status == CheckStatus.NOT_FOUND } }
    val skippedCount = remember(state.results) { state.results.count { it.status == CheckStatus.SKIPPED } }

    val visibleResults = remember(state.results, activeFilter, resultFilterQuery) {
        val statusFiltered = when (activeFilter) {
            ResultFilter.ALL -> state.results
            ResultFilter.FOUND -> state.results.filter { it.status == CheckStatus.FOUND }
            ResultFilter.UNKNOWN -> state.results.filter { it.status == CheckStatus.UNKNOWN }
            ResultFilter.NOT_FOUND -> state.results.filter { it.status == CheckStatus.NOT_FOUND }
            ResultFilter.SKIPPED -> state.results.filter { it.status == CheckStatus.SKIPPED }
        }
        val keyword = resultFilterQuery.trim()
        if (keyword.isEmpty()) {
            statusFiltered
        } else {
            statusFiltered.filter {
                it.site.name.contains(keyword, ignoreCase = true) ||
                    it.url.contains(keyword, ignoreCase = true)
            }
        }
    }

    poster?.let { artifact ->
        AlertDialog(
            onDismissRequest = {
                artifact.bitmap.recycle()
                poster = null
            },
            title = { Text(stringResource(R.string.username_poster_preview)) },
            text = {
                Image(
                    bitmap = artifact.bitmap.asImageBitmap(),
                    contentDescription = stringResource(R.string.username_poster_preview),
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(3f / 4f),
                )
            },
            confirmButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = {
                        val safe = UsernamePoster.safeFileName(state.searchedName)
                        posterLauncher.launch("ghosttrack_${safe}.png")
                    }) { Text(stringResource(R.string.username_poster_save)) }
                    TextButton(onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "image/png"
                            putExtra(Intent.EXTRA_STREAM, artifact.uri)
                            clipData = ClipData.newUri(context.contentResolver, "GhostTrack poster", artifact.uri)
                            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                        }
                        context.startActivity(
                            Intent.createChooser(intent, context.getString(R.string.username_poster_share)),
                        )
                    }) { Text(stringResource(R.string.username_poster_share)) }
                }
            },
            dismissButton = {
                TextButton(onClick = {
                    artifact.bitmap.recycle()
                    poster = null
                }) { Text(stringResource(R.string.close)) }
            },
        )
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.username_title)) }) },
        snackbarHost = { SnackbarHost(snackbarHostState) },
        modifier = modifier,
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(16.dp),
                horizontalArrangement = Arrangement.spacedBy(12.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                OutlinedTextField(
                    value = input,
                    onValueChange = { input = it },
                    label = { Text(stringResource(R.string.username_hint)) },
                    placeholder = { Text(stringResource(R.string.username_placeholder)) },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    trailingIcon = if (input.isNotEmpty() && !state.searching) {
                        {
                            IconButton(onClick = { input = "" }) {
                                Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear))
                            }
                        }
                    } else null,
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(
                        onSearch = {
                            keyboard?.hide()
                            if (!state.searching && input.isNotBlank()) {
                                activeFilter = ResultFilter.ALL
                                resultFilterQuery = ""
                                vm.search(input, selectedCategory)
                            }
                        },
                    ),
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        keyboard?.hide()
                        if (state.searching) {
                            vm.cancelSearch()
                        } else {
                            activeFilter = ResultFilter.ALL
                            resultFilterQuery = ""
                            vm.search(input, selectedCategory)
                        }
                    },
                    enabled = state.searching || (input.isNotBlank() && sites.isNotEmpty()),
                ) {
                    Icon(
                        if (state.searching) Icons.Filled.Stop else Icons.Filled.Search,
                        contentDescription = null,
                    )
                    Text(
                        stringResource(
                            if (state.searching) R.string.username_stop
                            else R.string.username_search,
                        ),
                    )
                }
            }

            LazyRow(
                contentPadding = PaddingValues(horizontal = 16.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                items(categories, key = { it ?: "all" }) { category ->
                    FilterChip(
                        selected = selectedCategory == category,
                        onClick = {
                            if (!state.searching) {
                                selectedCategory = category
                                activeFilter = ResultFilter.ALL
                                resultFilterQuery = ""
                                vm.clearResults()
                            }
                        },
                        enabled = !state.searching,
                        label = {
                            val count = when (category) {
                                null -> sites.size
                                CATEGORY_POPULAR -> popularCount
                                else -> sites.count { it.category == category }
                            }
                            Text("${categoryLabel(category)} · $count")
                        },
                    )
                }
            }

            if (state.searching || state.results.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        progress = { state.done.toFloat() / state.total.coerceAtLeast(1) },
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        text = if (state.searching) {
                            "${state.done}/${state.total}"
                        } else {
                            stringResource(R.string.username_found, foundCount)
                        },
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }

            if (!state.searching && state.results.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    if (unknownCount > 0) {
                        item {
                            OutlinedButton(onClick = { vm.retryUnknown() }) {
                                Icon(Icons.Filled.Refresh, contentDescription = null)
                                Spacer(Modifier.width(4.dp))
                                Text(stringResource(R.string.username_retry_unknown, unknownCount))
                            }
                        }
                    }
                    item {
                        Button(onClick = {
                            uiScope.launch {
                                poster = withContext(Dispatchers.Default) {
                                    UsernamePoster.create(
                                        context = context,
                                        username = state.searchedName,
                                        results = state.results,
                                    )
                                }
                            }
                        }) {
                            Icon(Icons.Filled.Image, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.username_poster))
                        }
                    }
                    item {
                        OutlinedButton(onClick = {
                            val reportCategory = if (state.searchedCategory == CATEGORY_POPULAR) {
                                "popular"
                            } else {
                                state.searchedCategory
                            }
                            val report = textReport(
                                state.searchedName,
                                reportCategory,
                                state.results,
                            )
                            context.shareText(
                                subject = "GhostTrack · ${state.searchedName}",
                                text = report,
                                chooserTitle = context.getString(R.string.username_share),
                            )
                        }) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.username_share))
                        }
                    }
                    item {
                        OutlinedButton(
                            enabled = foundCount > 0,
                            onClick = {
                                clipboard.setText(AnnotatedString(foundLinks(state.results)))
                                uiScope.launch { snackbarHostState.showSnackbar(copiedMessage) }
                            },
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null)
                            Spacer(Modifier.width(4.dp))
                            Text(stringResource(R.string.username_copy_found))
                        }
                    }
                    item {
                        TextButton(onClick = {
                            val safe = UsernamePoster.safeFileName(state.searchedName)
                            pendingExport = csvReport(state.results)
                            csvLauncher.launch("ghosttrack_${safe}.csv")
                        }) {
                            Icon(Icons.Filled.Download, contentDescription = null)
                            Text("CSV")
                        }
                    }
                    item {
                        TextButton(onClick = {
                            val safe = UsernamePoster.safeFileName(state.searchedName)
                            val reportCategory = if (state.searchedCategory == CATEGORY_POPULAR) {
                                "popular"
                            } else {
                                state.searchedCategory
                            }
                            pendingExport = jsonReport(
                                state.searchedName,
                                reportCategory,
                                state.results,
                            )
                            jsonLauncher.launch("ghosttrack_${safe}.json")
                        }) {
                            Icon(Icons.Filled.Download, contentDescription = null)
                            Text("JSON")
                        }
                    }
                }
            }

            if (state.results.isNotEmpty()) {
                LazyRow(
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    item {
                        FilterChip(
                            selected = activeFilter == ResultFilter.ALL,
                            onClick = { activeFilter = ResultFilter.ALL },
                            label = { Text("${stringResource(R.string.username_filter_all)} ${state.results.size}") },
                        )
                    }
                    item {
                        FilterChip(
                            selected = activeFilter == ResultFilter.FOUND,
                            onClick = { activeFilter = ResultFilter.FOUND },
                            label = { Text(stringResource(R.string.username_filter_found, foundCount)) },
                        )
                    }
                    if (unknownCount > 0) {
                        item {
                            FilterChip(
                                selected = activeFilter == ResultFilter.UNKNOWN,
                                onClick = { activeFilter = ResultFilter.UNKNOWN },
                                label = { Text(stringResource(R.string.username_filter_unknown, unknownCount)) },
                            )
                        }
                    }
                    if (notFoundCount > 0) {
                        item {
                            FilterChip(
                                selected = activeFilter == ResultFilter.NOT_FOUND,
                                onClick = { activeFilter = ResultFilter.NOT_FOUND },
                                label = { Text(stringResource(R.string.username_filter_not_found, notFoundCount)) },
                            )
                        }
                    }
                    if (skippedCount > 0) {
                        item {
                            FilterChip(
                                selected = activeFilter == ResultFilter.SKIPPED,
                                onClick = { activeFilter = ResultFilter.SKIPPED },
                                label = { Text(stringResource(R.string.username_filter_skipped, skippedCount)) },
                            )
                        }
                    }
                }

                if (state.results.size > 15) {
                    OutlinedTextField(
                        value = resultFilterQuery,
                        onValueChange = { resultFilterQuery = it },
                        placeholder = { Text(stringResource(R.string.username_search_filter_hint)) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        leadingIcon = { Icon(Icons.Filled.Search, contentDescription = null) },
                        trailingIcon = if (resultFilterQuery.isNotEmpty()) {
                            {
                                IconButton(onClick = { resultFilterQuery = "" }) {
                                    Icon(Icons.Filled.Clear, contentDescription = stringResource(R.string.clear))
                                }
                            }
                        } else null,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp),
                    )
                }
            }

            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                if (!state.searching && state.results.isEmpty()) {
                    item(key = "available_header") {
                        Column(modifier = Modifier.padding(vertical = 8.dp)) {
                            Text(
                                text = stringResource(
                                    R.string.username_available_sites,
                                    selectedSites.size,
                                ),
                                style = MaterialTheme.typography.titleMedium,
                            )
                            Text(
                                text = stringResource(R.string.username_available_hint),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    items(selectedSites, key = { "available_${it.name}" }) { site ->
                        ListItem(
                            headlineContent = { Text(site.name) },
                            supportingContent = {
                                Text(
                                    categoryLabel(site.category),
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            },
                            leadingContent = {
                                Icon(
                                    Icons.Filled.Language,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.primary,
                                )
                            },
                            trailingContent = {
                                Text(
                                    stringResource(R.string.username_ready),
                                    style = MaterialTheme.typography.labelMedium,
                                    color = MaterialTheme.colorScheme.secondary,
                                )
                            },
                        )
                    }
                } else {
                    items(visibleResults, key = { it.site.name }) { result ->
                        val style = statusStyle(result.status)
                        val label = stringResource(style.labelRes)
                        ListItem(
                            headlineContent = { Text(result.site.name) },
                            supportingContent = {
                                Column {
                                    Text(
                                        result.url,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                        style = MaterialTheme.typography.bodySmall,
                                    )
                                    issueText(result)?.let { issue ->
                                        Text(
                                            issue,
                                            style = MaterialTheme.typography.labelMedium,
                                            color = MaterialTheme.colorScheme.tertiary,
                                        )
                                    }
                                }
                            },
                            leadingContent = {
                                Icon(style.icon, contentDescription = label, tint = style.color)
                            },
                            trailingContent = {
                                Text(
                                    label,
                                    style = MaterialTheme.typography.labelLarge,
                                    color = style.color,
                                )
                            },
                            modifier = Modifier.clickable { context.openUrl(result.url) },
                        )
                    }
                }
            }
        }
    }
}
