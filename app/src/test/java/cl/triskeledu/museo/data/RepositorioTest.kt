package cl.triskeledu.museo.data

import android.content.Context
import cl.triskeledu.museo.data.remote.ApiRepositorio
import cl.triskeledu.museo.model.Rol
import cl.triskeledu.museo.util.notificar
import io.kotest.matchers.shouldBe
import io.mockk.Runs
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.just
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.slot
import io.mockk.unmockkStatic
import io.mockk.verify
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Before
import org.junit.Test

// ================================================================================================
// Clase     : RepositorioTest
// Propósito : Prueba el intermediario entre el ViewModel y los datos: qué descarga del backend según
//             el rol, qué guarda en Room y a quién avisa. La API y Room están simulados (MockK).
// ================================================================================================
class RepositorioTest {

    private val contexto = mockk<Context>(relaxed = true)
    private val api = mockk<ApiRepositorio>()
    private val dao = mockk<MuseoDao>(relaxed = true)
    private val repo = Repositorio(contexto, api, dao)

    private val cliente = Usuario(3, "Cliente Demo", "cliente@museo.demo", "", Rol.CLIENTE, "🎨")
    private val admin = Usuario(1, "Admin Demo", "admin@museo.demo", "", Rol.ADMINISTRADOR, "🏛️")
    private val investigadora = Usuario(2, "Investigadora Demo", "investigador@museo.demo", "", Rol.INVESTIGADOR, "🔍")

    @Before
    fun preparar() {
        // La notificación del sistema usa Android: se simula para comprobar solo si se pidió.
        mockkStatic("cl.triskeledu.museo.util.UtilidadesKt")
        every { any<Context>().notificar(any(), any(), any()) } just Runs
        coEvery { api.museos(any()) } returns Result.success(emptyList())
        coEvery { api.productos(any()) } returns Result.success(emptyList())
        coEvery { api.usuarios() } returns Result.success(emptyList())
        coEvery { api.solicitudes(any()) } returns Result.success(emptyList())
    }

    @After
    fun limpiar() = unmockkStatic("cl.triskeledu.museo.util.UtilidadesKt")

    // Prueba    : login correcto
    // Verifica  : que la cuenta que respondió ms-usuarios quede guardada en Room.
    @Test
    fun iniciarSesion_correcto_guardaLaCuenta() = runTest {
        coEvery { api.iniciarSesion("cliente@museo.demo", "Cliente#2026", Rol.CLIENTE) } returns Result.success(cliente)

        repo.iniciarSesion("cliente@museo.demo", "Cliente#2026", Rol.CLIENTE).getOrThrow() shouldBe cliente

        coVerify { dao.guardarUsuario(cliente) }
    }

    // Prueba    : login rechazado
    // Verifica  : que no se guarde nada en Room si el servidor rechaza la cuenta.
    @Test
    fun iniciarSesion_rechazado_noGuardaNada() = runTest {
        coEvery { api.iniciarSesion(any(), any(), any()) } returns Result.failure(Exception("Correo o contraseña incorrectos."))

        repo.iniciarSesion("x@museo.demo", "mala", Rol.CLIENTE).isFailure shouldBe true

        coVerify(exactly = 0) { dao.guardarUsuario(any()) }
    }

    // Prueba    : registro
    // Verifica  : que la cuenta nueva también quede guardada en Room.
    @Test
    fun registrar_guardaLaCuentaNueva() = runTest {
        coEvery { api.registrar("Ana", "ana@museo.demo", "Museo2026", "🎨") } returns Result.success(cliente)

        repo.registrar("Ana", "ana@museo.demo", "Museo2026", "🎨").isSuccess shouldBe true

        coVerify { dao.guardarUsuario(cliente) }
    }

    // Prueba    : sincronizar como Cliente
    // Verifica  : que pida solo museos publicados, productos activos y SUS solicitudes (no las cuentas).
    @Test
    fun sincronizar_cliente_traeSoloLoSuyo() = runTest {
        repo.sincronizar(cliente).isSuccess shouldBe true

        coVerify { api.museos(soloPublicados = true) }
        coVerify { api.productos(soloActivos = true) }
        coVerify { api.solicitudes(3) }
        coVerify(exactly = 0) { api.usuarios() }
    }

    // Prueba    : sincronizar como Administrador
    // Verifica  : que traiga todo: fichas sin publicar, productos desactivados, cuentas y todas las solicitudes.
    @Test
    fun sincronizar_administrador_traeTodo() = runTest {
        repo.sincronizar(admin).isSuccess shouldBe true

        coVerify { api.museos(soloPublicados = false) }
        coVerify { api.productos(soloActivos = false) }
        coVerify { api.usuarios() }
        coVerify { api.solicitudes(null) }
        coVerify { dao.reemplazarSolicitudes(null, emptyList()) }
    }

    // Prueba    : sincronizar como Investigador
    // Verifica  : que solo descargue museos (no ve catálogo ni solicitudes).
    @Test
    fun sincronizar_investigador_soloMuseos() = runTest {
        repo.sincronizar(investigadora).isSuccess shouldBe true

        coVerify { api.museos(soloPublicados = false) }
        coVerify(exactly = 0) { api.productos(any()) }
        coVerify(exactly = 0) { api.solicitudes(any()) }
    }

    // Prueba    : sincronizar sin conexión
    // Verifica  : que entregue el error y no borre la copia local de Room.
    @Test
    fun sincronizar_sinConexion_devuelveError_yConservaLaCopia() = runTest {
        coEvery { api.museos(any()) } returns Result.failure(Exception("Sin conexión"))

        repo.sincronizar(cliente).isFailure shouldBe true

        coVerify(exactly = 0) { dao.reemplazarMuseos(any()) }
    }

    // Prueba    : aviso a un rol
    // Verifica  : que cree un aviso por cada cuenta activa del rol y notifique al usuario conectado si es destinatario.
    @Test
    fun avisar_aUnRol_creaUnAvisoPorCuenta_yNotifica() = runTest {
        coEvery { dao.idsActivos(Rol.CLIENTE) } returns listOf(3, 4)
        val avisos = slot<List<Notificacion>>()
        coEvery { dao.insertarNotificaciones(capture(avisos)) } returns Unit

        val cantidad = repo.avisar(Rol.CLIENTE, "Museo incorporado", "Ya está en el mapa.", "museo:12", cliente)

        cantidad shouldBe 2
        avisos.captured.map { it.usuarioId } shouldBe listOf(3L, 4L)
        verify { contexto.notificar("Museo incorporado", "Ya está en el mapa.", "museo:12") }
    }

    // Prueba    : aviso a cuentas concretas
    // Verifica  : que use los ids indicados y NO notifique si el usuario conectado no es destinatario.
    @Test
    fun avisar_aCuentasConcretas_noNotificaSiNoEsParaMi() = runTest {
        repo.avisar(null, "Estado de tu pedido", "Enviado.", "solicitudes", admin, listOf(3)) shouldBe 1

        coVerify(exactly = 0) { dao.idsActivos(any()) }
        verify(exactly = 0) { contexto.notificar(any(), any(), any()) }
    }
}
