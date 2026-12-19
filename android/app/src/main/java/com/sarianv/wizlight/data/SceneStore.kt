package com.sarianv.wizlight.data

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class SceneBulb(
    val mac: String,
    val isOn: Boolean,
    val brightness: Int,
    val r: Int,
    val g: Int,
    val b: Int,
)

data class Scene(val name: String, val bulbs: List<SceneBulb>)

/** Escenas (foto del estado de todos los focos) en scenes.json, mismo esquema que el escritorio. */
class SceneStore(private val file: File) {
    private var scenes: List<Scene> = emptyList()
        set(value) {
            field = value
            _flow.value = value
        }

    private val _flow = MutableStateFlow<List<Scene>>(emptyList())

    /** Lista de escenas que se actualiza sola; la usa el widget de escenas. */
    val flow: StateFlow<List<Scene>> = _flow.asStateFlow()

    init {
        load()
    }

    @Synchronized
    fun all(): List<Scene> = scenes

    @Synchronized
    private fun load() {
        if (!file.exists()) return
        try {
            val array = JSONArray(file.readText())
            scenes = (0 until array.length()).map { i ->
                val s = array.getJSONObject(i)
                val bulbs = s.getJSONArray("Bulbs")
                Scene(
                    name = s.getString("Name"),
                    bulbs = (0 until bulbs.length()).map { j ->
                        val b = bulbs.getJSONObject(j)
                        SceneBulb(
                            mac = b.getString("Mac"),
                            isOn = b.optBoolean("IsOn", false),
                            brightness = b.optInt("Brightness", 100),
                            r = b.optInt("R", 0),
                            g = b.optInt("G", 0),
                            b = b.optInt("B", 0),
                        )
                    },
                )
            }
        } catch (_: Exception) {
            scenes = emptyList()
        }
    }

    @Synchronized
    private fun save() {
        try {
            val array = JSONArray()
            for (scene in scenes) {
                val bulbs = JSONArray()
                for (b in scene.bulbs) {
                    bulbs.put(
                        JSONObject().put("Mac", b.mac).put("IsOn", b.isOn).put("Brightness", b.brightness)
                            .put("R", b.r).put("G", b.g).put("B", b.b),
                    )
                }
                array.put(JSONObject().put("Name", scene.name).put("Bulbs", bulbs))
            }
            file.writeText(array.toString(2))
        } catch (_: Exception) {
            // Si no se puede guardar, las escenas siguen en memoria hasta cerrar la app.
        }
    }

    /** Crea la escena o, si ya existe una con el mismo nombre, la reemplaza. */
    @Synchronized
    fun addOrUpdate(scene: Scene): List<Scene> {
        val index = scenes.indexOfFirst { it.name == scene.name }
        scenes = if (index >= 0) scenes.toMutableList().also { it[index] = scene } else scenes + scene
        save()
        return scenes
    }

    @Synchronized
    fun remove(name: String): List<Scene> {
        scenes = scenes.filterNot { it.name == name }
        save()
        return scenes
    }

    /**
     * Cambia el nombre conservando los focos guardados. Si el nuevo nombre coincide con otra
     * escena, esa otra queda reemplazada (mismo criterio que guardar con un nombre repetido).
     */
    @Synchronized
    fun rename(oldName: String, newName: String): List<Scene> {
        val original = scenes.firstOrNull { it.name == oldName } ?: return scenes
        if (oldName == newName) return scenes
        val renamed = original.copy(name = newName)
        val result = scenes.toMutableList()
        val index = result.indexOf(original)
        result[index] = renamed
        scenes = result.filterIndexed { i, s -> i == index || s.name != newName }
        save()
        return scenes
    }
}
