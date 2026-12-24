package br.com.selebi.app.funcionalidade.execucao

import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.viewModelScope
import br.com.selebi.app.navegacao.RotaExecucao
import br.com.selebi.app.nucleo.NucleoDeTeste
import br.com.selebi.app.nucleo.itemDeTeste
import br.com.selebi.app.nucleo.modelo.ItemChecklist
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.Resposta
import br.com.selebi.app.nucleo.plataforma.OrigemFoto
import br.com.selebi.app.nucleo.rede.ItemChecklistDto
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExecutorCoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.File
import java.util.concurrent.Executors

/**
 * O que a execução faz sozinha: passar para o próximo item depois do toque e
 * abrir a câmera de novo enquanto falta foto. E, principalmente, quando ela
 * **não** faz: com a pessoa mexendo na tela, ou antes de a resposta e a foto
 * estarem guardadas.
 *
 * O banco é o de verdade, com as threads dele; por isso a pausa é curta e os
 * testes esperam o estado mudar, em vez de adiantar o relógio.
 */
@OptIn(ExperimentalCoroutinesApi::class)
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ExecucaoViewModelTest {

    private lateinit var principal: ExecutorCoroutineDispatcher
    private lateinit var escopo: CoroutineScope
    private lateinit var teste: NucleoDeTeste
    private lateinit var vm: ExecucaoViewModel
    private val nucleo get() = teste.nucleo
    private val eventos = Channel<EventoExecucao>(Channel.UNLIMITED)
    private val passosMostrados = mutableListOf<Int>()

    @Before
    fun montar() {
        // Uma thread só, como a da tela.
        principal = Executors.newSingleThreadExecutor().asCoroutineDispatcher()
        Dispatchers.setMain(principal)
        escopo = CoroutineScope(SupervisorJob() + principal)
        teste = NucleoDeTeste()
    }

    @After
    fun desmontar() {
        // Espera quem ainda está terminando: devolver a thread da tela com alguém a usá-la estoura.
        runBlocking {
            listOfNotNull(if (::vm.isInitialized) vm.viewModelScope else null, escopo, nucleo.escopo)
                .forEach { it.coroutineContext.job.cancelAndJoin() }
        }
        teste.fechar()
        Dispatchers.resetMain()
        principal.close()
    }

    // --- montagem ---------------------------------------------------------------

    private fun item(id: String, tipo: String = "sim_nao", fotos: Int = 0, feito: Boolean = false) = itemDeTeste(id, tipo, fotos, feito)

    private fun abrir(
        vararg itens: ItemChecklistDto,
        pausaMs: Long = 150,
        tocado: String? = null,
        salvo: SavedStateHandle = SavedStateHandle(),
        status: String = "em_andamento",
        no: Int = 1,
    ) = runBlocking {
        teste.gravar(*itens, status = status)
        vm = ExecucaoViewModel(
            RotaExecucao("os1", tocado), salvo, nucleo.ordens, nucleo.execucao, nucleo.arquivos, nucleo.sessao,
            nucleo.conectividade, nucleo.miniaturas, escopoDoApp = nucleo.escopo, pausaDoAvancoMs = pausaMs,
        )
        escopo.launch { vm.estado.collect { e -> if (e.ordem != null) passosMostrados += e.passo } }
        escopo.launch { vm.mensagens.collect { eventos.send(it) } }
        ate { it.ordem != null && it.passo == no }
        Unit
    }

    /** Na thread da tela, como um toque de verdade. */
    private suspend fun naTela(bloco: () -> Unit) = withContext(principal) { bloco() }

    private suspend fun ate(condicao: (ExecucaoEstado) -> Boolean): ExecucaoEstado =
        withTimeoutOrNull(5_000) { vm.estado.first(condicao) } ?: throw AssertionError("não chegou lá; parou em ${vm.estado.value}")

    private val ordem: Ordem get() = vm.estado.value.ordem!!
    private fun naOrdem(id: String): ItemChecklist = ordem.checklist.first { it.id == id }
    private fun respondido(e: ExecucaoEstado, id: String) = e.ordem!!.checklist.first { it.id == id }.concluido

    private suspend fun evento(limiteMs: Long = 10_000) = withTimeoutOrNull(limiteMs) { eventos.receive() }

    private fun foto(): OrigemFoto {
        val arquivo = File.createTempFile("camera", ".jpg").apply { writeBytes(byteArrayOf(9)) }
        return OrigemFoto(arquivo.path, temporaria = true)
    }

    private val sim = Resposta.Marcado(true)
    private val nao = Resposta.Marcado(false)

    // --- onde a tela abre -----------------------------------------------------------

    @Test
    fun `abre no primeiro item que falta, sem piscar a chegada`() {
        abrir(item("a", feito = true), item("b", feito = true), item("c"), no = 3)
        assertEquals(setOf(3), passosMostrados.toSet())
    }

    @Test
    fun `abre no item que a pessoa tocou no checklist`() = abrir(item("a"), item("b"), item("c"), tocado = "b", no = 2)

    @Test
    fun `antes de comecar, abre na chegada`() = abrir(item("a"), status = "em_deslocamento", no = 0)

    @Test
    fun `celular que matou o app com a camera aberta volta onde estava`() =
        abrir(item("a"), item("b"), item("c"), salvo = SavedStateHandle(mapOf("passo" to 3)), no = 3)

    // --- passar sozinho -----------------------------------------------------------

    @Test
    fun `o toque que termina o item avisa na barra e passa para o proximo`() = runBlocking {
        abrir(item("a"), item("b"), item("c"))
        naTela { vm.responder(naOrdem("a"), sim) }

        val esperando = ate { it.avancando != null }
        assertEquals("a tela ainda não saiu", 1, esperando.passo)
        assertEquals("b", (esperando.avancando as Passo.Item).itemId)

        val depois = ate { it.passo == 2 && it.avancando == null }
        assertTrue("a resposta ficou guardada", respondido(depois, "a"))
    }

    @Test
    fun `mexer na tela durante a pausa segura o item, e consertar o toque errado passa`() = runBlocking {
        abrir(item("a"), item("b"), pausaMs = 400)
        naTela { vm.responder(naOrdem("a"), sim) }
        ate { it.avancando != null }
        naTela { vm.mexeu() }
        delay(700)
        assertEquals(1, vm.estado.value.passo)
        assertNull(vm.estado.value.avancando)

        naTela { vm.responder(naOrdem("a"), nao) }
        val depois = ate { it.passo == 2 }
        assertEquals(nao, depois.ordem!!.checklist.first { it.id == "a" }.valor)
    }

    @Test
    fun `quem mexe antes de a resposta ser guardada tambem fica`() = runBlocking {
        abrir(item("a"), item("b"))
        naTela {
            vm.responder(naOrdem("a"), sim)
            vm.mexeu()
        }
        ate { respondido(it, "a") }
        delay(400)
        assertEquals(1, vm.estado.value.passo)
        assertNull(vm.estado.value.avancando)
    }

    @Test
    fun `corrigir um item antigo fica nele`() = runBlocking {
        abrir(item("a"), item("b"), item("c"))
        naTela { vm.responder(naOrdem("a"), sim) }
        ate { it.passo == 2 }
        naTela { vm.anterior() }
        ate { it.passo == 1 }
        naTela { vm.responder(naOrdem("a"), nao) }
        ate { it.ordem!!.checklist.first { i -> i.id == "a" }.valor == nao }
        delay(400)
        assertEquals(1, vm.estado.value.passo)
    }

    @Test
    fun `o botao proximo na pausa vai para onde a barra disse`() = runBlocking {
        abrir(item("a"), item("b", feito = true), item("c"), pausaMs = 5_000)
        naTela { vm.responder(naOrdem("a"), sim) }
        ate { it.avancando != null }
        // O dedo encosta (e para a contagem) antes de o botão receber o toque.
        naTela {
            vm.mexeu()
            vm.proximo()
        }
        assertEquals("c", (ate { it.passo == 3 }.passoAtual as Passo.Item).itemId)
        // Dali para a frente, um passo de cada vez.
        naTela { vm.proximo() }
        ate { it.passo == 4 }
        Unit
    }

    @Test
    fun `quem ficou no item e mexeu nele vai com o proximo para o item seguinte`() = runBlocking {
        abrir(item("a"), item("b", feito = true), item("c"), pausaMs = 5_000)
        naTela { vm.responder(naOrdem("a"), sim) }
        ate { it.avancando != null }
        naTela { vm.mexeu() }
        // Este já é outro toque, com a barra sem dizer nada.
        naTela {
            vm.mexeu()
            vm.proximo()
        }
        assertEquals("b", (ate { it.passo != 1 }.passoAtual as Passo.Item).itemId)
    }

    @Test
    fun `o leitor de tela aciona o proximo sem encostar, e tambem vai para onde a barra disse`() = runBlocking {
        abrir(item("a"), item("b", feito = true), item("c"), pausaMs = 5_000)
        naTela { vm.responder(naOrdem("a"), sim) }
        ate { it.avancando != null }
        naTela { vm.proximo() }
        assertEquals("c", (ate { it.passo != 1 }.passoAtual as Passo.Item).itemId)
    }

    // --- a câmera que abre de novo ---------------------------------------------------

    @Test
    fun `a camera abre de novo ate a ultima foto, sempre depois de guardar`() = runBlocking {
        abrir(item("f", tipo = "foto", fotos = 2), item("b"))
        naTela { vm.fotoTirada("f", foto()) }
        assertEquals(EventoExecucao.AbrirCamera("f"), evento())
        assertEquals("a primeira já está na fila", 1, teste.banco.pendentes().todos().size)

        naTela { vm.fotoTirada("f", foto()) }
        val depois = ate { respondido(it, "f") }
        assertEquals(2, depois.ordem!!.fotosDo("f").size)
        assertNull("não falta mais nenhuma", evento(500))
        assertEquals("a foto não passa de item sozinha", 1, vm.estado.value.passo)
    }

    @Test
    fun `tocar na tela, ir para outro item ou desistir da camera acaba a sequencia`() = runBlocking {
        abrir(item("f", tipo = "foto", fotos = 5), item("b"))
        naTela {
            vm.fotoTirada("f", foto())
            vm.mexeu()
        }
        ate { it.ordem!!.fotosDo("f").size == 1 && it.preparandoFoto == null }
        naTela {
            vm.fotoTirada("f", foto())
            vm.irPara(2)
        }
        ate { it.ordem!!.fotosDo("f").size == 2 && it.preparandoFoto == null }
        naTela { vm.fotoTirada("f", null) }
        assertNull(evento(500))
    }

    @Test
    fun `foto avulsa nao chama a camera de novo`() = runBlocking {
        abrir(item("f", tipo = "foto", fotos = 2), item("b"))
        naTela { vm.fotoTirada(null, foto()) }
        ate { it.ordem!!.anexos.size == 1 && it.preparandoFoto == null }
        assertNull(evento(300))
    }

    @Test
    fun `foto que nao abre avisa logo, sem esperar o gps nem chamar a camera`() = runBlocking {
        abrir(item("f", tipo = "foto", fotos = 2), item("b"))
        teste.gps.demora = 4_000
        // Só falha com o GPS já trabalhando: é ele que não pode segurar o aviso.
        teste.fotos.antes = { withTimeoutOrNull(2_000) { teste.gps.chamado.await() } }
        teste.fotos.abre = false
        naTela { vm.fotoTirada("f", foto()) }
        val aviso = evento(2_000)
        assertTrue("$aviso", aviso is EventoExecucao.Mensagem)
        assertEquals("o GPS tinha começado", 1, teste.gps.limites.size)
        assertNull(evento(300))
    }

    @Test
    fun `ponto velho nao serve para as outras fotos, e gps mudo nao segura a camera`() = runBlocking {
        abrir(item("f", tipo = "foto", fotos = 5), item("b"))
        teste.gps.recente = false
        repeat(2) {
            naTela { vm.fotoTirada("f", foto()) }
            assertEquals(EventoExecucao.AbrirCamera("f"), evento())
        }
        // O GPS achou o lugar: a foto seguinte já aproveita.
        teste.gps.recente = true
        repeat(2) {
            naTela { vm.fotoTirada("f", foto()) }
            assertEquals(EventoExecucao.AbrirCamera("f"), evento())
        }
        assertEquals(listOf(4_000L, 1_000L, 1_000L), teste.gps.limites)
    }

    @Test
    fun `o gps e lido junto com a foto, e uma vez so para as seguidas`() = runBlocking {
        abrir(item("f", tipo = "foto", fotos = 3), item("b"))
        var juntos = false
        teste.fotos.antes = { juntos = withTimeoutOrNull(2_000) { teste.gps.chamado.await() } != null }
        naTela { vm.fotoTirada("f", foto()) }
        assertEquals(EventoExecucao.AbrirCamera("f"), evento())
        assertTrue("o GPS começou antes de a foto ficar pronta", juntos)

        naTela { vm.fotoTirada("f", foto()) }
        assertEquals(EventoExecucao.AbrirCamera("f"), evento())
        assertEquals(1, teste.gps.limites.size)
        val guardadas = teste.banco.pendentes().todos().map { it.corpoJson }
        assertEquals(2, guardadas.size)
        assertFalse("as duas com o lugar", guardadas.any { "latitude" !in it })
    }
}
