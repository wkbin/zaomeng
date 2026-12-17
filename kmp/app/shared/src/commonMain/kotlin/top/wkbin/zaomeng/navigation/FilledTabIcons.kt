package top.wkbin.zaomeng.navigation

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathBuilder
import androidx.compose.ui.graphics.vector.addPathNodes
import androidx.compose.ui.unit.dp

private fun PathBuilder.addRoundedRect(
    left: Float,
    top: Float,
    right: Float,
    bottom: Float,
    radius: Float,
) {
    moveTo(left + radius, top)
    lineTo(right - radius, top)
    quadTo(right, top, right, top + radius)
    lineTo(right, bottom - radius)
    quadTo(right, bottom, right - radius, bottom)
    lineTo(left + radius, bottom)
    quadTo(left, bottom, left, bottom - radius)
    lineTo(left, top + radius)
    quadTo(left, top, left + radius, top)
    close()
}

private fun PathBuilder.addCircle(cx: Float, cy: Float, r: Float) {
    moveTo(cx + r, cy)
    arcTo(
        horizontalEllipseRadius = r,
        verticalEllipseRadius = r,
        theta = 0f,
        isMoreThanHalf = true,
        isPositiveArc = true,
        x1 = cx - r,
        y1 = cy,
    )
    arcTo(
        horizontalEllipseRadius = r,
        verticalEllipseRadius = r,
        theta = 0f,
        isMoreThanHalf = true,
        isPositiveArc = true,
        x1 = cx + r,
        y1 = cy,
    )
    close()
}

/** 底部“书架”tab 线性图标（未选中态）：翻开的精装书。 */
internal val BookshelfTabOutlined: ImageVector = ImageVector.Builder(
    name = "BookshelfTabOutlined",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = addPathNodes(
            "M12,6.4 C10.6,5.2 8.2,4.7 4.9,4.7 C4.0,4.7 3.2,5.4 3.2,6.3 L3.2,17.1 C3.2,18.0 4.0,18.7 4.9,18.7 C8.2,18.7 10.6,19.2 12,20.3 C13.4,19.2 15.8,18.7 19.1,18.7 C20.0,18.7 20.8,18.0 20.8,17.1 L20.8,6.3 C20.8,5.4 20.0,4.7 19.1,4.7 C15.8,4.7 13.4,5.2 12,6.4 Z M12,6.4 L12,20.3",
        ),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}.build()

/** 底部“书架”tab 实心图标（选中态）：与线性态对齐的双页实心书本。 */
internal val BookshelfTabFilled: ImageVector = ImageVector.Builder(
    name = "BookshelfTabFilled",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = addPathNodes(
            "M11.15,6.1 C9.8,5.0 7.6,4.5 4.8,4.5 C3.7,4.5 2.8,5.4 2.8,6.5 L2.8,17.2 C2.8,18.3 3.7,19.2 4.8,19.2 C7.6,19.2 9.8,19.6 11.15,20.5 Z " +
                "M12.85,6.1 C14.2,5.0 16.4,4.5 19.2,4.5 C20.3,4.5 21.2,5.4 21.2,6.5 L21.2,17.2 C21.2,18.3 20.3,19.2 19.2,19.2 C16.4,19.2 14.2,19.6 12.85,20.5 Z",
        ),
        fill = SolidColor(Color.Black),
    )
}.build()

private const val CHAT_BUBBLE_PATH =
    "M12,3.6 C7.0,3.6 3.2,7.0 3.2,11.4 C3.2,13.5 4.1,15.4 5.5,16.8 L4.3,19.9 C4.1,20.4 4.6,20.9 5.1,20.7 L8.7,19.1 C9.8,19.3 10.9,19.4 12,19.4 C17.0,19.4 20.8,16.0 20.8,11.4 C20.8,7.0 17.0,3.6 12,3.6 Z"

/** 底部“对话”tab 线性图标（未选中态）：圆润对话气泡 + 三点消息提示。 */
internal val ChatBubbleOutlined: ImageVector = ImageVector.Builder(
    name = "ChatBubbleOutlined",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = addPathNodes(CHAT_BUBBLE_PATH),
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
    addPath(
        pathData = PathBuilder().apply {
            addCircle(8.4f, 11.5f, 1.05f)
            addCircle(12.0f, 11.5f, 1.05f)
            addCircle(15.6f, 11.5f, 1.05f)
        }.nodes,
        fill = SolidColor(Color.Black),
    )
}.build()

/** 底部“对话”tab 实心图标（选中态）：实心圆润气泡 + 镂空三点。 */
internal val ChatBubbleFilled: ImageVector = ImageVector.Builder(
    name = "ChatBubbleFilled",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    val nodes = addPathNodes(CHAT_BUBBLE_PATH) + PathBuilder().apply {
        addCircle(8.4f, 11.5f, 1.15f)
        addCircle(12.0f, 11.5f, 1.15f)
        addCircle(15.6f, 11.5f, 1.15f)
    }.nodes
    addPath(
        pathData = nodes,
        fill = SolidColor(Color.Black),
        pathFillType = PathFillType.EvenOdd,
    )
}.build()

/** 底部“更多”tab 线性图标（未选中态）：三圆角方块 + 右上角圆形徽标。 */
internal val MoreHubTabOutlined: ImageVector = ImageVector.Builder(
    name = "MoreHubTabOutlined",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathBuilder().apply {
            addRoundedRect(3.8f, 3.8f, 10.6f, 10.6f, 2.0f)
            addCircle(16.8f, 7.2f, 3.4f)
            addRoundedRect(3.8f, 13.4f, 10.6f, 20.2f, 2.0f)
            addRoundedRect(13.4f, 13.4f, 20.2f, 20.2f, 2.0f)
        }.nodes,
        stroke = SolidColor(Color.Black),
        strokeLineWidth = 1.8f,
        strokeLineCap = StrokeCap.Round,
        strokeLineJoin = StrokeJoin.Round,
    )
}.build()

/** 底部“更多”tab 实心图标（选中态）：与线性态对齐的实心功能聚合图标。 */
internal val MoreHubTabFilled: ImageVector = ImageVector.Builder(
    name = "MoreHubTabFilled",
    defaultWidth = 24.dp,
    defaultHeight = 24.dp,
    viewportWidth = 24f,
    viewportHeight = 24f,
).apply {
    addPath(
        pathData = PathBuilder().apply {
            addRoundedRect(3.4f, 3.4f, 10.8f, 10.8f, 2.2f)
            addCircle(16.9f, 7.1f, 3.7f)
            addRoundedRect(3.4f, 13.2f, 10.8f, 20.6f, 2.2f)
            addRoundedRect(13.2f, 13.2f, 20.6f, 20.6f, 2.2f)
        }.nodes,
        fill = SolidColor(Color.Black),
    )
}.build()
