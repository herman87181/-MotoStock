package com.motostock.mobile.ui.pantallas

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import com.motostock.mobile.ui.ModeloApp

@Composable
fun PantallaLogin(modelo: ModeloApp) {
    var usuario by rememberSaveable { mutableStateOf("") }
    // La contraseña no se guarda en el estado restaurable.
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    var dispositivo by rememberSaveable { mutableStateOf("") }
    var servidor by rememberSaveable { mutableStateOf(modelo.urlApi) }
    var editarServidor by rememberSaveable { mutableStateOf(false) }
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("MotoStock", style = MaterialTheme.typography.headlineMedium)
        Text("Inicia sesión para sincronizar el catálogo.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(usuario, { usuario = it }, label = { Text("Usuario") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(
            password, { password = it }, label = { Text("Contraseña") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
            modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(dispositivo, { dispositivo = it }, label = { Text("Nombre de este equipo (opcional)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(
            onClick = { modelo.iniciarSesion(usuario, password, dispositivo); password = "" },
            enabled = !modelo.ocupado && usuario.isNotBlank() && password.isNotEmpty(),
            modifier = Modifier.fillMaxWidth(),
        ) { Text(if (modelo.ocupado) "Ingresando…" else "Ingresar") }
        TextButton(onClick = { editarServidor = !editarServidor }) { Text("Servidor: ${modelo.urlApi}") }
        if (editarServidor) {
            OutlinedTextField(servidor, { servidor = it }, label = { Text("URL del API") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            Button(onClick = { modelo.cambiarServidor(servidor); editarServidor = false }) { Text("Guardar servidor") }
        }
    }
}

@Composable
fun PantallaCambioPassword(modelo: ModeloApp) {
    var actual by androidx.compose.runtime.remember { mutableStateOf("") }
    var nueva by androidx.compose.runtime.remember { mutableStateOf("") }
    var repetir by androidx.compose.runtime.remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Cambia tu contraseña", style = MaterialTheme.typography.headlineSmall)
        Text("Es obligatorio antes de operar.", style = MaterialTheme.typography.bodyMedium)
        listOf(
            Triple("Contraseña actual", actual) { v: String -> actual = v },
            Triple("Nueva contraseña", nueva) { v: String -> nueva = v },
            Triple("Repite la nueva contraseña", repetir) { v: String -> repetir = v },
        ).forEach { (etiqueta, valor, cambiar) ->
            OutlinedTextField(valor, cambiar, label = { Text(etiqueta) }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
        }
        if (nueva.isNotEmpty() && nueva != repetir) Text("Las contraseñas no coinciden.", color = MaterialTheme.colorScheme.error)
        Button(
            onClick = { modelo.cambiarPassword(actual, nueva) },
            enabled = !modelo.ocupado && actual.isNotEmpty() && nueva.isNotEmpty() && nueva == repetir,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Guardar") }
    }
}

/** Pantalla de bloqueo: la cola y la sesión siguen intactas; solo se oculta la interfaz. */
@Composable
fun PantallaBloqueo(modelo: ModeloApp) {
    var pin by androidx.compose.runtime.remember { mutableStateOf("") }
    var aviso by androidx.compose.runtime.remember { mutableStateOf<String?>(null) }
    var olvide by androidx.compose.runtime.remember { mutableStateOf(false) }
    var password by androidx.compose.runtime.remember { mutableStateOf("") }
    Column(Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(24.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("MotoStock bloqueado", style = MaterialTheme.typography.headlineSmall)
        Text("Ingresa tu PIN. Tus operaciones pendientes siguen guardadas.", style = MaterialTheme.typography.bodyMedium)
        OutlinedTextField(
            pin, { pin = it.filter(Char::isDigit).take(8) }, label = { Text("PIN") }, singleLine = true,
            visualTransformation = PasswordVisualTransformation(),
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
            modifier = Modifier.fillMaxWidth(),
        )
        aviso?.let { Text(it, color = MaterialTheme.colorScheme.error) }
        Button(
            onClick = { aviso = modelo.desbloquear(pin); pin = "" },
            enabled = pin.length >= 4,
            modifier = Modifier.fillMaxWidth(),
        ) { Text("Desbloquear") }
        TextButton(onClick = { olvide = !olvide }) { Text("Olvidé mi PIN") }
        if (olvide) {
            Text("Escribe la contraseña de tu cuenta (requiere conexión). Se quitará el PIN; no se borra nada.", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(password, { password = it }, label = { Text("Contraseña") }, singleLine = true, visualTransformation = PasswordVisualTransformation(), modifier = Modifier.fillMaxWidth())
            Button(onClick = { modelo.olvidePin(password); password = "" }, enabled = password.isNotEmpty() && !modelo.ocupado) { Text("Quitar PIN") }
        }
    }
}
