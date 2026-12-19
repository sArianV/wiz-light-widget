package com.sarianv.wizlight

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.sarianv.wizlight.data.InstallResult
import com.sarianv.wizlight.data.Scene
import com.sarianv.wizlight.data.SceneBulb
import com.sarianv.wizlight.data.UpdateInfo
import com.sarianv.wizlight.model.Bulb
import com.sarianv.wizlight.model.ColorMath
import com.sarianv.wizlight.model.Swatch
import com.sarianv.wizlight.model.Swatches
import com.sarianv.wizlight.model.displayColor
import com.sarianv.wizlight.quick.ScenesWidget
import com.sarianv.wizlight.wiz.WizBulbState
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

sealed interface UpdateUiState {
    data object Idle : UpdateUiState
    data object Checking : UpdateUiState
    data object UpToDate : UpdateUiState
    data class Available(val info: UpdateInfo) : UpdateUiState
    data class Downloading(val info: UpdateInfo, val progress: Float) : UpdateUiState
    data class Installing(val info: UpdateInfo) : UpdateUiState
    data class NeedsInstallPermission(val info: UpdateInfo) : UpdateUiState
    data class Failed(val message: String) : UpdateUiState
}

class MainViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as WizApplication
    private val control = app.control
    private val bulbStore = app.bulbStore
    private val sceneStore = app.sceneStore

    private val _bulbs = MutableStateFlow<List<Bulb>>(emptyList())
    val bulbs: StateFlow<List<Bulb>> = _bulbs.asStateFlow()

    private val _scenes = MutableStateFlow(sceneStore.all())
    val scenes: StateFlow<List<Scene>> = _scenes.asStateFlow()

    private val _status = MutableStateFlow("Buscando bombillos en tu red...")
    val status: StateFlow<String> = _status.asStateFlow()

    private val _scanning = MutableStateFlow(false)
    val scanning: StateFlow<Boolean> = _scanning.asStateFlow()

    private val _update = MutableStateFlow<UpdateUiState>(UpdateUiState.Idle)
    val update: StateFlow<UpdateUiState> = _update.asStateFlow()

    private val scanMutex = Mutex()
    private var scanLoop: Job? = null
    private val brightnessJobs = mutableMapOf<String, Job>()
    private val colorJobs = mutableMapOf<String, Job>()

    // ----- Descubrimiento -----

    /** Se llama cuando la pantalla pasa a primer plano: escanea ya y cada 20 s mientras siga visible. */
    fun onScreenStart() {
        if (scanLoop?.isActive == true) return
        scanLoop = viewModelScope.launch {
            rescan(silent = _bulbs.value.isNotEmpty())
            while (true) {
                delay(20_000)
                rescan(silent = true)
            }
        }
    }

    fun onScreenStop() {
        scanLoop?.cancel()
        scanLoop = null
    }

    fun scanNow() {
        viewModelScope.launch { rescan(silent = false) }
    }

    /**
     * Busca focos: actualiza los conocidos, agrega los nuevos y marca como desconectado a los
     * que no respondieron. [silent] evita tocar el estado en los re-escaneos automáticos.
     */
    private suspend fun rescan(silent: Boolean) {
        scanMutex.withLock {
            if (!silent) {
                _status.value = "Buscando bombillos en tu red..."
                _scanning.value = true
            }
            try {
                val results = app.discovery.discover(3000, bulbStore.knownIps())
                val foundMacs = results.map { it.mac }.toSet()

                _bulbs.update { current ->
                    val list = current.toMutableList()
                    for (state in results) {
                        val index = list.indexOfFirst { it.mac == state.mac || it.ip == state.ip }
                        if (index >= 0) {
                            list[index] = list[index].copy(
                                ip = state.ip,
                                isOn = state.isOn,
                                brightness = state.brightness,
                                color = state.displayColor(),
                                isOnline = true,
                            )
                        } else {
                            list += bulbFrom(state)
                        }
                    }
                    list.map { if (it.mac in foundMacs) it else it.copy(isOnline = false) }
                        .sortedBy { bulbStore.getOrder(it.mac, Int.MAX_VALUE) }
                }
                bulbStore.setLastIps(results.associate { it.mac to it.ip })

                if (!silent) {
                    _status.value = if (results.isEmpty()) {
                        "No se encontraron bombillos. Verificá que estén encendidos y en la misma red WiFi."
                    } else {
                        "${results.size} bombillo(s) encontrado(s)."
                    }
                }
            } catch (e: Exception) {
                if (!silent) _status.value = "Error al buscar bombillos: ${e.message}"
            } finally {
                if (!silent) _scanning.value = false
            }
        }
    }

    private fun bulbFrom(state: WizBulbState) = Bulb(
        mac = state.mac,
        ip = state.ip,
        name = bulbStore.getName(state.mac, "Bombillo " + if (state.mac.length >= 4) state.mac.takeLast(4) else state.ip),
        isOn = state.isOn,
        brightness = state.brightness,
        color = state.displayColor(),
        isFavorite = bulbStore.isFavorite(state.mac),
    )

    // ----- Controles por foco -----

    private fun modify(mac: String, change: (Bulb) -> Bulb) =
        _bulbs.update { list -> list.map { if (it.mac == mac) change(it) else it } }

    private fun bulb(mac: String) = _bulbs.value.firstOrNull { it.mac == mac }

    /** Ejecuta un comando sobre el foco ignorando errores de red (foco apagado de la corriente, etc.). */
    private fun send(block: suspend () -> Unit) {
        viewModelScope.launch { runCatching { block() } }
    }

    fun setPower(mac: String, on: Boolean) {
        val bulb = bulb(mac) ?: return
        modify(mac) { it.copy(isOn = on) }
        send { control.setPower(bulb.ip, on) }
    }

    fun setBrightness(mac: String, percent: Int) {
        val bulb = bulb(mac) ?: return
        modify(mac) { it.copy(brightness = percent) }
        brightnessJobs[mac]?.cancel()
        brightnessJobs[mac] = viewModelScope.launch {
            delay(180)
            runCatching { control.setBrightness(bulb.ip, percent) }
        }
    }

    fun applySwatch(mac: String, swatch: Swatch) {
        val bulb = bulb(mac) ?: return
        colorJobs[mac]?.cancel()
        modify(mac) { it.copy(isOn = true, color = swatch.color) }
        send {
            when (swatch) {
                // Canal nativo de blanco: alcanza el brillo máximo real del foco.
                is Swatch.Temp -> control.setColorTemp(bulb.ip, swatch.kelvin)
                is Swatch.Rgb -> control.setColor(
                    bulb.ip, ColorMath.red(swatch.color), ColorMath.green(swatch.color), ColorMath.blue(swatch.color),
                )
            }
        }
    }

    /** Color elegido arrastrando en el selector (tono horizontal, mezcla con blanco vertical). */
    fun pickColor(mac: String, hue: Double, saturation: Double) {
        val bulb = bulb(mac) ?: return
        val rgb = ColorMath.hsvToRgb(hue, saturation, 1.0)
        modify(mac) { it.copy(isOn = true, color = rgb) }

        colorJobs[mac]?.cancel()
        colorJobs[mac] = viewModelScope.launch {
            delay(120)
            runCatching {
                if (saturation <= WHITE_THRESHOLD) {
                    // Casi blanco: canal nativo de blanco (mucho más brillo real que RGB mezclado).
                    control.setColorTemp(bulb.ip, if (hue >= 300 || hue < 90) 2700 else 6500)
                } else {
                    control.setColorBoosted(bulb.ip, ColorMath.red(rgb), ColorMath.green(rgb), ColorMath.blue(rgb))
                }
            }
        }
    }

    /** Color escrito en el campo hexa: se manda como RGB exacto, igual que los círculos. */
    fun setHexColor(mac: String, argb: Int) {
        val bulb = bulb(mac) ?: return
        colorJobs[mac]?.cancel() // un arrastre reciente no debe pisar el color escrito
        modify(mac) { it.copy(isOn = true, color = argb) }
        send { control.setColor(bulb.ip, ColorMath.red(argb), ColorMath.green(argb), ColorMath.blue(argb)) }
    }

    fun rename(mac: String, name: String) {
        val clean = name.trim()
        if (clean.isEmpty()) return
        modify(mac) { it.copy(name = clean) }
        bulbStore.setName(mac, clean)
    }

    fun setFavorite(mac: String, favorite: Boolean) {
        modify(mac) { it.copy(isFavorite = favorite) }
        bulbStore.setFavorite(mac, favorite)
    }

    // ----- Orden de la lista -----

    fun moveBulb(fromMac: String, toMac: String) {
        _bulbs.update { list ->
            val from = list.indexOfFirst { it.mac == fromMac }
            val to = list.indexOfFirst { it.mac == toMac }
            if (from < 0 || to < 0 || from == to) list
            else list.toMutableList().also { it.add(to, it.removeAt(from)) }
        }
    }

    fun persistOrder() = bulbStore.setOrders(_bulbs.value.map { it.mac })

    // ----- Escenas -----

    /** Guarda el estado actual de los focos elegidos; al aplicar la escena, solo cambian esos. */
    fun saveScene(name: String, macs: Set<String>) {
        val clean = name.trim()
        if (clean.isEmpty() || macs.isEmpty()) return
        val scene = Scene(
            clean,
            _bulbs.value.filter { it.mac in macs }.map {
                SceneBulb(it.mac, it.isOn, it.brightness, ColorMath.red(it.color), ColorMath.green(it.color), ColorMath.blue(it.color))
            },
        )
        _scenes.value = sceneStore.addOrUpdate(scene)
        refreshScenesWidget()
        _status.value = "Escena \"$clean\" guardada."
    }

    fun renameScene(oldName: String, newName: String) {
        val clean = newName.trim()
        if (clean.isEmpty()) return
        _scenes.value = sceneStore.rename(oldName, clean)
        refreshScenesWidget()
        _status.value = "Escena renombrada a \"$clean\"."
    }

    fun deleteScene(name: String) {
        _scenes.value = sceneStore.remove(name)
        refreshScenesWidget()
    }

    private fun refreshScenesWidget() {
        viewModelScope.launch { runCatching { ScenesWidget.refresh(app) } }
    }

    fun applyScene(name: String) {
        val scene = _scenes.value.firstOrNull { it.name == name } ?: return
        for (entry in scene.bulbs) {
            val bulb = bulb(entry.mac)?.takeIf { it.isOnline } ?: continue
            if (entry.isOn) {
                val color = ColorMath.argb(entry.r, entry.g, entry.b)
                modify(bulb.mac) { it.copy(isOn = true, brightness = entry.brightness, color = color) }
                send { control.setColorAndBrightness(bulb.ip, entry.r, entry.g, entry.b, entry.brightness) }
            } else {
                modify(bulb.mac) { it.copy(isOn = false) }
                send { control.setPower(bulb.ip, false) }
            }
        }
        _status.value = "Escena \"$name\" aplicada."
    }

    // ----- Actualizaciones -----

    init {
        // Si la instalación se cancela o falla, la app sigue abierta y lo muestra; si sale bien,
        // Android cierra la app para reemplazarla.
        viewModelScope.launch {
            app.updates.installResults.collect { result ->
                _update.value = when (result) {
                    InstallResult.Cancelled -> UpdateUiState.Idle
                    is InstallResult.Failed -> UpdateUiState.Failed(result.message)
                }
            }
        }
    }

    fun checkForUpdates() {
        val busy = _update.value
        if (busy is UpdateUiState.Checking || busy is UpdateUiState.Downloading || busy is UpdateUiState.Installing) return
        _update.value = UpdateUiState.Checking
        viewModelScope.launch {
            val info = app.updates.check()
            _update.value = if (info != null) UpdateUiState.Available(info) else UpdateUiState.UpToDate
        }
    }

    fun downloadAndInstall(info: UpdateInfo) {
        _update.value = UpdateUiState.Downloading(info, 0f)
        viewModelScope.launch {
            val apk = try {
                app.updates.download(info) { progress ->
                    _update.value = UpdateUiState.Downloading(info, progress)
                }
            } catch (e: Exception) {
                _update.value = UpdateUiState.Failed("No se pudo descargar la actualización: ${e.message}")
                return@launch
            }
            val installing = UpdateUiState.Installing(info)
            _update.value = installing
            _update.value = try {
                if (app.updates.install(apk)) installing else UpdateUiState.NeedsInstallPermission(info)
            } catch (e: Exception) {
                UpdateUiState.Failed("No se pudo instalar la actualización: ${e.message}")
            }
            // Si Android no termina ni avisa nada en un rato, no dejar el cartel trabado.
            delay(INSTALL_TIMEOUT_MS)
            if (_update.value === installing) {
                _update.value = UpdateUiState.Failed(
                    "Android no terminó de instalar la ${info.version}. Puede que siga en curso; si no, probá de nuevo más tarde.",
                )
            }
        }
    }

    fun dismissUpdate() {
        _update.value = UpdateUiState.Idle
    }

    private companion object {
        const val INSTALL_TIMEOUT_MS = 90_000L

        // Por debajo de este umbral el color queda tan cerca del blanco que conviene mandar el
        // canal nativo de blanco en vez de RGB mezclado.
        const val WHITE_THRESHOLD = 0.12
    }
}
