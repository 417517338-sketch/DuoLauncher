@file:OptIn(androidx.compose.foundation.ExperimentalFoundationApi::class)

package com.mycompany.iduo

import androidx.compose.foundation.Image
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.PushPin
import androidx.compose.material.icons.rounded.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.onLongClick
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.boundsInWindow
import androidx.compose.ui.res.stringResource

/** 全部应用区的两种排布：抽屉用图标网格，编辑「选择桌面应用」时仍用带图钉按钮的列表。 */
internal enum class LibraryLayout { LIST, GRID }

@Composable
internal fun AppLibrary(
    state: LauncherState, query: String, onQuery: (String) -> Unit,
    onLaunch: (AppEntry) -> Unit, onPin: (String, Boolean) -> Unit, onActions: (AppEntry) -> Unit,
    modifier: Modifier = Modifier, editing: Boolean = false,
    drag: HomeDragState? = null, page: Int? = null,
    onLaunchFrom: (AppEntry, android.graphics.Rect?) -> Unit = { app, _ -> onLaunch(app) },
    onTurnOnWork: (Long) -> Unit = {},
    layout: LibraryLayout = LibraryLayout.LIST,
) {
    val glass = !editing
    val palette = LocalDuoPalette.current
    val ink = if (glass) Ink else MaterialTheme.colorScheme.onSurface
    val pinned = remember(state.homeSlots, state.leadingSlots) {
        (state.homeSlots.asSequence() + state.leadingSlots.asSequence()).filterNotNull().toSet()
    }
    val hasWork = state.profiles.any { it.isWork } || state.apps.any { it.isWork }
    var showWork by remember { mutableStateOf(false) }
    val listState = rememberLazyListState()
    val selectedProfile = if (showWork) state.profiles.firstOrNull { it.isWork } else state.profiles.firstOrNull { it.isPersonal }
    LaunchedEffect(showWork, selectedProfile?.available, selectedProfile?.quiet) {
        listState.scrollToItem(0)
    }
    val visibleApps = remember(state.apps, query, showWork, hasWork) {
        state.apps.filter { (!hasWork || it.isWork == showWork) && it.label.contains(query.trim(), true) }
    }
    val groups = remember(visibleApps) {
        visibleApps.groupBy {
            it.label.firstOrNull()?.takeIf(Char::isLetter)?.uppercaseChar()?.toString() ?: "#"
        }
    }
    Surface(modifier, shape = RoundedCornerShape(24.dp),
        color = if (glass) Glass.copy(alpha = .48f) else MaterialTheme.colorScheme.surface,
        contentColor = ink,
        border = if (glass) BorderStroke(1.dp, Color.White.copy(alpha = .38f)) else null) {
        Column(Modifier.background(Brush.verticalGradient(if (glass)
            listOf(Color.White.copy(alpha = .09f), Color.Transparent) else listOf(Color.Transparent, Color.Transparent)))
            .padding(horizontal = 16.dp).padding(top = 18.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(if (editing) stringResource(R.string.library_choose_home_apps) else stringResource(R.string.library_all_apps), Modifier.weight(1f), style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Medium)
                Text(if (editing) stringResource(R.string.library_pinned_count, pinned.size) else "${visibleApps.size}", color = ink, fontSize = 12.sp)
            }
            if (hasWork) Row(Modifier.fillMaxWidth().padding(top = 10.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(selected = !showWork, onClick = { showWork = false }, label = { Text(stringResource(R.string.library_personal)) })
                FilterChip(selected = showWork, onClick = { showWork = true }, label = { Text(stringResource(R.string.library_work)) })
            }
            OutlinedTextField(query, onQuery, Modifier.fillMaxWidth().padding(vertical = 12.dp).testTag(if (editing) "pin-search" else "library-search"),
                placeholder = { Text(stringResource(R.string.library_search_apps)) }, singleLine = true, shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Rounded.Search, null) },
                trailingIcon = { if (query.isNotEmpty()) IconButton(onClick = { onQuery("") }) { Icon(Icons.Rounded.Close, stringResource(R.string.library_clear_search)) } },
                colors = if (glass) OutlinedTextFieldDefaults.colors(
                    focusedTextColor = ink, unfocusedTextColor = ink, cursorColor = ink,
                    focusedContainerColor = Color.White.copy(alpha = .18f), unfocusedContainerColor = Color.White.copy(alpha = .12f),
                    focusedBorderColor = Color.White.copy(alpha = .8f), unfocusedBorderColor = Color.White.copy(alpha = .45f),
                    focusedPlaceholderColor = ink, unfocusedPlaceholderColor = ink,
                    focusedLeadingIconColor = ink, unfocusedLeadingIconColor = ink,
                    focusedTrailingIconColor = ink, unfocusedTrailingIconColor = ink,
                ) else OutlinedTextFieldDefaults.colors())
            if (layout == LibraryLayout.GRID) {
                AppDrawerGrid(apps = visibleApps, drag = drag, page = page, ink = ink,
                    onLaunchFrom = onLaunchFrom, onActions = onActions,
                    modifier = Modifier.weight(1f).testTag("app-drawer-grid"))
            } else {
            LazyColumn(Modifier.weight(1f).testTag("all-apps-list"), state = listState,
                contentPadding = PaddingValues(bottom = 12.dp)) {
                if (showWork && selectedProfile?.available == false) item("work-paused") {
                    Column(Modifier.fillMaxWidth().padding(vertical = 20.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text(if (selectedProfile.quiet) stringResource(R.string.library_work_apps_paused) else stringResource(R.string.library_work_profile_unavailable))
                        if (selectedProfile.quiet) Button(onClick = { onTurnOnWork(selectedProfile.userSerial) },
                            Modifier.padding(top = 10.dp).testTag("turn-on-work")) { Text(stringResource(R.string.library_turn_on_work_apps)) }
                    }
                }
                if (groups.isEmpty()) item { Text(if (state.loading) stringResource(R.string.library_loading_apps) else stringResource(R.string.library_no_apps_found), Modifier.padding(vertical = 20.dp)) }
                groups.forEach { (letter, entries) ->
                    stickyHeader(key = "heading-$letter") {
                        Row(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            // An opaque small chip prevents text from showing through the sticky letter.
                            Box(Modifier.size(width = 32.dp, height = 28.dp).background(
                                if (glass) (if (palette.dark) Color(0xFF314852) else Color(0xFFB7CBD3))
                                else MaterialTheme.colorScheme.surfaceContainer,
                                RoundedCornerShape(10.dp)), contentAlignment = Alignment.Center) {
                                Text(letter, color = ink, fontWeight = FontWeight.SemiBold, fontSize = 12.sp)
                            }
                            if (glass) HorizontalDivider(Modifier.weight(1f).padding(start = 10.dp), color = Color.White.copy(alpha = .24f))
                        }
                    }
                    items(entries, key = { it.id }) { app ->
                        val isPinned = app.id in pinned
                        val launchBounds = remember { android.graphics.Rect() }
                        val dragModifier = if (drag != null) Modifier.dropRegion(drag, DropTarget.Library(app.id), app.id, page) else Modifier
                        val click = { if (editing) onPin(app.id, !isPinned) else onLaunchFrom(app, launchBounds) }
                        Row(Modifier.fillMaxWidth().heightIn(min = 60.dp).then(dragModifier).clip(RoundedCornerShape(14.dp)).testTag("library-app-${app.id}")
                            .then(if (drag == null) Modifier.combinedClickable(onClick = click, onLongClick = { onActions(app) })
                                else Modifier.clickable(onClick = click).localizedLongClickLabel(stringResource(R.string.library_app_options)) { onActions(app); true })
                            .padding(vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
                            Image(app.icon.asImageBitmap(), null, Modifier.size(40.dp)
                                .onGloballyPositioned { launchBounds.set(it.boundsInWindow().toAndroidBounds()) }.clip(RoundedCornerShape(10.dp)))
                            Text(app.label, Modifier.weight(1f).padding(start = 12.dp), maxLines = 2, fontSize = 14.sp)
                            if (editing) IconButton(onClick = { onPin(app.id, !isPinned) }, Modifier.testTag("pin-${app.id}")) {
                                Icon(if (isPinned) Icons.Rounded.PushPin else Icons.Outlined.PushPin,
                                    if (isPinned) stringResource(R.string.library_remove_from_home, app.label) else stringResource(R.string.library_pin_to_home, app.label),
                                    tint = if (isPinned) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
                                    modifier = Modifier.size(20.dp))
                            }
                        }
                    }
                }
                }
            }
        }
    }
}

/**
 * 全部应用抽屉：图标网格。
 *
 * 字母表排序后每 [DuoGrid.CELLS] 个切一页（4 列 × 6 行），左右滑动翻页，
 * 顶部保留搜索栏；长按图标出快捷菜单（应用信息 / 卸载 / 添加到桌面）。
 */
@Composable
private fun AppDrawerGrid(
    apps: List<AppEntry>,
    drag: HomeDragState?,
    page: Int?,
    ink: androidx.compose.ui.graphics.Color,
    onLaunchFrom: (AppEntry, android.graphics.Rect?) -> Unit,
    onActions: (AppEntry) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ordered = remember(apps) { alphabeticalOrder(apps) { it.label } }
    val pages = remember(ordered) { gridPages(ordered) }
    val pagerState = rememberPagerState(pageCount = { pages.size.coerceAtLeast(1) })
    HorizontalPager(state = pagerState, modifier = modifier, userScrollEnabled = pages.size > 1,
        key = { it }) { pageIndex ->
        val pageApps = pages.getOrElse(pageIndex) { emptyList() }
        BoxWithConstraints(Modifier.fillMaxSize()) {
            val cellWidth = maxWidth / DuoGrid.COLUMNS
            val iconSize = minOf(cellWidth - 12.dp, DuoGrid.DRAWER_ICON_MAX_DP.dp)
            if (pageApps.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Text(stringResource(R.string.library_no_apps_found), color = ink)
                }
            } else {
                LazyVerticalGrid(columns = GridCells.Fixed(DuoGrid.COLUMNS),
                    modifier = Modifier.fillMaxSize().testTag("app-drawer-page-$pageIndex"),
                    contentPadding = PaddingValues(bottom = 12.dp)) {
                    items(pageApps, key = { it.id }) { app ->
                        val launchBounds = remember { android.graphics.Rect() }
                        val dragModifier = if (drag != null) Modifier.dropRegion(drag, DropTarget.Library(app.id), app.id, page) else Modifier
                        Column(Modifier.fillMaxWidth().padding(horizontal = DuoGrid.CELL_PADDING_DP.dp, vertical = 6.dp)
                            .then(dragModifier).testTag("drawer-app-${app.id}")
                            .then(if (drag == null) Modifier.combinedClickable(onClick = { onLaunchFrom(app, launchBounds) },
                                onLongClick = { onActions(app) })
                                else Modifier.clickable(onClick = { onLaunchFrom(app, launchBounds) })
                                    .localizedLongClickLabel(stringResource(R.string.library_app_options)) { onActions(app); true })
                            .semantics(mergeDescendants = true) { },
                            horizontalAlignment = Alignment.CenterHorizontally) {
                            Image(app.icon.asImageBitmap(), null, Modifier.size(iconSize)
                                .onGloballyPositioned { launchBounds.set(it.boundsInWindow().toAndroidBounds()) }
                                .clip(RoundedCornerShape((iconSize.value * .24f).dp)))
                            Text(app.label, color = ink, fontSize = DuoGrid.LABEL_SP.sp,
                                lineHeight = DuoGrid.LABEL_LINE_HEIGHT_SP.sp, maxLines = 1,
                                overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                modifier = Modifier.padding(top = DuoGrid.ICON_LABEL_GAP_DP.dp))
                        }
                    }
                }
            }
        }
    }
}
