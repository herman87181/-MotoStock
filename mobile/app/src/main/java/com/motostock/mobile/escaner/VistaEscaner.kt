package com.motostock.mobile.escaner

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.camera.core.CameraSelector
import androidx.camera.core.ExperimentalGetImage
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.google.mlkit.vision.barcode.BarcodeScannerOptions
import com.google.mlkit.vision.barcode.BarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode
import com.google.mlkit.vision.common.InputImage
import com.motostock.mobile.dominio.Codigos
import java.util.concurrent.Executors

/** Código leído y validado con las mismas reglas que el backend. */
data class CodigoLeido(val codigo: String, val formato: String)

private val FORMATOS_MLKIT = mapOf(
    Barcode.FORMAT_EAN_13 to "EAN_13",
    Barcode.FORMAT_EAN_8 to "EAN_8",
    Barcode.FORMAT_UPC_A to "UPC_A",
    Barcode.FORMAT_UPC_E to "UPC_E",
    Barcode.FORMAT_CODE_128 to "CODE_128",
    Barcode.FORMAT_CODE_39 to "CODE_39",
    Barcode.FORMAT_ITF to "ITF",
    Barcode.FORMAT_CODABAR to "CODABAR",
)

/** Convierte una lectura de ML Kit en código válido o null (formato no admitido / inválido). */
fun normalizarLectura(valor: String?, formatoMlkit: Int): CodigoLeido? {
    val formato = FORMATOS_MLKIT[formatoMlkit] ?: return null
    val codigo = Codigos.limpiarTransporte(valor ?: return null)
    return if (Codigos.validar(codigo, formato) == null) CodigoLeido(codigo, formato) else null
}

/**
 * Escaneo local con CameraX + ML Kit (modelo incluido en el APK). La cámara solo se
 * vincula al ciclo de vida de la pantalla visible: se libera al salir.
 */
@Composable
fun VistaEscaner(modifier: Modifier = Modifier, alLeer: (CodigoLeido) -> Unit) {
    val context = LocalContext.current
    var permitido by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val solicitar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitido = it }
    if (!permitido) {
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Se necesita la cámara para escanear códigos. Solo se usa mientras esta pantalla está abierta.", style = MaterialTheme.typography.bodyMedium)
            Button(onClick = { solicitar.launch(Manifest.permission.CAMERA) }, modifier = Modifier.fillMaxWidth()) {
                Text("Permitir cámara")
            }
        }
        return
    }
    val lifecycleOwner = LocalLifecycleOwner.current
    val alLeerActual by rememberUpdatedState(alLeer)
    val vista = remember { PreviewView(context) }
    DisposableEffect(lifecycleOwner) {
        val ejecutor = Executors.newSingleThreadExecutor()
        val lector = BarcodeScanning.getClient(
            BarcodeScannerOptions.Builder().setBarcodeFormats(
                Barcode.FORMAT_EAN_13, Barcode.FORMAT_EAN_8, Barcode.FORMAT_UPC_A, Barcode.FORMAT_UPC_E,
                Barcode.FORMAT_CODE_128, Barcode.FORMAT_CODE_39, Barcode.FORMAT_ITF, Barcode.FORMAT_CODABAR,
            ).build(),
        )
        val filtro = FiltroEscaneo()
        val futuro = ProcessCameraProvider.getInstance(context)
        var proveedor: ProcessCameraProvider? = null
        futuro.addListener({
            val p = futuro.get()
            proveedor = p
            val preview = Preview.Builder().build().also { it.surfaceProvider = vista.surfaceProvider }
            val analisis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analisis.setAnalyzer(ejecutor, analizador(lector, filtro) { leido ->
                ContextCompat.getMainExecutor(context).execute { alLeerActual(leido) }
            })
            p.unbindAll()
            p.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, analisis)
        }, ContextCompat.getMainExecutor(context))
        onDispose {
            proveedor?.unbindAll()
            lector.close()
            ejecutor.shutdown()
        }
    }
    AndroidView(factory = { vista }, modifier = modifier)
}

@OptIn(ExperimentalGetImage::class)
private fun analizador(
    lector: com.google.mlkit.vision.barcode.BarcodeScanner,
    filtro: FiltroEscaneo,
    emitir: (CodigoLeido) -> Unit,
) = ImageAnalysis.Analyzer { proxy ->
    val imagen = proxy.image
    if (imagen == null) {
        proxy.close()
        return@Analyzer
    }
    val entrada = InputImage.fromMediaImage(imagen, proxy.imageInfo.rotationDegrees)
    lector.process(entrada)
        .addOnSuccessListener { codigos ->
            val leidos = codigos.mapNotNull { normalizarLectura(it.rawValue, it.format) }.associateBy { it.codigo }
            filtro.procesar(leidos.keys).forEach { emitir(leidos.getValue(it)) }
        }
        .addOnCompleteListener { proxy.close() }
}
