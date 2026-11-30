// ================================================================================================
// Archivo   : PantallaAccesoTest.kt (src/androidTest: prueba instrumentada, requiere teléfono o emulador)
// Propósito : Verifica que la pantalla de inicio de sesión (PantallaAcceso) muestre lo correcto según
//             lo que responda ms-usuarios, usando una API simulada. No se conecta al backend real.
// ================================================================================================
package cl.triskeledu.museo

import android.app.Application
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import cl.triskeledu.museo.data.Repositorio
import cl.triskeledu.museo.data.remote.ActivoBody
import cl.triskeledu.museo.data.remote.ApiRepositorio
import cl.triskeledu.museo.data.remote.LoginBody
import cl.triskeledu.museo.data.remote.PerfilBody
import cl.triskeledu.museo.data.remote.RegistroBody
import cl.triskeledu.museo.data.remote.SIN_CONEXION
import cl.triskeledu.museo.data.remote.UsuarioDto
import cl.triskeledu.museo.data.remote.UsuariosApi
import cl.triskeledu.museo.ui.PantallaAcceso
import cl.triskeledu.museo.ui.TemaMuseo
import okhttp3.ResponseBody
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import retrofit2.HttpException
import retrofit2.Response
import java.io.IOException

// ================================================================================================
// Clase     : PantallaAccesoTest
// Propósito : Agrupa las pruebas de interfaz de la pantalla de inicio de sesión.
// ================================================================================================
@RunWith(AndroidJUnit4::class)
class PantallaAccesoTest {

    @get:Rule
    val composeRule = createComposeRule()              // Permite dibujar y revisar la pantalla

    // --------------------------------------------------------------------------------------------
    // Función   : mostrarPantalla
    // Propósito : Dibuja PantallaAcceso con el ViewModel y el repositorio reales, pero con una API
    //             de usuarios simulada que responde lo que indique cada prueba.
    // Parámetros: login -> lo que hará ms-usuarios (simulado) cuando la app intente iniciar sesión.
    // --------------------------------------------------------------------------------------------
    private fun mostrarPantalla(login: suspend () -> UsuarioDto) {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext as Application
        val repo = Repositorio(app, ApiRepositorio(usuarios = UsuariosFalsa(login)))  // Sin red real
        val vm = ViewModel(app, repo)
        composeRule.setContent {                       // Dibuja la pantalla en el teléfono
            TemaMuseo(textoGrande = false) { PantallaAcceso(vm, alVolver = null) }
        }
    }

    // --------------------------------------------------------------------------------------------
    // Prueba    : campos vacíos
    // Verifica  : que al tocar Ingresar sin escribir nada se pida completar los datos
    //             (la app ni siquiera llama al backend).
    // --------------------------------------------------------------------------------------------
    @Test
    fun sinDatos_pideCompletarCorreoYContrasena() {
        mostrarPantalla { error("No debería llamar al backend") }

        composeRule.onNodeWithText("Ingresar como Cliente").performClick()   // Tocar el botón

        composeRule.onNodeWithText("Completa correo y contraseña.").assertIsDisplayed()
    }

    // --------------------------------------------------------------------------------------------
    // Prueba    : cuenta de demostración
    // Verifica  : que el botón "Usar cuenta de demostración" complete el correo del Cliente demo.
    // --------------------------------------------------------------------------------------------
    @Test
    fun usarDemo_completaElCorreo() {
        mostrarPantalla { error("No se usa") }

        composeRule.onNodeWithText("Usar cuenta de demostración").performClick()

        composeRule.onNodeWithText("cliente@museo.demo").assertIsDisplayed()
    }

    // --------------------------------------------------------------------------------------------
    // Prueba    : backend apagado
    // Verifica  : que si ms-usuarios no responde (error de red), la pantalla lo informe en vez de
    //             cerrarse la app.
    // --------------------------------------------------------------------------------------------
    @Test
    fun siElBackendEstaApagado_muestraElAviso() {
        mostrarPantalla { throw IOException("Sin conexión") }    // La API falla

        composeRule.onNodeWithText("Usar cuenta de demostración").performClick()
        composeRule.onNodeWithText("Ingresar como Cliente").performClick()

        composeRule.waitUntil(5_000) { hayTexto(SIN_CONEXION) }  // La corrutina termina en segundo plano
        composeRule.onNodeWithText(SIN_CONEXION).assertIsDisplayed()
    }

    // --------------------------------------------------------------------------------------------
    // Prueba    : contraseña incorrecta
    // Verifica  : que se muestre el mensaje que manda ms-usuarios en {"error": "..."} con el código 401.
    // --------------------------------------------------------------------------------------------
    @Test
    fun claveIncorrecta_muestraElMensajeDelServidor() {
        mostrarPantalla { throw errorHttp(401, "Correo o contraseña incorrectos.") }

        composeRule.onNodeWithText("Usar cuenta de demostración").performClick()
        composeRule.onNodeWithText("Ingresar como Cliente").performClick()

        composeRule.waitUntil(5_000) { hayTexto("Correo o contraseña incorrectos.") }
        composeRule.onNodeWithText("Correo o contraseña incorrectos.").assertIsDisplayed()
    }

    // Devuelve true cuando el texto ya aparece en pantalla.
    private fun hayTexto(texto: String) =
        composeRule.onAllNodesWithText(texto).fetchSemanticsNodes().isNotEmpty()

    // Crea el error HTTP que lanzaría Retrofit si el servidor responde con ese código y {"error": mensaje}.
    private fun errorHttp(codigo: Int, mensaje: String) =
        HttpException(Response.error<Any>(codigo, ResponseBody.create(null, """{"error":"$mensaje"}""")))
}

// ================================================================================================
// Clase     : UsuariosFalsa
// Propósito : Implementación de prueba de UsuariosApi (ms-usuarios). En el teléfono es más simple
//             escribirla a mano que usar MockK. Solo login importa en estas pruebas.
// ================================================================================================
private class UsuariosFalsa(private val respuestaLogin: suspend () -> UsuarioDto) : UsuariosApi {
    override suspend fun login(datos: LoginBody): UsuarioDto = respuestaLogin()   // Responde lo que pida la prueba
    override suspend fun registrar(datos: RegistroBody): UsuarioDto = error("No se usa")
    override suspend fun listar(): List<UsuarioDto> = error("No se usa")
    override suspend fun obtener(id: Long): UsuarioDto = error("No se usa")
    override suspend fun actualizarPerfil(id: Long, datos: PerfilBody): UsuarioDto = error("No se usa")
    override suspend fun cambiarActivo(id: Long, datos: ActivoBody): UsuarioDto = error("No se usa")
}
