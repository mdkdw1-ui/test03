package com.dsa.test03

import org.json.JSONArray
import org.json.JSONObject

/** 서버 목록 SharedPreferences 저장용 JSON 직렬화 (순수 로직, 테스트 가능). */
object ServerCodec {

    fun encode(list: List<ServerConfig>): String {
        val arr = JSONArray()
        for (s in list) {
            arr.put(
                JSONObject().apply {
                    put("id", s.id)
                    put("name", s.name)
                    put("host", s.host)
                    put("port", s.port)
                    put("path", s.path)
                    put("token", s.token)
                }
            )
        }
        return arr.toString()
    }

    fun decode(json: String?): List<ServerConfig> {
        if (json.isNullOrBlank()) return emptyList()
        return try {
            val arr = JSONArray(json)
            val out = ArrayList<ServerConfig>(arr.length())
            for (i in 0 until arr.length()) {
                val o = arr.optJSONObject(i) ?: continue
                val id = o.optString("id").trim()
                val host = o.optString("host").trim()
                // id나 주소가 깨진 항목은 건너뜁니다 (기존 저장 데이터 보호).
                if (id.isEmpty() || host.isEmpty()) continue
                val port = o.optInt("port", 8088)
                val path = ServerConfig.normalizePath(o.optString("path", "/status"))
                out.add(
                    ServerConfig(
                        id = id,
                        name = o.optString("name").ifBlank { host },
                        host = host,
                        port = if (port in 1..65535) port else 8088,
                        path = path,
                        token = o.optString("token", "")
                    )
                )
            }
            out
        } catch (e: Exception) {
            emptyList()
        }
    }
}
