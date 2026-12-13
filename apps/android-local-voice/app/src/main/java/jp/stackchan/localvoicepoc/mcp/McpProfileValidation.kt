package jp.stackchan.localvoicepoc.mcp

import java.net.URI

internal object McpProfileValidation {
    private val connectorId = Regex("[A-Za-z0-9_-]+")
    private val cleartextHosts = setOf("localhost", "127.0.0.1", "10.0.2.2")

    fun validId(value: String): Boolean = connectorId.matches(value)

    fun urlError(value: String, allowCleartext: Boolean): String? {
        val uri = runCatching { URI(value) }.getOrNull()
        return when {
            uri?.host == null -> "接続先のURLを入力してください"
            uri.scheme == "https" -> null
            uri.scheme == "http" && allowCleartext && uri.host.lowercase() in cleartextHosts -> null
            else -> "HTTPSが必要です。ローカル接続のみHTTPを許可できます"
        }
    }
}
