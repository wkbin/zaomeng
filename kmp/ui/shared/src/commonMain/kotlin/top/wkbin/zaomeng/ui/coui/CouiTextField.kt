package top.wkbin.zaomeng.ui.coui

import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.TextRange
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import io.github.suqi8.coui.kmp.basic.TextField
import io.github.suqi8.coui.kmp.basic.TextFieldMode

/**
 * COUI 风格的单行 / 多行输入框。
 *
 * 对 [TextField] 的 `TextFieldValue` 重载做一层字符串封装：上层继续用 `String` 状态，
 * 光标位置由本组件内部维护，避免每次改造都要改写调用方的状态类型。
 *
 * [label] 在 COUI 里同时充当占位提示（`useLabelAsPlaceholder`），获得焦点或已有内容时
 * 会上浮成小标签，这与 ColorOS 设置页的输入框行为一致。
 *
 * @param value 当前文本。
 * @param onValueChange 文本变化回调。
 * @param label 标签文案，同时作为未输入时的占位提示。
 * @param singleLine 是否单行；为 false 时按多行展示。
 * @param minLines 最少显示行数。
 * @param maxLines 最多显示行数。
 * @param backgroundMode 背景样式，`Line` 是设置页/弹窗里常见的下划线样式。
 */
@Composable
fun CouiTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "",
    enabled: Boolean = true,
    readOnly: Boolean = false,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else Int.MAX_VALUE,
    isError: Boolean = false,
    maxCount: Int? = null,
    showClearButton: Boolean = false,
    backgroundMode: TextFieldMode = TextFieldMode.Line,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    visualTransformation: VisualTransformation = VisualTransformation.None,
    leadingIcon: @Composable (() -> Unit)? = null,
    trailingIcon: @Composable (() -> Unit)? = null,
    onTextLayout: (androidx.compose.ui.text.TextLayoutResult) -> Unit = {},
) {
    var textFieldValueState by remember {
        mutableStateOf(TextFieldValue(text = value, selection = TextRange(value.length)))
    }
    // 组合期同步对齐外部 String（对齐 Compose BasicTextField(String) 标准写法）：
    // 1. 用户正常输入（含中文拼音预编辑 composition）时 value == textFieldValueState.text，完整保留选区与 IME 组合态；
    // 2. 调用方拒绝/过滤了本次字符时（value 未变），同步回退显示文本且不越界；
    // 3. 外部向空输入框填入建议/模板时，光标自动落到新文本末尾。
    val textFieldValue = if (textFieldValueState.text == value) {
        textFieldValueState
    } else {
        val nextSelection = if (textFieldValueState.text.isEmpty() && value.isNotEmpty()) {
            TextRange(value.length)
        } else {
            TextRange(
                textFieldValueState.selection.start.coerceIn(0, value.length),
                textFieldValueState.selection.end.coerceIn(0, value.length),
            )
        }
        TextFieldValue(text = value, selection = nextSelection, composition = null)
    }
    SideEffect {
        if (textFieldValue.selection != textFieldValueState.selection ||
            textFieldValue.composition != textFieldValueState.composition ||
            textFieldValue.text != textFieldValueState.text
        ) {
            textFieldValueState = textFieldValue
        }
    }
    var lastTextValue by remember(value) { mutableStateOf(value) }
    TextField(
        value = textFieldValue,
        onValueChange = { updated ->
            textFieldValueState = updated
            val stringChangedSinceLastInvocation = lastTextValue != updated.text
            lastTextValue = updated.text
            if (stringChangedSinceLastInvocation) {
                onValueChange(updated.text)
            }
        },
        modifier = modifier,
        backgroundMode = backgroundMode,
        label = label,
        enabled = enabled,
        readOnly = readOnly,
        isError = isError,
        maxCount = maxCount,
        showClearButton = showClearButton,
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        visualTransformation = visualTransformation,
        leadingIcon = leadingIcon,
        trailingIcon = trailingIcon,
        singleLine = singleLine,
        maxLines = maxLines,
        minLines = minLines,
        onTextLayout = onTextLayout,
    )
}
