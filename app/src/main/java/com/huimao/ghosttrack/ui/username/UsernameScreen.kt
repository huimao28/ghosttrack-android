package com.huimao.ghosttrack.ui.username

import android.app.Application
import android.content.ClipData
import android.content.Intent
import android.os.SystemClock
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Help
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ListItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewmodel.compose.viewModel
import com.huimao.ghosttrack.R
import com.huimao.ghosttrack.data.username.CheckIssue
import com.huimao.ghosttrack.data.username.CheckStatus
import com.huimao.ghosttrack.data.username.SiteResult
import com.huimao.ghosttrack.data.username.csvReport
import com.huimao.ghosttrack.data.username.foundLinks
import com.huimao.ghosttrack.data.username.jsonReport
import com.huimao.ghosttrack.data.username.textReport
import com.huimao.ghosttrack.data.username.PosterArtifact
import com.huimao.ghosttrack.data.username.UsernameChecker
import com.huimao.ghosttrack.data.username.UsernamePoster
import com.huimao.ghosttrack.data.username.UsernameSite
import com.huimao.ghosttrack.data.username.UsernameSiteLoader
import com.huimao.ghosttrack.ui.components.openUrl
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.util.Collections

data class UsernameUiState(
    val searching: Boolean = false,
    val done: Int = 0,
    val total: Int = 0,
    val results: List<SiteResult> = emptyList(),
    val searchedName: String = "",
    val searchedCategory: String? = null,
)

class UsernameViewModel(application: Application) : AndroidViewModel(application) {
    val sites: List<UsernameSite> = UsernameSiteLoader.load(application.assets)

    var uiState by mutableStateOf(UsernameUiState(total = sites.size))
        private set

    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val checker = UsernameChecker()
    private var searchJob: Job? = null
    private val siteOrder: Map<String, Int> =
        sites.withIndex().associate { (i, site) -> site.name to i }

    fun search(username: String, category: String?) {
        val name = username.trim()
        if (name.isEmpty() || uiState.searching) return
        val selectedSites = if (category == null) {
            sites
        } else {
            sites.filter { it.category == category }
        }
        uiState = UsernameUiState(
            searching = true,
            total = selectedSites.size,
            searchedName = name,
            searchedCategory = category,
        )
        searchJob = scope.launch {
            // 结果批量刷新（最多每 400ms 一次），避免连续重组造成卡顿
            val collected = Collections.synchronizedList(mutableListOf<SiteResult>())
            var lastEmit = 0L
            suspend fun emit() {
                val snapshot = synchronized(collected) { collected.toList() }
                val sorted = snapshot.sortedBy { siteOrder[it.site.name] ?: Int.MAX_VALUE }
                uiState = uiState.copy(done = snapshot.size, results = sorted)
            }
            withContext(Dispatchers.IO) {
                checker.checkAll(name, selectedSites) { result ->
                    collected.add(result)
                    val now = SystemClock.uptimeMillis()
                    if (now - lastEmit >= 400 || collected.size == selectedSites.size) {
                        lastEmit = now
                        scope.launch { emit() }
                    }
                }
            }
            val snapshot = synchronized(collected) { collected.toList() }
            val sorted = snapshot.sortedBy { siteOrder[it.site.name] ?: Int.MAX_VALUE }
            uiState = uiState.copy(searching = false, done = snapshot.size, results = sorted)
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

    override fun onCleared() {
        scope.cancel()
        super.onCleared()
    }
}

private data class StatusStyle(val icon: ImageVector, val color: Color, val labelRes: Int)

@Composable
private fun categoryLabel(category: String?): String = when (category) {
    null -> stringResource(R.string.username_category_all)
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
    val darkTheme = isSystemInDarkTheme()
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
            Icons.Filled.Help,
            unknownColor,
            R.string.status_unknown,
        )
        CheckStatus.SKIPPED -> StatusStyle(
            Icons.Filled.Help,
            MaterialTheme.colorScheme.onSurfaceVariant,
            R.string.status_skipped,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun UsernameScreen(
    modifier: Modifier = Modifier,
    vm: UsernameViewModel = viewModel(),
) {
    var input by rememberSaveable { mutableStateOf("") }
    var foundOnly by rememberSaveable { mutableStateOf(false) }
    var selectedCategory by rememberSaveable { mutableStateOf<String?>(null) }
    val sites = vm.sites
    val categories = listOf<String?>(null) + sites.map { it.category }.distinct()
    val selectedSites = if (selectedCategory == null) {
        sites
    } else {
        sites.filter { it.category == selectedCategory }
    }
    val state = vm.uiState
    val context = LocalContext.current
    val clipboard = LocalClipboardManager.current
    val uiScope = rememberCoroutineScope()
    var pendingExport by remember { mutableStateOf("") }
    var poster by remember { mutableStateOf<PosterArtifact?>(null) }
    val posterLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("image/png"),
    ) { uri ->
        val source = poster?.file ?: return@rememberLauncherForActivityResult
        uri?.let { target ->
            context.contentResolver.openOutputStream(target)?.use { output ->
                source.inputStream().use { input -> input.copyTo(output) }
            }
        }
    }
    val csvLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/csv"),
    ) { uri ->
        uri?.let { context.contentResolver.openOutputStream(it)?.bufferedWriter()?.use { writer -> writer.write(pendingExport) } }
    }
    val jsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        uri?.let { context.contentResolver.openOutputStream(it)?.bufferedWriter()?.use { writer -> writer.write(pendingExport) } }
    }
    val foundCount = state.results.count { it.status == CheckStatus.FOUND }
    val visibleResults = if (foundOnly) {
        state.results.filter { it.status == CheckStatus.FOUND }
    } else {
        state.results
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
            },
            dismissButton = {
                TextButton(onClick = {
                    posterLauncher.launch("ghosttrack_${state.searchedName}.png")
                }) { Text(stringResource(R.string.username_poster_save)) }
            },
        )
    }

    Scaffold(
        topBar = { TopAppBar(title = { Text(stringResource(R.string.username_title)) }) },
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
                    modifier = Modifier.weight(1f),
                )
                Button(
                    onClick = {
                        if (state.searching) {
                            vm.cancelSearch()
                        } else {
                            vm.search(input, selectedCategory)
                        }
                    },
                    enabled = state.searching || input.isNotBlank(),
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
                                foundOnly = false
                                vm.clearResults()
                            }
                        },
                        enabled = !state.searching,
                        label = {
                            val count = if (category == null) {
                                sites.size
                            } else {
                                sites.count { it.category == category }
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
                        .padding(horizontal = 16.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    LinearProgressIndicator(
                        progress = state.done.toFloat() / state.total.coerceAtLeast(1),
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
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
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
                            Text(stringResource(R.string.username_poster))
                        }
                    }
                    item {
                        OutlinedButton(onClick = {
                            val report = textReport(
                                state.searchedName,
                                state.searchedCategory,
                                state.results,
                            )
                            val intent = Intent(Intent.ACTION_SEND).apply {
                                type = "text/plain"
                                putExtra(Intent.EXTRA_SUBJECT, "GhostTrack · ${state.searchedName}")
                                putExtra(Intent.EXTRA_TEXT, report)
                            }
                            context.startActivity(
                                Intent.createChooser(intent, context.getString(R.string.username_share)),
                            )
                        }) {
                            Icon(Icons.Filled.Share, contentDescription = null)
                            Text(stringResource(R.string.username_share))
                        }
                    }
                    item {
                        OutlinedButton(
                            enabled = foundCount > 0,
                            onClick = {
                                clipboard.setText(AnnotatedString(foundLinks(state.results)))
                            },
                        ) {
                            Icon(Icons.Filled.ContentCopy, contentDescription = null)
                            Text(stringResource(R.string.username_copy_found))
                        }
                    }
                    item {
                        TextButton(onClick = {
                            pendingExport = csvReport(state.results)
                            csvLauncher.launch("ghosttrack_${state.searchedName}.csv")
                        }) {
                            Icon(Icons.Filled.Download, contentDescription = null)
                            Text("CSV")
                        }
                    }
                    item {
                        TextButton(onClick = {
                            pendingExport = jsonReport(
                                state.searchedName,
                                state.searchedCategory,
                                state.results,
                            )
                            jsonLauncher.launch("ghosttrack_${state.searchedName}.json")
                        }) {
                            Icon(Icons.Filled.Download, contentDescription = null)
                            Text("JSON")
                        }
                    }
                }
            }

            if (state.results.isNotEmpty()) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = !foundOnly,
                        onClick = { foundOnly = false },
                        label = { Text(stringResource(R.string.username_filter_all)) },
                    )
                    FilterChip(
                        selected = foundOnly,
                        onClick = { foundOnly = true },
                        label = {
                            Text(stringResource(R.string.username_filter_found, foundCount))
                        },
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
