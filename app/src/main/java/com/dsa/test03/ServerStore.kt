package com.dsa.test03

import android.content.Context
import java.util.UUID

class ServerStore(context: Context) {
    private val prefs = context.applicationContext
        .getSharedPreferences("servers_pref", Context.MODE_PRIVATE)

    fun loadAll(): List<ServerConfig> {
        val json = prefs.getString("list", "[]") ?: "[]"
        return ServerCodec.decode(json)
    }

    fun saveAll(list: List<ServerConfig>) {
        prefs.edit().putString("list", ServerCodec.encode(list)).apply()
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

    fun createId(): String = UUID.randomUUID().toString()
}
