package com.reyxsa.saliverymaker

import android.content.ContentValues
import android.graphics.Bitmap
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
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.*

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

class MainActivity : ComponentActivity() {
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
    var rotation by remember { mutableFloatStateOf(-8f) }
    var projectName by remember { mutableStateOf("Untitled Livery") }
    var showNameDialog by remember { mutableStateOf(false) }
    val colors = listOf(0xFFFFFFFF, 0xFF00C783, 0xFFFFC247, 0xFFFF5555, 0xFF49A7FF, 0xFF171B19, 0xFFB78CFF)

    val imagePicker = rememberLauncherForActivityResult(ActivityResultContracts.GetContent()) { uri: Uri? ->
        if (uri != null) {
            decals = decals + Decal(nextId, "IMAGE: ${uri.lastPathSegment?.take(12) ?: "Imported"}", "image", .5f, .5f, 1f, 0xFFFFFFFF)
            selected = nextId
            nextId++
            Toast.makeText(context, "Image reference added. PNG image compositing is planned for the next build.", Toast.LENGTH_LONG).show()
        }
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
                Text(projectName, color = Color.White, fontSize = 12.sp, modifier = Modifier.padding(end = 12.dp))
                OutlinedButton(onClick = { showNameDialog = true }, contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp)) { Text("RENAME", fontSize = 10.sp) }
                Spacer(Modifier.width(8.dp))
                Button(onClick = { exportPreview(context, projectName, carColor, decals, rotation) }, contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp)) {
                    Icon(Icons.Default.Save, null, Modifier.size(16.dp)); Spacer(Modifier.width(5.dp)); Text("EXPORT PNG", fontSize = 10.sp)
                }
            }
            Spacer(Modifier.height(10.dp))
            Row(Modifier.weight(1f).fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                // Left tool rail
                Column(Modifier.width(150.dp).fillMaxHeight().background(Panel, RoundedCornerShape(12.dp)).padding(10.dp)) {
                    Text("TOOLS", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.height(8.dp))
                    ToolButton("Add Text", Icons.Default.TextFields) {
                        decals = decals + Decal(nextId, "YOUR TEXT", "text", .5f, .5f, 1f, 0xFFFFFFFF)
                        selected = nextId; nextId++
                    }
                    ToolButton("Add Stripe", Icons.Default.Add) {
                        decals = decals + Decal(nextId, "RACING STRIPE", "stripe", .5f, .72f, 1f, 0xFF00C783)
                        selected = nextId; nextId++
                    }
                    ToolButton("Add Image", Icons.Default.Image) { imagePicker.launch("image/*") }
                    ToolButton("Delete", Icons.Default.Delete) {
                        decals = decals.filterNot { it.id == selected }
                        selected = decals.firstOrNull()?.id ?: -1
                    }
                    Spacer(Modifier.weight(1f))
                    Text("PROJECT", color = Muted, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text("Canvas: 1024 × 512", color = Color.White, fontSize = 10.sp)
                    Text("Export: PNG", color = Color.White, fontSize = 10.sp)
                }

                // Main preview
                Column(Modifier.weight(1f).fillMaxHeight().background(Panel, RoundedCornerShape(12.dp)).padding(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text("LIVE VEHICLE PREVIEW", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                        Text("DRAG TO ROTATE", color = Muted, fontSize = 9.sp)
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.weight(1f).fillMaxWidth().background(Color(0xFF0B100D), RoundedCornerShape(9.dp))) {
                        Canvas(Modifier.fillMaxSize().pointerInput(Unit) {
                            detectDragGestures { change, drag ->
                                change.consume()
                                rotation = (rotation + drag.x * .35f).coerceIn(-55f, 55f)
                            }
                        }) {
                            drawCarPreview(size.width, size.height, Color(carColor), decals, rotation, selected)
                        }
                        Text("CONCEPT PREVIEW • NOT A REAL DFF MODEL", color = Muted, fontSize = 8.sp, modifier = Modifier.align(Alignment.BottomStart).padding(8.dp))
                    }
                    Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) {
                        Text("VIEW ANGLE", color = Muted, fontSize = 9.sp)
                        Slider(value = rotation, onValueChange = { rotation = it }, valueRange = -55f..55f, modifier = Modifier.weight(1f).padding(horizontal = 8.dp))
                        Text("${rotation.toInt()}°", color = Color.White, fontSize = 10.sp)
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
                        }
                    }
                    Spacer(Modifier.weight(1f))
                    Text("SA LIVERY MAKER  •  v1.0.0", color = Muted, fontSize = 8.sp)
                }
            }
            Spacer(Modifier.height(6.dp))
            Text("TIP: Pilih layer di panel kanan. Geser area preview untuk mengubah sudut tampilan.", color = Muted, fontSize = 9.sp)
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
    }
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
    decals.forEach { d ->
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
