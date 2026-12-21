package com.example.spatialpaperplane.quality

import android.content.Context
import com.example.spatialpaperplane.data.GameState
import com.example.spatialpaperplane.ecs.systems.GameplayManager
import org.json.JSONArray
import org.json.JSONObject

/** Durable Debug-only save checkpoint; a process crash cannot turn fixtures into player progress. */
internal object PlayerProgressGuard {
    private const val FILE = "selftest-player-progress.json"

    fun backup(context: Context) {
        val data = JSONObject()
        context.getSharedPreferences("paper-plane-progress", Context.MODE_PRIVATE).all.forEach { (key, value) ->
            val type = when (value) { is Int -> "int"; is Float -> "float"; is Boolean -> "boolean";
                is Set<*> -> "set"; is String -> "string"; else -> error("Unsupported player preference") }
            data.put(key, JSONObject().put("type", type).put("value", if (value is Set<*>) JSONArray(value.toList()) else value))
        }
        context.filesDir.resolve(FILE).writeText(data.toString())
    }

    fun recover(context: Context, encoded: String? = null): Boolean {
        val file = context.filesDir.resolve(FILE)
        if (encoded == null && !file.exists()) return false
        val data = JSONObject(encoded ?: file.readText())
        val current = context.getSharedPreferences("paper-plane-progress", Context.MODE_PRIVATE).all
        val unchanged = data.keys().asSequence().all { key ->
            val entry = data.getJSONObject(key)
            val value: Any = when(entry.getString("type")) {
                "int" -> entry.getInt("value")
                "float" -> entry.getDouble("value").toFloat()
                "boolean" -> entry.getBoolean("value")
                "string" -> entry.getString("value")
                "set" -> { val a = entry.getJSONArray("value"); (0 until a.length()).map { a.getString(it) }.toSet() }
                else -> error("Unsupported backup preference")
            }
            current[key] == value
        }
        if (encoded == null && !unchanged) {
            // Fixture saves are blocked by HandState.testInput. A later changed persisted
            // save belongs to the player after a restart, and must not be rolled back.
            file.delete()
            GameState.loadProgress(context)
            return false
        }
        GameplayManager.resetForPause()
        val edit = context.getSharedPreferences("paper-plane-progress", Context.MODE_PRIVATE).edit()
        data.keys().forEach { key ->
            val entry = data.getJSONObject(key)
            when (entry.getString("type")) {
                "int" -> edit.putInt(key, entry.getInt("value"))
                "float" -> edit.putFloat(key, entry.getDouble("value").toFloat())
                "boolean" -> edit.putBoolean(key, entry.getBoolean("value"))
                "string" -> edit.putString(key, entry.getString("value"))
                "set" -> { val items = entry.getJSONArray("value")
                    edit.putStringSet(key, (0 until items.length()).map { items.getString(it) }.toSet()) }
                else -> error("Unsupported backup preference")
            }
        }
        check(edit.commit()) { "Cannot restore player save" }
        GameState.loadProgress(context)
        GameplayManager.resume(); GameplayManager.loadSounds(); GameplayManager.spawnPlane(forceRespawn = true)
        file.delete()
        return true
    }

    fun complete(context: Context) { context.filesDir.resolve(FILE).delete() }
}
