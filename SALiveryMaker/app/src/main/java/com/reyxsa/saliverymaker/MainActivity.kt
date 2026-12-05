package com.reyxsa.saliverymaker

import android.content.ContentValues
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as NativeCanvas
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.FileOpen
import androidx.compose.material.icons.filled.Image
import androidx.compose.material.icons.filled.Save
import androidx.compose.material.icons.filled.TextFields
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import android.util.Base64
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*
import androidx.compose.foundation.verticalScroll
import com.reyxsa.saliverymaker.formats.DffTxd
import kotlinx.coroutines.delay
import androidx.compose.ui.viewinterop.AndroidView
import androidx.activity.compose.BackHandler
import androidx.documentfile.provider.DocumentFile
import com.reyxsa.saliverymaker.formats.DffModel
import com.reyxsa.saliverymaker.formats.DffModelParser
import com.reyxsa.saliverymaker.viewer.ModelGLView

private val Bg = Color(0xFF101412)
private val Panel = Color(0xFF19211D)
private val Panel2 = Color(0xFF222D27)
private val Emerald = Color(0xFF00C783)
private val Muted = Color(0xFF91A39A)

data class Decal(
    val id: Int,
    val label: String,
    val kind: String,
    val x: Float,
    val y: Float,
    val scale: Float,
    val color: Long,
    val rotation: Float = 0f
)

internal var glViewRef: ModelGLView? = null

class MainActivity : ComponentActivity() {
    override fun onPause() { super.onPause(); glViewRef?.onPause() }
    override fun onResume() { super.onResume(); glViewRef?.onResume() }
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        requestedOrientation = android.content.pm.ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
        setContent { LiveryApp() }
    }
}

@Composable
private fun LiveryApp() {
    val context = LocalContext.current
    var decals by remember { mutableStateOf(listOf(
        Decal(1, "RACING", "text", .48f, .53f, 1f, 0xFFFFFFFF),
        Decal(2, "STRIPE", "stripe", .48f, .72f, 1f, 0xFF00C783)
    )) }
    var selected by remember { mutableIntStateOf(1) }
    var nextId by remember { mutableIntStateOf(3) }
    var carColor by remember { mutableLongStateOf(0xFFB8C5BE) }
    var selectedTab by remember { mutableStateOf("DESIGN") }
    var editorMode by remember { mutableStateOf("TEXTURE") }
    var importedImages by remember { mutableStateOf<Map<Int, Bitmap>>(emptyMap()) }
    var rotation by remember { mutableFloatStateOf(-8f) }
    var projectName by remember { mutableStateOf("Untitled Livery") }
    var showNameDialog by remember { mutableStateOf(false) }
    var showTextDialog by remember { mutableStateOf(false) }
    var editedText by remember { mutableStateOf("") }
    val undoStack = remember { mutableStateListOf<List<Decal>>() }
    val redoStack = remember { mutableStateListOf<List<Decal>>() }
    var lastDecals by remember { mutableStateOf(decals) }
    var txdList by remember { mutableStateOf<List<DffTxd.TxdTexture>>(emptyList()) }
    var showTxdDialog by remember { mutableStateOf(false) }
    var dffModel by remember { mutableStateOf<DffModel?>(null) }
    var folderTextures by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var folderEntries by remember { mutableStateOf<Map<String, Uri>>(emptyMap()) }
    var folderChecked by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showFolderDialog by remember { mutableStateOf(false) }
    var sourceTextures by remember { mutableStateOf<Map<String, Bitmap>>(emptyMap()) }
    var editTarget by remember { mutableStateOf<String?>(null) }
    var showEditDialog by remember { mutableStateOf(false) }
    val modelView = remember { ModelGLView(context).also { glViewRef = it } }
    BackHandler(enabled = editorMode == "3D") { editorMode = "TEXTURE" }
    LaunchedEffect(dffModel) { modelView.setModel(dffModel) }
    LaunchedEffect(folderTextures) { modelView.setTextures(folderTextures) }
    LaunchedEffect(decals, editTarget) {
        val target = editTarget ?: return@LaunchedEffect
        delay(250)
        folderTextures = folderTextures + (target to renderTexture(decals, importedImages))
    }
    val saveProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) try {
            val json = JSONObject().apply {
                put("format", "SALiveryMakerProject")
                put("version", 4)
                put("name", projectName)
                put("carColor", carColor.toString())
                put("decals", JSONArray().apply {
                    decals.forEach { d ->
                        put(JSONObject().apply {
                            put("id", d.id); put("label", d.label); put("kind", d.kind)
                            put("x", d.x.toDouble()); put("y", d.y.toDouble()); put("scale", d.scale.toDouble())
                            put("color", d.color.toString()); put("rotation", d.rotation.toDouble())
                            val bmp = importedImages[d.id]
                            if (bmp != null && !bmp.isRecycled) {
                                val bytes = java.io.ByteArrayOutputStream().also { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }.toByteArray()
                                put("image", Base64.encodeToString(bytes, Base64.NO_WRAP))
                            }
                        })
                    }
                })
            }
            context.contentResolver.openOutputStream(uri)?.use { it.write(json.toString(2).toByteArray()) }
            Toast.makeText(context, "Project saved", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(context, "Save failed: ${e.message}", Toast.LENGTH_LONG).show() }
    }
    val loadProjectLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) try {
            val raw = context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() } ?: error("Cannot read file")
            val json = JSONObject(raw)
            require(json.optString("format") == "SALiveryMakerProject") { "Invalid project file" }
            val loadedImages = mutableMapOf<Int, Bitmap>()
            val loaded = mutableListOf<Decal>()
            val array = json.getJSONArray("decals")
            for (i in 0 until array.length()) {
                val o = array.getJSONObject(i)
                val id = o.getInt("id")
                val imageData = o.optString("image", "")
                if (imageData.isNotEmpty()) {
                    val bytes = Base64.decode(imageData, Base64.DEFAULT)
                    BitmapFactory.decodeByteArray(bytes, 0, bytes.size)?.let { loadedImages[id] = it }
                }
                loaded.add(Decal(id, o.getString("label"), o.getString("kind"), o.getDouble("x").toFloat(), o.getDouble("y").toFloat(), o.getDouble("scale").toFloat(), o.getString("color").toLong(), o.optDouble("rotation", 0.0).toFloat()))
            }
            importedImages = loadedImages
            undoStack.clear(); redoStack.clear()
            lastDecals = loaded
            decals = loaded
            selected = loaded.firstOrNull()?.id ?: -1
            nextId = (loaded.maxOfOrNull { it.id } ?: 0) + 1
            projectName = json.optString("name", "Imported Project")
            carColor = json.optString("carColor", "-4673106").toLong()
            Toast.makeText(context, "Project loaded", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(context, "Load failed: ${e.message}", Toast.LENGTH_LONG).show() }
    }
    LaunchedEffect(decals) {
        // Wait until the edit settles (drag/slider finished) so one gesture = one undo step.
        delay(350)
        val previous = lastDecals
        if (previous != decals) {
            undoStack.add(previous)
            if (undoStack.size > 30) undoStack.removeAt(0)
            redoStack.clear()
            lastDecals = decals
        }
    }
    val colors = listOf(0xFFFFFFFF, 0xFF00C783, 0xFFFFC247, 0xFFFF5555, 0xFF49A7FF, 0xFF171B19, 0xFFB78CFF)

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            try {
                val bitmap = context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it) }
                if (bitmap != null) {
                    val id = nextId
                    decals = decals + Decal(id, "IMAGE ${id}", "image", .5f, .5f, 1f, 0xFFFFFFFF)
                    importedImages = importedImages + (id to bitmap)
                    selected = id
                    nextId++
                    editorMode = "TEXTURE"
                    Toast.makeText(context, "Image imported to texture canvas", Toast.LENGTH_SHORT).show()
                } else {
                    Toast.makeText(context, "Unable to read image", Toast.LENGTH_LONG).show()
                }
            } catch (e: Exception) {
                Toast.makeText(context, "Image import failed: ${e.message}", Toast.LENGTH_LONG).show()
            }
        }
    }

    val txdLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read file")
            val list = DffTxd.parseTxd(bytes)
            if (list.isEmpty()) error("Tidak ada texture di file")
            txdList = list
            showTxdDialog = true
        } catch (e: Exception) { Toast.makeText(context, "TXD gagal dibaca: ${e.message}", Toast.LENGTH_LONG).show() }
    }
    val dffLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
        if (uri != null) try {
            val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() } ?: error("Cannot read file")
            dffModel = DffModelParser.parse(bytes)
            folderTextures = emptyMap()
            editorMode = "3D"
            Toast.makeText(context, "DFF dimuat. Pilih folder texture.", Toast.LENGTH_SHORT).show()
        } catch (e: Exception) { Toast.makeText(context, "DFF gagal dibaca: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    val folderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri: Uri? ->
        if (treeUri != null) try {
            val exts = setOf("png", "jpg", "jpeg", "bmp", "webp")
            val entries = linkedMapOf<String, Uri>()
            DocumentFile.fromTreeUri(context, treeUri)?.listFiles()?.forEach { f ->
                val name = f.name ?: return@forEach
                val dot = name.lastIndexOf('.')
                if (dot > 0 && name.substring(dot + 1).lowercase() in exts) {
                    entries.putIfAbsent(name.substring(0, dot).lowercase(), f.uri)
                }
            }
            folderEntries = entries
            val names = dffModel?.textureNames ?: emptyList()
            folderChecked = names.map { it.lowercase() }.filter { it in entries }.toSet()
            showFolderDialog = true
        } catch (e: Exception) { Toast.makeText(context, "Folder gagal dibaca: ${e.message}", Toast.LENGTH_LONG).show() }
    }

    MaterialTheme(colorScheme = darkColorScheme(
        primary = Emerald, background = Bg, surface = Panel, onPrimary = Bg,
        onBackground = Color.White, onSurface = Color.White
    )) {
        Column(Modifier.fillMaxSize().background(Bg).padding(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
                Column(Modifier.weight(1f)) {
                    Text("SA LIVERY MAKER", color = Emerald, fontSize = 19.sp, fontWeight = FontWeight.Black, letterSpacing = 1.5.sp)
                    Text("VEHICLE TEXTURE DESIGNER  •  REY XSA", color = Muted, fontSize = 9.sp, letterSpacing = 1.sp)
                }
                Text(projectName, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(end = 8.dp))
                OutlinedButton(onClick = { saveProjectLauncher.launch("${projectName.replace(Regex("[^A-Za-z0-9_-]"), "_")}.salivery.json") }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) { Text("SAVE", fontSize = 9.sp) }
                Spacer(Modifier.width(4.dp))
                OutlinedButton(onClick = { loadProjectLauncher.launch(arrayOf("application/json", "text/json", "*/*")) }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) { Text("LOAD", fontSize = 9.sp) }
                Spacer(Modifier.width(4.dp))
                OutlinedButton(onClick = { if (undoStack.isNotEmpty()) { redoStack.add(decals); val prev = undoStack.removeAt(undoStack.lastIndex); lastDecals = prev; decals = prev } }, enabled = undoStack.isNotEmpty(), contentPadding = PaddingValues(horizontal = 7.dp, vertical = 6.dp)) { Text("UNDO", fontSize = 9.sp) }
                Spacer(Modifier.width(4.dp))
                OutlinedButton(onClick = { if (redoStack.isNotEmpty()) { undoStack.add(decals); val next = redoStack.removeAt(redoStack.lastIndex); lastDecals = next; decals = next } }, enabled = redoStack.isNotEmpty(), contentPadding = PaddingValues(horizontal = 7.dp, vertical = 6.dp)) { Text("REDO", fontSize = 9.sp) }
                Spacer(Modifier.width(4.dp))
                OutlinedButton(onClick = { showNameDialog = true }, contentPadding = PaddingValues(horizontal = 8.dp, vertical = 6.dp)) { Text("RENAME", fontSize = 9.sp) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = {
                    val target = editTarget
                    if (target != null) exportEditedTexture(context, target, decals, importedImages, sourceTextures[target])
                    else exportTexture(context, projectName, decals, importedImages)
                }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    Icon(Icons.Default.Save, null, Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text("EXPORT PNG", fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Left tool rail
                Column(Modifier.width(150.dp).fillMaxHeight().background(Panel, RoundedCornerShape(12.dp)).padding(10.dp).verticalScroll(rememberScrollState())) {
                    Text("TOOLS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ToolButton("Add Text", Icons.Default.TextFields) {
                        decals = decals + Decal(nextId, "YOUR TEXT", "text", .5f, .5f, 1f, 0xFFFFFFFF)
                        selected = nextId; nextId++
                    }
                    ToolButton("Edit Text", Icons.Default.TextFields) {
                        val currentText = decals.find { it.id == selected && it.kind == "text" }
                        if (currentText != null) {
                            editedText = currentText.label
                            showTextDialog = true
                        } else {
                            Toast.makeText(context, "Select a text layer first", Toast.LENGTH_SHORT).show()
                        }
                    }
                    ToolButton("Add Stripe", Icons.Default.Add) {
                        decals = decals + Decal(nextId, "RACING STRIPE", "stripe", .5f, .72f, 1f, 0xFF00C783)
                        selected = nextId; nextId++
                    }
                    ToolButton("Add Image", Icons.Default.Image) { imagePicker.launch("image/*") }
                    ToolButton("Import TXD", Icons.Default.FileOpen) { txdLauncher.launch(arrayOf("*/*")) }
                    ToolButton("Import DFF", Icons.Default.FileOpen) { dffLauncher.launch(arrayOf("*/*")) }
                    ToolButton("Texture Folder", Icons.Default.Image) { folderLauncher.launch(null) }
                    ToolButton("Edit Texture", Icons.Default.Image) {
                        if (sourceTextures.isEmpty()) {
                            Toast.makeText(context, "Pilih Texture Folder dulu", Toast.LENGTH_SHORT).show()
                        } else {
                            showEditDialog = true
                        }
                    }
                    ToolButton("Delete", Icons.Default.Delete) {
                        decals = decals.filterNot { it.id == selected }
                        selected = decals.firstOrNull()?.id ?: -1
                    }
                    Spacer(Modifier.weight(1f))
                    Text("PROJECT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Texture: 1024 × 512", color = Color.White, fontSize = 10.sp)
                    Text("Export: PNG", color = Color.White, fontSize = 10.sp)
                }

                // Texture editor and vehicle preview
                Column(Modifier.weight(1f).fillMaxHeight().background(Panel, RoundedCornerShape(12.dp)).padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("WORKSPACE", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        listOf("TEXTURE", "VEHICLE", "3D").forEach { mode ->
                            Box(
                                Modifier.padding(start = 5.dp)
                                    .background(if (editorMode == mode) Emerald.copy(alpha = .2f) else Panel2, RoundedCornerShape(6.dp))
                                    .clickable { editorMode = mode }
                                    .padding(horizontal = 12.dp, vertical = 7.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(mode, color = if (editorMode == mode) Emerald else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0B100D), RoundedCornerShape(9.dp)).padding(8.dp)) {
                        if (editorMode == "3D") {
                            AndroidView(factory = { modelView }, modifier = Modifier.fillMaxSize())
                            if (dffModel == null) Text("Import DFF lewat tombol IMPORT DFF", color = Muted, fontSize = 10.sp, modifier = Modifier.align(Alignment.Center))
                            OutlinedButton(
                                onClick = { editorMode = "TEXTURE" },
                                modifier = Modifier.align(Alignment.TopStart).padding(4.dp),
                                contentPadding = PaddingValues(horizontal = 10.dp, vertical = 4.dp)
                            ) { Text("← DESAIN", fontSize = 9.sp) }
                        } else Canvas(Modifier.fillMaxSize().pointerInput(editorMode, selected) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                if (editorMode == "VEHICLE") {
                                    rotation = (rotation + drag.x * .35f).coerceIn(-55f, 55f)
                                } else {
                                    val dx = drag.x / size.width.coerceAtLeast(1).toFloat()
                                    val dy = drag.y / size.height.coerceAtLeast(1).toFloat()
                                    decals = decals.map { d ->
                                        if (d.id == selected && d.kind != "base") d.copy(
                                            x = (d.x + dx).coerceIn(0f, 1f),
                                            y = (d.y + dy).coerceIn(0f, 1f)
                                        ) else d
                                    }
                                }
                            }
                        }) {
                            if (editorMode == "TEXTURE") {
                                drawTextureCanvas(decals, selected, importedImages)
                            } else {
                                drawCarPreview(size.width, size.height, Color(carColor), decals, rotation, selected)
                            }
                        }
                        Text(
                            if (editorMode == "TEXTURE") "TEXTURE CANVAS • 1024 × 512 • DRAG LAYERS TO MOVE"
                            else if (editorMode == "3D") "MODEL 3D • GESER UNTUK PUTAR • CUBIT UNTUK ZOOM"
                            else "CONCEPT PREVIEW • NOT A REAL DFF MODEL",
                            color = Muted, fontSize = 8.sp,
                            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                        )
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        if (editorMode == "TEXTURE") {
                            Text("SELECTED LAYER", color = Muted, fontSize = 9.sp)
                            Text(
                                decals.find { it.id == selected }?.label ?: "NONE",
                                color = Color.White, fontSize = 10.sp,
                                modifier = Modifier.padding(start = 8.dp)
                            )
                        } else if (editorMode == "VEHICLE") {
                            Text("VIEW ANGLE", color = Muted, fontSize = 9.sp)
                            Slider(value = rotation, onValueChange = { rotation = it }, valueRange = -55f..55f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                            Text("${rotation.toInt()}°", color = Color.White, fontSize = 10.sp)
                        }
                    }
                }

                // Properties panel
                Column(Modifier.width(205.dp).fillMaxHeight().background(Panel, RoundedCornerShape(12.dp)).padding(10.dp)) {
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf("DESIGN", "COLOR").forEach { tab ->
                            Box(Modifier.weight(1f).background(if (selectedTab == tab) Emerald.copy(alpha = .18f) else Panel2, RoundedCornerShape(6.dp))
                                .clickable { selectedTab = tab }.padding(vertical = 8.dp), contentAlignment = Alignment.Center) {
                                Text(tab, color = if (selectedTab == tab) Emerald else Muted, fontSize = 9.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    if (selectedTab == "COLOR") {
                        Text("BODY COLOR", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(8.dp))
                        ColorGrid(colors, carColor) { carColor = it }
                        Spacer(Modifier.height(12.dp))
                        Text("DECAL COLOR", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        ColorGrid(colors, decals.find { it.id == selected }?.color ?: 0xFFFFFFFF) { c ->
                            decals = decals.map { if (it.id == selected) it.copy(color = c) else it }
                        }
                    } else {
                        Text("LAYERS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                        Spacer(Modifier.height(6.dp))
                        decals.forEach { decal ->
                            Row(Modifier.fillMaxWidth().padding(vertical = 3.dp).background(if (selected == decal.id) Panel2 else Color.Transparent, RoundedCornerShape(6.dp))
                                .clickable { selected = decal.id }.padding(7.dp), verticalAlignment = Alignment.CenterVertically) {
                                Text(decal.label, color = if (selected == decal.id) Emerald else Color.White, fontSize = 10.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(decal.kind.uppercase(), color = Muted, fontSize = 8.sp)
                            }
                        }
                        Spacer(Modifier.height(8.dp))
                        val current = decals.find { it.id == selected }
                        if (current != null) {
                            Text("SELECTED: ${current.label}", color = Muted, fontSize = 9.sp)
                            Text("SIZE", color = Muted, fontSize = 9.sp)
                            Slider(value = current.scale, onValueChange = { v -> decals = decals.map { if (it.id == selected) it.copy(scale = v) else it } }, valueRange = .5f..1.8f)
                            Text("ROTATION", color = Muted, fontSize = 9.sp)
                            Slider(
                                value = current.rotation,
                                onValueChange = { v -> decals = decals.map { if (it.id == selected) it.copy(rotation = v) else it } },
                                valueRange = -180f..180f
                            )
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("SA LIVERY MAKER  •  v4.2.1", color = Muted, fontSize = 8.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("TIP: Pilih layer di panel kanan, lalu geser objek pada Texture Canvas. Export PNG menyimpan tekstur 1024 × 512.", color = Muted, fontSize = 9.sp)
        }

        if (showNameDialog) {
            AlertDialog(
                onDismissRequest = { showNameDialog = false },
                title = { Text("Rename project") },
                text = { OutlinedTextField(value = projectName, onValueChange = { projectName = it }, singleLine = true) },
                confirmButton = { TextButton(onClick = { showNameDialog = false }) { Text("OK") } },
                dismissButton = { TextButton(onClick = { showNameDialog = false }) { Text("CANCEL") } }
            )
        }
        if (showTxdDialog) {
            AlertDialog(
                onDismissRequest = { showTxdDialog = false },
                title = { Text("Pilih texture TXD") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("Texture dijadikan layer dasar (base). Texture yang belum didukung dinonaktifkan.", color = Muted, fontSize = 10.sp)
                        Spacer(Modifier.height(6.dp))
                        txdList.forEach { tex ->
                            OutlinedButton(
                                enabled = tex.supported,
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                onClick = {
                                    try {
                                        val pixels = DffTxd.toPixels(tex)
                                        val bmp = Bitmap.createBitmap(pixels, tex.width, tex.height, Bitmap.Config.ARGB_8888)
                                        val id = nextId
                                        importedImages = importedImages + (id to bmp)
                                        decals = listOf(Decal(id, tex.name, "base", .5f, .5f, 1f, 0xFFFFFFFF)) + decals
                                        selected = id
                                        nextId++
                                        editorMode = "TEXTURE"
                                        showTxdDialog = false
                                    } catch (e: Exception) {
                                        Toast.makeText(context, "Gagal decode: ${e.message}", Toast.LENGTH_LONG).show()
                                    }
                                }
                            ) {
                                Text("${tex.name}  ${tex.width}x${tex.height}  ${tex.format}", fontSize = 11.sp, maxLines = 1)
                            }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showTxdDialog = false }) { Text("TUTUP") } }
            )
        }
        if (showFolderDialog) {
            val names = dffModel?.textureNames ?: emptyList()
            AlertDialog(
                onDismissRequest = { showFolderDialog = false },
                title = { Text("Terapkan texture") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        if (names.isEmpty()) Text("Model ini tidak punya nama texture.", fontSize = 12.sp)
                        names.forEach { name ->
                            val key = name.lowercase()
                            val found = key in folderEntries
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 2.dp).clickable(enabled = found) {
                                    folderChecked = if (key in folderChecked) folderChecked - key else folderChecked + key
                                },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(checked = key in folderChecked, onCheckedChange = null, enabled = found)
                                Text(name, fontSize = 11.sp, modifier = Modifier.weight(1f), maxLines = 1)
                                Text(if (found) "ada" else "tidak ada", color = if (found) Emerald else Muted, fontSize = 9.sp)
                            }
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        val loaded = mutableMapOf<String, Bitmap>()
                        for (key in folderChecked) {
                            val uri = folderEntries[key] ?: continue
                            try {
                                loadBitmap(context, uri)?.let { loaded[key] = it }
                            } catch (e: Exception) { }
                        }
                        sourceTextures = loaded
                        folderTextures = loaded
                        editTarget = null
                        showFolderDialog = false
                        Toast.makeText(context, "${loaded.size} texture diterapkan", Toast.LENGTH_SHORT).show()
                    }) { Text("TERAPKAN") }
                },
                dismissButton = {
                    Row {
                        TextButton(onClick = { folderChecked = names.map { it.lowercase() }.filter { it in folderEntries }.toSet() }) { Text("PILIH SEMUA") }
                        TextButton(onClick = { showFolderDialog = false }) { Text("BATAL") }
                    }
                }
            )
        }
        if (showEditDialog) {
            AlertDialog(
                onDismissRequest = { showEditDialog = false },
                title = { Text("Pilih texture untuk diedit") },
                text = {
                    Column(Modifier.verticalScroll(rememberScrollState())) {
                        Text("Texture dibuka sebagai layer dasar. Perubahan langsung terlihat di tab 3D.", color = Muted, fontSize = 10.sp)
                        Spacer(Modifier.height(6.dp))
                        sourceTextures.keys.sorted().forEach { key ->
                            OutlinedButton(
                                modifier = Modifier.fillMaxWidth().padding(vertical = 2.dp),
                                onClick = {
                                    val src = sourceTextures[key]
                                    if (src != null) {
                                        val id = nextId
                                        importedImages = importedImages + (id to src)
                                        decals = listOf(Decal(id, key.uppercase(), "base", .5f, .5f, 1f, 0xFFFFFFFF)) + decals.filterNot { it.kind == "base" }
                                        selected = id
                                        nextId++
                                        editTarget = key
                                        editorMode = "TEXTURE"
                                        showEditDialog = false
                                    }
                                }
                            ) { Text(key, fontSize = 11.sp, maxLines = 1) }
                        }
                    }
                },
                confirmButton = { TextButton(onClick = { showEditDialog = false }) { Text("TUTUP") } }
            )
        }
        if (showTextDialog) {
            AlertDialog(
                onDismissRequest = { showTextDialog = false },
                title = { Text("Edit layer text") },
                text = { OutlinedTextField(value = editedText, onValueChange = { editedText = it }, singleLine = true) },
                confirmButton = {
                    TextButton(onClick = {
                        decals = decals.map { if (it.id == selected && it.kind == "text") it.copy(label = editedText) else it }
                        showTextDialog = false
                    }) { Text("SAVE") }
                },
                dismissButton = { TextButton(onClick = { showTextDialog = false }) { Text("CANCEL") } }
            )
        }
    }
}

private fun renderTexture(decals: List<Decal>, images: Map<Int, Bitmap>): Bitmap {
    val bitmap = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
    val canvas = NativeCanvas(bitmap)
    canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    decals.forEach { decal ->
        val x = decal.x * 1024f
        val y = decal.y * 512f
        canvas.save()
        canvas.rotate(decal.rotation, x, y)
        paint.color = android.graphics.Color.argb(
            ((decal.color ushr 24) and 0xFF).toInt(),
            ((decal.color ushr 16) and 0xFF).toInt(),
            ((decal.color ushr 8) and 0xFF).toInt(),
            (decal.color and 0xFF).toInt()
        )
        when (decal.kind) {
            "base" -> {
                val base = images[decal.id]
                if (base != null && !base.isRecycled) canvas.drawBitmap(base, null, RectF(0f, 0f, 1024f, 512f), paint)
            }
            "stripe" -> {
                paint.strokeWidth = 13f * decal.scale
                canvas.drawLine(0f, y, 1024f, y, paint)
            }
            "text" -> {
                paint.textSize = 62f * decal.scale
                paint.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
                paint.textAlign = Paint.Align.CENTER
                canvas.drawText(decal.label, x, y, paint)
            }
            "image" -> {
                val imported = images[decal.id]
                if (imported != null && !imported.isRecycled) {
                    val targetW = 230f * decal.scale
                    val targetH = targetW * imported.height.toFloat() / imported.width.coerceAtLeast(1)
                    val dst = RectF(x - targetW / 2f, y - targetH / 2f, x + targetW / 2f, y + targetH / 2f)
                    canvas.drawBitmap(imported, null, dst, paint)
                }
            }
        }
        canvas.restore()
    }
    return bitmap
}

private fun saveBitmapPng(context: android.content.Context, fileName: String, bitmap: Bitmap): Boolean {
    val values = ContentValues().apply {
        put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
        put(MediaStore.Images.Media.MIME_TYPE, "image/png")
        if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SALiveryMaker")
    }
    val resolver = context.contentResolver
    val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values) ?: return false
    resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    return true
}

private fun exportEditedTexture(
    context: android.content.Context,
    target: String,
    decals: List<Decal>,
    images: Map<Int, Bitmap>,
    source: Bitmap?
) {
    try {
        val rendered = renderTexture(decals, images)
        val out = if (source != null && (source.width != rendered.width || source.height != rendered.height)) {
            Bitmap.createScaledBitmap(rendered, source.width, source.height, true)
        } else rendered
        val ok = saveBitmapPng(context, "$target.png", out)
        Toast.makeText(
            context,
            if (ok) "Disimpan: $target.png (Pictures/SALiveryMaker)" else "Export gagal",
            Toast.LENGTH_LONG
        ).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Export error: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun loadBitmap(context: android.content.Context, uri: Uri): Bitmap? {
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    var sample = 1
    while (maxOf(bounds.outWidth, bounds.outHeight) / sample > 2048) sample *= 2
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    return context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, opts) }
}

@Composable
private fun ToolButton(label: String, icon: androidx.compose.ui.graphics.vector.ImageVector, action: () -> Unit) {
    OutlinedButton(onClick = action, modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp), contentPadding = PaddingValues(horizontal = 7.dp, vertical = 9.dp)) {
        Icon(icon, null, Modifier.size(15.dp)); Spacer(Modifier.width(5.dp)); Text(label, fontSize = 10.sp, maxLines = 1)
    }
}

@Composable
private fun ColorGrid(colors: List<Long>, selected: Long, onPick: (Long) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(7.dp)) {
        colors.chunked(4).forEach { row ->
            Row(horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                row.forEach { value ->
                    Box(Modifier.size(27.dp).background(Color(value), CircleShape)
                        .border(if (selected == value) 2.dp else 1.dp, if (selected == value) Emerald else Color(0xFF64736B), CircleShape)
                        .clickable { onPick(value) })
                }
            }
        }
    }
}

private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawCarPreview(w: Float, h: Float, body: Color, decals: List<Decal>, angle: Float, selected: Int) {
    val cx = w / 2f
    val cy = h * .58f
    val perspective = cos(Math.toRadians(angle.toDouble())).toFloat().coerceAtLeast(.55f)
    val carW = w * .67f * perspective
    val carH = h * .35f
    // ground shadow
    drawOval(Color(0x66000000), topLeft = Offset(cx-carW*.48f, cy+carH*.25f), size = androidx.compose.ui.geometry.Size(carW*.96f, carH*.22f))
    // body silhouette
    val bodyPath = androidx.compose.ui.graphics.Path().apply {
        moveTo(cx-carW*.50f, cy+carH*.12f)
        lineTo(cx-carW*.43f, cy-carH*.12f)
        lineTo(cx-carW*.28f, cy-carH*.18f)
        lineTo(cx-carW*.12f, cy-carH*.48f)
        lineTo(cx+carW*.22f, cy-carH*.48f)
        lineTo(cx+carW*.38f, cy-carH*.12f)
        lineTo(cx+carW*.49f, cy+carH*.02f)
        lineTo(cx+carW*.48f, cy+carH*.20f)
        lineTo(cx-carW*.48f, cy+carH*.20f)
        close()
    }
    drawPath(bodyPath, body, style = androidx.compose.ui.graphics.drawscope.Fill)
    drawPath(bodyPath, Color(0xFF0A0D0B), style = Stroke(width = 3f))
    // windows
    val glass = androidx.compose.ui.graphics.Path().apply {
        moveTo(cx-carW*.25f, cy-carH*.19f); lineTo(cx-carW*.10f, cy-carH*.43f)
        lineTo(cx+carW*.18f, cy-carH*.43f); lineTo(cx+carW*.31f, cy-carH*.16f); close()
    }
    drawPath(glass, Color(0xFF263D38))
    // door line and wheels
    drawLine(Color(0xFF26332D), Offset(cx-carW*.06f, cy-carH*.12f), Offset(cx-carW*.02f, cy+carH*.19f), 2f)
    listOf(cx-carW*.31f, cx+carW*.31f).forEach { x ->
        drawCircle(Color(0xFF090B0A), carH*.19f, Offset(x, cy+carH*.19f))
        drawCircle(Color(0xFF77847D), carH*.105f, Offset(x, cy+carH*.19f))
        drawCircle(Color(0xFF1C2721), carH*.045f, Offset(x, cy+carH*.19f))
    }
    // decal graphics mapped onto visible side
    decals.filter { it.kind != "base" }.forEach { d ->
        val x = cx + (d.x-.5f)*carW*.70f
        val y = cy + (d.y-.55f)*carH*.65f
        val c = Color(d.color)
        when (d.kind) {
            "stripe" -> drawLine(c, Offset(cx-carW*.42f, y), Offset(cx+carW*.42f, y), 5f*d.scale)
            "text" -> {
                // Draw simple vector-style label using line blocks for legibility in preview
                val width = carW*.22f*d.scale
                drawRect(c, Offset(x-width/2, y-3f*d.scale), androidx.compose.ui.geometry.Size(width, 6f*d.scale))
                drawRect(Color(0xAA101412), Offset(x-width*.35f, y-1f*d.scale), androidx.compose.ui.geometry.Size(width*.7f, 2f*d.scale))
            }
            else -> drawCircle(c, 8f*d.scale, Offset(x,y))
        }
        if (d.id == selected) drawCircle(Emerald, 12f, Offset(x,y), style = Stroke(2f))
    }
    // headlights
    drawCircle(Color(0xFFFFE6A1), carH*.035f, Offset(cx+carW*.46f, cy+carH*.03f))
}


private fun androidx.compose.ui.graphics.drawscope.DrawScope.drawTextureCanvas(
    decals: List<Decal>,
    selected: Int,
    images: Map<Int, Bitmap>
) {
    drawRect(Color(0xFF202923))
    val cell = size.width / 32f
    for (x in 0..32) {
        val px = x * cell
        drawLine(Color(0xFF2B3830), Offset(px, 0f), Offset(px, size.height), 1f)
    }
    val rowCell = size.height / 16f
    for (y in 0..16) {
        val py = y * rowCell
        drawLine(Color(0xFF2B3830), Offset(0f, py), Offset(size.width, py), 1f)
    }
    decals.forEach { decal ->
        val x = decal.x * size.width
        val y = decal.y * size.height
        val paintColor = Color(decal.color)
        rotate(decal.rotation, pivot = Offset(x, y)) {
            when (decal.kind) {
                "base" -> images[decal.id]?.let { bmp ->
                    if (!bmp.isRecycled) drawContext.canvas.nativeCanvas.drawBitmap(
                        bmp, null, RectF(0f, 0f, size.width, size.height),
                        Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
                    )
                }
                "stripe" -> drawLine(
                    paintColor,
                    Offset(0f, y),
                    Offset(size.width, y),
                    (size.height * .025f * decal.scale).coerceAtLeast(2f)
                )
                "text" -> {
                    val nativePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                        color = android.graphics.Color.argb(
                            (paintColor.alpha * 255).toInt(),
                            (paintColor.red * 255).toInt(),
                            (paintColor.green * 255).toInt(),
                            (paintColor.blue * 255).toInt()
                        )
                        textSize = (size.height * .12f * decal.scale).coerceAtLeast(12f)
                        typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
                        textAlign = Paint.Align.CENTER
                    }
                    drawContext.canvas.nativeCanvas.drawText(decal.label, x, y, nativePaint)
                }
                "image" -> {
                    val bitmap = images[decal.id]
                    if (bitmap != null && !bitmap.isRecycled) {
                        val targetW = size.width * .22f * decal.scale
                        val targetH = targetW * bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)
                        val dst = RectF(x - targetW / 2f, y - targetH / 2f, x + targetW / 2f, y + targetH / 2f)
                        drawContext.canvas.nativeCanvas.drawBitmap(bitmap, null, dst, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
                    } else {
                        drawCircle(paintColor, size.height * .035f, Offset(x, y))
                    }
                }
            }
            if (decal.id == selected) {
                drawCircle(Emerald, size.height * .025f, Offset(x, y), style = Stroke(width = 2f))
            }
        }
    }
}

private fun exportTexture(
    context: android.content.Context,
    name: String,
    decals: List<Decal>,
    images: Map<Int, Bitmap>
) {
    try {
        val bitmap = Bitmap.createBitmap(1024, 512, Bitmap.Config.ARGB_8888)
        val canvas = NativeCanvas(bitmap)
        canvas.drawColor(android.graphics.Color.TRANSPARENT, android.graphics.PorterDuff.Mode.CLEAR)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
        decals.forEach { decal ->
            val x = decal.x * 1024f
            val y = decal.y * 512f
            canvas.save()
            canvas.rotate(decal.rotation, x, y)
            paint.color = android.graphics.Color.argb(
                ((decal.color ushr 24) and 0xFF).toInt(),
                ((decal.color ushr 16) and 0xFF).toInt(),
                ((decal.color ushr 8) and 0xFF).toInt(),
                (decal.color and 0xFF).toInt()
            )
            when (decal.kind) {
                "base" -> images[decal.id]?.let { base ->
                    if (!base.isRecycled) canvas.drawBitmap(base, null, RectF(0f, 0f, 1024f, 512f), paint)
                }
                "stripe" -> {
                    paint.strokeWidth = 13f * decal.scale
                    canvas.drawLine(0f, y, 1024f, y, paint)
                }
                "text" -> {
                    paint.textSize = 62f * decal.scale
                    paint.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
                    paint.textAlign = Paint.Align.CENTER
                    canvas.drawText(decal.label, x, y, paint)
                }
                "image" -> {
                    val imported = images[decal.id]
                    if (imported != null && !imported.isRecycled) {
                        val targetW = 230f * decal.scale
                        val targetH = targetW * imported.height.toFloat() / imported.width.coerceAtLeast(1)
                        val dst = RectF(x - targetW / 2f, y - targetH / 2f, x + targetW / 2f, y + targetH / 2f)
                        canvas.drawBitmap(imported, null, dst, paint)
                    }
                }
            }
            canvas.restore()
        }
        val resolver = context.contentResolver
        val fileName = "${name.replace(Regex("[^A-Za-z0-9_-]"), "_")}_texture_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png"
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, fileName)
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SALiveryMaker")
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        Toast.makeText(context, if (uri != null) "Texture PNG saved: Pictures/SALiveryMaker" else "Export failed", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Texture export error: ${e.message}", Toast.LENGTH_LONG).show()
    }
}

private fun exportPreview(context: android.content.Context, name: String, carColor: Long, decals: List<Decal>, angle: Float) {
    try {
        val bitmap = Bitmap.createBitmap(2048, 1024, Bitmap.Config.ARGB_8888)
        val canvas = NativeCanvas(bitmap)
        canvas.drawColor(android.graphics.Color.rgb(18, 25, 21))
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val cx = 1024f
        val cy = 530f
        val bw = 1500f
        val bh = 350f
        paint.color = android.graphics.Color.LTGRAY
        val path = Path().apply {
            moveTo(cx-bw*.5f, cy+bh*.12f); lineTo(cx-bw*.43f, cy-bh*.12f)
            lineTo(cx-bw*.28f, cy-bh*.18f); lineTo(cx-bw*.12f, cy-bh*.48f)
            lineTo(cx+bw*.22f, cy-bh*.48f); lineTo(cx+bw*.38f, cy-bh*.12f)
            lineTo(cx+bw*.49f, cy+bh*.02f); lineTo(cx+bw*.48f, cy+bh*.20f)
            lineTo(cx-bw*.48f, cy+bh*.20f); close()
        }
        paint.color = android.graphics.Color.parseColor(String.format("#%06X", 0xFFFFFF and carColor.toInt()))
        canvas.drawPath(path, paint)
        paint.color = android.graphics.Color.rgb(35, 57, 51)
        canvas.drawRoundRect(RectF(cx-bw*.23f, cy-bh*.45f, cx+bw*.29f, cy-bh*.13f), 45f, 45f, paint)
        decals.forEach { d ->
            paint.color = android.graphics.Color.parseColor(String.format("#%06X", 0xFFFFFF and d.color.toInt()))
            when (d.kind) {
                "stripe" -> canvas.drawRect(cx-bw*.42f, cy+(d.y-.55f)*bh*1.4f, cx+bw*.42f, cy+(d.y-.55f)*bh*1.4f+18f*d.scale, paint)
                "text" -> {
                    paint.textSize = 72f*d.scale
                    paint.typeface = android.graphics.Typeface.create("sans-serif-black", android.graphics.Typeface.BOLD)
                    canvas.drawText(d.label, cx+(d.x-.5f)*bw*.7f, cy+(d.y-.5f)*bh, paint)
                }
                else -> canvas.drawCircle(cx+(d.x-.5f)*bw*.7f, cy+(d.y-.5f)*bh, 35f*d.scale, paint)
            }
        }
        paint.color = android.graphics.Color.BLACK
        canvas.drawCircle(cx-bw*.31f, cy+bh*.2f, 105f, paint)
        canvas.drawCircle(cx+bw*.31f, cy+bh*.2f, 105f, paint)
        val resolver = context.contentResolver
        val values = ContentValues().apply {
            put(MediaStore.Images.Media.DISPLAY_NAME, "${name.replace(Regex("[^A-Za-z0-9_-]"), "_")}_${SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())}.png")
            put(MediaStore.Images.Media.MIME_TYPE, "image/png")
            if (Build.VERSION.SDK_INT >= 29) put(MediaStore.Images.Media.RELATIVE_PATH, "Pictures/SALiveryMaker")
        }
        val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
        if (uri != null) resolver.openOutputStream(uri)?.use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
        bitmap.recycle()
        Toast.makeText(context, if (uri != null) "PNG exported to Pictures/SALiveryMaker" else "Export failed", Toast.LENGTH_LONG).show()
    } catch (e: Exception) {
        Toast.makeText(context, "Export error: ${e.message}", Toast.LENGTH_LONG).show()
    }
}
