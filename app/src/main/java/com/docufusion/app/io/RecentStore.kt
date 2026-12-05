package com.docufusion.app.io

import android.content.Context
import android.net.Uri
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Una "conversación" de la lista principal: un documento abierto, creado o generado. */
data class RecentDoc(
    val id: String,
    val name: String,
    val type: DocType,
    val path: String,          // copia local en caché
    val uri: String?,          // documento original del usuario (si lo hay)
    val lastUsed: Long,
    val note: String,          // última acción: "Editado", "Unido · 3 documentos"…
    val pages: Int? = null,
) {
    val file get() = File(path)
    val sourceUri: Uri? get() = uri?.let { Uri.parse(it) }
}

/** Historial persistente (SharedPreferences + JSON) de documentos recientes. */
class RecentStore(context: Context) {
    private val prefs = context.getSharedPreferences("recientes", Context.MODE_PRIVATE)
    private val _items = MutableStateFlow(load())
    val items: StateFlow<List<RecentDoc>> = _items

    fun touch(file: File, name: String, type: DocType, uri: Uri?, note: String, pages: Int? = null) {
        val key = uri?.toString() ?: file.absolutePath
        val current = _items.value.filterNot { (it.uri ?: it.path) == key || it.path == file.absolutePath }
        val doc = RecentDoc(
            id = System.nanoTime().toString(), name = name, type = type, path = file.absolutePath,
            uri = uri?.toString(), lastUsed = System.currentTimeMillis(), note = note, pages = pages,
        )
        save((listOf(doc) + current).take(200))
    }

    fun remove(id: String) = save(_items.value.filterNot { it.id == id })

    /** Actualiza nombre y ubicación de un documento renombrado. */
    fun rename(path: String?, oldUri: Uri?, newName: String, newUri: Uri?) {
        val old = oldUri?.toString()
        save(_items.value.map {
            if ((old != null && it.uri == old) || (path != null && it.path == path)) it.copy(name = newName, uri = newUri?.toString() ?: it.uri) else it
        })
    }

    fun clear() = save(emptyList())

    private fun save(list: List<RecentDoc>) {
        _items.value = list
        val arr = JSONArray()
        for (d in list) arr.put(JSONObject().apply {
            put("id", d.id); put("name", d.name); put("type", d.type.name); put("path", d.path)
            put("uri", d.uri ?: ""); put("lastUsed", d.lastUsed); put("note", d.note); put("pages", d.pages ?: -1)
        })
        prefs.edit().putString("items", arr.toString()).apply()
    }

    private fun load(): List<RecentDoc> = runCatching {
        val arr = JSONArray(prefs.getString("items", "[]"))
        List(arr.length()) { i ->
            val o = arr.getJSONObject(i)
            RecentDoc(
                id = o.getString("id"), name = o.getString("name"),
                type = runCatching { DocType.valueOf(o.getString("type")) }.getOrDefault(DocType.UNKNOWN),
                path = o.getString("path"), uri = o.optString("uri").ifEmpty { null },
                lastUsed = o.getLong("lastUsed"), note = o.optString("note"),
                pages = o.optInt("pages", -1).takeIf { it >= 0 },
            )
        }
    }.getOrDefault(emptyList())
}
