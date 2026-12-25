package com.dsa.test03

data class ServerConfig(
    val id: String,
    val name: String,
    val host: String,
    val port: Int,
    val path: String,
    val token: String = ""
) {
    fun origin(): String = "http://" + host.trim() + ":" + port

    fun statusUrl(): String = origin() + normalizePath(path, "/status")

    fun actionUrl(): String = origin() + ACTION_PATH

    companion object {
        const val ACTION_PATH = "/action"

        fun normalizePath(raw: String, fallback: String = "/status"): String {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return fallback
            return if (trimmed.startsWith("/")) trimmed else "/" + trimmed
        }

        /** 편집 화면의 URL 미리보기. 주소가 비었으면 안내 문구를 돌려줍니다. */
        fun previewUrl(host: String, portText: String, path: String): String {
            val h = normalizeHost(host)
            if (h.isEmpty()) return "주소를 입력하면 전체 URL이 표시됩니다"
            val port = portText.trim().toIntOrNull()?.takeIf { it in 1..65535 }
            return "http://" + h + (if (port != null) ":" + port else "") + normalizePath(path)
        }

        /** 사용자가 http:// 를 붙여 넣어도 주소만 남깁니다. */
        fun normalizeHost(raw: String): String {
            var host = raw.trim()
            if (host.startsWith("http://", ignoreCase = true)) host = host.substring(7)
            if (host.startsWith("https://", ignoreCase = true)) host = host.substring(8)
            host = host.trimEnd('/')
            // 실수로 경로가 붙은 경우 호스트 부분만 남깁니다 (IPv6 대괄호는 유지).
            val slash = host.indexOf('/')
            if (slash >= 0 && !host.startsWith("[")) host = host.substring(0, slash)
            return host.trim()
        }
    }
}
