package br.com.selebi.app.nucleo.dados

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import br.com.selebi.app.funcionalidade.estoque.ContagemViewModel
import br.com.selebi.app.nucleo.arquivos.ArquivosOs
import br.com.selebi.app.nucleo.arquivos.PastasApp
import br.com.selebi.app.nucleo.arquivos.ProcessadorFotosAndroid
import br.com.selebi.app.nucleo.banco.SelebiBanco
import br.com.selebi.app.nucleo.modelo.ItemEstoque
import br.com.selebi.app.nucleo.rastreio.EnvioPosicoes
import br.com.selebi.app.nucleo.rastreio.EstadoRastreio
import br.com.selebi.app.nucleo.rastreio.MemoriaRastreio
import br.com.selebi.app.nucleo.rastreio.MotorRastreio
import br.com.selebi.app.nucleo.rastreio.Rastreador
import br.com.selebi.app.nucleo.rede.EmpresaDto
import br.com.selebi.app.nucleo.rede.EuResposta
import br.com.selebi.app.nucleo.rede.EventosSessao
import br.com.selebi.app.nucleo.rede.ExecutorApi
import br.com.selebi.app.nucleo.rede.LoginResposta
import br.com.selebi.app.nucleo.rede.ModuloRede
import br.com.selebi.app.nucleo.rede.PortadorToken
import br.com.selebi.app.nucleo.rede.UsuarioDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

/**
 * O que sobrevive quando a sessão acaba: a fila (ver `FilaEnvioTest`) e a contagem
 * do estoque pela metade. As duas são da pessoa, e só ela as reencontra.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class SessaoContagemTest {

    private class NaMemoria : DataStore<Preferences> {
        private val estado = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = estado
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(estado.value).also { estado.value = it }
    }

    private class Cofre : CofreSessao {
        var salva: SessaoSalva? = null
        override suspend fun ler() = salva
        override suspend fun salvar(sessao: SessaoSalva) { salva = sessao }
        override suspend fun apagar() { salva = null }
    }

    private val json = ModuloRede.json()
    private val api = ApiFalsa()
    private val eventos = EventosSessao()
    private val preferencias = PreferenciasApp(NaMemoria())
    private val escopo = CoroutineScope(SupervisorJob() + Dispatchers.Unconfined)
    private var agendamentos = 0
    private lateinit var banco: SelebiBanco
    private lateinit var sessao: SessaoRepository
    private lateinit var estoque: EstoqueRepository

    private val item = ItemEstoque("e1", "Conector MC4 (par)", "par", 54.0)

    private fun usuario(id: String, provisoria: Boolean = false) =
        UsuarioDto(id, "Pessoa $id", "52998224725", papel = "estoque", deveTrocarSenha = provisoria, empresa = EmpresaDto("emp", "BB Soluções"))

    private fun entrarComo(id: String, provisoria: Boolean = false) = runBlocking {
        api.aoEntrar = { LoginResposta("token-$id", "2027-01-01T00:00:00.000Z", usuario(id, provisoria)) }
        assertTrue(sessao.entrar("52998224725", "senha-de-teste") is br.com.selebi.app.nucleo.rede.Resultado.Ok)
    }

    private fun contagem() = runBlocking { estoque.contagem.first() }

    /** O servidor disse que a sessão não vale mais, e o app terminou de limpar o que era dela. */
    private suspend fun aSessaoVenceu() {
        eventos.avisarExpirou()
        withTimeout(10_000) { sessao.estado.first { it is EstadoSessao.Deslogado } }
    }

    @Before
    fun montar() {
        Dispatchers.setMain(Dispatchers.Unconfined)
        val contexto = RuntimeEnvironment.getApplication()
        banco = Room.inMemoryDatabaseBuilder(contexto, SelebiBanco::class.java).allowMainThreadQueries().build()
        val arquivos = ArquivosOs(PastasApp(contexto.filesDir.path, contexto.cacheDir.path), ProcessadorFotosAndroid(contexto))
        val executor = ExecutorApi(json)
        val copia = CopiaLocal(banco, banco.ordens(), banco.pendentes(), arquivos, json)
        val fila = FilaEnvio(banco, banco.pendentes(), banco.ordens(), banco.avisos(), copia, api, executor, arquivos, json) { agendamentos++ }
        val rastreador = Rastreador(
            object : MemoriaRastreio {
                override fun ler(): EstadoRastreio? = null
                override fun salvar(estado: EstadoRastreio) = Unit
                override fun apagar() = Unit
            },
            object : Localizacao {
                override fun temPermissao() = false
                override suspend fun atual(limiteMs: Long): Ponto? = null
            },
            object : MotorRastreio {
                override fun ligar(estado: EstadoRastreio, primeiro: Ponto?) = Unit
                override fun desligar() = Unit
            },
        )
        runBlocking { preferencias.lembrarEmpresa(EmpresaLembrada("emp", "BB Soluções", "exemplo2026")) }
        sessao = SessaoRepository(
            api, executor, Cofre(), preferencias, PortadorToken(), banco, banco.ordens(), banco.avisos(), fila,
            EnvioPosicoes(banco.posicoes(), api, executor), rastreador, eventos, escopo,
        )
        estoque = EstoqueRepository(api, executor, preferencias, fila, sessao, json)
    }

    @After
    fun desmontar() {
        escopo.cancel()
        banco.close()
        Dispatchers.resetMain()
    }

    @Test
    fun `a contagem pela metade espera a mesma pessoa voltar`() = runBlocking {
        entrarComo("u1")
        estoque.guardarContagem(ContagemGuardada("c1", listOf(LinhaContada("e1", "50", em = 1_000))))

        aSessaoVenceu()

        entrarComo("u1")
        assertEquals("c1", contagem().idCliente)
        assertEquals("50", contagem().linhas.single().contado)
    }

    @Test
    fun `outra pessoa neste celular comeca a contagem do zero`() = runBlocking {
        entrarComo("u1")
        estoque.guardarContagem(ContagemGuardada("c1", listOf(LinhaContada("e1", "50"))))
        aSessaoVenceu()
        entrarComo("u2")
        assertTrue(contagem().linhas.isEmpty())
    }

    @Test
    fun `trocar a senha provisoria poe a fila para andar`() = runBlocking {
        entrarComo("u1", provisoria = true)
        val antes = agendamentos
        api.aoTrocarSenha = { EuResposta(usuario("u1")) }
        sessao.trocarSenha("provisoria", "nova-senha")
        assertEquals(antes + 1, agendamentos)
    }

    @Test
    fun `cada numero contado guarda a hora, e dois toques em fechar mandam uma contagem so`() = runBlocking {
        entrarComo("u1")
        val vm = ContagemViewModel(estoque, escopo)
        vm.somar(item)
        // Digitando depressa: cada letra parte do que já está na tela, e a última vale.
        listOf("1", "12", "125").forEach { vm.definir("e1", it) }
        assertEquals("125", contagem().linhas.single().contado)
        assertNotNull(contagem().linhas.single().em)

        var enviadas = 0
        vm.enviar { enviadas++ }
        vm.enviar { enviadas++ }
        val fila = banco.pendentes().todos()
        assertEquals(1, fila.size)
        val pedido = json.decodeFromString(br.com.selebi.app.nucleo.rede.ContagemPedido.serializer(), fila.single().corpoJson)
        assertEquals(125.0, pedido.linhas.single().contado, 0.0)
        assertNotNull(pedido.linhas.single().contadoEm)
        assertNull("o relógio de agora só entra na hora de mandar", pedido.enviadoEm)
        assertEquals(1, enviadas)
        assertTrue("a próxima começa vazia", contagem().linhas.isEmpty())
    }
}
