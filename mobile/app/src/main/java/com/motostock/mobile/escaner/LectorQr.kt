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
import java.util.concurrent.Executors

/**
 * Extrae el token de vinculación leído de un QR. Solo devuelve valores con la forma
 * del token del backend (20–256 caracteres, sin espacios); cualquier otra cosa se
 * rechaza localmente para no enviar basura al servidor.
 */
fun tokenVinculacionDesdeQr(valor: String?): String? {
    val limpio = valor?.trim().orEmpty()
    if (limpio.length !in 20..256) return null
    if (limpio.any { it.isWhitespace() }) return null
    return limpio
}

/**
 * Lector de QR exclusivo de la pantalla «Vincular con PC». Deliberadamente separado de
 * `VistaEscaner`: aquí solo se habilita `FORMAT_QR_CODE`, de modo que la cámara de
 * productos nunca acepta un QR y esta pantalla nunca procesa códigos de barras.
 */
@OptIn(ExperimentalGetImage::class)
@Composable
fun VistaLectorQr(modifier: Modifier = Modifier, alLeer: (String) -> Unit) {
    val context = LocalContext.current
    var permitido by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                PackageManager.PERMISSION_GRANTED,
        )
    }
    val solicitar = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permitido = it }
    if (!permitido) {
        Column(modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                "Se necesita la cámara para leer el QR de la PC. Solo se usa mientras esta pantalla está abierta.",
                style = MaterialTheme.typography.bodyMedium,
            )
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
            BarcodeScannerOptions.Builder()
                .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                .build(),
        )
        val futuro = ProcessCameraProvider.getInstance(context)
        var proveedor: ProcessCameraProvider? = null
        futuro.addListener({
            val p = futuro.get()
            proveedor = p
            val preview = Preview.Builder().build().also { it.surfaceProvider = vista.surfaceProvider }
            val analisis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build()
            analisis.setAnalyzer(
                ejecutor,
            ) { proxy ->
                val imagen = proxy.image
                if (imagen == null) {
                    proxy.close()
                    return@setAnalyzer
                }
                val entrada = InputImage.fromMediaImage(imagen, proxy.imageInfo.rotationDegrees)
                lector.process(entrada)
                    .addOnSuccessListener { codigos ->
                        val token = codigos
                            .asSequence()
                            .filter { it.format == Barcode.FORMAT_QR_CODE }
                            .mapNotNull { tokenVinculacionDesdeQr(it.rawValue) }
                            .firstOrNull()
                        if (token != null) {
                            ContextCompat.getMainExecutor(context).execute { alLeerActual(token) }
                        }
                    }
                    .addOnCompleteListener { proxy.close() }
            }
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
