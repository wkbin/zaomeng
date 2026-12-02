package top.wkbin.zaomeng.navigation

import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.suqi8.coui.kmp.basic.Card
import io.github.suqi8.coui.kmp.basic.CardListGroup
import io.github.suqi8.coui.kmp.basic.Icon
import io.github.suqi8.coui.kmp.basic.Text
import io.github.suqi8.coui.kmp.icon.COUIIcons
import io.github.suqi8.coui.kmp.icon.extended.Help
import io.github.suqi8.coui.kmp.icon.extended.Merge
import io.github.suqi8.coui.kmp.icon.extended.Messages
import io.github.suqi8.coui.kmp.icon.extended.Tasks
import io.github.suqi8.coui.kmp.icon.extended.Theme
import io.github.suqi8.coui.kmp.icon.extended.Tune
import io.github.suqi8.coui.kmp.icon.extended.Update
import io.github.suqi8.coui.kmp.icon.extended.WorldClock
import io.github.suqi8.coui.kmp.preference.ArrowPreference
import io.github.suqi8.coui.kmp.preference.PreferenceCategory
import io.github.suqi8.coui.kmp.theme.COUITheme
import org.koin.compose.koinInject
import top.wkbin.zaomeng.data.preferences.AppPreferences
import top.wkbin.zaomeng.data.preferences.AppPreferencesRepository
import top.wkbin.zaomeng.feature.settings.displayName
import top.wkbin.zaomeng.ui.coui.CouiPage
import top.wkbin.zaomeng.ui.coui.isWideWindow
import top.wkbin.zaomeng.ui.theme.AppDimens

@Composable
internal fun MoreScreen(
    onOpenCards: () -> Unit,
    onOpenCrossover: () -> Unit,
    onOpenLibrary: () -> Unit,
    onOpenModelSettings: () -> Unit,
    onOpenPlugins: () -> Unit,
    onOpenAppearance: () -> Unit,
    onOpenChatDisplay: () -> Unit,
    onOpenAppUpdate: (() -> Unit)?,
    onOpenAppSupport: () -> Unit,
    preferencesRepository: AppPreferencesRepository = koinInject(),
) {
    val preferences by preferencesRepository.preferences.collectAsStateWithLifecycle(
        initialValue = AppPreferences(),
    )
    CouiPage(
        title = "更多",
        wide = isWideWindow(),
    ) {
        item(key = "creation_tools") {
            PreferenceCategory(title = "创作工具")
            Card(
                modifier = Modifier
                    .padding(horizontal = AppDimens.screenPadding)
                    .padding(bottom = AppDimens.screenPadding),
            ) {
                CardListGroup {
                    item(key = "library") {
                        MoreItem("在线书库", "查找并导入已有书卷", COUIIcons.WorldClock, onOpenLibrary)
                    }
                    item(key = "cards") {
                        MoreItem("设定模板", "管理可复用的场景与自设模板", COUIIcons.Theme, onOpenCards)
                    }
                    item(key = "crossover") {
                        MoreItem("跨书卷共演", "组合来自不同书卷的人物 · 实验功能", COUIIcons.Merge, onOpenCrossover)
                    }
                }
            }
        }
        item(key = "model_plugins") {
            PreferenceCategory(title = "模型与扩展")
            Card(
                modifier = Modifier
                    .padding(horizontal = AppDimens.screenPadding)
                    .padding(bottom = AppDimens.screenPadding),
            ) {
                CardListGroup {
                    item(key = "model_settings") {
                        MoreItem("模型设置", "管理模型档案、服务商和 API Key", COUIIcons.Tune, onOpenModelSettings)
                    }
                    item(key = "plugins") {
                        MoreItem("插件", "管理聊天扩展、权限与运行状态", COUIIcons.Tasks, onOpenPlugins)
                    }
                }
            }
        }
        item(key = "appearance_display") {
            PreferenceCategory(title = "外观与显示")
            Card(
                modifier = Modifier
                    .padding(horizontal = AppDimens.screenPadding)
                    .padding(bottom = AppDimens.screenPadding),
            ) {
                CardListGroup {
                    item(key = "appearance") {
                        MoreItem(
                            title = "外观与主题",
                            description = "深浅模式、主题色与界面大小",
                            icon = COUIIcons.Theme,
                            value = preferences.themeMode.displayName,
                            onClick = onOpenAppearance,
                        )
                    }
                    item(key = "chat_display") {
                        MoreItem("聊天显示", "消息字号、显示密度与推理内容", COUIIcons.Messages, onOpenChatDisplay)
                    }
                }
            }
        }
        item(key = "app_support") {
            PreferenceCategory(title = "应用与支持")
            Card(
                modifier = Modifier
                    .padding(horizontal = AppDimens.screenPadding)
                    .padding(bottom = AppDimens.screenPadding),
            ) {
                CardListGroup {
                    if (onOpenAppUpdate != null) {
                        item(key = "app_update") {
                            MoreItem("检查更新", "查看当前版本并获取最新安装包", COUIIcons.Update, onOpenAppUpdate)
                        }
                    }
                    item(key = "app_support") {
                        MoreItem("关于与支持", "导出脱敏运行诊断并查看项目资源", COUIIcons.Help, onOpenAppSupport)
                    }
                }
            }
        }
    }
}

@Composable
private fun MoreItem(
    title: String,
    description: String,
    icon: ImageVector,
    onClick: () -> Unit,
    value: String? = null,
) {
    ArrowPreference(
        title = title,
        summary = description,
        startAction = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = COUITheme.colorScheme.primary,
            )
        },
        endActions = {
            if (value != null) {
                Text(
                    text = value,
                    style = COUITheme.textStyles.bodyM,
                    color = COUITheme.colorScheme.labelTertiary,
                )
            }
        },
        onClick = onClick,
    )
}
