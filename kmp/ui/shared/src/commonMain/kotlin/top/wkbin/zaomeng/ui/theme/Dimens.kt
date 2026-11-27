package top.wkbin.zaomeng.ui.theme

import androidx.compose.ui.unit.dp

/** Shared measurements for standard COUI application surfaces. */
object AppDimens {
    val screenPadding = 16.dp
    val cardPadding = 16.dp
    val itemSpacing = 12.dp
    val sectionSpacing = 24.dp
    val iconTextGap = 8.dp
    val inlineIndicator = 18.dp
    val pageIndicator = 24.dp

    /** Maximum content width for single-column settings, forms, and reading pages on wide windows. */
    val compactContentMaxWidth = 720.dp

    /** Maximum content width for wide multi-column or chat workspaces. */
    val wideContentMaxWidth = 1000.dp

    /** Bottom clearance when a page hosts a floating action button or bottom bar. */
    val fabBottomClearance = 88.dp
}
