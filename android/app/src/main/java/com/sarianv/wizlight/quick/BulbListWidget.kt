package com.sarianv.wizlight.quick

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import android.widget.RemoteViewsService
import com.sarianv.wizlight.R
import com.sarianv.wizlight.model.ColorMath
import com.sarianv.wizlight.model.Swatch
import com.sarianv.wizlight.model.Swatches
import com.sarianv.wizlight.model.displayColor
import com.sarianv.wizlight.wizApp
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking

// Widget "Focos": un AdapterViewFlipper muestra la tarjeta de un foco por vez y las flechas
// pasan al anterior o al siguiente con una animación vertical. Usa RemoteViews directo (Glance
// no tiene flipper) para manejar las tarjetas y sus toques a mano.

private const val TAG = "WizFocosWidget"
private const val ACCENT = 0xFFFFC857.toInt()
private const val TRACK = 0xFF3A3A3C.toInt()
private const val MUTED = 0xFF8A8A8E.toInt()

private val SegmentIds = intArrayOf(
    R.id.seg1, R.id.seg2, R.id.seg3, R.id.seg4, R.id.seg5, R.id.seg6, R.id.seg7, R.id.seg8, R.id.seg9, R.id.seg10,
)
private val SegmentBarIds = intArrayOf(
    R.id.seg1_bar, R.id.seg2_bar, R.id.seg3_bar, R.id.seg4_bar, R.id.seg5_bar,
    R.id.seg6_bar, R.id.seg7_bar, R.id.seg8_bar, R.id.seg9_bar, R.id.seg10_bar,
)
private val SwatchIds = intArrayOf(R.id.sw0, R.id.sw1, R.id.sw2, R.id.sw3, R.id.sw4, R.id.sw5, R.id.sw6, R.id.sw7)
private val SwatchCircleIds = intArrayOf(
    R.id.sw0_circle, R.id.sw1_circle, R.id.sw2_circle, R.id.sw3_circle,
    R.id.sw4_circle, R.id.sw5_circle, R.id.sw6_circle, R.id.sw7_circle,
)
private val SwatchRingIds = intArrayOf(
    R.id.sw0_ring, R.id.sw1_ring, R.id.sw2_ring, R.id.sw3_ring,
    R.id.sw4_ring, R.id.sw5_ring, R.id.sw6_ring, R.id.sw7_ring,
)

data class BulbListItem(
    val mac: String,
    val ip: String,
    val name: String,
    val isOn: Boolean,
    val brightness: Int,
    val color: Int,
)

/**
 * Focos que muestra la lista. Se buscan en la red solo cuando hace falta (al agregar el
 * widget, en la actualización periódica o al tocar "buscar"); los toques actualizan esta copia
 * directamente para que la tarjeta cambie al instante.
 */
object BulbListData {
    @Volatile var items: List<BulbListItem> = emptyList()
        private set

    @Volatile private var needsScan = true

    fun requestScan() {
        needsScan = true
    }

    /**
     * Se llama desde el hilo del adaptador, que puede bloquearse mientras busca. Sincronizado
     * porque los dos tarjeteros piden datos a la vez: el segundo espera y usa la misma búsqueda.
     */
    @Synchronized
    fun loadIfNeeded(context: Context) {
        if (!needsScan && items.isNotEmpty()) return
        needsScan = false
        val store = context.wizApp.bulbStore
        val found = runBlocking {
            runCatching { QuickActions.discoverAll(context) }
                .onFailure { Log.w(TAG, "Búsqueda de focos falló", it) }
                .getOrDefault(emptyList())
        }
        Log.d(TAG, "Búsqueda de focos: ${found.size} encontrados")
        items = found
            .sortedBy { store.getOrder(it.mac, Int.MAX_VALUE) }
            .map { BulbListItem(it.mac, it.ip, BulbWidgetState.nameOf(context, it.mac), it.isOn, it.brightness, it.displayColor()) }
    }

    fun find(mac: String) = items.firstOrNull { it.mac == mac }

    fun update(mac: String, change: (BulbListItem) -> BulbListItem) {
        items = items.map { if (it.mac == mac) change(it) else it }
    }
}

class BulbListWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        BulbListData.requestScan()
        for (id in appWidgetIds) manager.updateAppWidget(id, frame(context, id, shownIndex(context, id)))
        // La actualización cada 30 min despierta al teléfono aunque tenga la pantalla apagada.
        // Ahí nadie ve el widget: solo queda marcado que hay que buscar, y la búsqueda se hace
        // la próxima vez que el launcher pida las tarjetas o con el siguiente toque.
        if (!context.getSystemService(PowerManager::class.java).isInteractive) {
            Log.d(TAG, "Pantalla apagada: se saltea la búsqueda")
            return
        }
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.flipper)
        manager.notifyAppWidgetViewDataChanged(appWidgetIds, R.id.flipper_up)
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        for (id in appWidgetIds) prefs.remove(indexKey(id))
        prefs.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        Log.d(TAG, "onReceive ${intent.action}")
        when (intent.action) {
            ACTION_CONTROL -> {
                val pending = goAsync()
                CoroutineScope(Dispatchers.IO).launch {
                    try {
                        handle(context, intent)
                    } finally {
                        pending.finish()
                    }
                }
            }

            // Las flechas cambian la tarjeta visible. La app recuerda cuál se muestra y redibuja
            // el widget entero: algunos launchers (Smart Launcher) ignoran showNext() en una
            // actualización parcial.
            ACTION_PREV, ACTION_NEXT -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                val count = BulbListData.items.size
                if (id == AppWidgetManager.INVALID_APPWIDGET_ID || count == 0) return
                // Sin vuelta: en el primer foco ▲ no hace nada, y en el último tampoco ▼.
                val step = if (intent.action == ACTION_NEXT) 1 else -1
                val current = shownIndex(context, id)
                val index = (current + step).coerceIn(0, count - 1)
                if (index == current) return
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit().putInt(indexKey(id), index).apply()
                AppWidgetManager.getInstance(context).updateAppWidget(id, frame(context, id, index, up = step < 0))
            }
        }
    }

    private suspend fun handle(context: Context, intent: Intent) {
        if (intent.getStringExtra(EXTRA_KIND) == KIND_REFRESH) {
            BulbListData.requestScan()
            notifyAll(context)
            return
        }
        val mac = intent.getStringExtra(EXTRA_MAC) ?: return
        val item = BulbListData.find(mac) ?: return
        val value = intent.getIntExtra(EXTRA_VALUE, 0)
        val control = context.wizApp.control

        runCatching {
            when (intent.getStringExtra(EXTRA_KIND)) {
                KIND_POWER -> {
                    // Se consulta el estado real por si se cambió desde otro lado.
                    val isOn = control.getPilot(item.ip, 600)?.isOn ?: item.isOn
                    control.setPower(item.ip, !isOn)
                    BulbListData.update(mac) { it.copy(isOn = !isOn) }
                }

                KIND_BRIGHTNESS -> {
                    control.setBrightness(item.ip, value)
                    BulbListData.update(mac) { it.copy(isOn = true, brightness = value) }
                }

                KIND_SWATCH -> {
                    val swatch = Swatches.all.getOrNull(value) ?: return
                    when (swatch) {
                        is Swatch.Temp -> control.setColorTemp(item.ip, swatch.kelvin)
                        is Swatch.Rgb -> control.setColor(
                            item.ip, ColorMath.red(swatch.color), ColorMath.green(swatch.color), ColorMath.blue(swatch.color),
                        )
                    }
                    BulbListData.update(mac) { it.copy(isOn = true, color = swatch.color) }
                }
            }
        }
        notifyAll(context)
    }

    companion object {
        const val ACTION_CONTROL = "com.sarianv.wizlight.BULB_LIST_CONTROL"
        const val ACTION_PREV = "com.sarianv.wizlight.BULB_LIST_PREV"
        const val ACTION_NEXT = "com.sarianv.wizlight.BULB_LIST_NEXT"
        const val EXTRA_MAC = "mac"
        const val EXTRA_KIND = "kind"
        const val EXTRA_VALUE = "value"
        const val KIND_POWER = "power"
        const val KIND_BRIGHTNESS = "brightness"
        const val KIND_SWATCH = "swatch"
        const val KIND_REFRESH = "refresh"

        private const val PREFS = "focos_widget"

        private fun indexKey(appWidgetId: Int) = "shown_$appWidgetId"

        /** Tarjeta que muestra cada widget (se ajusta si cambió la cantidad de focos). */
        private fun shownIndex(context: Context, appWidgetId: Int): Int {
            val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(indexKey(appWidgetId), 0)
            val count = BulbListData.items.size
            return if (count == 0) 0 else stored.coerceIn(0, count - 1)
        }

        fun notifyAll(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BulbListWidgetProvider::class.java))
            manager.notifyAppWidgetViewDataChanged(ids, R.id.flipper)
            manager.notifyAppWidgetViewDataChanged(ids, R.id.flipper_up)
        }

        /**
         * Arma el widget mostrando la tarjeta [shown]. [up] elige el tarjetero que anima hacia
         * abajo (▲); si no, el que anima hacia arriba (▼). Los dos reciben siempre el mismo
         * índice, así el que aparece parte de la tarjeta que se estaba viendo.
         */
        @Suppress("DEPRECATION") // setRemoteAdapter(Intent) sigue funcionando y es lo que admite API 26.
        private fun frame(context: Context, appWidgetId: Int, shown: Int, up: Boolean = false): RemoteViews {
            // Un adaptador por tarjetero: el dato de la URI distingue los dos.
            fun adapter(slot: String) = Intent(context, BulbListWidgetService::class.java)
                .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                .putExtra("slot", slot)
                .also { it.data = Uri.parse(it.toUri(Intent.URI_INTENT_SCHEME)) }

            // Plantilla para los toques dentro de las tarjetas; cada botón completa los extras.
            val mutable = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) PendingIntent.FLAG_MUTABLE else 0
            val template = PendingIntent.getBroadcast(
                context, 0,
                Intent(context, BulbListWidgetProvider::class.java).setAction(ACTION_CONTROL),
                PendingIntent.FLAG_UPDATE_CURRENT or mutable,
            )

            // Un PendingIntent por widget y flecha (el requestCode los distingue).
            fun arrow(action: String, code: Int) = PendingIntent.getBroadcast(
                context, appWidgetId * 2 + code,
                Intent(context, BulbListWidgetProvider::class.java).setAction(action)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId),
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )

            return RemoteViews(context.packageName, R.layout.bulb_list_widget).apply {
                // Primero la visibilidad y después el índice, para que anime el que queda visible.
                setViewVisibility(R.id.flipper, if (up) View.GONE else View.VISIBLE)
                setViewVisibility(R.id.flipper_up, if (up) View.VISIBLE else View.GONE)
                for ((viewId, slot) in listOf(R.id.flipper to "down", R.id.flipper_up to "up")) {
                    setRemoteAdapter(viewId, adapter(slot))
                    setPendingIntentTemplate(viewId, template)
                    setDisplayedChild(viewId, shown)
                }
                setOnClickPendingIntent(R.id.prev, arrow(ACTION_PREV, 2))
                setOnClickPendingIntent(R.id.next, arrow(ACTION_NEXT, 3))
                // La flecha que ya no lleva a ningún lado se ve apagada. Si todavía no se
                // buscaron los focos (last = -1), ▼ queda encendida hasta saber cuántos hay.
                val last = BulbListData.items.size - 1
                setInt(R.id.prev, "setImageAlpha", if (shown > 0) 255 else 70)
                setInt(R.id.next, "setImageAlpha", if (last < 0 || shown < last) 255 else 70)
            }
        }
    }
}

class BulbListWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = BulbListFactory(applicationContext)
}

private class BulbListFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<BulbListItem> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        BulbListData.loadIfNeeded(context)
        items = BulbListData.items
    }

    override fun onDestroy() {}

    // Sin focos se muestra una sola tarjeta de aviso, con un botón para buscar de nuevo.
    override fun getCount() = if (items.isEmpty()) 1 else items.size

    override fun getViewAt(position: Int): RemoteViews {
        if (items.isEmpty()) {
            return RemoteViews(context.packageName, R.layout.bulb_list_widget_empty).apply {
                setOnClickFillInIntent(R.id.scan_button, fillIn("", BulbListWidgetProvider.KIND_REFRESH))
            }
        }
        val item = items.getOrNull(position) ?: return getLoadingView()
        return RemoteViews(context.packageName, R.layout.bulb_list_widget_item).apply {
            setTextViewText(R.id.name, item.name)
            setTextViewText(R.id.ip, item.ip)

            setInt(R.id.toggle_track, "setColorFilter", if (item.isOn) ACCENT else TRACK)
            setViewVisibility(R.id.knob_on, if (item.isOn) View.VISIBLE else View.GONE)
            setViewVisibility(R.id.knob_off, if (item.isOn) View.GONE else View.VISIBLE)
            setOnClickFillInIntent(R.id.toggle, fillIn(item.mac, BulbListWidgetProvider.KIND_POWER))

            val filled = ((item.brightness + 5) / 10).coerceIn(1, 10)
            for (i in SegmentIds.indices) {
                val color = if (i < filled) (if (item.isOn) ACCENT else MUTED) else TRACK
                setInt(SegmentBarIds[i], "setColorFilter", color)
                setOnClickFillInIntent(SegmentIds[i], fillIn(item.mac, BulbListWidgetProvider.KIND_BRIGHTNESS, (i + 1) * 10))
            }
            setTextViewText(R.id.percent, "${item.brightness}%")

            Swatches.all.forEachIndexed { i, swatch ->
                setInt(SwatchCircleIds[i], "setColorFilter", swatch.color)
                val active = item.isOn && swatch.color == item.color
                setViewVisibility(SwatchRingIds[i], if (active) View.VISIBLE else View.GONE)
                setOnClickFillInIntent(SwatchIds[i], fillIn(item.mac, BulbListWidgetProvider.KIND_SWATCH, i))
            }
        }
    }

    private fun fillIn(mac: String, kind: String, value: Int = 0) = Intent()
        .putExtra(BulbListWidgetProvider.EXTRA_MAC, mac)
        .putExtra(BulbListWidgetProvider.EXTRA_KIND, kind)
        .putExtra(BulbListWidgetProvider.EXTRA_VALUE, value)

    override fun getLoadingView(): RemoteViews = RemoteViews(context.packageName, R.layout.bulb_list_widget_loading)

    override fun getViewTypeCount() = 2

    override fun getItemId(position: Int) = items.getOrNull(position)?.mac?.hashCode()?.toLong() ?: -1L

    override fun hasStableIds() = true
}
