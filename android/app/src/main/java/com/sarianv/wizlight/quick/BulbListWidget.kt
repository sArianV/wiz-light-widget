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
import org.json.JSONArray
import org.json.JSONObject

// Widget "Carrusel": un AdapterViewFlipper muestra la tarjeta de un foco por vez y las flechas
// pasan al anterior o al siguiente con una animación vertical. Usa RemoteViews directo (Glance
// no tiene flipper) para manejar las tarjetas y sus toques a mano.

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
 * widget, en la actualización periódica, al tocar "buscar" o si lo último que se sabe ya es
 * viejo); los toques actualizan esta copia directamente para que la tarjeta cambie al instante.
 *
 * La lista también se guarda en disco: Android cierra la app seguido para liberar memoria y el
 * widget sigue en pantalla, así que un toque suele llegar a un proceso recién arrancado que
 * tiene que saber qué focos se están mostrando.
 */
object BulbListData {
    /** Pasado este tiempo, un toque además vuelve a consultar el estado real de los focos. */
    private const val STALE_MS = 5 * 60 * 1000L
    private const val KEY_ITEMS = "items"
    private const val KEY_SCANNED_AT = "scanned_at"

    /** Protege [cached]. Es aparte del de la búsqueda para que leer la lista nunca espere a la red. */
    private val lock = Any()
    private var cached: List<BulbListItem>? = null

    @Volatile private var needsScan = false

    fun requestScan() {
        needsScan = true
    }

    fun items(context: Context): List<BulbListItem> = synchronized(lock) {
        cached ?: read(context).also { cached = it }
    }

    fun find(context: Context, mac: String) = items(context).firstOrNull { it.mac == mac }

    fun update(context: Context, mac: String, change: (BulbListItem) -> BulbListItem) = synchronized(lock) {
        store(context, items(context).map { if (it.mac == mac) change(it) else it })
    }

    fun isStale(context: Context): Boolean {
        val age = System.currentTimeMillis() - prefs(context).getLong(KEY_SCANNED_AT, 0)
        return needsScan || items(context).isEmpty() || age !in 0..STALE_MS
    }

    /** False hasta la primera búsqueda: ahí todavía no se sabe si hay focos. */
    fun wasScanned(context: Context) = prefs(context).contains(KEY_SCANNED_AT)

    /**
     * Busca los focos si se pidió, si no se conoce ninguno o si los datos son viejos, y devuelve
     * si hizo la búsqueda. Bloquea mientras busca, así que va en un hilo de fondo. Sincronizado
     * para que varios toques seguidos compartan una sola búsqueda.
     */
    @Synchronized
    fun refreshIfStale(context: Context): Boolean {
        if (!isStale(context)) return false
        val before = items(context)
        needsScan = false
        val order = context.wizApp.bulbStore
        val found = runBlocking {
            runCatching { QuickActions.discoverAll(context) }.getOrDefault(emptyList())
        }
        synchronized(lock) {
            val now = items(context)
            val fresh = found
                .sortedBy { order.getOrder(it.mac, Int.MAX_VALUE) }
                .map { bulb ->
                    val name = BulbWidgetState.nameOf(context, bulb.mac)
                    // Si se tocó el foco durante la búsqueda, vale el toque y no lo que reportó antes.
                    val touched = now.firstOrNull { it.mac == bulb.mac }
                        ?.takeIf { it != before.firstOrNull { old -> old.mac == bulb.mac } }
                    touched?.copy(ip = bulb.ip, name = name)
                        ?: BulbListItem(bulb.mac, bulb.ip, name, bulb.isOn, bulb.brightness, bulb.displayColor())
                }
            store(context, fresh)
            prefs(context).edit().putLong(KEY_SCANNED_AT, System.currentTimeMillis()).apply()
        }
        return true
    }

    private fun store(context: Context, items: List<BulbListItem>) {
        cached = items
        val json = JSONArray()
        for (it in items) {
            json.put(
                JSONObject().put("mac", it.mac).put("ip", it.ip).put("name", it.name)
                    .put("on", it.isOn).put("brightness", it.brightness).put("color", it.color),
            )
        }
        prefs(context).edit().putString(KEY_ITEMS, json.toString()).apply()
    }

    private fun read(context: Context): List<BulbListItem> = runCatching {
        val json = JSONArray(prefs(context).getString(KEY_ITEMS, null) ?: "[]")
        List(json.length()) { i ->
            val o = json.getJSONObject(i)
            BulbListItem(
                o.getString("mac"), o.getString("ip"), o.getString("name"),
                o.getBoolean("on"), o.getInt("brightness"), o.getInt("color"),
            )
        }
    }.getOrDefault(emptyList())

    private fun prefs(context: Context) = context.getSharedPreferences("focos_lista", Context.MODE_PRIVATE)
}

class BulbListWidgetProvider : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, appWidgetIds: IntArray) {
        BulbListData.requestScan()
        for (id in appWidgetIds) show(context, manager, id)
        // La actualización cada 30 min despierta al teléfono aunque tenga la pantalla apagada.
        // Ahí nadie ve el widget: no se busca, y el siguiente toque actualiza los datos.
        if (!context.getSystemService(PowerManager::class.java).isInteractive) return
        inBackground { refreshIfStale(context) }
    }

    override fun onDeleted(context: Context, appWidgetIds: IntArray) {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
        for (id in appWidgetIds) prefs.remove(indexKey(id)).remove(upKey(id))
        prefs.apply()
    }

    override fun onReceive(context: Context, intent: Intent) {
        super.onReceive(context, intent)
        when (intent.action) {
            ACTION_CONTROL -> inBackground {
                handle(context, intent)
                refreshIfStale(context)
            }

            // Las flechas cambian la tarjeta visible. La app recuerda cuál se muestra y redibuja
            // el widget entero: algunos launchers (Smart Launcher) ignoran showNext() en una
            // actualización parcial.
            ACTION_PREV, ACTION_NEXT -> {
                val id = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
                if (id == AppWidgetManager.INVALID_APPWIDGET_ID) return
                // Primero se mueve la tarjeta con lo que ya se sabe; la red, si hace falta, después.
                if (BulbListData.isStale(context)) inBackground { refreshIfStale(context) }
                val count = BulbListData.items(context).size
                if (count == 0) return
                // Sin vuelta: en el primer foco ▲ no hace nada, y en el último tampoco ▼.
                val step = if (intent.action == ACTION_NEXT) 1 else -1
                val current = shownIndex(context, id)
                val index = (current + step).coerceIn(0, count - 1)
                if (index == current) return
                context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).edit()
                    .putInt(indexKey(id), index).putBoolean(upKey(id), step < 0).apply()
                show(context, AppWidgetManager.getInstance(context), id)
            }
        }
    }

    private fun inBackground(block: suspend () -> Unit) {
        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                block()
            } finally {
                pending.finish()
            }
        }
    }

    /** Vuelve a buscar los focos si lo que se muestra es viejo, y redibuja las tarjetas. */
    private fun refreshIfStale(context: Context) {
        if (BulbListData.refreshIfStale(context)) redraw(context)
    }

    private suspend fun handle(context: Context, intent: Intent) {
        if (intent.getStringExtra(EXTRA_KIND) == KIND_REFRESH) {
            BulbListData.requestScan() // Lo busca refreshIfStale.
            return
        }
        val mac = intent.getStringExtra(EXTRA_MAC) ?: return
        val item = BulbListData.find(context, mac) ?: return
        val value = intent.getIntExtra(EXTRA_VALUE, 0)
        val control = context.wizApp.control

        runCatching {
            when (intent.getStringExtra(EXTRA_KIND)) {
                KIND_POWER -> {
                    // Se consulta el estado real por si se cambió desde otro lado.
                    val isOn = control.getPilot(item.ip, 600)?.isOn ?: item.isOn
                    control.setPower(item.ip, !isOn)
                    BulbListData.update(context, mac) { it.copy(isOn = !isOn) }
                }

                KIND_BRIGHTNESS -> {
                    control.setBrightness(item.ip, value)
                    BulbListData.update(context, mac) { it.copy(isOn = true, brightness = value) }
                }

                KIND_SWATCH -> {
                    val swatch = Swatches.all.getOrNull(value) ?: return
                    when (swatch) {
                        is Swatch.Temp -> control.setColorTemp(item.ip, swatch.kelvin)
                        is Swatch.Rgb -> control.setColor(
                            item.ip, ColorMath.red(swatch.color), ColorMath.green(swatch.color), ColorMath.blue(swatch.color),
                        )
                    }
                    BulbListData.update(context, mac) { it.copy(isOn = true, color = swatch.color) }
                }
            }
        }
        redraw(context)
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

        /** Si el último movimiento fue hacia arriba (▲), o sea qué tarjetero quedó visible. */
        private fun upKey(appWidgetId: Int) = "up_$appWidgetId"

        /** Tarjeta que muestra cada widget (se ajusta si cambió la cantidad de focos). */
        private fun shownIndex(context: Context, appWidgetId: Int): Int {
            val stored = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getInt(indexKey(appWidgetId), 0)
            val count = BulbListData.items(context).size
            return if (count == 0) 0 else stored.coerceIn(0, count - 1)
        }

        /**
         * Muestra los datos actuales en todos los widgets. La tarjeta visible sigue siendo la
         * misma, así que no se repite la animación.
         */
        private fun redraw(context: Context) {
            val manager = AppWidgetManager.getInstance(context)
            val ids = manager.getAppWidgetIds(ComponentName(context, BulbListWidgetProvider::class.java))
            for (id in ids) show(context, manager, id)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) return // Las tarjetas ya van incluidas.
            manager.notifyAppWidgetViewDataChanged(ids, R.id.flipper)
            manager.notifyAppWidgetViewDataChanged(ids, R.id.flipper_up)
        }

        /** Sincronizado para que un dibujo armado con datos anteriores nunca llegue último. */
        @Synchronized
        private fun show(context: Context, manager: AppWidgetManager, appWidgetId: Int) =
            manager.updateAppWidget(appWidgetId, frame(context, appWidgetId))

        /**
         * Arma el widget en la tarjeta guardada, con el tarjetero que anima hacia abajo si el
         * último toque fue ▲ o el que anima hacia arriba si fue ▼. Los dos reciben siempre el
         * mismo índice, así el que aparece parte de la tarjeta que se estaba viendo.
         */
        private fun frame(context: Context, appWidgetId: Int): RemoteViews {
            val shown = shownIndex(context, appWidgetId)
            val up = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE).getBoolean(upKey(appWidgetId), false)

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
                    setCards(context, viewId, slot, appWidgetId)
                    setPendingIntentTemplate(viewId, template)
                    setDisplayedChild(viewId, shown)
                }
                setOnClickPendingIntent(R.id.prev, arrow(ACTION_PREV, 2))
                setOnClickPendingIntent(R.id.next, arrow(ACTION_NEXT, 3))
                // La flecha que ya no lleva a ningún lado se ve apagada. Si todavía no se
                // buscaron los focos (last = -1), ▼ queda encendida hasta saber cuántos hay.
                val last = BulbListData.items(context).size - 1
                setInt(R.id.prev, "setImageAlpha", if (shown > 0) 255 else 70)
                setInt(R.id.next, "setImageAlpha", if (last < 0 || shown < last) 255 else 70)
            }
        }

        /**
         * Desde Android 12 las tarjetas viajan dentro del widget: todo cambia junto y no hace
         * falta que el launcher se conecte a la app, que suele estar cerrada. En versiones
         * anteriores el launcher las pide a [BulbListWidgetService].
         */
        @Suppress("DEPRECATION") // setRemoteAdapter(Intent) es lo que admite API 26.
        private fun RemoteViews.setCards(context: Context, viewId: Int, slot: String, appWidgetId: Int) {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val cards = RemoteViews.RemoteCollectionItems.Builder()
                    .setHasStableIds(true)
                    .setViewTypeCount(BulbCards.VIEW_TYPES)
                val items = BulbListData.items(context)
                for (i in 0 until BulbCards.count(items)) {
                    cards.addItem(BulbCards.id(items, i), BulbCards.view(context, items, i))
                }
                setRemoteAdapter(viewId, cards.build())
            } else {
                // Un adaptador por tarjetero: el dato de la URI distingue los dos.
                val intent = Intent(context, BulbListWidgetService::class.java)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, appWidgetId)
                    .putExtra("slot", slot)
                setRemoteAdapter(viewId, intent.also { it.data = Uri.parse(it.toUri(Intent.URI_INTENT_SCHEME)) })
            }
        }
    }
}

/** Entrega las tarjetas al launcher en Android 11 y anteriores. */
class BulbListWidgetService : RemoteViewsService() {
    override fun onGetViewFactory(intent: Intent): RemoteViewsFactory = BulbListFactory(applicationContext)
}

private class BulbListFactory(private val context: Context) : RemoteViewsService.RemoteViewsFactory {
    private var items: List<BulbListItem> = emptyList()

    override fun onCreate() {}

    override fun onDataSetChanged() {
        items = BulbListData.items(context)
    }

    override fun onDestroy() {}

    override fun getCount() = BulbCards.count(items)

    override fun getViewAt(position: Int): RemoteViews = BulbCards.view(context, items, position)

    override fun getLoadingView(): RemoteViews = BulbCards.loading(context)

    override fun getViewTypeCount() = BulbCards.VIEW_TYPES

    override fun getItemId(position: Int) = BulbCards.id(items, position)

    override fun hasStableIds() = true
}

/** Dibuja las tarjetas: una por foco o, si no hay focos, una sola de aviso. */
private object BulbCards {
    /** Tarjeta de foco, aviso de que no hay focos y "cargando". */
    const val VIEW_TYPES = 3

    fun count(items: List<BulbListItem>) = if (items.isEmpty()) 1 else items.size

    fun id(items: List<BulbListItem>, position: Int) = items.getOrNull(position)?.mac?.hashCode()?.toLong() ?: -1L

    fun loading(context: Context) = RemoteViews(context.packageName, R.layout.bulb_list_widget_loading)

    fun view(context: Context, items: List<BulbListItem>, position: Int): RemoteViews {
        if (items.isEmpty()) {
            if (!BulbListData.wasScanned(context)) return loading(context)
            // Aviso con un botón para buscar de nuevo.
            return RemoteViews(context.packageName, R.layout.bulb_list_widget_empty).apply {
                setOnClickFillInIntent(R.id.scan_button, fillIn("", BulbListWidgetProvider.KIND_REFRESH))
            }
        }
        val item = items.getOrNull(position) ?: return loading(context)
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
}
