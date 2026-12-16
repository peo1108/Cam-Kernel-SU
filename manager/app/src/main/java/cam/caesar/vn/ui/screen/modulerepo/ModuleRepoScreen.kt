package cam.caesar.vn.ui.screen.modulerepo

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalUriHandler
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import cam.caesar.vn.ui.navigation3.LocalNavigator
import cam.caesar.vn.ui.navigation3.Route
import cam.caesar.vn.ui.screen.flash.FlashIt
import cam.caesar.vn.ui.util.module.fetchModuleDetail
import cam.caesar.vn.ui.viewmodel.ModuleRepoViewModel
import cam.caesar.vn.ui.viewmodel.ModuleViewModel

@Composable
fun ModuleRepoScreen() {
    val navigator = LocalNavigator.current
    val viewModel = viewModel<ModuleRepoViewModel>()
    val uiState by viewModel.uiState.collectAsStateWithLifecycle()
    val installedVm = viewModel<ModuleViewModel>()
    val installedUiState by installedVm.uiState.collectAsStateWithLifecycle()

    LaunchedEffect(Unit) {
        if (uiState.modules.isEmpty()) {
            viewModel.refresh()
        }
        if (installedUiState.moduleList.isEmpty()) {
            installedVm.fetchModuleList()
        }
    }

    val actions = ModuleRepoActions(
        onBack = { navigator.pop() },
        onRefresh = viewModel::refresh,
        onSearchTextChange = viewModel::updateSearchText,
        onClearSearch = { viewModel.updateSearchText("") },
        onSearchStatusChange = viewModel::updateSearchStatus,
        onSetSortOrder = viewModel::setSortOrder,
        onOpenRepoDetail = { module ->
            val args = RepoModuleArg(
                moduleId = module.moduleId,
                moduleName = module.moduleName,
                authors = module.authors,
                authorsList = module.authorList.map { AuthorArg(it.name, it.link) },
                latestRelease = module.latestRelease,
                latestReleaseTime = module.latestReleaseTime,
                releases = emptyList()
            )
            navigator.push(Route.ModuleRepoDetail(args))
        },
    )

    ModuleRepoScreenMiuix(uiState, actions)
}

@Composable
fun ModuleRepoDetailScreen(module: RepoModuleArg) {
    val navigator = LocalNavigator.current
    val uriHandler = LocalUriHandler.current
    var readmeHtml by remember(module.moduleId) { mutableStateOf<String?>(null) }
    var readmeLoaded by remember(module.moduleId) { mutableStateOf(false) }
    var detailReleases by remember(module.moduleId) { mutableStateOf<List<ReleaseArg>>(emptyList()) }
    var webUrl by remember(module.moduleId) { mutableStateOf("") }
    var sourceUrl by remember(module.moduleId) { mutableStateOf("") }
    var loadFailed by remember(module.moduleId) { mutableStateOf(false) }
    var attempt by remember(module.moduleId) { mutableIntStateOf(0) }

    LaunchedEffect(module.moduleId, attempt) {
        if (module.moduleId.isNotEmpty()) {
            loadFailed = false
            readmeLoaded = false
            withContext(Dispatchers.IO) {
                runCatching {
                    // null when the request failed: say so instead of an empty page or a spinner forever
                    val detail = fetchModuleDetail(module.moduleId) ?: error("no detail")
                    readmeHtml = detail.readmeHtml
                    if (detail.url.isNotEmpty() && detail.url != "null") {
                        webUrl = detail.url
                    }
                    if (detail.sourceUrl.isNotEmpty() && detail.sourceUrl != "null") {
                        sourceUrl = detail.sourceUrl
                    }
                    detailReleases = detail.releases.map { r ->
                        ReleaseArg(
                            tagName = r.tagName,
                            name = r.name,
                            publishedAt = r.publishedAt,
                            assets = r.assets.map { a -> ReleaseAssetArg(a.name, a.downloadUrl, a.size, a.downloadCount) },
                            descriptionHTML = r.descriptionHTML
                        )
                    }
                }.onSuccess {
                    readmeLoaded = true
                }.onFailure {
                    loadFailed = true
                }
            }
        } else {
            readmeLoaded = true
        }
    }

    val state = ModuleRepoDetailUiState(
        module = module,
        readmeHtml = readmeHtml,
        readmeLoaded = readmeLoaded,
        loadFailed = loadFailed,
        detailReleases = detailReleases,
        webUrl = webUrl,
        sourceUrl = sourceUrl,
    )
    val actions = ModuleRepoDetailActions(
        onBack = { navigator.pop() },
        onOpenWebUrl = { if (webUrl.isNotEmpty()) uriHandler.openUri(webUrl) },
        onOpenUrl = uriHandler::openUri,
        onInstallModule = { uri -> navigator.push(Route.Flash(FlashIt.FlashModules(listOf(uri)))) },
        onRetry = { attempt++ },
    )

    ModuleRepoDetailScreenMiuix(state, actions)
}
