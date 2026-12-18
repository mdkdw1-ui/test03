package com.dsa.test03

data class ServerConfig(
val id: String,
val name: String,
val host: String,
val port: Int,
val path: String
) {
fun statusUrl(): String {
val p = if (path.startsWith("/")) path else "/
𝑝
𝑎
𝑡
ℎ
"
𝑟
𝑒
𝑡
𝑢
𝑟
𝑛
"
ℎ
𝑡
𝑡
𝑝
:
/
/
path"return"http://host:
𝑝
𝑜
𝑟
𝑡
portp"
}
}
