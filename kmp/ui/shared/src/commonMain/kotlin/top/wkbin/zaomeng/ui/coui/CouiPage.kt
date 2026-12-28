@file:OptIn(ExperimentalScrollBarApi::class)

package top.wkbin.zaomeng.ui.coui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyGridScope
import androidx.compose.foundation.lazy.grid.LazyGridState
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.github.suqi8.coui.kmp.basic.COUIScrollBehavior
import io.github.suqi8.coui.kmp.basic.FabPosition
import io.github.suqi8.coui.kmp.basic.HorizontalDivider
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.IconButton
import io.github.suqi8.coui.kmp.basic.Scaffold
import io.github.suqi8.coui.kmp.basic.ScrollBehavior
import io.github.suqi8.coui.kmp.basic.SmallTopAppBar
import io.github.suqi8.coui.kmp.basic.SnackbarHost
import io.github.suqi8.coui.kmp.basic.SnackbarHostState
import io.github.suqi8.coui.kmp.basic.Surface
import io.github.suqi8.coui.kmp.basic.ToolbarPosition
import io.github.suqi8.coui.kmp.basic.TopAppBar
import io.github.suqi8.coui.kmp.basic.TopAppBarDefaults
import io.github.suqi8.coui.kmp.basic.TopAppBarSearchState
import io.github.suqi8.coui.kmp.basic.VerticalScrollBar
import io.github.suqi8.coui.kmp.basic.rememberScrollBarAdapter
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Back
import io.github.suqi8.coui.kmp.interfaces.ExperimentalScrollBarApi
import io.github.suqi8.coui.kmp.theme.COUITheme
import io.github.suqi8.coui.kmp.utils.overScrollVertical
import io.github.suqi8.coui.kmp.utils.rememberCOUIFlingBehavior
import io.github.suqi8.coui.kmp.utils.scrollEndHaptic
import top.wkbin.zaomeng.ui.theme.AppDimens

/** The outer scaffold's floating navigation clearance, including its system bar inset. */
val LocalCouiNavigationPadding = staticCompositionLocalOf<PaddingValues> { PaddingValues(0.dp) }

/** The top bar layouts a [CouiPageScaffold] can use. */
enum class CouiTopBarStyle {
    /** A collapsing large title; with `wide = true` the pinned small bar of wide windows. */
    Large,

    /** Always the pinned small bar. */
    Small,

    /** The ColorOS Settings home bar: 116dp tall, 40sp title, 24dp / 18dp margins. */
    SettingsHome,
}

/** What page content needs to lay out under the page chrome. */
@Stable
class CouiPageContentScope(
    val contentPadding: PaddingValues,
    val scrollBehavior: ScrollBehavior?,
)

/** The scroll modifiers every page list uses: scroll-end haptic, COUI over-scroll, top bar nested scroll. */
fun Modifier.couiPageScroll(scope: CouiPageContentScope): Modifier = this
    .couiScrollEffects(scope)
    .fillMaxHeight()

/**
 * Same COUI scroll effects without the fillMaxHeight constraint. Use this for grids and other
 * layouts whose measurement must stay finite (LazyVerticalGrid / HorizontalPager pages).
 */
fun Modifier.couiGridScroll(scope: CouiPageContentScope): Modifier = this.couiScrollEffects(scope)

private fun Modifier.couiScrollEffects(scope: CouiPageContentScope): Modifier = this
    .scrollEndHaptic()
    .overScrollVertical()
    .then(
        if (scope.scrollBehavior != null) {
            nestedScroll(scope.scrollBehavior.nestedScrollConnection)
        } else {
            Modifier
        },
    )

/** Responsive Material / ColorOS width breakpoints in density-independent pixels. */
enum class AppWindowSizeClass {
    /** Phone portrait (< 600dp). */
    Compact,

    /** Foldable unfolded, portrait tablet, landscape phone, or narrow split window (600dp ..< 840dp). */
    Medium,

    /** Landscape tablet or desktop window (>= 840dp). */
    Expanded,
}

/** Returns the current viewport `(widthDp, heightDp)` factoring in the active density / UI scale. */
@Composable
fun rememberWindowDimensions(): Pair<Dp, Dp> {
    val size = LocalWindowInfo.current.containerSize
    return with(LocalDensity.current) { size.width.toDp() to size.height.toDp() }
}

/** Returns the current [AppWindowSizeClass] based on the viewport width. */
@Composable
fun rememberWindowSizeClass(): AppWindowSizeClass {
    val (width, _) = rememberWindowDimensions()
    return when {
        width >= 840.dp -> AppWindowSizeClass.Expanded
        width >= 600.dp -> AppWindowSizeClass.Medium
        else -> AppWindowSizeClass.Compact
    }
}

/** Standard horizontal page inset scaled cleanly for Compact, Medium, and Expanded windows. */
@Composable
fun rememberResponsiveHorizontalPadding(): Dp = when (rememberWindowSizeClass()) {
    AppWindowSizeClass.Compact -> AppDimens.screenPadding
    AppWindowSizeClass.Medium -> AppDimens.mediumScreenPadding
    AppWindowSizeClass.Expanded -> AppDimens.expandedScreenPadding
}

/** Whether the window is wide enough for the pinned small top bar: 840dp, or 600dp in landscape. */
@Composable
fun isWideWindow(): Boolean {
    val (width, height) = rememberWindowDimensions()
    return width >= 840.dp || (width >= 600.dp && height < width)
}

/**
 * Centers content within [maxWidth] on wide windows while filling available width on compact screens.
 */
@Composable
fun CouiCenteredContent(
    modifier: Modifier = Modifier,
    maxWidth: Dp = AppDimens.compactContentMaxWidth,
    content: @Composable () -> Unit,
) {
    Box(
        modifier = modifier.fillMaxWidth(),
        contentAlignment = Alignment.TopCenter,
    ) {
        Box(
            modifier = Modifier
                .then(if (maxWidth != Dp.Unspecified) Modifier.widthIn(max = maxWidth) else Modifier)
                .fillMaxWidth(),
        ) {
            content()
        }
    }
}

/**
 * A COUI page: collapsing top bar, COUI popup host for overlays, and bar / FAB / toolbar slots.
 */
@Composable
fun CouiPageScaffold(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    searchState: TopAppBarSearchState? = null,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    topBarContainer: @Composable (topBar: @Composable () -> Unit) -> Unit = { topBar -> topBar() },
    snackbarHostState: SnackbarHostState? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    floatingActionButtonPosition: FabPosition = FabPosition.End,
    floatingToolbar: @Composable () -> Unit = {},
    floatingToolbarPosition: ToolbarPosition = ToolbarPosition.BottomCenter,
    contentTopSpacing: Dp = 12.dp,
    contentBottomSpacing: Dp = 0.dp,
    content: @Composable (CouiPageContentScope) -> Unit,
) {
    val scrollBehavior = COUIScrollBehavior()
    val navigationPadding = LocalCouiNavigationPadding.current
    val navigationInsets = remember(navigationPadding) { NavigationBarPaddingInsets(navigationPadding) }
    Scaffold(
        modifier = modifier,
        topBar = {
            topBarContainer {
                CouiPageTopBar(
                    title = title,
                    scrollBehavior = scrollBehavior,
                    subtitle = subtitle,
                    onBack = onBack,
                    style = topBarStyle,
                    wide = wide,
                    searchState = searchState,
                    actions = actions,
                    bottomContent = topBarBottomContent,
                )
            }
        },
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
        floatingActionButtonPosition = floatingActionButtonPosition,
        floatingToolbar = floatingToolbar,
        floatingToolbarPosition = floatingToolbarPosition,
        snackbarHost = { if (snackbarHostState != null) SnackbarHost(state = snackbarHostState) },
        contentWindowInsets = WindowInsets.systemBars.union(WindowInsets.displayCutout)
            .union(navigationInsets)
            .union(WindowInsets.ime),
    ) { innerPadding ->
        val padding = remember(innerPadding, contentTopSpacing, contentBottomSpacing) {
            PageContentPadding(innerPadding, contentTopSpacing, contentBottomSpacing)
        }
        val scope = remember(padding, scrollBehavior) { CouiPageContentScope(padding, scrollBehavior) }
        Box(Modifier.fillMaxSize()) {
            content(scope)
        }
    }
}

private class NavigationBarPaddingInsets(private val padding: PaddingValues) :
    WindowInsets by WindowInsets(0, 0, 0, 0) {
    override fun getBottom(density: Density): Int = with(density) {
        padding.calculateBottomPadding().roundToPx()
    }
}

/** Read the scaffold padding during layout so it tracks the top bar in the same frame. */
@Stable
private class PageContentPadding(
    private val innerPadding: PaddingValues,
    private val topSpacing: Dp,
    private val bottomSpacing: Dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        innerPadding.calculateLeftPadding(layoutDirection)

    override fun calculateTopPadding(): Dp = innerPadding.calculateTopPadding() + topSpacing

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        innerPadding.calculateRightPadding(layoutDirection)

    override fun calculateBottomPadding(): Dp = innerPadding.calculateBottomPadding() + bottomSpacing
}

/** Combines scaffold [contentPadding] with extra list insets during layout so scrolling remains edge-to-edge. */
@Stable
class ExtraPaddingValues(
    private val base: PaddingValues,
    private val start: Dp = 0.dp,
    private val top: Dp = 0.dp,
    private val end: Dp = 0.dp,
    private val bottom: Dp = 0.dp,
) : PaddingValues {
    override fun calculateLeftPadding(layoutDirection: LayoutDirection): Dp =
        base.calculateLeftPadding(layoutDirection) + if (layoutDirection == LayoutDirection.Ltr) start else end

    override fun calculateTopPadding(): Dp = base.calculateTopPadding() + top

    override fun calculateRightPadding(layoutDirection: LayoutDirection): Dp =
        base.calculateRightPadding(layoutDirection) + if (layoutDirection == LayoutDirection.Ltr) end else start

    override fun calculateBottomPadding(): Dp = base.calculateBottomPadding() + bottom
}

@Composable
fun CouiPageContentScope.rememberScrollPadding(
    horizontal: Dp = 0.dp,
    top: Dp = 0.dp,
    bottom: Dp = 24.dp,
): PaddingValues = remember(contentPadding, horizontal, top, bottom) {
    ExtraPaddingValues(contentPadding, start = horizontal, top = top, end = horizontal, bottom = bottom)
}

/**
 * A [CouiPageScaffold] whose content is a lazy list with the page scroll behaviour and a scroll bar.
 *
 * @param maxContentWidth Caps single-column content width on wide windows while keeping the scroll bar at the window edge.
 * @param overlays Dialogs and bottom sheets of the page. They live here, beside the list, so they
 *   are not disposed when a lazy item scrolls out of view.
 */
@Composable
fun CouiPage(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    topBarStyle: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    searchState: TopAppBarSearchState? = null,
    actions: @Composable RowScope.() -> Unit = {},
    topBarBottomContent: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    listState: LazyListState = rememberLazyListState(),
    maxContentWidth: Dp = AppDimens.compactContentMaxWidth,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalPadding: Dp = 0.dp,
    overlays: @Composable () -> Unit = {},
    content: LazyListScope.() -> Unit,
) {
    CouiPageScaffold(
        title = title,
        modifier = modifier,
        subtitle = subtitle,
        onBack = onBack,
        topBarStyle = topBarStyle,
        wide = wide,
        searchState = searchState,
        actions = actions,
        topBarBottomContent = topBarBottomContent,
        snackbarHostState = snackbarHostState,
        bottomBar = bottomBar,
        floatingActionButton = floatingActionButton,
    ) { scope ->
        CouiPageList(
            scope = scope,
            listState = listState,
            maxContentWidth = maxContentWidth,
            verticalArrangement = verticalArrangement,
            horizontalPadding = horizontalPadding,
            content = content,
        )
        overlays()
    }
}

/**
 * Scrollable COUI lazy column with fling behavior, overscroll, and edge scrollbar.
 */
@Composable
fun CouiPageList(
    scope: CouiPageContentScope,
    modifier: Modifier = Modifier,
    listState: LazyListState = rememberLazyListState(),
    maxContentWidth: Dp = AppDimens.compactContentMaxWidth,
    verticalArrangement: Arrangement.Vertical = Arrangement.Top,
    horizontalPadding: Dp = 0.dp,
    topExtra: Dp = 0.dp,
    bottomExtra: Dp = 32.dp,
    content: LazyListScope.() -> Unit,
) {
    val listPadding = scope.rememberScrollPadding(horizontal = horizontalPadding, top = topExtra, bottom = 0.dp)
    Box(modifier.fillMaxSize()) {
        LazyColumn(
            state = listState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth) else Modifier)
                .fillMaxWidth()
                .couiPageScroll(scope),
            contentPadding = listPadding,
            verticalArrangement = verticalArrangement,
            flingBehavior = rememberCOUIFlingBehavior(),
        ) {
            content()
            item(key = "coui_page_tail") { Spacer(Modifier.height(bottomExtra)) }
        }
        VerticalScrollBar(
            adapter = rememberScrollBarAdapter(listState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            trackPadding = scope.contentPadding,
        )
    }
}

/**
 * Scrollable COUI adaptive grid with fling behavior, overscroll, responsive gutters, and edge scrollbar.
 */
@Composable
fun CouiPageGrid(
    scope: CouiPageContentScope,
    modifier: Modifier = Modifier,
    columns: GridCells = GridCells.Adaptive(minSize = 300.dp),
    gridState: LazyGridState = rememberLazyGridState(),
    maxContentWidth: Dp = AppDimens.gridContentMaxWidth,
    horizontalPadding: Dp = Dp.Unspecified,
    topExtra: Dp = 4.dp,
    bottomExtra: Dp = 32.dp,
    verticalArrangement: Arrangement.Vertical = Arrangement.spacedBy(AppDimens.itemSpacing),
    horizontalArrangement: Arrangement.Horizontal = Arrangement.spacedBy(AppDimens.itemSpacing),
    content: LazyGridScope.() -> Unit,
) {
    val resolvedHorizontalPadding = if (horizontalPadding == Dp.Unspecified) {
        rememberResponsiveHorizontalPadding()
    } else {
        horizontalPadding
    }
    val gridPadding = scope.rememberScrollPadding(horizontal = resolvedHorizontalPadding, top = topExtra, bottom = bottomExtra)
    Box(modifier.fillMaxSize()) {
        LazyVerticalGrid(
            columns = columns,
            state = gridState,
            modifier = Modifier
                .align(Alignment.TopCenter)
                .then(if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth) else Modifier)
                .fillMaxSize()
                .couiGridScroll(scope),
            contentPadding = gridPadding,
            verticalArrangement = verticalArrangement,
            horizontalArrangement = horizontalArrangement,
            flingBehavior = rememberCOUIFlingBehavior(),
            content = content,
        )
        VerticalScrollBar(
            adapter = rememberScrollBarAdapter(gridState),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight(),
            trackPadding = scope.contentPadding,
        )
    }
}

/**
 * Standard COUI pinned bottom action bar with hairline top divider and navigation-bar clearance.
 */
@Composable
fun CouiBottomBar(
    modifier: Modifier = Modifier,
    maxContentWidth: Dp = AppDimens.compactContentMaxWidth,
    content: @Composable ColumnScope.() -> Unit,
) {
    val horizontalPadding = rememberResponsiveHorizontalPadding()
    Surface(
        modifier = modifier.fillMaxWidth(),
        color = COUITheme.colorScheme.bottomBar,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .windowInsetsPadding(WindowInsets.navigationBars.union(WindowInsets.ime)),
        ) {
            HorizontalDivider()
            Box(
                modifier = Modifier.fillMaxWidth(),
                contentAlignment = Alignment.Center,
            ) {
                Column(
                    modifier = Modifier
                        .then(if (maxContentWidth != Dp.Unspecified) Modifier.widthIn(max = maxContentWidth) else Modifier)
                        .fillMaxWidth()
                        .padding(horizontal = horizontalPadding, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                    content = content,
                )
            }
        }
    }
}

/** The page top bar, using COUI's own solid colours (no blur bridge on minSdk 24). */
@Composable
fun CouiPageTopBar(
    title: String,
    scrollBehavior: ScrollBehavior?,
    modifier: Modifier = Modifier,
    subtitle: String = "",
    onBack: (() -> Unit)? = null,
    style: CouiTopBarStyle = CouiTopBarStyle.Large,
    wide: Boolean = false,
    searchState: TopAppBarSearchState? = null,
    color: Color = COUITheme.colorScheme.backgroundWithCard,
    showDivider: Boolean = true,
    actions: @Composable RowScope.() -> Unit = {},
    bottomContent: @Composable () -> Unit = {},
) {
    val colors = COUITheme.colorScheme
    val navigationIcon: @Composable () -> Unit = {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(
                    imageVector = COUIIcons.Back,
                    contentDescription = "返回",
                    tint = colors.labelPrimary,
                )
            }
        }
    }
    val smallBar = searchState == null &&
        (style == CouiTopBarStyle.Small || (wide && style == CouiTopBarStyle.Large))
    if (smallBar) {
        SmallTopAppBar(
            title = title,
            modifier = modifier,
            color = color,
            showDivider = showDivider,
            subtitle = subtitle,
            scrollBehavior = scrollBehavior,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    } else {
        val home = style == CouiTopBarStyle.SettingsHome
        TopAppBar(
            title = title,
            modifier = modifier,
            color = color,
            showDivider = showDivider,
            subtitle = subtitle,
            scrollBehavior = scrollBehavior,
            searchState = searchState,
            expandedHeight = if (home) 116.dp else TopAppBarDefaults.ExpandedHeight,
            largeTitleFontSize = if (home) 40.sp else TopAppBarDefaults.largeTitleFontSize(),
            titlePadding = if (home) 24.dp else Dp.Unspecified,
            largeTitleBottomMargin = if (home) 18.dp else Dp.Unspecified,
            navigationIcon = navigationIcon,
            actions = actions,
            bottomContent = bottomContent,
        )
    }
}
