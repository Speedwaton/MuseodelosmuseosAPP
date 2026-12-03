package cl.triskeledu.museo

import android.app.Application
import cl.triskeledu.museo.data.Categoria
import cl.triskeledu.museo.data.EstadoFicha
import cl.triskeledu.museo.data.EstadoSolicitud
import cl.triskeledu.museo.data.ItemCarrito
import cl.triskeledu.museo.data.LineaCarrito
import cl.triskeledu.museo.data.Museo
import cl.triskeledu.museo.data.MuseoDao
import cl.triskeledu.museo.data.Notificacion
import cl.triskeledu.museo.data.Producto
import cl.triskeledu.museo.data.Repositorio
import cl.triskeledu.museo.data.Solicitud
import cl.triskeledu.museo.data.Usuario
import cl.triskeledu.museo.data.remote.ApiRepositorio
import cl.triskeledu.museo.model.Destino
import cl.triskeledu.museo.model.LectorQr
import cl.triskeledu.museo.model.Pantalla
import cl.triskeledu.museo.model.Rol
import io.kotest.matchers.collections.shouldContain
import io.kotest.matchers.shouldBe
import io.kotest.matchers.types.shouldBeInstanceOf
import io.mockk.coEvery
import io.mockk.coVerify
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.toList
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.StandardTestDispatcher
import kotlinx.coroutines.test.TestScope
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.advanceUntilIdle
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Before
import org.junit.Test

// ================================================================================================
// Clase     : ViewModelFuncionesTest
// Propósito : Prueba el resto de las funciones del ViewModel (navegación, registro, favoritos, revisión
//             de fichas, formularios, carrito, QR, avisos y perfil) con el repositorio, la API y Room
//             simulados (MockK). Complementa a ViewModelTest.
// ================================================================================================
@OptIn(ExperimentalCoroutinesApi::class)
class ViewModelFuncionesTest {

    private val despachador = StandardTestDispatcher()
    private val api = mockk<ApiRepositorio>()
    private val dao = mockk<MuseoDao>(relaxed = true)
    private val repo = mockk<Repositorio>()

    private val admin = Usuario(1, "Admin Demo", "admin@museo.demo", "", Rol.ADMINISTRADOR, "🏛️")
    private val investigadora = Usuario(2, "Investigadora Demo", "investigador@museo.demo", "", Rol.INVESTIGADOR, "🔍")
    private val cliente = Usuario(3, "Cliente Demo", "cliente@museo.demo", "", Rol.CLIENTE, "🎨")

    private val prado = Museo(4, "Museo del Prado", "España", "Madrid", "Pintura europea.", "Arte", "Arte Universal",
        40.41, -3.69, "https://www.museodelprado.es/", codigo = "MUS-004", estado = EstadoFicha.PUBLICADO)
    private val memoria = Museo(12, "Museo de la Memoria", "Chile", "Santiago", "Memoria y derechos humanos.", "Historia",
        "Historia y Sociedad", -33.43, -70.68, "https://web.museodelamemoria.cl/", codigo = "MUS-012", autorId = 2)
    private val luxometro = Producto(6, "Luxómetro para salas", Categoria.ARTICULO, "Mide la luz de las salas.", 64_900, 5, 250, codigo = "PRD-006")

    // Mensajes cortos que el ViewModel muestra abajo de la pantalla.
    private val avisos = mutableListOf<String>()

    @Before
    fun preparar() {
        Dispatchers.setMain(despachador)
        every { repo.api } returns api
        every { repo.dao } returns dao
        listOf(admin, investigadora, cliente).forEach { u -> every { dao.usuario(u.id) } returns flowOf(u) }
        every { dao.museos() } returns flowOf(emptyList())
        every { dao.productos() } returns flowOf(emptyList())
        coEvery { dao.museo(any()) } returns null
        coEvery { dao.museoPorCodigo(any()) } returns null
        coEvery { dao.productoPorCodigo(any()) } returns null
        coEvery { repo.sincronizar(any()) } returns Result.success(Unit)
        coEvery { repo.avisar(any(), any(), any(), any(), any(), any()) } returns 1
    }

    @After
    fun limpiar() = Dispatchers.resetMain()

    // Crea el ViewModel y empieza a escuchar sus mensajes.
    private fun TestScope.crearViewModel(): ViewModel {
        val vm = ViewModel(mockk<Application>(relaxed = true), repo)
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.mensajes.toList(avisos) }
        return vm
    }

    // Inicia sesión con la cuenta indicada (el servidor está simulado).
    private fun TestScope.entrarComo(vm: ViewModel, u: Usuario) {
        coEvery { repo.iniciarSesion(any(), any(), any()) } returns Result.success(u)
        vm.cambiarCorreo(u.correo)
        vm.cambiarClave("Clave#2026")
        vm.iniciarSesion()
        advanceUntilIdle()
    }

    // ------------------------------------------------------------------------------ Navegación

    // Verifica  : que sin sesión pida iniciar sesión y, al entrar, abra la pantalla que se quería.
    @Test
    fun ir_sinSesion_pideIniciarSesion_yLuegoAbreLaPantalla() = runTest(despachador) {
        val vm = crearViewModel()

        vm.ir(Pantalla.Mapa)
        vm.pila.value shouldBe listOf(Pantalla.Bienvenida, Pantalla.Acceso)
        avisos shouldContain "Inicia sesión para continuar."

        entrarComo(vm, cliente)
        vm.pila.value shouldBe listOf(Pantalla.Inicio, Pantalla.Mapa)
    }

    // Verifica  : que un rol sin permiso no abra la pantalla, y que volver, reemplazar y las pestañas funcionen.
    @Test
    fun navegacion_permisos_volver_yPestanas() = runTest(despachador) {
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.ir(Pantalla.FichaProducto(null))                       // Solo el Administrador
        avisos shouldContain "El rol Cliente no tiene acceso a esta función."

        vm.ir(Pantalla.Catalogo)
        vm.reemplazar(Pantalla.Carrito)
        vm.pila.value.last() shouldBe Pantalla.Carrito
        vm.volver() shouldBe true
        vm.volver() shouldBe false                                // Ya está en la primera pantalla

        vm.pestana(Pantalla.Mapa)
        vm.pila.value shouldBe listOf(Pantalla.Inicio, Pantalla.Mapa)
        vm.pestana(Pantalla.Inicio)
        vm.pila.value shouldBe listOf(Pantalla.Inicio)

        vm.abrirDestino("museo:4")
        vm.pila.value.last() shouldBe Pantalla.Museo(4)
    }

    // Verifica  : que cerrar sesión borre la cuenta y vuelva al acceso o a la bienvenida.
    @Test
    fun cerrarSesion_vuelveAlAccesoOALaBienvenida() = runTest(despachador) {
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.cerrarSesion(cambiarUsuario = true)
        advanceUntilIdle()
        vm.usuario.value shouldBe null
        vm.pila.value shouldBe listOf(Pantalla.Acceso)

        vm.cerrarSesion(cambiarUsuario = false)
        vm.pila.value shouldBe listOf(Pantalla.Bienvenida)
    }

    // ------------------------------------------------------------------------------ Acceso y registro

    // Verifica  : que la cuenta de demostración use el correo del rol elegido.
    @Test
    fun usarDemo_completaLaCuentaDelRolElegido() = runTest(despachador) {
        val vm = crearViewModel()

        vm.elegirRol(Rol.ADMINISTRADOR)
        vm.usarDemo()

        vm.acceso.value.correo.valor shouldBe "admin@museo.demo"
        vm.acceso.value.clave.valor shouldBe "Admin#2026"
    }

    // Verifica  : que un registro válido cree la cuenta y entre, y que un correo repetido muestre el error del servidor.
    @Test
    fun registrar_correcto_entra_yRepetido_muestraError() = runTest(despachador) {
        val vm = crearViewModel()
        val llenar = {
            vm.editarRegistro {
                it.copy(nombre = it.nombre.copy(valor = "Ana Prueba"), correo = it.correo.copy(valor = "ana@museo.demo"),
                    clave = it.clave.copy(valor = "Museo2026"), confirmar = it.confirmar.copy(valor = "Museo2026"))
            }
        }
        coEvery { repo.registrar(any(), any(), any(), any()) } returns Result.failure(Exception("Ese correo ya está registrado.")) andThen
            Result.success(cliente)

        llenar(); vm.registrar(); advanceUntilIdle()
        vm.registro.value.error shouldBe "Ese correo ya está registrado."

        llenar(); vm.registrar(); advanceUntilIdle()
        vm.pila.value.last() shouldBe Pantalla.Inicio
        avisos shouldContain "Cuenta creada. ¡Bienvenido/a!"
    }

    // Verifica  : que si no se puede sincronizar, se avise que se muestran los datos guardados.
    @Test
    fun sincronizar_sinConexion_avisa() = runTest(despachador) {
        coEvery { repo.sincronizar(any()) } returns Result.failure(Exception("Sin conexión"))
        val vm = crearViewModel()

        entrarComo(vm, cliente)

        avisos shouldContain "Sin conexión con el servidor: se muestran los datos guardados."
    }

    // ------------------------------------------------------------------------------ Museos

    // Verifica  : que el Cliente solo vea museos publicados y que el filtro por país funcione.
    @Test
    fun museos_cliente_soloPublicados_yFiltroPorPais() = runTest(despachador) {
        every { dao.museos() } returns flowOf(listOf(prado, memoria))   // memoria está EN_REVISION
        val vm = crearViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.museosFiltrados.collect {} }
        entrarComo(vm, cliente)

        vm.museosFiltrados.value shouldBe listOf(prado)
        vm.filtroPais.value = "Chile"
        advanceUntilIdle()
        vm.museosFiltrados.value shouldBe emptyList()
    }

    // Verifica  : que un museo guardado se quite de favoritos y uno nuevo se agregue.
    @Test
    fun alternarFavorito_quitaOAgrega() = runTest(despachador) {
        every { dao.favoritos(3) } returns flowOf(listOf(4L))
        val vm = crearViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.favoritos.collect {} }
        entrarComo(vm, cliente)

        vm.alternarFavorito(prado); advanceUntilIdle()
        vm.alternarFavorito(memoria); advanceUntilIdle()

        coVerify { dao.quitarFavorito(3, 4) }
        coVerify { dao.guardarFavorito(match { it.usuarioId == 3L && it.museoId == 12L }) }
    }

    // Verifica  : que el Investigador solo corrija sus fichas y el Cliente ninguna.
    @Test
    fun puedeEditar_segunElRol() = runTest(despachador) {
        val vm = crearViewModel()
        entrarComo(vm, investigadora)
        vm.puedeEditar(memoria) shouldBe true                      // autorId = 2
        vm.puedeEditar(prado) shouldBe false

        entrarComo(vm, cliente)
        vm.puedeEditar(memoria) shouldBe false
    }

    // Verifica  : que al publicar una ficha se guarde, se avise a su autora y a los clientes.
    @Test
    fun revisar_publicar_avisaALaAutoraYALosClientes() = runTest(despachador) {
        coEvery { api.revisarMuseo(12, EstadoFicha.PUBLICADO, null) } returns Result.success(memoria.copy(estado = EstadoFicha.PUBLICADO))
        val vm = crearViewModel()
        entrarComo(vm, admin)

        vm.revisar(memoria, EstadoFicha.PUBLICADO, null)
        advanceUntilIdle()

        coVerify { dao.guardarMuseos(listOf(memoria.copy(estado = EstadoFicha.PUBLICADO))) }
        coVerify { repo.avisar(null, "Revisión de ficha", any(), "museo:12", admin, listOf(2)) }
        coVerify { repo.avisar(Rol.CLIENTE, "Museo incorporado", any(), "museo:12", admin, any()) }
        avisos shouldContain "Ficha marcada como Publicado."
    }

    // Verifica  : que si ms-museos falla al revisar, se muestre su mensaje.
    @Test
    fun revisar_error_muestraElMensaje() = runTest(despachador) {
        coEvery { api.revisarMuseo(any(), any(), any()) } returns Result.failure(Exception("No existe el museo 99."))
        val vm = crearViewModel()
        entrarComo(vm, admin)

        vm.revisar(memoria.copy(id = 99), EstadoFicha.OBSERVADO, "Falta la foto")
        advanceUntilIdle()

        avisos shouldContain "No existe el museo 99."
    }

    // ------------------------------------------------------------------------------ Formulario de ficha

    // Llena el formulario de ficha con datos válidos.
    private fun llenarFicha(vm: ViewModel, codigo: String = "mus-013") {
        listOf("Nombre" to "Museo de Valparaíso", "País" to "Chile", "Ciudad" to "Valparaíso", "Clasificación" to "Historia",
            "Proyecto" to "Historia y Sociedad", "Descripción" to "Patrimonio del puerto.", "Latitud" to "-33,04",
            "Longitud" to "-71.61", "Enlace a la visita virtual" to "https://www.mhnv.gob.cl/", "Foto web (URL, opcional)" to "",
            "Código QR" to codigo).forEach { (k, v) -> vm.cambiarCampo(k, v, CAMPOS_FICHA) }
    }

    // Verifica  : que la ficha de la Investigadora se envíe, quede en revisión y se avise al Administrador.
    @Test
    fun guardarFicha_investigadora_quedaEnRevision_yAvisa() = runTest(despachador) {
        coEvery { api.guardarMuseo(any(), any()) } answers {
            Result.success(firstArg<Museo>().copy(id = 13, estado = EstadoFicha.EN_REVISION))
        }
        val vm = crearViewModel()
        entrarComo(vm, investigadora)
        vm.prepararFicha(null); advanceUntilIdle()
        llenarFicha(vm)

        vm.guardarFicha()
        advanceUntilIdle()

        coVerify { api.guardarMuseo(match { it.codigo == "MUS-013" && it.latitud == -33.04 && it.autorId == 2L }, investigadora) }
        coVerify { repo.avisar(Rol.ADMINISTRADOR, "Ficha por revisar", any(), "museo:13", investigadora, any()) }
        vm.pila.value.last() shouldBe Pantalla.Museo(13)
    }

    // Verifica  : que un formulario incompleto no se envíe y que un código QR ajeno se rechace.
    @Test
    fun guardarFicha_camposInvalidos_oCodigoRepetido() = runTest(despachador) {
        coEvery { dao.museoPorCodigo("MUS-004") } returns prado
        val vm = crearViewModel()
        entrarComo(vm, investigadora)

        vm.prepararFicha(null); advanceUntilIdle()
        vm.guardarFicha(); advanceUntilIdle()
        vm.form.value.error shouldBe "Revisa los campos marcados."

        llenarFicha(vm, codigo = "MUS-004")
        vm.guardarFicha(); advanceUntilIdle()
        vm.form.value.error shouldBe "Ese código ya es de «Museo del Prado»."
        coVerify(exactly = 0) { api.guardarMuseo(any(), any()) }
    }

    // Verifica  : que al editar, el formulario se llene con la ficha y no se pueda corregir una ficha ajena.
    @Test
    fun prepararFicha_llenaElFormulario_yNoEditaFichasAjenas() = runTest(despachador) {
        val ajena = memoria.copy(id = 20, autorId = 9, codigo = "MUS-020")
        coEvery { dao.museo(20) } returns ajena
        val vm = crearViewModel()
        entrarComo(vm, investigadora)

        vm.prepararFicha(20); advanceUntilIdle()
        vm.form.value.v("Nombre") shouldBe "Museo de la Memoria"

        vm.guardarFicha(); advanceUntilIdle()
        vm.form.value.error shouldBe "Solo puedes corregir tus fichas."
    }

    // ------------------------------------------------------------------------------ Productos y catálogo

    // Verifica  : que el Administrador cree un producto y se avise a los clientes; y que un error del servidor se muestre.
    @Test
    fun guardarProducto_nuevo_avisaALosClientes_yError() = runTest(despachador) {
        coEvery { api.guardarProducto(any()) } returns Result.success(luxometro.copy(id = 10)) andThen
            Result.failure(Exception("Ese código ya existe."))
        val vm = crearViewModel()
        entrarComo(vm, admin)
        vm.ir(Pantalla.FichaProducto(null))
        vm.prepararProducto(null); advanceUntilIdle()
        vm.editarForm { it.copy(categoria = Categoria.ARTICULO) }
        listOf("Nombre" to "Higrómetro digital", "Descripción" to "Mide la humedad de las salas.", "Precio (CLP)" to "29900",
            "Stock / cupos" to "8", "Peso en gramos (0 = digital)" to "200", "Código QR" to "prd-010")
            .forEach { (k, v) -> vm.cambiarCampo(k, v, CAMPOS_PRODUCTO) }

        vm.guardarProducto(); advanceUntilIdle()
        coVerify { repo.avisar(Rol.CLIENTE, "Nuevo producto", any(), "producto:10", admin, any()) }
        vm.pila.value.last() shouldBe Pantalla.Inicio                // Volvió a la pantalla anterior

        vm.guardarProducto(); advanceUntilIdle()
        vm.form.value.error shouldBe "Ese código ya existe."
    }

    // Verifica  : que el catálogo filtre por texto y por categoría, y que se pueda desactivar un producto.
    @Test
    fun catalogo_filtra_yAlternarActivo() = runTest(despachador) {
        val curso = Producto(1, "Curso de conservación", Categoria.CURSO, "Curso online.", 45_000, 20, 0, codigo = "CUR-001")
        every { dao.productos() } returns flowOf(listOf(curso, luxometro))
        coEvery { api.cambiarActivoProducto(6, false) } returns Result.success(luxometro.copy(activo = false))
        val vm = crearViewModel()
        backgroundScope.launch(UnconfinedTestDispatcher(testScheduler)) { vm.catalogo.collect {} }
        entrarComo(vm, admin)

        vm.busqueda.value = "lux"; advanceUntilIdle()
        vm.catalogo.value shouldBe listOf(luxometro)
        vm.busqueda.value = ""; vm.categoria.value = Categoria.CURSO; advanceUntilIdle()
        vm.catalogo.value shouldBe listOf(curso)

        vm.alternarActivo(luxometro); advanceUntilIdle()
        coVerify { dao.guardarProductos(listOf(luxometro.copy(activo = false))) }
    }

    // ------------------------------------------------------------------------------ Carrito y solicitudes

    // Verifica  : que no se agregue más de lo que hay en stock y que se pueda cambiar o quitar una cantidad.
    @Test
    fun carrito_agregar_cambiarCantidad_yQuitar() = runTest(despachador) {
        val vm = crearViewModel()
        entrarComo(vm, cliente)
        var resultado: Boolean? = null

        vm.agregar(luxometro, 6) { resultado = it }                  // Solo hay 5
        resultado shouldBe false
        avisos shouldContain "No hay stock suficiente (quedan 5)."

        vm.agregar(luxometro, 2) { resultado = it }; advanceUntilIdle()
        resultado shouldBe true
        coVerify { dao.guardarItem(ItemCarrito(3, 6, 2)) }

        val linea = LineaCarrito(6, "Luxómetro para salas", 64_900, 2, 5, 250, true)
        vm.cambiarCantidad(linea, 9)
        avisos shouldContain "Solo hay 5 unidades."
        vm.cambiarCantidad(linea, 3); advanceUntilIdle()
        coVerify { dao.guardarItem(ItemCarrito(3, 6, 3)) }
        vm.cambiarCantidad(linea, 0); advanceUntilIdle()
        coVerify { dao.quitarItem(3, 6) }
    }

    // Verifica  : el costo de envío según el destino, y que no se compre con el carrito vacío.
    @Test
    fun costoEnvio_yCarritoVacio() = runTest(despachador) {
        coEvery { dao.carritoActual(3) } returns emptyList()
        val vm = crearViewModel()
        entrarComo(vm, cliente)
        val lineas = listOf(LineaCarrito(6, "Luxómetro para salas", 64_900, 2, 5, 250, true))   // $129.800 y 500 g

        vm.costoEnvio(lineas) shouldBe 0                             // Nacional estándar: gratis desde $80.000
        vm.destino.value = Destino.INTERNACIONAL
        vm.costoEnvio(lineas) shouldBe 20_500                        // 14.000 + 6.500 × 1 kg

        vm.comprar(); advanceUntilIdle()
        avisos shouldContain "El carrito está vacío."
    }

    // Verifica  : que una consulta muy corta no se envíe y una válida llegue a ms-tienda y avise al Administrador.
    @Test
    fun pedirInformacion_validaYEnvia() = runTest(despachador) {
        val s = Solicitud(id = 5, usuarioId = 3, tipo = "Información", resumen = "Curso")
        coEvery { api.pedirInformacion(3, 6, any()) } returns Result.success(s)
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.pedirInformacion(luxometro, "hola")
        avisos shouldContain "Escribe tu consulta (mínimo 10 caracteres)."

        vm.pedirInformacion(luxometro, "¿Sirve para salas oscuras?"); advanceUntilIdle()
        coVerify { dao.guardarSolicitudes(listOf(s)) }
        coVerify { repo.avisar(Rol.ADMINISTRADOR, "Consulta por curso", any(), "solicitudes", cliente, any()) }
    }

    // Verifica  : que el Administrador cambie el estado de una solicitud y avise al cliente.
    @Test
    fun cambiarEstado_avisaAlCliente() = runTest(despachador) {
        val s = Solicitud(id = 2, usuarioId = 3, tipo = "Compra", resumen = "x")
        coEvery { api.cambiarEstadoSolicitud(2, EstadoSolicitud.ENVIADO) } returns Result.success(s.copy(estado = EstadoSolicitud.ENVIADO))
        val vm = crearViewModel()
        entrarComo(vm, admin)

        vm.cambiarEstado(s, EstadoSolicitud.ENVIADO); advanceUntilIdle()

        coVerify { dao.cambiarEstado(2, EstadoSolicitud.ENVIADO) }
        coVerify { repo.avisar(null, "Estado de tu pedido", any(), "solicitudes", admin, listOf(3)) }
    }

    // ------------------------------------------------------------------------------ Códigos QR

    // Verifica  : que un QR de museo encuentre la ficha en ms-museos y la guarde en el historial.
    @Test
    fun procesarQr_museo_encontrado() = runTest(despachador) {
        coEvery { api.museoPorCodigo("MUS-004") } returns Result.success(prado)
        coEvery { dao.registrarLectura(any()) } returns true
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.procesarQr(LectorQr.generar("museo", "MUS-004", "Museo del Prado")); advanceUntilIdle()

        val ok = vm.qr.value.shouldBeInstanceOf<EstadoQr.Ok>()
        ok.titulo shouldBe "Museo del Prado"
        ok.destino shouldBe Pantalla.Museo(4)
        ok.nueva shouldBe true
        vm.pila.value.last() shouldBe Pantalla.ResultadoQr
    }

    // Verifica  : que sin conexión un QR de producto se busque en la copia local.
    @Test
    fun procesarQr_producto_desdeLaCopiaLocal() = runTest(despachador) {
        coEvery { api.productoPorCodigo("PRD-006") } returns Result.failure(Exception("Sin conexión"))
        coEvery { dao.productoPorCodigo("PRD-006") } returns luxometro
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.procesarQr(LectorQr.generar("producto", "PRD-006", "Luxómetro")); advanceUntilIdle()

        vm.qr.value.shouldBeInstanceOf<EstadoQr.Ok>().destino shouldBe Pantalla.Producto(6)
    }

    // Verifica  : que un QR inválido o de una ficha inexistente muestre el error.
    @Test
    fun procesarQr_invalido_oNoRegistrado() = runTest(despachador) {
        coEvery { api.museoPorCodigo(any()) } returns Result.failure(Exception("No existe"))
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.procesarQr("no es un QR del museo"); advanceUntilIdle()
        vm.qr.value.shouldBeInstanceOf<EstadoQr.Error>().mensaje shouldBe "El QR no contiene un JSON válido."

        vm.procesarQr(LectorQr.generar("museo", "MUS-999", "Inexistente")); advanceUntilIdle()
        vm.qr.value.shouldBeInstanceOf<EstadoQr.Error>().mensaje shouldBe "El código MUS-999 no corresponde a ninguna ficha registrada."
    }

    // ------------------------------------------------------------------------------ Avisos y perfil

    // Verifica  : que al tocar un aviso se marque como leído y se abra su pantalla.
    @Test
    fun leerAviso_marcaLeido_yAbreSuPantalla() = runTest(despachador) {
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.leer(Notificacion(id = 5, usuarioId = 3, titulo = "Museo incorporado", mensaje = "Ya está en el mapa.", destino = "mapa"))
        advanceUntilIdle()

        coVerify { dao.marcarLeida(3, 5) }
        vm.pila.value.last() shouldBe Pantalla.Mapa
    }

    // Verifica  : que el Administrador no envíe avisos vacíos y que uno válido llegue a los perfiles.
    @Test
    fun enviarAviso_validaYEnvia() = runTest(despachador) {
        val vm = crearViewModel()
        entrarComo(vm, admin)

        vm.enviarAviso(Rol.CLIENTE, " ", "Mensaje")
        avisos shouldContain "Completa título y mensaje."

        vm.enviarAviso(Rol.CLIENTE, " Nuevo curso ", " Ya disponible. "); advanceUntilIdle()
        coVerify { repo.avisar(Rol.CLIENTE, "Nuevo curso", "Ya disponible.", "catalogo", admin, any()) }
        avisos shouldContain "Aviso enviado a 1 perfil(es)."
    }

    // Verifica  : que el perfil valide el nombre y guarde lo que responde ms-usuarios.
    @Test
    fun guardarPerfil_validaYGuarda() = runTest(despachador) {
        val nuevo = cliente.copy(nombre = "Cliente Nuevo", avatar = "🏺")
        coEvery { api.guardarPerfil(any()) } returns Result.success(nuevo)
        val vm = crearViewModel()
        entrarComo(vm, cliente)

        vm.guardarPerfil("a", "🏺", true, false, "es")
        avisos shouldContain "Nombre: Escribe al menos 3 caracteres"

        vm.guardarPerfil(" Cliente Nuevo ", "🏺", true, false, "es"); advanceUntilIdle()
        coVerify { api.guardarPerfil(match { it.nombre == "Cliente Nuevo" }) }
        coVerify { dao.guardarUsuario(nuevo) }
        avisos shouldContain "Perfil guardado ✓"
    }

    // Verifica  : que el Administrador no se desactive a sí mismo y que un error del servidor se muestre.
    @Test
    fun alternarCuenta_propia_oError() = runTest(despachador) {
        coEvery { api.cambiarActivoUsuario(3, false) } returns Result.failure(Exception("No existe el usuario 3."))
        val vm = crearViewModel()
        entrarComo(vm, admin)

        vm.alternarCuenta(admin)
        avisos shouldContain "No puedes desactivar tu propia cuenta."

        vm.alternarCuenta(cliente); advanceUntilIdle()
        avisos shouldContain "No existe el usuario 3."
    }
}
