package com.dsa.test03

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

class ServerStore(context: Context) {
private val prefs = context.applicationContext
.getSharedPreferences("servers_pref", Context.MODE_PRIVATE)

fun loadAll(): List<ServerConfig> {
val json = prefs.getString("list", "[]") ?: "[]"
return try {
val arr = JSONArray(json)
(0 until arr.length()).map { i ->
val o = arr.getJSONObject(i)
ServerConfig(
id = o.optString("id"),
name = o.optString("name"),
host = o.optString("host"),
port = o.optInt("port", 80),
path = o.optString("path", "/status"),
token = o.optString("token")
)
}
} catch (e: Exception) {
emptyList()
}
}

fun saveAll(list: List<ServerConfig>) {
val arr = JSONArray()
list.forEach { s ->
arr.put(JSONObject().apply {
put("id", s.id)
put("name", s.name)
put("host", s.host)
put("port", s.port)
put("path", s.path)
put("token", s.token)
})
}
prefs.edit().putString("list", arr.toString()).apply()
}

fun add(config: ServerConfig) {
val list = loadAll().toMutableList()
list.add(config)
saveAll(list)
}

fun update(config: ServerConfig) {
val list = loadAll().map { if (it.id == config.id) config else it }
saveAll(list)
}

fun delete(id: String) {
saveAll(loadAll().filter { it.id != id })
}
}
