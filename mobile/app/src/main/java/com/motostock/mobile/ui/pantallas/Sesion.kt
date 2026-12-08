package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.motostock.mobile.ui.Aviso
import com.motostock.mobile.ui.ModeloApp
import com.motostock.mobile.ui.Tarjeta
import com.motostock.mobile.ui.Tono

@Composable
private fun FondoMarca(contenido: @Composable () -> Unit) {
    Box(
        Modifier
            .fillMaxSize()
            .background(
                Brush.verticalGradient(
                    0f to MaterialTheme.colorScheme.primaryContainer,
                    0.45f to MaterialTheme.colorScheme.background,
                    1f to MaterialTheme.colorScheme.background,
                ),
            ),
    ) { contenido() }
}

@Composable
private fun Marca(titulo: String, subtitulo: String) {
    Column(
        Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Box(
            Modifier
                .size(72.dp)
                .background(MaterialTheme.colorScheme.primary, MaterialTheme.shapes.large),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                "MS",
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimary,
            )
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(titulo, style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
            Text(
                subtitulo,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
            )
        }
    }
}

@Composable
fun PantallaLogin(modelo: ModeloApp) {
    var usuario by rememberSaveable { mutableStateOf("") }
    // La contraseña no se guarda en el estado restaurable.
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    var dispositivo by rememberSaveable { mutableStateOf("") }
    var servidor by rememberSaveable { mutableStateOf(modelo.urlApi) }
    var editarServidor by rememberSaveable { mutableStateOf(false) }
    FondoMarca {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Marca("MotoStock", "Ventas, inventario y sincronización en tu mano.")
            Tarjeta {
                Text("Iniciar sesión", style = MaterialTheme.typography.titleMedium)
                OutlinedTextField(
                    usuario, { usuario = it },
                    label = { Text("Usuario") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    password, { password = it },
                    label = { Text("Contraseña") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    dispositivo, { dispositivo = it },
                    label = { Text("Nombre de este equipo (opcional)") }, singleLine = true,
                    modifier = Modifier.fillMaxWidth(),
                )
                Button(
                    onClick = { modelo.iniciarSesion(usuario, password, dispositivo); password = "" },
                    enabled = !modelo.ocupado && usuario.isNotBlank() && password.isNotEmpty(),
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text(if (modelo.ocupado) "Ingresando…" else "Ingresar") }
            }
            Column(Modifier.fillMaxWidth(), horizontalAlignment = Alignment.CenterHorizontally) {
                TextButton(onClick = { editarServidor = !editarServidor }) {
                    Text(if (editarServidor) "Ocultar servidor" else "Configurar servidor")
                }
                if (editarServidor) {
                    Tarjeta {
                        OutlinedTextField(
                            servidor, { servidor = it },
                            label = { Text("URL del API") }, singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        OutlinedButton(
                            onClick = { modelo.cambiarServidor(servidor); editarServidor = false },
                            modifier = Modifier.fillMaxWidth(),
                        ) { Text("Guardar servidor") }
                    }
                }
            }
        }
    }
}

@Composable
fun PantallaCambioPassword(modelo: ModeloApp) {
    var actual by androidx.compose.runtime.remember { mutableStateOf("") }
    var nueva by androidx.compose.runtime.remember { mutableStateOf("") }
    var repetir by androidx.compose.runtime.remember { mutableStateOf("") }
    FondoMarca {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Marca("Cambia tu contraseña", "Es obligatorio antes de operar.")
            Tarjeta {
                listOf(
                    Triple("Contraseña actual", actual) { v: String -> actual = v },
                    Triple("Nueva contraseña", nueva) { v: String -> nueva = v },
                    Triple("Repite la nueva contraseña", repetir) { v: String -> repetir = v },
                ).forEach { (etiqueta, valor, cambiar) ->
                    OutlinedTextField(
                        valor, cambiar,
                        label = { Text(etiqueta) }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
                if (nueva.isNotEmpty() && nueva != repetir) {
                    Aviso("Las contraseñas no coinciden.", Tono.PELIGRO)
                }
                Button(
                    onClick = { modelo.cambiarPassword(actual, nueva) },
                    enabled = !modelo.ocupado && actual.isNotEmpty() && nueva.isNotEmpty() && nueva == repetir,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Guardar") }
            }
        }
    }
}

/** Pantalla de bloqueo: la cola y la sesión siguen intactas; solo se oculta la interfaz. */
@Composable
fun PantallaBloqueo(modelo: ModeloApp) {
    var pin by androidx.compose.runtime.remember { mutableStateOf("") }
    var aviso by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    var olvide by androidx.compose.runtime.remember { mutableStateOf(false) }
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    FondoMarca {
        Column(
            Modifier
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 24.dp, vertical = 40.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(22.dp),
        ) {
            Box(
                Modifier
                    .size(72.dp)
                    .background(MaterialTheme.colorScheme.primary, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    Icons.Filled.Lock,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(32.dp),
                )
            }
            Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("MotoStock bloqueado", style = MaterialTheme.typography.headlineMedium, textAlign = TextAlign.Center)
                Text(
                    "Ingresa tu PIN. Tus operaciones pendientes siguen guardadas.",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                )
            }
            Tarjeta {
                OutlinedTextField(
                    pin, { pin = it.filter(Char::isDigit).take(8) },
                    label = { Text("PIN") }, singleLine = true,
                    visualTransformation = PasswordVisualTransformation(),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    modifier = Modifier.fillMaxWidth(),
                )
                aviso?.let { Aviso(it, Tono.PELIGRO) }
                Button(
                    onClick = { aviso = modelo.desbloquear(pin); pin = "" },
                    enabled = pin.length >= 4,
                    modifier = Modifier.fillMaxWidth().height(52.dp),
                ) { Text("Desbloquear") }
                TextButton(onClick = { olvide = !olvide }, modifier = Modifier.fillMaxWidth()) {
                    Text("Olvidé mi PIN")
                }
                if (olvide) {
                    Aviso(
                        "Escribe la contraseña de tu cuenta (requiere conexión). Se quitará el PIN; no se borra nada.",
                        Tono.AVISO,
                    )
                    OutlinedTextField(
                        password, { password = it },
                        label = { Text("Contraseña") }, singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        onClick = { modelo.olvidePin(password); password = "" },
                        enabled = password.isNotEmpty() && !modelo.ocupado,
                        modifier = Modifier.fillMaxWidth().height(52.dp),
                    ) { Text("Quitar PIN") }
                }
            }
        }
    }
}
