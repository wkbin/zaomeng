package top.wkbin.zaomeng.navigation

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBar
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarDefaults
import io.github.suqi8.coui.kmp.basic.FloatingNavigationBarItem
import io.github.suqi8.coui.kmp.basic.NavigationRail
import io.github.suqi8.coui.kmp.basic.NavigationRailItem
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.theme.COUITheme
import top.wkbin.zaomeng.ui.coui.rememberWindowDimensions

internal data class MainTab(
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector,
)

/** 顶层 tab 的顺序，pager 页序与它一一对应；未选中用空心线性图标、选中用实心图标。 */
internal val mainTabs = listOf(
    MainTab("书架", BookshelfTabOutlined, BookshelfTabFilled),
    MainTab("对话", ChatBubbleOutlined, ChatBubbleFilled),
    MainTab("更多", MoreHubTabOutlined, MoreHubTabFilled),
)

@Composable
internal fun AppTopLevelRail(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val (_, windowHeight) = rememberWindowDimensions()
    val compactHeight = windowHeight < 480.dp
    NavigationRail(
        modifier = Modifier.fillMaxHeight(),
        header = if (compactHeight) {
            null
        } else {
            {
                Text(
                    text = "造梦",
                    style = COUITheme.textStyles.headlineXS.copy(fontWeight = FontWeight.SemiBold),
                    modifier = Modifier.padding(vertical = 16.dp),
                )
            }
        },
    ) {
        mainTabs.forEachIndexed { index, item ->
            val selected = selectedIndex == index
            NavigationRailItem(
                selected = selected,
                onClick = { onSelect(index) },
                icon = if (selected) item.selectedIcon else item.icon,
                label = item.label,
            )
        }
    }
}

@Composable
internal fun AppTopLevelBar(selectedIndex: Int, onSelect: (Int) -> Unit) {
    val colors = COUITheme.colorScheme
    val itemColors = FloatingNavigationBarDefaults.itemColors(
        selectedColor = colors.primary,
        unselectedColor = colors.labelSecondary,
    )
    val selectedPillColor = colors.containerThemeHalftone.copy(
        alpha = if (colors.isDark) 0.34f else 0.16f,
    )
    FloatingNavigationBar(color = FloatingNavigationBarDefaults.color().copy(alpha = 0.94f)) {
        mainTabs.forEachIndexed { index, item ->
            val selected = selectedIndex == index
            val pillColor by animateColorAsState(
                targetValue = if (selected) selectedPillColor else Color.Transparent,
                label = "bottomNavPill",
            )
            FloatingNavigationBarItem(
                selected = selected,
                onClick = { onSelect(index) },
                icon = item.icon,
                selectedIcon = item.selectedIcon,
                label = item.label,
                colors = itemColors,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(pillColor),
            )
        }
    }
}
