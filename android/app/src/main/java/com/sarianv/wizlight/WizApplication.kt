package com.sarianv.wizlight

import android.app.Application
import android.content.Context
import com.sarianv.wizlight.data.BulbStore
import com.sarianv.wizlight.data.SceneStore
import com.sarianv.wizlight.data.UpdateChecker
import com.sarianv.wizlight.wiz.WifiNetworks
import com.sarianv.wizlight.wiz.WizControl
import com.sarianv.wizlight.wiz.WizDiscovery
import java.io.File

/** Contenedor de servicios compartido por la pantalla, el widget y el tile. */
class WizApplication : Application() {
    val networks by lazy { WifiNetworks(this) }
    val control by lazy { WizControl(networks) }
    val discovery by lazy { WizDiscovery(this, networks) }
    val bulbStore by lazy { BulbStore(File(filesDir, "bulbs.json")) }
    val sceneStore by lazy { SceneStore(File(filesDir, "scenes.json")) }
    val updates by lazy { UpdateChecker(this) }
}

val Context.wizApp: WizApplication get() = applicationContext as WizApplication
