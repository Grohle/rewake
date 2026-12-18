package app.rewake

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/**
 * MCP (Model Context Protocol) server over HTTP: POST /mcp with JSON-RPC 2.0.
 * Works with Gemini CLI ("httpUrl"), Claude Code, etc. Same tools as the assistant.
 */
object Mcp {
    /** Returns null for notifications (HTTP 202, no body). */
    fun handle(ctx: Context, body: String): String? {
        val trimmed = body.trim()
        if (trimmed.startsWith("[")) {
            val arr = JSONArray(trimmed)
            val out = JSONArray()
            for (i in 0 until arr.length()) one(ctx, arr.getJSONObject(i))?.let { out.put(it) }
            return if (out.length() == 0) null else out.toString()
        }
        return one(ctx, JSONObject(trimmed))?.toString()
    }

    private fun one(ctx: Context, req: JSONObject): JSONObject? {
        val id = req.opt("id")
        val method = req.optString("method")
        if (id == null || id == JSONObject.NULL) return null // notification
        val params = req.optJSONObject("params") ?: JSONObject()
        return try {
            val result: Any = when (method) {
                "initialize" -> JSONObject()
                    .put("protocolVersion", params.optString("protocolVersion").ifBlank { "2025-06-18" })
                    .put("capabilities", JSONObject().put("tools", JSONObject().put("listChanged", false)))
                    .put("serverInfo", JSONObject().put("name", "rewake").put("version", BuildConfig.VERSION_NAME))
                    .put("instructions", "Controls the Rewake bedside alarm clock: alarms, reminders, agenda, weather and settings. Times are 24-hour HH:MM, dates YYYY-MM-DD.")
                "ping" -> JSONObject()
                "tools/list" -> JSONObject().put("tools", Tools.all.toJsonArray {
                    JSONObject().put("name", it.name).put("description", it.description).put("inputSchema", it.schema(gemini = false))
                })
                "tools/call" -> {
                    val name = params.getString("name")
                    val out = Tools.call(ctx, name, params.optJSONObject("arguments") ?: JSONObject())
                    JSONObject().put("content", JSONArray().put(JSONObject().put("type", "text").put("text", out)))
                        .put("isError", out.startsWith("{\"error\""))
                }
                "resources/list" -> JSONObject().put("resources", JSONArray())
                "prompts/list" -> JSONObject().put("prompts", JSONArray())
                else -> return JSONObject().put("jsonrpc", "2.0").put("id", id)
                    .put("error", JSONObject().put("code", -32601).put("message", "Method not found: $method"))
            }
            JSONObject().put("jsonrpc", "2.0").put("id", id).put("result", result)
        } catch (e: Exception) {
            JSONObject().put("jsonrpc", "2.0").put("id", id)
                .put("error", JSONObject().put("code", -32603).put("message", e.message ?: "error"))
        }
    }
}
