package br.com.selebi.app.funcionalidade.execucao

import android.app.Activity
import android.content.Context
import android.net.Uri
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.activity.compose.LocalActivityResultRegistryOwner
import androidx.activity.result.ActivityResultRegistry
import androidx.activity.result.ActivityResultRegistryOwner
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performSemanticsAction
import androidx.compose.ui.test.performTouchInput
import androidx.core.app.ActivityOptionsCompat
import androidx.core.content.FileProvider
import androidx.lifecycle.Lifecycle
import br.com.selebi.app.navegacao.AppSelebi
import br.com.selebi.app.navegacao.RotaExecucao
import br.com.selebi.app.nucleo.LocalNucleo
import br.com.selebi.app.nucleo.NucleoDeTeste
import br.com.selebi.app.nucleo.design.tema.SelebiTema
import br.com.selebi.app.nucleo.itemDeTeste
import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.rede.LugarDaVisitaDto
import br.com.selebi.app.nucleo.rede.UsinaDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.rules.ExternalResource
import org.junit.rules.RuleChain
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import java.io.File
import java.time.Duration

/**
 * A tela de verdade, com o dedo de mentira. O [ExecucaoViewModelTest] prova a
 * regra por dentro; aqui se prova que ela chega à tela: o toque que passa pelo
 * botão, a câmera do celular abrindo e o aviso de chegada levando ao "Cheguei".
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi", shadows = [EnderecoDoArquivo::class])
class ExecucaoTelaTest {
    private val teste = NucleoDeTeste()
    private val regra = createAndroidComposeRule<ComponentActivity>()

    /** O banco fecha por último, depois da tela. */
    @get:Rule
    val ordemDasRegras: RuleChain = RuleChain.outerRule(object : ExternalResource() {
        override fun after() = teste.fechar()
    }).around(regra)

    /** O aplicativo de câmera do celular: bate a foto na hora e volta. */
    private class Camera : ActivityResultRegistryOwner {
        var aberturas = 0
        override val activityResultRegistry = object : ActivityResultRegistry() {
            override fun <I, O> onLaunch(requestCode: Int, contract: ActivityResultContract<I, O>, input: I, options: ActivityOptionsCompat?) {
                aberturas++
                dispatchResult(requestCode, Activity.RESULT_OK, null)
            }
        }
    }

    private val camera = Camera()

    private fun abrirExecucao() = regra.setContent {
        CompositionLocalProvider(LocalNucleo provides teste.nucleo, LocalActivityResultRegistryOwner provides camera) {
            SelebiTema { ExecucaoTela(RotaExecucao("os1"), aoFechar = {}, aoVoltarParaLista = {}) }
        }
    }

    private fun aparece(texto: String) = regra.onAllNodesWithText(texto, substring = true).fetchSemanticsNodes().isNotEmpty()
    private fun ate(texto: String) = regra.waitUntil("aparecer \"$texto\"", 10_000) { aparece(texto) }

    /** O relógio do celular só anda quando o teste manda. */
    private fun passar(ms: Long) {
        shadowOf(Looper.getMainLooper()).idleFor(Duration.ofMillis(ms))
        regra.waitForIdle()
    }

    /** Até acontecer ou o tempo acabar, sem olhar para a tela. */
    private fun esperar(limiteMs: Long, aconteceu: () -> Boolean) {
        val fim = System.nanoTime() + limiteMs * 1_000_000
        while (!aconteceu() && System.nanoTime() < fim) {
            Thread.sleep(10)
            shadowOf(Looper.getMainLooper()).idle()
        }
    }

    // --- passar sozinho ---------------------------------------------------------------

    @Test
    fun `tocar no sim termina o item, avisa na barra e leva ao proximo`() {
        teste.gravar(itemDeTeste("a"), itemDeTeste("b"))
        abrirExecucao()
        ate("Item a")
        regra.onNodeWithText("Sim").performClick()
        ate("indo para o item 2")
        assertEquals("ainda no mesmo item", true, aparece("Item a"))
        passar(Roteiro.PAUSA_DO_AVANCO_MS + 100L)
        ate("Item b")
        assertEquals(false, aparece("Item a"))
    }

    @Test
    fun `encostar em qualquer lugar da tela durante a pausa segura o item`() {
        teste.gravar(itemDeTeste("a"), itemDeTeste("b"))
        abrirExecucao()
        ate("Item a")
        regra.onNodeWithText("Sim").performClick()
        ate("indo para o item 2")
        regra.onNodeWithText("Item a").performTouchInput { click() }
        passar(5_000)
        assertEquals(true, aparece("Item a"))
        assertEquals(false, aparece("indo para"))
    }

    @Test
    fun `apertar proximo durante a pausa vai para onde a barra disse`() {
        teste.gravar(itemDeTeste("a"), itemDeTeste("b", feito = true), itemDeTeste("z"))
        abrirExecucao()
        ate("Item a")
        regra.onNodeWithText("Sim").performClick()
        ate("indo para o item 3")
        regra.onNodeWithText("Próximo").performClick()
        regra.waitUntil("sair do item a", 10_000) { !aparece("Item a") }
        assertEquals(true, aparece("Item z"))
    }

    // --- a câmera ----------------------------------------------------------------------

    private fun fotosGuardadas() = runBlocking { teste.banco.pendentes().todos().size }

    @Test
    fun `um toque em tirar foto abre a camera quantas vezes o item pede`() {
        teste.gravar(itemDeTeste("f", tipo = "foto", fotos = 3), itemDeTeste("b"))
        abrirExecucao()
        ate("A câmera abre de novo sozinha")
        regra.onNodeWithText("Tirar foto").performClick()
        ate("Item cumprido")
        passar(5_000)
        assertEquals(3, camera.aberturas)
        assertEquals(3, fotosGuardadas())
        assertEquals("a foto não passa de item sozinha", true, aparece("Item f"))
    }

    @Test
    fun `com outro aplicativo na frente a camera nao abre por cima`() {
        teste.gravar(itemDeTeste("f", tipo = "foto", fotos = 2), itemDeTeste("b"))
        val guardar = CompletableDeferred<Unit>()
        teste.fotos.antes = { guardar.await() }
        abrirExecucao()
        ate("Tirar foto")
        regra.onNodeWithText("Tirar foto").performClick()
        regra.activityRule.scenario.moveToState(Lifecycle.State.STARTED)
        guardar.complete(Unit)
        // Sem a tela à frente o teste não consegue olhar para ela: espera pelo banco.
        esperar(5_000) { fotosGuardadas() == 1 }
        assertEquals("a foto foi guardada", 1, fotosGuardadas())
        esperar(500) { camera.aberturas > 1 }
        assertEquals(1, camera.aberturas)
    }

    // --- o aviso de chegada --------------------------------------------------------------

    private val cheguei = "Cheguei · iniciar atendimento"

    /** O app aberto na lista, com o técnico a caminho da "os1". */
    private fun abrirApp(
        usina: UsinaDto? = UsinaDto("us1", "Usina de teste", 5.0, -10.9115, -37.0514),
        visitaAnterior: LugarDaVisitaDto? = null,
    ) {
        teste.gravar(itemDeTeste("a"), status = "em_deslocamento", usina = usina, visitaAnterior = visitaAnterior)
        regra.setContent { AppSelebi(teste.nucleo) }
        regra.waitUntil("o rastreio ligar", 10_000) {
            regra.waitForIdle()
            teste.nucleo.rastreador.ativo.value != null
        }
    }

    private fun gps(latitude: Double) {
        val rastreador = teste.nucleo.rastreador
        rastreador.chegou(rastreador.ativo.value!!, Coordenada(latitude, -37.0514), 8f, 0f, 0)
    }

    @Test
    fun `tocar no aviso de chegada abre direto no botao cheguei, com o lembrete`() {
        abrirApp()
        gps(-10.9115)
        teste.nucleo.push.abrirOs("os1")
        ate(cheguei)
        ate("Você está no local do cliente")

        // Lendo um item antes de começar, o aviso traz de volta para a chegada.
        regra.onNodeWithContentDescription("Todos os itens").performClick()
        ate("Item a")
        // A folha é outra janela, onde o toque de mentira não acerta o lugar: aciona a linha direto.
        regra.onNodeWithText("Item a", substring = true).performSemanticsAction(SemanticsActions.OnClick)
        regra.waitUntil("sair da chegada", 10_000) { !aparece(cheguei) }
        teste.nucleo.push.abrirOs("os1")
        ate(cheguei)
    }

    @Test
    fun `sem usina, a visita anterior diz onde e, e o aviso leva ao cheguei do mesmo jeito`() {
        abrirApp(usina = null, visitaAnterior = LugarDaVisitaDto(-10.9115, -37.0514))
        gps(-10.9115)
        teste.nucleo.push.abrirOs("os1")
        ate(cheguei)
        ate("Você está no local do cliente")
        assertEquals("sem prova, a rota não vai por ali", false, aparece(rotaPelaVisita))
    }

    private val rotaPelaVisita = "A Rota leva ao local da última visita"

    @Test
    fun `a rota abre o mapa no lugar da visita anterior com prova, e a tela avisa`() {
        abrirApp(usina = null, visitaAnterior = LugarDaVisitaDto(-10.9115, -37.0514, valeParaRota = true))
        gps(-10.9115)
        teste.nucleo.push.abrirOs("os1")
        ate(cheguei)
        ate(rotaPelaVisita)
        regra.onNodeWithText("Rota").performSemanticsAction(SemanticsActions.OnClick)
        val aberto = shadowOf(regra.activity).nextStartedActivity?.data
        assertEquals("-10.9115,-37.0514", aberto?.getQueryParameter("destination"))
    }

    @Test
    fun `aviso comum de OS continua abrindo o detalhe`() {
        abrirApp()
        gps(-10.99)
        teste.nucleo.push.abrirOs("os1")
        ate("Cheguei no local")
        assertEquals(false, aparece(cheguei))
        assertEquals(false, aparece("do cliente"))
    }
}

/**
 * O endereço que o app entrega à câmera. O `FileProvider` só separa pasta com "/":
 * no Windows, onde estes testes rodam, ele não acha a pasta que o app declarou.
 */
@Implements(FileProvider::class)
internal class EnderecoDoArquivo {
    companion object {
        @JvmStatic
        @Implementation
        fun getUriForFile(contexto: Context, autoridade: String, arquivo: File): Uri = Uri.fromFile(arquivo)
    }
}
