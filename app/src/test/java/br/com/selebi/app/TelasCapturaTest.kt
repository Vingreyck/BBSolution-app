package br.com.selebi.app

import br.com.selebi.app.funcionalidade.execucao.Roteiro
import br.com.selebi.app.funcionalidade.execucao.Passo
import br.com.selebi.app.nucleo.dados.LinhaContada
import br.com.selebi.app.nucleo.dados.ContagemGuardada
import br.com.selebi.app.funcionalidade.estoque.EstadoContagem
import br.com.selebi.app.funcionalidade.estoque.ContagemConteudo
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import br.com.selebi.app.amostras.Amostras
import br.com.selebi.app.funcionalidade.acesso.CadastroConteudo
import br.com.selebi.app.funcionalidade.acesso.CadastroEnviadoTela
import br.com.selebi.app.funcionalidade.acesso.CadastroEstado
import br.com.selebi.app.funcionalidade.acesso.EmpresaConteudo
import br.com.selebi.app.funcionalidade.acesso.EmpresaEstado
import br.com.selebi.app.funcionalidade.acesso.LoginConteudo
import br.com.selebi.app.funcionalidade.acesso.LoginEstado
import br.com.selebi.app.funcionalidade.agenda.AgendaConteudo
import br.com.selebi.app.funcionalidade.agenda.AgendaEstado
import br.com.selebi.app.funcionalidade.agenda.DiaDaSemana
import br.com.selebi.app.funcionalidade.equipe.EquipeConteudo
import br.com.selebi.app.funcionalidade.equipe.EquipeEstado
import br.com.selebi.app.amostras.AmostrasCampo
import br.com.selebi.app.amostras.AmostrasExecucao
import br.com.selebi.app.funcionalidade.campo.EmCampoConteudo
import br.com.selebi.app.funcionalidade.campo.EmCampoEstado
import br.com.selebi.app.funcionalidade.execucao.AcoesExecucao
import br.com.selebi.app.funcionalidade.execucao.Camada
import br.com.selebi.app.funcionalidade.execucao.ExecucaoConteudo
import br.com.selebi.app.funcionalidade.execucao.ExecucaoEstado
import br.com.selebi.app.funcionalidade.execucao.FormConclusao
import br.com.selebi.app.funcionalidade.ordens.AcoesDetalhe
import br.com.selebi.app.funcionalidade.ordens.OrdemDetalheConteudo
import br.com.selebi.app.funcionalidade.ordens.OrdemDetalheEstado
import br.com.selebi.app.funcionalidade.ordens.OrdensConteudo
import br.com.selebi.app.funcionalidade.ordens.OrdensEstado
import br.com.selebi.app.funcionalidade.perfil.PerfilConteudo
import br.com.selebi.app.nucleo.design.componentes.TipoAviso
import br.com.selebi.app.funcionalidade.acesso.AvisoTela
import br.com.selebi.app.nucleo.design.tema.SelebiTema
import br.com.selebi.app.nucleo.modelo.AnexoOs
import br.com.selebi.app.nucleo.modelo.AvisoOs
import br.com.selebi.app.nucleo.modelo.Envio
import br.com.selebi.app.nucleo.modelo.EsperaEnvio
import br.com.selebi.app.nucleo.modelo.MotivoEspera
import br.com.selebi.app.nucleo.modelo.CargaDoDia
import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.modelo.LugarDaVisita
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.ParaLevar
import br.com.selebi.app.nucleo.modelo.Pessoa
import br.com.selebi.app.nucleo.modelo.Resposta
import br.com.selebi.app.nucleo.modelo.StatusOs
import br.com.selebi.app.nucleo.modelo.TrilhaCampo
import br.com.selebi.app.nucleo.modelo.Usuario
import br.com.selebi.app.navegacao.BarraDeBaixo
import br.com.selebi.app.navegacao.Destino
import br.com.selebi.app.nucleo.util.Datas
import br.com.selebi.app.nucleo.util.plusDays
import com.github.takahirom.roborazzi.ExperimentalRoborazziApi
import com.github.takahirom.roborazzi.captureRoboImage
import com.github.takahirom.roborazzi.captureScreenRoboImage
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

/**
 * Fotografa as telas com dados de amostra, sem emulador nem celular.
 *
 *   gradlew :app:testDebugUnitTest --tests "*TelasCapturaTest*"
 *
 * As imagens saem em app/build/telas/. Servem para olhar o desenho sem abrir
 * o app — e, mais adiante, para comparar versão com versão e pegar mudança de
 * layout que ninguém pediu.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xxhdpi")
open class TelasCapturaTest {

    @get:Rule
    val regra = createComposeRule()

    /** Onde as imagens saem. A versão de tela estreita e letra grande usa outra pasta. */
    protected open val pasta = "build/telas"

    /** Largura em que o conteúdo é desenhado. Nulo: a da tela da amostra. */
    protected open val larguraDp: Int? = null

    /** Tamanho da letra do sistema (1,0 é o normal; "Fonte grande" do Android é ~1,3). */
    protected open val escalaDaLetra = 1f

    @Composable
    private fun NoTamanho(conteudo: @Composable () -> Unit) {
        val d = LocalDensity.current
        CompositionLocalProvider(LocalDensity provides Density(d.density, escalaDaLetra)) {
            val largura = larguraDp
            Box(if (largura != null) Modifier.width(largura.dp).testTag("captura") else Modifier.testTag("captura")) { conteudo() }
        }
    }

    private fun capturar(nome: String, escuro: Boolean = false, conteudo: @Composable () -> Unit) {
        regra.setContent { SelebiTema(escuro = escuro) { NoTamanho(conteudo) } }
        regra.onNodeWithTag("captura").captureRoboImage("$pasta/$nome.png")
    }

    private fun estadoOrdens(): OrdensEstado = Amostras.estadoOrdens()

    /** A tela dentro do app: com a barra de baixo e só as abas que o papel vê. */
    @Composable
    private fun NaCasca(aba: Destino, usuario: Usuario = Amostras.usuario, conteudo: @Composable () -> Unit) {
        val destinos = Destino.entries.filter { d -> d.permissao.let { it == null || usuario.pode(it) } }
        Scaffold(
            bottomBar = { BarraDeBaixo(destinos, marcado = { it == aba }, aoIr = {}) },
            contentWindowInsets = WindowInsets(0),
        ) { espaco -> Box(Modifier.padding(espaco)) { conteudo() } }
    }

    @Test
    fun empresa() = capturar("01-empresa") {
        // Código inventado. O de verdade só existe como hash no banco.
        EmpresaConteudo(EmpresaEstado(codigo = "exemplo2026"), {}, {})
    }

    @Test
    fun login() = capturar("02-login") {
        LoginConteudo(LoginEstado(empresa = "BB Soluções", cpf = "52998224725", senha = "12345678"), {}, {}, {}, {}, {})
    }

    @Test
    fun loginAguardando() = capturar("03-login-aguardando") {
        LoginConteudo(
            LoginEstado(
                empresa = "BB Soluções",
                cpf = "52998224725",
                senha = "12345678",
                aviso = AvisoTela(
                    TipoAviso.ESPERA,
                    "Seu cadastro ainda espera a liberação de um administrador da BB Soluções.",
                    "Cadastro em análise",
                ),
            ),
            {}, {}, {}, {}, {},
        )
    }

    @Test
    fun cadastro() = capturar("04-cadastro") {
        CadastroConteudo(
            CadastroEstado(
                empresa = "BB Soluções",
                nome = "Diego Andrade",
                cpf = "529982247",
                senha = "",
                erros = mapOf("cpf" to "Esse CPF não é válido. Confira os números."),
            ),
            {}, {}, {}, {}, {}, {},
        )
    }

    @Test
    fun cadastroEnviado() = capturar("05-cadastro-enviado") {
        CadastroEnviadoTela(
            "Agora falta um administrador da BB Soluções liberar o seu acesso.",
        ) {}
    }

    @Test
    fun ordens() = capturar("10-ordens") {
        NaCasca(Destino.ORDENS) { OrdensConteudo(estadoOrdens(), {}, {}, {}, {}, {}, {}, {}, {}) }
    }

    /** Tela estreita (iPhone SE, letra grande): os botões do cartão não podem quebrar a palavra. */
    @Test
    @Config(qualifiers = "w320dp-h800dp-xxhdpi")
    fun ordensTelaEstreita() = capturar("14-ordens-tela-estreita") {
        NaCasca(Destino.ORDENS) { OrdensConteudo(estadoOrdens(), {}, {}, {}, {}, {}, {}, {}, {}) }
    }

    @Test
    @Config(qualifiers = "w411dp-h1900dp-xhdpi")
    fun ordensInteira() = capturar("11-ordens-inteira") {
        OrdensConteudo(estadoOrdens(), {}, {}, {}, {}, {}, {}, {}, {})
    }

    @Test
    fun ordensEscuro() = capturar("12-ordens-escuro", escuro = true) {
        NaCasca(Destino.ORDENS) { OrdensConteudo(estadoOrdens(), {}, {}, {}, {}, {}, {}, {}, {}) }
    }

    @Test
    fun ordensTecnicoSemSinal() = capturar("13-ordens-tecnico-sem-sinal") {
        NaCasca(Destino.ORDENS, usuario = Amostras.tecnico) {
            OrdensConteudo(Amostras.estadoOrdens(usuario = Amostras.tecnico, online = false), {}, {}, {}, {}, {}, {}, {}, {})
        }
    }

    @Test
    @Config(qualifiers = "w411dp-h1500dp-xhdpi")
    fun detalhe() = capturar("20-detalhe") {
        OrdemDetalheConteudo(
            OrdemDetalheEstado(
                ordem = Amostras.ordens().first { it.numero == 41 },
                atualizando = false,
                mostrarResponsavel = true,
                agora = Amostras.agora,
                usuario = Amostras.usuario,
            ),
            AcoesDetalhe(),
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h2400dp-xhdpi")
    fun detalheEmCampo() = capturar("21-detalhe-em-campo") {
        OrdemDetalheConteudo(
            OrdemDetalheEstado(
                ordem = AmostrasExecucao.instalacaoParaConcluir(),
                atualizando = false,
                agora = Amostras.agora,
                usuario = Amostras.tecnico,
                envios = AmostrasExecucao.enviosVistoria().take(2).map { it.copy(ordemId = "o47", itemId = "i4") },
                online = false,
            ),
            AcoesDetalhe(),
        )
    }

    @Test
    @Config(qualifiers = "w411dp-h2200dp-xhdpi")
    fun detalheConcluida() = capturar("22-detalhe-concluida") {
        OrdemDetalheConteudo(
            OrdemDetalheEstado(
                ordem = AmostrasExecucao.instalacaoConcluida(),
                atualizando = false,
                agora = Amostras.agora,
                usuario = Amostras.tecnico,
                avisos = listOf(AvisoOs(1, "o44", "O projeto avançou para \"Documentação\".")),
            ),
            AcoesDetalhe(),
        )
    }

    // --- em campo (a gestão acompanhando) -------------------------------------

    @Test
    @Config(qualifiers = "w411dp-h1300dp-xhdpi")
    fun emCampo() = capturar("80-em-campo") {
        NaCasca(Destino.CAMPO) {
            EmCampoConteudo(
                EmCampoEstado(
                    carregando = false,
                    tecnicos = AmostrasCampo.tecnicos(),
                    aoVivo = true,
                    selecionado = "o49",
                    trilha = TrilhaCampo(emptyList(), coladaNasRuas = true, marcos = emptyList(), destino = null, posicao = null),
                    agora = AmostrasCampo.momento,
                ),
                {}, {}, {}, {},
                mostrarMapa = false,
            )
        }
    }

    @Test
    fun emCampoVazio() = capturar("81-em-campo-vazio") {
        NaCasca(Destino.CAMPO) {
            EmCampoConteudo(EmCampoEstado(carregando = false, aoVivo = false), {}, {}, {}, {}, mostrarMapa = false)
        }
    }

    // --- execução da OS (o wizard) ------------------------------------------

    private fun execucao(
        ordem: Ordem,
        passo: Int,
        envios: List<Envio> = emptyList(),
        online: Boolean = true,
        tecnicos: List<Pessoa> = emptyList(),
    ) = ExecucaoEstado(
        carregado = true,
        ordem = ordem,
        passo = passo,
        envios = envios,
        online = online,
        usuario = Amostras.tecnico,
        tecnicos = tecnicos,
    )

    @Composable
    private fun Wizard(estado: ExecucaoEstado, localizacao: Boolean = true, camada: Camada = Camada.NADA) =
        ExecucaoConteudo(estado, AcoesExecucao(), localizacaoLiberada = localizacao, camada = camada, agora = Amostras.agora)

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xhdpi")
    fun execucaoChegada() = capturar("60-execucao-chegada") {
        Wizard(execucao(AmostrasExecucao.vistoriaAgendada(), 0), localizacao = false)
    }

    @Test
    fun execucaoItemNumero() = capturar("61-execucao-item-numero") {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 5, AmostrasExecucao.enviosVistoria(), online = false))
    }

    @Test
    fun execucaoItemEscolha() = capturar("62-execucao-item-escolha") {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 7, AmostrasExecucao.enviosVistoria()))
    }

    @Test
    fun execucaoItemMultipla() = capturar("63-execucao-item-multipla") {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 13))
    }

    @Test
    fun execucaoItemSerial() = capturar("64-execucao-item-serial") {
        Wizard(execucao(AmostrasExecucao.instalacaoParaConcluir(), 4))
    }

    @Test
    fun execucaoItemFoto() = capturar("65-execucao-item-foto") {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 3, AmostrasExecucao.enviosVistoria(), online = false))
    }

    @Test
    fun execucaoItemEscuro() = capturar("66-execucao-item-escuro", escuro = true) {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 6))
    }

    @Test
    fun execucaoAntesDeIniciar() = capturar("67-execucao-antes-de-iniciar") {
        Wizard(execucao(AmostrasExecucao.vistoriaAgendada(), 11))
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp-xhdpi")
    fun execucaoConclusao() = capturar("68-execucao-conclusao") {
        val ordem = AmostrasExecucao.instalacaoParaConcluir()
        Wizard(execucao(ordem, Roteiro.passos(ordem).lastIndex))
    }

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun execucaoConcluida() = capturar("69-execucao-concluida") {
        Wizard(
            execucao(AmostrasExecucao.instalacaoConcluida(), 7).copy(
                concluidaAqui = true,
                avisos = listOf(AvisoOs(1, "o44", "O projeto avançou para \"Documentação\".")),
            ),
        )
    }

    // --- observação obrigatória, vídeo e "agendar" na vistoria ------------------------

    /** O aterramento: com a foto e sem a observação que ele sempre pede, o campo fica aberto e em vermelho. */
    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun execucaoItemObservacaoObrigatoria() = capturar("73-execucao-item-observacao-obrigatoria") {
        val base = AmostrasExecucao.vistoriaEmCampo()
        val ordem = base.copy(
            anexos = base.anexos + AnexoOs("a8", "v08", "foto", null, pendente = true, enviadoPorId = "u2"),
            checklist = base.checklist.map { if (it.id == "v08") it.copy(valor = Resposta.Texto("Não existe")) else it },
        )
        Wizard(execucao(ordem, 8))
    }

    /** A UC sem foto: a observação vale no lugar dela, e o campo pergunta por quê. */
    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun execucaoItemSemFoto() = capturar("74-execucao-item-sem-foto") {
        val base = AmostrasExecucao.vistoriaEmCampo()
        val ordem = base.copy(anexos = base.anexos.filterNot { it.itemId == "v01" })
        Wizard(execucao(ordem, 1))
    }

    /** A sombra: o item que pode ficar para a visita de volta. */
    @Test
    @Config(qualifiers = "w411dp-h1300dp-xhdpi")
    fun execucaoItemPodeAgendar() = capturar("75-execucao-item-pode-agendar") {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 14))
    }

    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun execucaoItemDeixadoParaDepois() = capturar("76-execucao-item-deixado-para-depois") {
        val base = AmostrasExecucao.vistoriaEmCampo()
        val ordem = base.copy(checklist = base.checklist.map { if (it.id == "v14") it.copy(agendar = true, concluido = true) else it })
        Wizard(execucao(ordem, 14))
    }

    /** Onde vai ficar o inversor: foto ou vídeo, com observação sempre. */
    @Test
    @Config(qualifiers = "w411dp-h1300dp-xhdpi")
    fun execucaoItemVideo() = capturar("77-execucao-item-video") {
        val base = AmostrasExecucao.vistoriaEmCampo()
        val ordem = base.copy(anexos = base.anexos + AnexoOs("a9", "v16", "video", null, pendente = true, enviadoPorId = "u2"))
        Wizard(execucao(ordem, 16))
    }

    /** O fim da vistoria: quem volta e quando, uma vez só, para tudo o que ficou. */
    @Test
    @Config(qualifiers = "w411dp-h2000dp-xhdpi")
    fun execucaoConclusaoComVisitaDeVolta() = capturar("78-execucao-conclusao-visita-de-volta") {
        val base = AmostrasExecucao.vistoriaEmCampo()
        val deixados = setOf("v10", "v14", "v15")
        val ordem = base.copy(checklist = base.checklist.map { if (it.id in deixados) it.copy(agendar = true, concluido = true) else it })
        Wizard(
            execucao(ordem, Roteiro.passos(ordem).lastIndex, tecnicos = listOf(Pessoa("u2", "Diego Andrade"), Pessoa("u3", "Rafael Oliveira"), Pessoa("u4", "Tiago Matos")))
                .copy(conclusao = FormConclusao(tecnicoId = "u3", dia = Amostras.agora.date.plusDays(2).toString())),
        )
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun execucaoIndice() {
        regra.setContent {
            SelebiTema { NoTamanho { Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 5), camada = Camada.INDICE) } }
        }
        captureScreenRoboImage("$pasta/70-execucao-indice.png")
    }

    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun execucaoFila() {
        regra.setContent {
            SelebiTema {
                NoTamanho {
                    Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 5, AmostrasExecucao.enviosComRecusa(), online = false), camada = Camada.FILA)
                }
            }
        }
        captureScreenRoboImage("$pasta/71-execucao-fila.png")
    }

    /** Internet ligada e o servidor dando erro: a folha diz isso, em vez de "sobe sozinho". */
    @OptIn(ExperimentalRoborazziApi::class)
    @Test
    fun execucaoFilaServidor() {
        regra.setContent {
            SelebiTema {
                NoTamanho {
                    Wizard(
                        execucao(AmostrasExecucao.vistoriaEmCampo(), 5, AmostrasExecucao.enviosVistoria().take(3), online = true)
                            .copy(espera = EsperaEnvio(MotivoEspera.SERVIDOR, 500)),
                        camada = Camada.FILA,
                    )
                }
            }
        }
        captureScreenRoboImage("$pasta/72-execucao-fila-servidor.png")
    }

    @Test
    fun agenda() = capturar("30-agenda") { NaCasca(Destino.AGENDA) { AgendaAmostra() } }

    @Composable
    private fun AgendaAmostra() {
        val ordens = Amostras.ordens()
        val dia = Amostras.agora.date
        val segunda = Datas.segundaDaSemana(dia)
        AgendaConteudo(
            AgendaEstado(
                selecionado = dia,
                semana = (0L..6L).map { segunda.plusDays(it) }.map { d ->
                    DiaDaSemana(d, ordens.count { it.agendadaPara?.date == d })
                },
                doDia = ordens.filter { it.agendadaPara?.date == dia },
                semData = 2,
                mostrarResponsavel = true,
                agora = Amostras.agora,
            ),
            {}, {}, {}, {},
        )
    }

    @Test
    fun equipe() = capturar("40-equipe") {
        NaCasca(Destino.EQUIPE) {
            EquipeConteudo(
                EquipeEstado(carregando = false, equipe = Amostras.equipe(), meuId = Amostras.usuario.id),
                {}, { _, _ -> }, {}, { _, _ -> }, { _, _ -> }, {}, {}, {},
            )
        }
    }

    @Test
    fun perfil() = capturar("50-perfil") {
        NaCasca(Destino.PERFIL) { PerfilConteudo(Amostras.usuario, {}, {}) }
    }

    // --- estoque (21/12/2026) -------------------------------------------------

    /** O passo "Materiais" da instalação: o kit previsto, parte confirmada, um esperando sinal. */
    @Test
    @Config(qualifiers = "w411dp-h1600dp-xhdpi")
    fun execucaoMateriais() = capturar("82-execucao-materiais") {
        val ordem = AmostrasExecucao.instalacaoComMateriais()
        Wizard(execucao(ordem, Roteiro.passos(ordem).indexOf(Passo.Materiais)).copy(estoque = AmostrasExecucao.estoque()))
    }

    @Test
    @Config(qualifiers = "w411dp-h1600dp-xhdpi")
    fun execucaoConclusaoComMateriais() = capturar("83-execucao-conclusao-materiais") {
        val ordem = AmostrasExecucao.instalacaoComMateriais()
        Wizard(execucao(ordem, Roteiro.passos(ordem).lastIndex))
    }

    /** A tela inicial de quem tem instalação hoje: o material somado para carregar o carro. */
    @Test
    @Config(qualifiers = "w411dp-h1400dp-xhdpi")
    fun ordensComOQueLevar() = capturar("85-o-que-levar") {
        NaCasca(Destino.ORDENS) { OrdensConteudo(estadoOrdens().copy(carga = cargaDeExemplo()), {}, {}, {}, {}, {}, {}, {}, {}) }
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xhdpi")
    fun ordensComOQueLevarEscuro() = capturar("86-o-que-levar-escuro", escuro = true) {
        NaCasca(Destino.ORDENS) { OrdensConteudo(estadoOrdens().copy(carga = cargaDeExemplo()), {}, {}, {}, {}, {}, {}, {}, {}) }
    }

    private fun cargaDeExemplo() = CargaDoDia(
        Amostras.agora.date,
        ordens = 2,
        itens = listOf(
            ParaLevar("e1", "Microinversor Hoymiles HMS-2000-4T", "un", 4.0, saldo = 3.0),
            ParaLevar("e2", "Módulo Trina Vertex N 710 W", "un", 16.0, saldo = 24.0),
            ParaLevar("e3", "Conector MC4 (par)", "par", 8.0, saldo = 54.0),
            ParaLevar("e4", "Cabo solar 6 mm preto", "m", 70.0, saldo = 165.0),
            ParaLevar("e6", "Disjuntor bipolar 40 A", "un", 2.0, saldo = 0.0),
            ParaLevar("estrutura|cj", "Estrutura para telhado fibrocimento", "cj", 4.0),
            ParaLevar("e5", "Cabo solar 6 mm vermelho", "m", 70.0, saldo = 200.0),
        ),
    )

    // --- o que a tela faz sozinha ------------------------------------------------------

    /** A placa respondida: a barra diz para onde a tela vai, e o fio enche enquanto ela espera. */
    private fun respondidaEPassando(): ExecucaoEstado {
        val base = AmostrasExecucao.instalacaoParaConcluir()
        val ordem = base.copy(
            checklist = base.checklist.map { if (it.id == "i5") it.copy(valor = Resposta.Marcado(true), concluido = true) else it },
        )
        return execucao(ordem, 5).copy(avancando = Passo.Conclusao)
    }

    @Test
    fun execucaoPassandoSozinha() = capturar("87-execucao-passando-sozinha") { Wizard(respondidaEPassando()) }

    @Test
    fun execucaoPassandoSozinhaEscuro() = capturar("88-execucao-passando-sozinha-escuro", escuro = true) {
        Wizard(respondidaEPassando())
    }

    /** O telhado pede duas fotos: a câmera abre de novo depois da primeira, e a tela conta isso antes. */
    @Test
    @Config(qualifiers = "w411dp-h1100dp-xhdpi")
    fun execucaoCameraReabre() = capturar("89-execucao-camera-reabre") {
        Wizard(execucao(AmostrasExecucao.vistoriaEmCampo(), 12))
    }

    private fun chegando() = AmostrasExecucao.vistoriaAgendada().copy(
        status = StatusOs.EM_DESLOCAMENTO,
        visitaAnterior = LugarDaVisita(Coordenada(-10.9163, -37.6512), valeParaRota = true),
    )

    /** A caminho e perto: o lembrete do "Cheguei" e a rota pela visita anterior, na execução e no detalhe. */
    @Test
    @Config(qualifiers = "w411dp-h1400dp-xhdpi")
    fun execucaoPertoDoCliente() = capturar("90-execucao-perto-do-cliente") {
        Wizard(execucao(chegando(), 0).copy(metrosDoCliente = 120))
    }

    @Test
    @Config(qualifiers = "w411dp-h1400dp-xhdpi")
    fun detalhePertoDoCliente() = capturar("91-detalhe-perto-do-cliente", escuro = true) {
        OrdemDetalheConteudo(
            OrdemDetalheEstado(
                ordem = chegando(),
                atualizando = false,
                agora = Amostras.agora,
                usuario = Amostras.tecnico,
                metrosDoCliente = 20,
            ),
            AcoesDetalhe(),
        )
    }

    @Test
    fun contagemEstoque() = capturar("84-contagem-estoque") {
        val itens = AmostrasExecucao.estoque()
        ContagemConteudo(
            EstadoContagem(
                carregado = true,
                itens = itens,
                contagem = ContagemGuardada(
                    "c1",
                    listOf(LinhaContada("e3", "50"), LinhaContada("e4", "165"), LinhaContada("e6", "2", ean = "7896543210982")),
                ),
            ),
        )
    }
}
