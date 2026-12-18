package com.dsa.test03

data class ServerConfig(
val id: String,
val name: String,
val host: String,
val port: Int,
val path: String,
val token: String = ""
) {
fun statusUrl(): String {
val p = if (path.startsWith("/")) path else "/" + path
return "http://" + host + ":" + port + p
}
}
