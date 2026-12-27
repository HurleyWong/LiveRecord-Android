package com.hurleywong.liverecord

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.core.content.IntentCompat
import androidx.activity.ComponentActivity
import androidx.activity.compose.*
import androidx.activity.enableEdgeToEdge
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.*
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.*
import androidx.compose.ui.draw.*
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.*
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.*
import kotlin.math.roundToInt

class MainActivity : ComponentActivity() {
    private val vm by viewModels<Journal>()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        if (savedInstanceState == null && intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY == 0)
            receiveImage(intent, initial = true)
        setContent {
            val dark = vm.theme == 2 || (vm.theme == 0 && isSystemInDarkTheme())
            SideEffect {
                androidx.core.view.WindowCompat.getInsetsController(window, window.decorView).apply {
                    isAppearanceLightStatusBars = !dark
                    isAppearanceLightNavigationBars = !dark
                }
            }
            MaterialTheme(colorScheme = if (dark) Night else Day) {
                Surface(color = colors.surface) { Home(vm) }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        receiveImage(intent)
    }

    private fun receiveImage(intent: Intent, initial: Boolean = false) {
        if (intent.type?.startsWith("image/") != true) return
        if (intent.action != Intent.ACTION_SEND && intent.action != Intent.ACTION_SEND_MULTIPLE) return
        val busyNow = vm.draft != null || vm.importOpen || vm.dateChoice != null ||
            vm.updates.screen != null || vm.maoyanSyncOpen || vm.concertSearch != null ||
            vm.batchImport != null || vm.visionDialogOpen || vm.sharePreview != null || (vm.busy && !initial)
        if (busyNow) {
            vm.notifyUser("请先完成当前操作，再分享演出截图")
            return
        }
        val shareAuthority = packageName + ".share"
        if (intent.action == Intent.ACTION_SEND_MULTIPLE) {
            val uris = (IntentCompat.getParcelableArrayListExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
                ?: intent.clipData?.let { cd -> (0 until cd.itemCount).mapNotNull { cd.getItemAt(it).uri } }
                ?: emptyList())
                .filter { it.scheme == "content" && it.authority != shareAuthority }
            if (uris.isEmpty()) {
                vm.notifyUser("请选择演出详情或订单截图")
                return
            }
            if (uris.size == 1) {
                if (!initial) vm.switch(0)
                vm.edit(Entry(false))
                vm.readScreenshot(uris.first())
            } else {
                vm.readBatchScreenshots(uris)
            }
            return
        }
        val uri = IntentCompat.getParcelableExtra(intent, Intent.EXTRA_STREAM, Uri::class.java)
            ?: intent.clipData?.takeIf { it.itemCount > 0 }?.getItemAt(0)?.uri
        if (uri == null || uri.scheme != "content" || uri.authority == shareAuthority) {
            vm.notifyUser("请在添加演出时选择详情或订单截图")
            return
        }
        if (!initial) vm.switch(0)
        vm.edit(Entry(false))
        vm.readScreenshot(uri)
    }
}

@Composable private fun Home(vm: Journal) {
    var menu by remember { mutableStateOf(false) }
    var discard by remember { mutableStateOf(false) }
    val batchPicker = rememberLauncherForActivityResult(ActivityResultContracts.GetMultipleContents()) { uris ->
        if (uris.isNotEmpty()) vm.readBatchScreenshots(uris)
    }
    val pickBatch = { batchPicker.launch("image/*") }
    val items = remember(vm.entries, vm.tab, vm.query, vm.filter, vm.ascending) {
        vm.entries.filter { it.album == vm.album && it.matches(vm.query) && (vm.filter.isEmpty() || it.status == vm.filter) }
            .let { if (vm.ascending) it.sortedBy(Entry::date) else it.sortedByDescending(Entry::date) }
    }
    val current = items.find { it.id == vm.selected }
    val batchState = vm.batchImport
    val searchSession = vm.concertSearch
    fun back() {
        if (vm.busy) return
        when {
            searchSession != null -> vm.concertSearch = null
            batchState != null -> if (!batchState.running && !batchState.enriching && !batchState.saving) vm.closeBatchImport()
            vm.maoyanSyncOpen -> vm.maoyanSyncOpen = false
            menu -> menu = false
            vm.draft != null -> discard = true
            vm.stats -> vm.stats = false
            vm.selected != null -> vm.selected = null
            vm.searching -> vm.endSearch()
            else -> vm.switch(0)
        }
    }
    BackHandler(
        searchSession != null || batchState != null || vm.maoyanSyncOpen || menu || vm.draft != null ||
            vm.selected != null || vm.stats || vm.tab != 0 || vm.busy || vm.searching
    ) { back() }
    BoxWithConstraints(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing)) {
        val wide = maxWidth >= 660.dp
        val paneWidth = (maxWidth * .45f).coerceIn(314.dp, 480.dp)
        val editing = vm.draft != null
        val detail = current != null || vm.stats
        val focus = current ?: items.firstOrNull()
        val showLeft = wide || (!editing && !detail)
        when {
            searchSession != null -> ConcertSearchScreen(vm, searchSession) { vm.concertSearch = null }
            batchState != null -> BatchImportScreen(vm, batchState, vm::closeBatchImport)
            vm.maoyanSyncOpen -> MaoyanOrdersScreen(vm) { vm.maoyanSyncOpen = false }
            else -> {
                Row(Modifier.fillMaxSize()) {
                    if (showLeft) {
                        Box(if (wide) Modifier.width(paneWidth).fillMaxHeight().clipToBounds() else Modifier.fillMaxSize()) {
                            if (vm.tab == 2) Settings(vm, wide, pickBatch)
                            else Collection(vm, items, wide, if (wide && !vm.stats && !editing) focus else null, pickBatch) { menu = true }
                            if (!editing && !vm.searching) Dock(vm, Modifier.align(Alignment.BottomCenter))
                            if (editing) Surface(Modifier.fillMaxSize().clickable { back() }, color = colors.background.copy(.55f)) {}
                        }
                    }
                    if (wide || editing || detail) {
                        if (wide) VerticalDivider(color = colors.outlineVariant)
                        Box(Modifier.weight(1f)) {
                            when {
                                editing -> Editor(vm, ::back)
                                vm.tab == 2 -> About()
                                vm.stats -> Statistics(vm, ::back)
                                focus != null -> Details(vm, focus, wide, ::back)
                                else -> IdlePane(vm.album)
                            }
                        }
                    }
                }
                if (menu) {
                    // Keep this menu within the existing window when changing panes or tabs.
                    Box(Modifier.fillMaxSize().background(Color.Black.copy(.10f))
                        .clickable(interactionSource = null, indication = null, onClickLabel = "关闭菜单") { menu = false })
                    Box(if (wide) Modifier.width(paneWidth) else Modifier.fillMaxWidth()) {
                        Options(vm, Modifier.align(Alignment.TopEnd).padding(top = 48.dp, end = 10.dp), pickBatch) { menu = false }
                    }
                }
            }
        }
        if (vm.busy) Surface(Modifier.fillMaxSize().clickable {}, color = colors.background.copy(.35f)) {
            Box(contentAlignment = Alignment.Center) { CircularProgressIndicator() }
        }
    }
    if (vm.sharePreview != null) ShareCardDialog(vm, vm.sharePreview!!) { vm.sharePreview = null }
    else if (vm.visionDialogOpen) VisionDialog(vm) { vm.visionDialogOpen = false }
    else if (vm.updates.screen != null) UpdateDialog(vm.updates)
    else if (vm.clipboardEnabled && !vm.busy && !menu && !discard && vm.draft == null &&
        !vm.importOpen && vm.dateChoice == null && !vm.maoyanSyncOpen && vm.concertSearch == null && vm.batchImport == null
    ) ClipboardImport(vm)
    if (discard) Confirm("放弃本次编辑？", "未保存的内容将丢失。", "放弃", { discard = false }) {
        vm.edit(null); discard = false
    }
}

// Constant-width floating capsule that glides smoothly into center when entering Settings
// (zero width stretching, zero BoxWithConstraints subcomposition, and pure Draw/Placement animation).
@Composable private fun Dock(vm: Journal, modifier: Modifier) {
    val names = listOf("票夹", "专辑", "设置")
    val icons = listOf(Icons.Outlined.ConfirmationNumber, Icons.Outlined.Album, Icons.Outlined.Settings)
    val active = listOf(Icons.Rounded.ConfirmationNumber, Icons.Rounded.Album, Icons.Rounded.Settings)
    val glow = if (vm.tab == 2) colors.background else colors.surface
    val capsuleShadow = if (night) Color.Black.copy(.42f) else Color.Black.copy(.10f)
    val pillFill = colors.primaryContainer
    val pillBorder = colors.outlineVariant
    val isSettings = vm.tab == 2
    val settingsShift = animateFloatAsState(
        targetValue = if (isSettings) 1f else 0f,
        animationSpec = spring(dampingRatio = 0.88f, stiffness = 420f),
        label = "dockCenter"
    )
    val activeSlot = animateFloatAsState(
        targetValue = vm.tab.toFloat(),
        animationSpec = spring(dampingRatio = 0.86f, stiffness = 500f),
        label = "dockTab"
    )
    Box(
        modifier.fillMaxWidth().background(Brush.verticalGradient(listOf(Color.Transparent, glow.copy(.96f)))),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.widthIn(max = 428.dp).fillMaxWidth()
                .padding(horizontal = 16.dp, vertical = 12.dp).height(60.dp)
        ) {
            // Right edit FAB fades & scales out purely on GPU graphicsLayer without changing sibling layout width.
            Box(
                Modifier.align(Alignment.CenterEnd).zIndex(0f).size(56.dp)
                    .graphicsLayer {
                        val p = settingsShift.value
                        val s = 1f - 0.34f * p
                        scaleX = s
                        scaleY = s
                        alpha = (1f - p * 1.45f).coerceIn(0f, 1f)
                        translationX = 8.dp.toPx() * p
                    }
                    .shadow(6.dp, CircleShape, ambientColor = capsuleShadow, spotColor = capsuleShadow)
                    .background(colors.primary, CircleShape).clip(CircleShape)
                    .then(
                        if (!isSettings) Modifier.clickable(role = Role.Button) { vm.edit(Entry(vm.album)) }
                        else Modifier
                    ),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Rounded.Edit,
                    if (isSettings) null else if (vm.album) "添加专辑" else "添加演出",
                    Modifier.size(23.dp),
                    tint = colors.onPrimary
                )
            }

            // Tab capsule keeps a constant width (fullWidth - 66dp) and glides +33dp to exact center on Settings.
            Box(
                Modifier.align(Alignment.CenterStart).zIndex(1f)
                    .fillMaxWidth().padding(end = 66.dp).height(60.dp)
                    .offset { IntOffset((33.dp.toPx() * settingsShift.value).roundToInt(), 0) }
                    .shadow(6.dp, CircleShape, ambientColor = capsuleShadow, spotColor = capsuleShadow)
                    .background(colors.surface.copy(.98f), CircleShape)
                    .border(1.dp, colors.outlineVariant, CircleShape)
                    .padding(4.dp)
            ) {
                Row(
                    Modifier.fillMaxSize().drawBehind {
                        val segW = size.width / 3f
                        val left = segW * activeSlot.value
                        val r = size.height / 2f
                        drawRoundRect(pillFill, Offset(left, 0f), Size(segW, size.height), CornerRadius(r, r))
                        drawRoundRect(
                            pillBorder,
                            Offset(left, 0f),
                            Size(segW, size.height),
                            CornerRadius(r, r),
                            style = Stroke(0.8.dp.toPx())
                        )
                    }
                ) {
                    names.forEachIndexed { i, name ->
                        val selected = vm.tab == i
                        val tint by animateColorAsState(if (selected) colors.onSurface else colors.onSurfaceVariant, label = "icon")
                        Column(
                            Modifier.weight(1f).fillMaxHeight().clip(CircleShape)
                                .selectable(selected, role = Role.Tab) { vm.switch(i) },
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center
                        ) {
                            Icon(if (selected) active[i] else icons[i], null, Modifier.size(21.dp), tint = tint)
                            Text(
                                name,
                                color = tint,
                                fontSize = 11.sp,
                                lineHeight = 14.sp,
                                fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Medium
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable private fun IdlePane(album: Boolean) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        MusicPaper(Modifier.fillMaxSize())
        Surface(
            shape = CircleShape,
            color = colors.surface,
            border = BorderStroke(1.dp, colors.outlineVariant)
        ) {
            Text(
                if (album) "选择一张专辑查看详情" else "选择一场演出查看详情",
                Modifier.padding(horizontal = 18.dp, vertical = 9.dp),
                color = colors.onSurfaceVariant,
                fontSize = 13.5.sp,
                fontWeight = FontWeight.Medium
            )
        }
    }
}
