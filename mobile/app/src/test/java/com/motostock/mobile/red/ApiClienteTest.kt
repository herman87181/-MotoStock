package com.motostock.mobile.red

import kotlinx.coroutines.runBlocking
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class TokensEnMemoria : AlmacenTokens {
    var a: String? = null
    var r: String? = null
    override fun access() = a
    override fun refresh() = r
    override fun guardar(access: String, refresh: String) { a = access; r = refresh }
    override fun borrar() { a = null; r = null }
}

class ApiClienteTest {
    private lateinit var servidor: MockWebServer
    private val tokens = TokensEnMemoria()
    private lateinit var api: ApiCliente

    private fun sesionJson(access: String, refresh: String) = """
        {"access_token":"$access","refresh_token":"$refresh","token_type":"bearer","expiracion":"2026-12-07T17:00:00Z",
         "usuario":{"id":"u","nombre_usuario":"dueno","debe_cambiar_password":false},
         "dispositivo":{"id":"d","nombre":"Moto G","tipo":"MOBILE","activo":true,"prefijo_codigo":"A001","contador_producto":0,"contador_venta":0},
         "control":{"estado":"UNASSIGNED","dispositivo_autorizado_id":null,"version_control":0,"generacion_servidor":"9b1f3c52-7d0e-4a8e-b1a3-5f0c2e6d8a41","ultimo_cursor":0,"transferencia":null}}
    """.trimIndent()

    private val controlJson = """{"estado":"UNASSIGNED","dispositivo_autorizado_id":null,"version_control":0,"generacion_servidor":"g","ultimo_cursor":3,"transferencia":null}"""

    private fun respuesta(codigo: Int, cuerpo: String, vararg cabeceras: Pair<String, String>) =
        MockResponse.Builder().code(codigo).body(cuerpo).apply { cabeceras.forEach { addHeader(it.first, it.second) } }.build()

    @Before
    fun iniciar() {
        servidor = MockWebServer()
        servidor.start()
        api = ApiCliente(servidor.url("/api/v1/").toString(), tokens)
    }

    @After
    fun cerrar() = servidor.close()

    @Test
    fun loginGuardaTokensYNoEnviaAutorizacion() = runBlocking<Unit> {
        servidor.enqueue(respuesta(200, sesionJson("a1", "r1")))
        val s = api.login(LoginEntrada("dueno", "secreto", DispositivoEntrada(nombre = "Moto G")))
        assertEquals("A001", s.dispositivo.prefijo_codigo)
        assertEquals("a1", tokens.access())
        val req = servidor.takeRequest()
        assertEquals("/api/v1/auth/login", req.url.encodedPath)
        assertNull(req.headers["Authorization"])
    }

    @Test
    fun cuatrocientosUnoRenuevaConRefreshRotativoYReintenta() = runBlocking<Unit> {
        tokens.guardar("viejo", "r1")
        servidor.enqueue(respuesta(401, """{"error":{"codigo":"SESION_EXPIRADA","mensaje":"x","detalles":{},"request_id":"r"}}"""))
        servidor.enqueue(respuesta(200, sesionJson("nuevo", "r2")))
        servidor.enqueue(respuesta(200, controlJson))
        val c = api.estadoControl()
        assertEquals(3L, c.ultimo_cursor)
        assertEquals("Bearer viejo", servidor.takeRequest().headers["Authorization"])
        val refresh = servidor.takeRequest()
        assertEquals("/api/v1/auth/refresh", refresh.url.encodedPath)
        assertTrue(refresh.body!!.utf8().contains("\"refresh_token\":\"r1\""))
        assertEquals("Bearer nuevo", servidor.takeRequest().headers["Authorization"])
        assertEquals("r2", tokens.refresh())
    }

    @Test
    fun errorUniformeYRetryAfter() {
        servidor.enqueue(respuesta(429, """{"error":{"codigo":"DEMASIADOS_INTENTOS","mensaje":"Espera","detalles":{"reintentar_en_segundos":60},"request_id":"r"}}""", "Retry-After" to "60"))
        val e = assertThrows(ApiError::class.java) {
            runBlocking { api.login(LoginEntrada("dueno", "mala", DispositivoEntrada(nombre = "x"))) }
        }
        assertEquals("DEMASIADOS_INTENTOS", e.codigo)
        assertEquals(60L, e.reintentarEnSegundos)
        assertTrue(e.esTransitorio)
    }

    @Test
    fun sinRespuestaEsIncierto() {
        val muerto = ApiCliente("http://127.0.0.1:1/api/v1/", tokens)
        val e = assertThrows(ApiError::class.java) { runBlocking { muerto.estadoControl() } }
        assertTrue(e.esRed)
        assertEquals("SIN_CONEXION", e.codigo)
    }

    @Test
    fun mutacionComercialEnviaLasTresCabeceras() = runBlocking<Unit> {
        tokens.guardar("a", "r")
        servidor.enqueue(respuesta(201, """{"id":"c","nombre":"Frenos","descripcion":null,"activo":true,"version":1,"creado_en":"x","actualizado_en":"x"}"""))
        api.mutacionComercial(
            "categorias", CategoriaAlta("c", "Frenos"), CategoriaAlta.serializer(), CategoriaRespuesta.serializer(),
            CabecerasMutacion("6a1f0f7e-3c1d-4f5e-9a2b-1c3d5e7f9a0b", 1, "9b1f3c52-7d0e-4a8e-b1a3-5f0c2e6d8a41"),
        )
        val req = servidor.takeRequest()
        assertEquals("6a1f0f7e-3c1d-4f5e-9a2b-1c3d5e7f9a0b", req.headers["Idempotency-Key"])
        assertEquals("1", req.headers["X-Control-Version"])
        assertEquals("9b1f3c52-7d0e-4a8e-b1a3-5f0c2e6d8a41", req.headers["X-Generacion-Servidor"])
    }

    @Test
    fun pullEnviaCursorYLimite() = runBlocking<Unit> {
        tokens.guardar("a", "r")
        servidor.enqueue(respuesta(200, """{"grupos":[],"siguiente_cursor":7,"hay_mas":false,"ultimo_cursor":7}"""))
        api.pull(7, 25)
        val req = servidor.takeRequest()
        assertEquals("7", req.url.queryParameter("cursor"))
        assertEquals("25", req.url.queryParameter("limite_grupos"))
    }

    @Test
    fun vinculacionCreaTokenYConfirmaConElCuerpoDelContrato() = runBlocking<Unit> {
        tokens.guardar("a", "r")
        servidor.enqueue(
            respuesta(200, """{"id_token":"t","token":"token-de-prueba-con-40-caracteres-abcdefgh","expiracion":"2026-12-08T12:05:00Z"}"""),
        )
        servidor.enqueue(
            respuesta(201, """{"id":"v","movil_id":"m","desktop_id":"p","fecha":"2026-12-08T12:00:00Z","revocado_en":null}"""),
        )
        val token = api.crearTokenVinculacion()
        assertEquals("token-de-prueba-con-40-caracteres-abcdefgh", token.token)
        val vinculacion = api.confirmarVinculacion("  token-de-prueba-con-40-caracteres-abcdefgh  ")
        assertEquals("p", vinculacion.desktop_id)
        assertEquals("Bearer a", servidor.takeRequest().headers["Authorization"])
        val confirmar = servidor.takeRequest()
        assertEquals("/api/v1/dispositivos/vinculaciones/confirmar", confirmar.url.encodedPath)
        assertTrue(confirmar.body!!.utf8().contains("\"token\":\"token-de-prueba-con-40-caracteres-abcdefgh\""))
    }

    @Test
    fun vinculacionActualAceptaNuloYObjeto() = runBlocking<Unit> {
        tokens.guardar("a", "r")
        servidor.enqueue(respuesta(200, """{"vinculacion":null}"""))
        assertNull(api.vinculacionActual())
        servidor.enqueue(
            respuesta(200, """{"vinculacion":{"id":"v","movil_id":"m","desktop_id":"p","fecha":"2026-12-08T12:00:00Z","revocado_en":null}}"""),
        )
        assertEquals("p", api.vinculacionActual()?.desktop_id)
        assertEquals("/api/v1/dispositivos/vinculaciones", servidor.takeRequest().url.encodedPath)
    }
}
