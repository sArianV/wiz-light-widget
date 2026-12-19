package com.sarianv.wizlight.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.viewmodel.compose.viewModel
import com.sarianv.wizlight.BuildConfig
import com.sarianv.wizlight.MainViewModel
import com.sarianv.wizlight.UpdateUiState
import com.sarianv.wizlight.data.Scene
import com.sarianv.wizlight.model.Bulb
import sh.calvin.reorderable.ReorderableItem
import sh.calvin.reorderable.rememberReorderableLazyListState

@Composable
fun MainScreen(vm: MainViewModel = viewModel()) {
    val bulbs by vm.bulbs.collectAsState()
    val scenes by vm.scenes.collectAsState()
    val status by vm.status.collectAsState()
    val scanning by vm.scanning.collectAsState()
    val update by vm.update.collectAsState()

    // Escanea mientras la pantalla está visible (cada 20 s) y para al salir.
    LifecycleStartEffect(Unit) {
        vm.onScreenStart()
        onStopOrDispose { vm.onScreenStop() }
    }

    var showScenes by remember { mutableStateOf(false) }
    var pickerMac by remember { mutableStateOf<String?>(null) }
    var showMenu by remember { mutableStateOf(false) }

    Column(
        Modifier
            .fillMaxSize()
            .background(WizColors.Background)
            .safeDrawingPadding(),
    ) {
        Row(
            Modifier.fillMaxWidth().padding(start = 20.dp, end = 8.dp, top = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                "Luces WiZ",
                fontSize = 18.sp,
                fontWeight = FontWeight.SemiBold,
                color = WizColors.TextPrimary,
                modifier = Modifier.weight(1f),
            )
            Box {
                TextButton(onClick = { showMenu = true }) { Text("⋮", fontSize = 22.sp, color = WizColors.TextMuted) }
                DropdownMenu(expanded = showMenu, onDismissRequest = { showMenu = false }) {
                    DropdownMenuItem(
                        text = { Text("Buscar actualizaciones") },
                        onClick = {
                            showMenu = false
                            vm.checkForUpdates()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("Versión ${BuildConfig.VERSION_NAME}", color = WizColors.TextMuted) },
                        onClick = { showMenu = false },
                        enabled = false,
                    )
                }
            }
        }

        // Selector de escenas (mismo lugar que en la app de escritorio).
        Row(
            Modifier
                .padding(horizontal = 16.dp, vertical = 6.dp)
                .fillMaxWidth()
                .height(46.dp)
                .clip(RoundedCornerShape(12.dp))
                .background(WizColors.Card)
                .clickable { showScenes = true }
                .padding(horizontal = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("Escenas", fontSize = 14.sp, color = WizColors.TextPrimary, modifier = Modifier.weight(1f))
            Text("▾", fontSize = 13.sp, color = WizColors.TextMuted)
        }

        Row(
            Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            TextButton(onClick = vm::scanNow, enabled = !scanning) {
                Text("Escanear dispositivos", color = if (scanning) WizColors.TextMuted else WizColors.Accent, fontSize = 13.sp)
            }
        }

        val listState = rememberLazyListState()
        val reorderState = rememberReorderableLazyListState(listState) { from, to ->
            vm.moveBulb(from.key as String, to.key as String)
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(horizontal = 16.dp, vertical = 6.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            items(bulbs, key = { it.mac }) { bulb ->
                ReorderableItem(reorderState, key = bulb.mac) { isDragging ->
                    BulbCard(
                        bulb = bulb,
                        handleModifier = Modifier.draggableHandle(onDragStopped = { vm.persistOrder() }),
                        onPower = { vm.setPower(bulb.mac, it) },
                        onBrightness = { vm.setBrightness(bulb.mac, it) },
                        onSwatch = { vm.applySwatch(bulb.mac, it) },
                        onOpenPicker = { pickerMac = bulb.mac },
                        onRename = { vm.rename(bulb.mac, it) },
                        onFavorite = { vm.setFavorite(bulb.mac, it) },
                        modifier = Modifier.shadow(if (isDragging) 10.dp else 0.dp, RoundedCornerShape(12.dp)),
                    )
                }
            }
        }

        Text(
            status,
            fontSize = 12.sp,
            color = WizColors.TextPrimary.copy(alpha = 0.55f),
            modifier = Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 10.dp),
        )
    }

    if (showScenes) {
        ScenesSheet(
            scenes = scenes,
            bulbs = bulbs,
            onDismiss = { showScenes = false },
            onApply = { vm.applyScene(it); showScenes = false },
            onSave = vm::saveScene,
            onRename = vm::renameScene,
            onDelete = vm::deleteScene,
        )
    }

    pickerMac?.let { mac ->
        val bulb = bulbs.firstOrNull { it.mac == mac }
        if (bulb == null) {
            pickerMac = null
        } else {
            ColorPickerDialog(
                currentColor = bulb.color,
                onPick = { hue, saturation -> vm.pickColor(mac, hue, saturation) },
                onHex = { vm.setHexColor(mac, it) },
                onDismiss = { pickerMac = null },
            )
        }
    }

    UpdateDialogs(update, vm)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ScenesSheet(
    scenes: List<Scene>,
    bulbs: List<Bulb>,
    onDismiss: () -> Unit,
    onApply: (String) -> Unit,
    onSave: (String, Set<String>) -> Unit,
    onRename: (String, String) -> Unit,
    onDelete: (String) -> Unit,
) {
    // Nombre en edición: null = ninguno; renamingFrom != null = renombrando esa escena.
    var editingName by remember { mutableStateOf<String?>(null) }
    var renamingFrom by remember { mutableStateOf<String?>(null) }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = WizColors.Popup,
    ) {
        Column(Modifier.padding(horizontal = 20.dp).padding(bottom = 24.dp)) {
            Text("Escenas", fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = WizColors.TextPrimary)

            if (scenes.isEmpty()) {
                Text(
                    "No hay escenas guardadas todavía.",
                    fontSize = 13.sp,
                    color = WizColors.TextPrimary.copy(alpha = 0.5f),
                    modifier = Modifier.padding(vertical = 14.dp),
                )
            }

            for (scene in scenes) {
                Row(
                    Modifier.fillMaxWidth().padding(vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        scene.name,
                        color = WizColors.Accent,
                        fontSize = 15.sp,
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(8.dp))
                            .clickable { onApply(scene.name) }
                            .padding(vertical = 12.dp, horizontal = 4.dp),
                    )
                    Text(
                        "✎",
                        color = WizColors.TextMuted,
                        fontSize = 16.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { renamingFrom = scene.name; editingName = scene.name }
                            .padding(12.dp),
                    )
                    Text(
                        "✕",
                        color = WizColors.TextMuted,
                        fontSize = 14.sp,
                        modifier = Modifier
                            .clip(CircleShape)
                            .clickable { onDelete(scene.name) }
                            .padding(12.dp),
                    )
                }
            }

            TextButton(
                onClick = { renamingFrom = null; editingName = "Escena ${scenes.size + 1}" },
                modifier = Modifier.padding(top = 6.dp),
            ) { Text("+ Guardar escena actual", color = WizColors.Accent) }
        }
    }

    editingName?.let { initial ->
        var text by remember(initial) { mutableStateOf(initial) }
        val isNew = renamingFrom == null
        // Al guardar se eligen los focos que entran en la escena; por defecto, los conectados.
        var selected by remember(initial) {
            mutableStateOf(bulbs.filter { it.isOnline }.map { it.mac }.toSet())
        }
        AlertDialog(
            onDismissRequest = { editingName = null },
            containerColor = WizColors.Popup,
            title = { Text(if (isNew) "Guardar escena" else "Renombrar escena") },
            text = {
                Column {
                    OutlinedTextField(
                        value = text,
                        onValueChange = { text = it },
                        singleLine = true,
                        label = { Text("Nombre") },
                    )
                    if (isNew) {
                        Text(
                            "Focos incluidos",
                            fontSize = 13.sp,
                            color = WizColors.TextMuted,
                            modifier = Modifier.padding(top = 16.dp, bottom = 4.dp),
                        )
                        Column(Modifier.heightIn(max = 280.dp).verticalScroll(rememberScrollState())) {
                            for (bulb in bulbs) {
                                val checked = bulb.mac in selected
                                Row(
                                    Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(8.dp))
                                        .clickable { selected = if (checked) selected - bulb.mac else selected + bulb.mac },
                                    verticalAlignment = Alignment.CenterVertically,
                                ) {
                                    Checkbox(
                                        checked = checked,
                                        onCheckedChange = { selected = if (it) selected + bulb.mac else selected - bulb.mac },
                                        colors = CheckboxDefaults.colors(checkedColor = WizColors.Accent, checkmarkColor = Color.Black),
                                    )
                                    Box(
                                        Modifier
                                            .size(12.dp)
                                            .clip(CircleShape)
                                            .background(if (bulb.isOn) Color(bulb.color) else WizColors.TextMuted.copy(alpha = 0.4f)),
                                    )
                                    Text(
                                        bulb.name + if (bulb.isOnline) "" else " (desconectado)",
                                        fontSize = 14.sp,
                                        color = WizColors.TextPrimary,
                                        modifier = Modifier.padding(start = 10.dp),
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = text.isNotBlank() && (!isNew || selected.isNotEmpty()),
                    onClick = {
                        val renaming = renamingFrom
                        if (renaming != null) onRename(renaming, text) else onSave(text, selected)
                        editingName = null
                        renamingFrom = null
                        // Al guardar una escena nueva se cierra la hoja; al renombrar se queda abierta.
                        if (renaming == null) onDismiss()
                    },
                ) { Text("Guardar", color = WizColors.Accent) }
            },
            dismissButton = {
                TextButton(onClick = { editingName = null; renamingFrom = null }) { Text("Cancelar", color = WizColors.TextMuted) }
            },
        )
    }
}

@Composable
private fun UpdateDialogs(state: UpdateUiState, vm: MainViewModel) {
    when (state) {
        UpdateUiState.Idle -> Unit
        UpdateUiState.Checking -> AlertDialog(
            onDismissRequest = {},
            containerColor = WizColors.Popup,
            title = { Text("Buscando actualizaciones…") },
            text = { LinearProgressIndicator(color = WizColors.Accent, modifier = Modifier.fillMaxWidth()) },
            confirmButton = {},
        )
        UpdateUiState.UpToDate -> InfoDialog("Estás al día", "Ya tenés la última versión (${BuildConfig.VERSION_NAME}).", vm::dismissUpdate)
        is UpdateUiState.Failed -> InfoDialog("No se pudo actualizar", state.message, vm::dismissUpdate)
        is UpdateUiState.NeedsInstallPermission -> InfoDialog(
            "Falta un permiso",
            "Habilitá \"Permitir de esta fuente\" para Luces WiZ en la pantalla que se abrió, volvé y probá de nuevo.",
            vm::dismissUpdate,
        )
        is UpdateUiState.Available -> AlertDialog(
            onDismissRequest = vm::dismissUpdate,
            containerColor = WizColors.Popup,
            title = { Text("Versión ${state.info.version} disponible") },
            text = { Text("Tenés la ${BuildConfig.VERSION_NAME}. ¿Descargar e instalar la nueva?") },
            confirmButton = { TextButton(onClick = { vm.downloadAndInstall(state.info) }) { Text("Descargar", color = WizColors.Accent) } },
            dismissButton = { TextButton(onClick = vm::dismissUpdate) { Text("Ahora no", color = WizColors.TextMuted) } },
        )
        is UpdateUiState.Installing -> AlertDialog(
            onDismissRequest = {},
            containerColor = WizColors.Popup,
            title = { Text("Instalando ${state.info.version}…") },
            text = {
                Column {
                    Text("Tocá \"Actualizar\" en el aviso de Android. La app se cierra unos segundos y se vuelve a abrir actualizada.")
                    LinearProgressIndicator(color = WizColors.Accent, modifier = Modifier.fillMaxWidth().padding(top = 16.dp))
                }
            },
            confirmButton = {},
            dismissButton = { TextButton(onClick = vm::dismissUpdate) { Text("Cerrar", color = WizColors.TextMuted) } },
        )
        is UpdateUiState.Downloading -> AlertDialog(
            onDismissRequest = {},
            containerColor = WizColors.Popup,
            title = { Text("Descargando ${state.info.version}…") },
            text = {
                LinearProgressIndicator(
                    progress = { state.progress },
                    color = WizColors.Accent,
                    modifier = Modifier.fillMaxWidth(),
                )
            },
            confirmButton = {},
        )
    }
}

@Composable
private fun InfoDialog(title: String, message: String, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = WizColors.Popup,
        title = { Text(title) },
        text = { Text(message, color = MaterialTheme.colorScheme.onSurface) },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Aceptar", color = WizColors.Accent) } },
    )
}
