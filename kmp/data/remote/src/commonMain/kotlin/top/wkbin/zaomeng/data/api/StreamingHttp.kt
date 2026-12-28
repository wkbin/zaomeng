package top.wkbin.zaomeng.data.api

class StreamingHttpException(
    val statusCode: Int,
    message: String,
    val responseBody: String,
) : IllegalStateException(message)
