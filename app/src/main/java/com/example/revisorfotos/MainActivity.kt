package com.example.revisorfotos

import android.app.RecoverableSecurityException
import android.content.IntentSender
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.MediaStore
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import coil.compose.AsyncImage
import kotlin.math.roundToInt

private const val BATCH_SIZE = 100

data class Foto(val id: Long, val uri: Uri)

sealed class Pantalla {
    object Permiso : Pantalla()
    object Cargando : Pantalla()
    data class Revisando(val grupoIndex: Int, val posicion: Int) : Pantalla()
    data class ResumenGrupo(val grupoIndex: Int) : Pantalla()
    object ResumenFinal : Pantalla()
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme {
                Surface(modifier = Modifier.fillMaxSize()) {
                    RevisorApp()
                }
            }
        }
    }
}

private fun permisoLecturaNecesario(): String =
    if (Build.VERSION.SDK_INT >= 33) android.Manifest.permission.READ_MEDIA_IMAGES
    else android.Manifest.permission.READ_EXTERNAL_STORAGE

@Composable
fun RevisorApp() {
    val context = LocalContext.current
    var pantalla by remember { mutableStateOf<Pantalla>(Pantalla.Permiso) }
    var fotos by remember { mutableStateOf<List<Foto>>(emptyList()) }
    var grupos by remember { mutableStateOf<List<List<Foto>>>(emptyList()) }
    // decisiones: uri -> true (borrar) / false (conservar)
    val decisiones = remember { mutableStateMapOf<Uri, Boolean>() }

    fun cargarFotos() {
        val lista = mutableListOf<Foto>()
        val proyeccion = arrayOf(MediaStore.Images.Media._ID)
        val orden = "${MediaStore.Images.Media.DATE_ADDED} DESC"
        context.contentResolver.query(
            MediaStore.Images.Media.EXTERNAL_CONTENT_URI,
            proyeccion, null, null, orden
        )?.use { cursor ->
            val idCol = cursor.getColumnIndexOrThrow(MediaStore.Images.Media._ID)
            while (cursor.moveToNext()) {
                val id = cursor.getLong(idCol)
                val uri = Uri.withAppendedPath(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, id.toString())
                lista.add(Foto(id, uri))
            }
        }
        fotos = lista
        grupos = lista.chunked(BATCH_SIZE)
        pantalla = if (grupos.isNotEmpty()) Pantalla.Revisando(0, 0) else Pantalla.ResumenFinal
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { concedido ->
        if (concedido) cargarFotos()
    }

    // Lanzador para la petición real de borrado (un único diálogo del sistema para todas)
    val deleteLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartIntentSenderForResult()
    ) { /* el usuario confirmó o canceló desde el diálogo del sistema */ }

    fun tienePermiso(): Boolean =
        ContextCompat.checkSelfPermission(context, permisoLecturaNecesario()) == PackageManager.PERMISSION_GRANTED

    LaunchedEffect(Unit) {
        if (tienePermiso()) cargarFotos()
    }

    when (val p = pantalla) {
        is Pantalla.Permiso -> PantallaPermiso {
            if (tienePermiso()) cargarFotos() else permissionLauncher.launch(permisoLecturaNecesario())
        }
        is Pantalla.Cargando -> PantallaCargando()
        is Pantalla.Revisando -> {
            val grupo = grupos[p.grupoIndex]
            if (p.posicion >= grupo.size) {
                pantalla = Pantalla.ResumenGrupo(p.grupoIndex)
            } else {
                val foto = grupo[p.posicion]
                PantallaSwipe(
                    foto = foto,
                    numGrupo = p.grupoIndex + 1,
                    totalGrupos = grupos.size,
                    posicion = p.posicion + 1,
                    totalEnGrupo = grupo.size,
                    onDecision = { borrar ->
                        decisiones[foto.uri] = borrar
                        pantalla = Pantalla.Revisando(p.grupoIndex, p.posicion + 1)
                    }
                )
            }
        }
        is Pantalla.ResumenGrupo -> {
            val grupo = grupos[p.grupoIndex]
            val marcadasBorrar = grupo.filter { decisiones[it.uri] == true }
            PantallaResumenGrupo(
                numGrupo = p.grupoIndex + 1,
                totalGrupos = grupos.size,
                conservar = grupo.size - marcadasBorrar.size,
                borrar = marcadasBorrar.size,
                fotosBorrar = marcadasBorrar,
                esUltimo = p.grupoIndex + 1 >= grupos.size,
                onSiguiente = {
                    val siguiente = p.grupoIndex + 1
                    pantalla = if (siguiente < grupos.size) Pantalla.Revisando(siguiente, 0)
                               else Pantalla.ResumenFinal
                }
            )
        }
        is Pantalla.ResumenFinal -> {
            val todasBorrar = decisiones.filterValues { it }.keys.toList()
            val totalConservar = decisiones.count { !it.value }
            PantallaFinal(
                totalConservar = totalConservar,
                totalBorrar = todasBorrar.size,
                onBorrarTodas = {
                    if (todasBorrar.isEmpty()) return@PantallaFinal
                    try {
                        if (Build.VERSION.SDK_INT >= 30) {
                            val pendingIntent = MediaStore.createDeleteRequest(
                                context.contentResolver, todasBorrar
                            )
                            deleteLauncher.launch(
                                IntentSenderRequest.Builder(pendingIntent.intentSender).build()
                            )
                        } else {
                            // Android 10 y anteriores: borrado directo fila a fila
                            todasBorrar.forEach { uri ->
                                try {
                                    context.contentResolver.delete(uri, null, null)
                                } catch (e: RecoverableSecurityException) {
                                    deleteLauncher.launch(
                                        IntentSenderRequest.Builder(e.userAction.actionIntent.intentSender).build()
                                    )
                                }
                            }
                        }
                    } catch (e: Exception) {
                        // Si algo falla, no interrumpe la app; el usuario puede reintentar.
                    }
                }
            )
        }
    }
}

@Composable
fun PantallaPermiso(onPedirPermiso: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("📸", fontSize = 48.sp)
        Spacer(Modifier.height(16.dp))
        Text("Revisor de fotos", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(8.dp))
        Text(
            "Necesitamos permiso para leer tus fotos. Solo se te pedirá una vez, y al final también se te preguntará antes de borrar nada.",
            fontSize = 14.sp, color = Color.Gray
        )
        Spacer(Modifier.height(24.dp))
        Button(onClick = onPedirPermiso) { Text("Dar permiso y empezar") }
    }
}

@Composable
fun PantallaCargando() {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
}

@Composable
fun PantallaSwipe(
    foto: Foto,
    numGrupo: Int,
    totalGrupos: Int,
    posicion: Int,
    totalEnGrupo: Int,
    onDecision: (borrar: Boolean) -> Unit
) {
    var offsetX by remember(foto.id) { mutableStateOf(0f) }
    var offsetY by remember(foto.id) { mutableStateOf(0f) }

    Column(Modifier.fillMaxSize()) {
        Column(Modifier.padding(16.dp)) {
            LinearProgressIndicator(
                progress = (posicion - 1f) / totalEnGrupo,
                modifier = Modifier.fillMaxWidth()
            )
            Spacer(Modifier.height(6.dp))
            Text(
                "Foto $posicion/$totalEnGrupo · Grupo $numGrupo/$totalGrupos",
                fontSize = 12.sp, color = Color.Gray
            )
        }
        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .padding(16.dp),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .offset { androidx.compose.ui.unit.IntOffset(offsetX.roundToInt(), (offsetY * 0.15f).roundToInt()) }
                    .rotate(offsetX / 18f)
                    .pointerInput(foto.id) {
                        detectDragGestures(
                            onDrag = { change, dragAmount ->
                                change.consume()
                                offsetX += dragAmount.x
                                offsetY += dragAmount.y
                            },
                            onDragEnd = {
                                when {
                                    offsetX > 280 -> onDecision(false) // conservar
                                    offsetX < -280 -> onDecision(true) // borrar
                                    else -> { offsetX = 0f; offsetY = 0f }
                                }
                            }
                        )
                    }
            ) {
                AsyncImage(
                    model = foto.uri,
                    contentDescription = null,
                    modifier = Modifier.fillMaxSize(),
                    contentScale = ContentScale.Fit
                )
                if (offsetX > 40) {
                    Text(
                        "CONSERVAR", color = Color(0xFF2FB86A), fontWeight = FontWeight.Bold, fontSize = 22.sp,
                        modifier = Modifier.align(Alignment.TopEnd).padding(16.dp)
                    )
                } else if (offsetX < -40) {
                    Text(
                        "BORRAR", color = Color(0xFFE5484D), fontWeight = FontWeight.Bold, fontSize = 22.sp,
                        modifier = Modifier.align(Alignment.TopStart).padding(16.dp)
                    )
                }
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(24.dp),
            horizontalArrangement = Arrangement.SpaceEvenly
        ) {
            FilledIconButton(onClick = { onDecision(true) }) { Text("✕") }
            FilledIconButton(onClick = { onDecision(false) }) { Text("♥") }
        }
    }
}

@Composable
fun PantallaResumenGrupo(
    numGrupo: Int, totalGrupos: Int, conservar: Int, borrar: Int,
    fotosBorrar: List<Foto>, esUltimo: Boolean, onSiguiente: () -> Unit
) {
    Column(Modifier.fillMaxSize().padding(24.dp), horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Grupo $numGrupo/$totalGrupos terminado", fontSize = 20.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(12.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$conservar", fontSize = 22.sp, color = Color(0xFF2FB86A), fontWeight = FontWeight.Bold)
                Text("conservar", fontSize = 12.sp)
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$borrar", fontSize = 22.sp, color = Color(0xFFE5484D), fontWeight = FontWeight.Bold)
                Text("borrar", fontSize = 12.sp)
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Nada se borra todavía: solo se te pedirá confirmación una vez, al final de revisar todas las fotos.",
            fontSize = 13.sp, color = Color.Gray
        )
        Spacer(Modifier.height(12.dp))
        LazyVerticalGrid(
            columns = GridCells.Fixed(5),
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            items(fotosBorrar) { foto ->
                AsyncImage(
                    model = foto.uri, contentDescription = null,
                    modifier = Modifier.aspectRatio(1f),
                    contentScale = ContentScale.Crop
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Button(onClick = onSiguiente) {
            Text(if (esUltimo) "Ver resumen final" else "Siguiente grupo")
        }
    }
}

@Composable
fun PantallaFinal(totalConservar: Int, totalBorrar: Int, onBorrarTodas: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Text("🎉", fontSize = 48.sp)
        Spacer(Modifier.height(12.dp))
        Text("Revisión completa", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        Spacer(Modifier.height(16.dp))
        Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$totalConservar", fontSize = 26.sp, color = Color(0xFF2FB86A), fontWeight = FontWeight.Bold)
                Text("conservar")
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Text("$totalBorrar", fontSize = 26.sp, color = Color(0xFFE5484D), fontWeight = FontWeight.Bold)
                Text("marcadas para borrar")
            }
        }
        Spacer(Modifier.height(28.dp))
        Button(onClick = onBorrarTodas, enabled = totalBorrar > 0) {
            Text("Borrar las $totalBorrar fotos marcadas")
        }
        Spacer(Modifier.height(8.dp))
        Text(
            "Al pulsar, Android te mostrará un único diálogo de confirmación para borrarlas todas de golpe.",
            fontSize = 12.sp, color = Color.Gray
        )
    }
}
