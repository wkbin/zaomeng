package top.wkbin.zaomeng.platform

/** 小说章节后台生成前台提示控制器：Android 用前台服务；桌面/iOS 返回 false 由调用方在进程内执行。 */
interface NovelConversionForeground {
    /** 返回是否由平台前台服务接管（Android 前台服务返回 true；其余平台返回 false）。 */
    fun start(runId: String, sessionId: String, title: String): Boolean

    /** 是否已授予通知权限（Android 检查权限；其余平台恒真）。 */
    fun hasNotificationPermission(): Boolean

    companion object {
        const val NOTIFICATION_PERMISSION = "android.permission.POST_NOTIFICATIONS"
    }
}

object NoopNovelConversionForeground : NovelConversionForeground {
    override fun start(runId: String, sessionId: String, title: String): Boolean = false

    override fun hasNotificationPermission(): Boolean = true
}
