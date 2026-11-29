package com.koala.pdf.core

import android.content.Context
import android.content.SharedPreferences
import android.net.Uri
import org.json.JSONArray
import org.json.JSONObject

data class RecentFileItem(
    val uriString: String,
    val displayName: String,
    val sizeBytes: Long,
    val lastOpenedTimestamp: Long
)

class RecentFilesManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("koala_recent_files", Context.MODE_PRIVATE)

    fun addRecentFile(uri: Uri, displayName: String, sizeBytes: Long) {
        val currentList = getRecentFiles().toMutableList()
        currentList.removeAll { it.uriString == uri.toString() }
        currentList.add(
            0,
            RecentFileItem(
                uriString = uri.toString(),
                displayName = displayName,
                sizeBytes = sizeBytes,
                lastOpenedTimestamp = System.currentTimeMillis()
            )
        )
        // Keep at most 10 recent items
        val trimmed = currentList.take(10)
        saveRecentFiles(trimmed)
    }

    fun getRecentFiles(): List<RecentFileItem> {
        val jsonString = prefs.getString("recent_files_json", null) ?: return emptyList()
        return try {
            val array = JSONArray(jsonString)
            val list = mutableListOf<RecentFileItem>()
            for (i in 0 until array.length()) {
                val obj = array.getJSONObject(i)
                list.add(
                    RecentFileItem(
                        uriString = obj.getString("uri"),
                        displayName = obj.getString("name"),
                        sizeBytes = obj.optLong("size", 0L),
                        lastOpenedTimestamp = obj.optLong("time", 0L)
                    )
                )
            }
            list
        } catch (e: Exception) {
            emptyList()
        }
    }

    fun clearRecentFiles() {
        prefs.edit().remove("recent_files_json").apply()
    }

    private fun saveRecentFiles(items: List<RecentFileItem>) {
        val array = JSONArray()
        for (item in items) {
            val obj = JSONObject()
            obj.put("uri", item.uriString)
            obj.put("name", item.displayName)
            obj.put("size", item.sizeBytes)
            obj.put("time", item.lastOpenedTimestamp)
            array.put(obj)
        }
        prefs.edit().putString("recent_files_json", array.toString()).apply()
    }
}
