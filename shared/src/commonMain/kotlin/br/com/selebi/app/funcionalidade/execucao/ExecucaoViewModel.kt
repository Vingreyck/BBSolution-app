package br.com.selebi.app.funcionalidade.execucao

import br.com.selebi.app.nucleo.dados.EstoqueRepository
import br.com.selebi.app.nucleo.modelo.ItemEstoque
import br.com.selebi.app.nucleo.modelo.MaterialPrevisto
import br.com.selebi.app.nucleo.modelo.MaterialUsado
import kotlinx.coroutines.flow.flowOf
import androidx.compose.ui.graphics.ImageBitmap
import androidx.lifecycle.SavedStateHandle
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import br.com.selebi.app.navegacao.RotaExecucao
import br.com.selebi.app.nucleo.arquivos.ArquivosOs
import br.com.selebi.app.nucleo.arquivos.Miniaturas
import br.com.selebi.app.nucleo.dados.Conectividade
import br.com.selebi.app.nucleo.dados.EstadoSessao
import br.com.selebi.app.nucleo.dados.ExecucaoRepository
import br.com.selebi.app.nucleo.dados.OrdensRepository
import br.com.selebi.app.nucleo.dados.SessaoRepository
import br.com.selebi.app.nucleo.modelo.AcaoOs
import br.com.selebi.app.nucleo.modelo.AnexoOs
import br.com.selebi.app.nucleo.modelo.AvisoOs
import br.com.selebi.app.nucleo.modelo.Envio
import br.com.selebi.app.nucleo.modelo.EsperaEnvio
import br.com.selebi.app.nucleo.modelo.ItemChecklist
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.Pessoa
import br.com.selebi.app.nucleo.modelo.Resposta
import br.com.selebi.app.nucleo.modelo.Usuario
import br.com.selebi.app.nucleo.plataforma.OrigemFoto
import br.com.selebi.app.nucleo.rede.AgendamentoPedido
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.filterNotNull
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

/** O que a Conclusão pede, guardado enquanto o técnico preenche. */
data class FormConclusao(
    val resolvido: Boolean = true,
    val laudo: String = "",
    /** Nome de quem assinou — nem sempre o titular. */
    val assinante: String = "",
    /** Quem volta para os itens deixados para depois ("agendar"). */
    val tecnicoId: String? = null,
    /** O dia da visita de volta (`AAAA-MM-DD`); nulo = o escritório marca. */
    val dia: String? = null,
)

data class ExecucaoEstado(
    val carregado: Boolean = false,
    val ordem: Ordem? = null,
    /** Índice em [passos]. */
    val passo: Int = 0,
    val envios: List<Envio> = emptyList(),
    val avisos: List<AvisoOs> = emptyList(),
    /** Por que a fila está esperando, se está. */
    val espera: EsperaEnvio? = null,
    val online: Boolean = true,
    val usuario: Usuario? = null,
    /** Esperando o GPS ou a fila — os botões de ação ficam presos. */
    val ocupado: Boolean = false,
    /** O item cuja foto está sendo preparada (reduzida, endireitada). "" = foto avulsa. */
    val preparandoFoto: String? = null,
    /** Concluída neste wizard: mostra a tela de fim. */
    val concluidaAqui: Boolean = false,
    val conclusao: FormConclusao = FormConclusao(),
    /** Os técnicos que podem ser escolhidos para a visita de volta. */
    val tecnicos: List<Pessoa> = emptyList(),
    /** O estoque, para achar o material usado (a última lista que o celular viu). */
    val estoque: List<ItemEstoque> = emptyList(),
    /** O passo para onde a tela vai sozinha daqui a um instante. Nulo: ela fica onde está. */
    val avancando: Passo? = null,
    /** A caminho e já perto: a quantos metros do cliente. */
    val metrosDoCliente: Int? = null,
) {
    val passos: List<Passo> get() = ordem?.let(Roteiro::passos).orEmpty()
    val passoAtual: Passo? get() = passos.getOrNull(passo)
}

sealed interface EventoExecucao {
    /** Uma frase no rodapé. `avisarCliente`: oferece mandar o "estou a caminho". */
    data class Mensagem(val texto: String, val avisarCliente: Boolean = false) : EventoExecucao

    /** A OS saiu das mãos do técnico (não atendida): volta para o detalhe. */
    data object Fechar : EventoExecucao

    /** Ainda falta foto neste item: a câmera abre de novo, sem a pessoa tocar. */
    data class AbrirCamera(val itemId: String) : EventoExecucao
}

class ExecucaoViewModel(
    private val rota: RotaExecucao,
    private val salvo: SavedStateHandle,
    private val ordens: OrdensRepository,
    private val execucao: ExecucaoRepository,
    private val arquivos: ArquivosOs,
    sessao: SessaoRepository,
    conectividade: Conectividade,
    val miniaturas: Miniaturas,
    private val estoqueRepo: EstoqueRepository? = null,
    /** O escopo do app. Nulo (nos testes): o desta tela. */
    private val escopoDoApp: CoroutineScope? = null,
    private val pausaDoAvancoMs: Long = Roteiro.PAUSA_DO_AVANCO_MS.toLong(),
) : ViewModel() {

    val ordemId: String = rota.id

    private val ocupado = MutableStateFlow(false)
    private val preparandoFoto = MutableStateFlow<String?>(null)
    private val conclusao = MutableStateFlow(
        FormConclusao(
            resolvido = salvo[CHAVE_RESOLVIDO] ?: true,
            laudo = salvo[CHAVE_LAUDO] ?: "",
            assinante = salvo[CHAVE_ASSINANTE] ?: "",
            tecnicoId = salvo[CHAVE_TECNICO],
            dia = salvo[CHAVE_DIA],
        ),
    )
    private val eventos = Channel<EventoExecucao>(Channel.BUFFERED)
    val mensagens: Flow<EventoExecucao> = eventos.receiveAsFlow()

    /** Para onde a tela vai sozinha, e a contagem da pausa. */
    private val avancando = MutableStateFlow<Passo?>(null)
    private var pausa: Job? = null

    /**
     * Quantas vezes a pessoa mexeu na tela. O que o app ia fazer sozinho (passar de
     * item, reabrir a câmera) guarda este número e desiste se ele mudou no caminho.
     */
    private var mexidas = 0

    /** O item que um toque terminou nesta visita ao passo: consertar esse toque também passa sozinho. */
    private var terminado: String? = null

    /** Para onde a barra dizia que ia quando o último toque a parou. O toque seguinte já esquece. */
    private var anunciado: Passo? = null

    private val usuario = sessao.estado.map { (it as? EstadoSessao.Logado)?.usuario }

    private data class Local(
        val ocupado: Boolean,
        val foto: String?,
        val concluida: Boolean,
        val form: FormConclusao,
        val tecnicos: List<Pessoa>,
    )

    val estado: StateFlow<ExecucaoEstado> = combine(
        ordens.observar(ordemId),
        salvo.getStateFlow(CHAVE_PASSO, SEM_PASSO),
        combine(execucao.envios(ordemId), execucao.avisos(ordemId), execucao.espera()) { e, a, x -> Triple(e, a, x) },
        combine(conectividade.online, usuario, execucao.metrosDoCliente(ordemId)) { o, u, m -> Triple(o, u, m) },
        combine(
            combine(ocupado, preparandoFoto, salvo.getStateFlow(CHAVE_CONCLUIDA, false), conclusao, ordens.tecnicos) { o, f, c, form, tec ->
                Local(o, f, c, form, tec)
            },
            estoqueRepo?.itens ?: flowOf(emptyList()),
            avancando,
        ) { l, itens, destino -> Triple(l, itens, destino) },
    ) { ordem, passo, (envios, avisos, espera), (online, u, metros), (local, itensEstoque, destino) ->
        // A OS chega do banco um instante antes de o passo de abertura ser escolhido. Até
        // lá a tela espera: mostrar a chegada e pular para o item em seguida confunde.
        val abriu = passo != SEM_PASSO
        val total = ordem?.let { Roteiro.passos(it).size } ?: 1
        ExecucaoEstado(
            carregado = ordem == null || abriu,
            ordem = ordem.takeIf { abriu },
            passo = passo.coerceIn(0, total - 1),
            envios = envios,
            avisos = avisos,
            espera = espera,
            online = online,
            usuario = u,
            ocupado = local.ocupado,
            preparandoFoto = local.foto,
            concluidaAqui = local.concluida,
            conclusao = local.form,
            tecnicos = local.tecnicos,
            estoque = itensEstoque,
            avancando = destino,
            metrosDoCliente = metros,
        )
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), ExecucaoEstado())

    init {
        viewModelScope.launch {
            // Abre no passo certo na primeira vez; depois de uma rotação ou de o
            // Android matar o app com a câmera aberta, volta onde estava. (Comparar com
            // nulo não serve: o `getStateFlow` já gravou o valor de partida.)
            if (salvo.get<Int>(CHAVE_PASSO) == SEM_PASSO) {
                val ordem = ordens.observar(ordemId).filterNotNull().first()
                salvo[CHAVE_PASSO] = Roteiro.passoInicial(ordem, rota.itemId)
            }
        }
        viewModelScope.launch { ordens.atualizar(ordemId) }
        // A lista de quem pode voltar numa visita de volta: com sinal agora, já fica no celular.
        viewModelScope.launch { ordens.atualizarTecnicos() }
        // O estoque do site: item cadastrado lá aparece aqui ao abrir a OS.
        viewModelScope.launch { estoqueRepo?.atualizar() }
    }

    // --- navegação -----------------------------------------------------------

    /** Um toque na tela ou uma letra digitada: a pessoa está no comando, e o app para o que ia fazer sozinho. */
    fun mexeu() {
        mexidas++
        pausa?.cancel()
        pausa = null
        anunciado = avancando.value
        avancando.value = null
    }

    fun irPara(passo: Int) {
        mexeu()
        anunciado = null
        terminado = null
        val total = estado.value.passos.size
        if (total == 0) return
        salvo[CHAVE_PASSO] = passo.coerceIn(0, total - 1)
    }

    /**
     * O passo seguinte; com a barra dizendo para onde ia, é para lá. O dedo no botão já
     * parou a contagem ([mexeu]); o leitor de tela aciona o botão sem encostar, e aí ela
     * ainda está correndo.
     */
    fun proximo() {
        val s = estado.value
        val destino = avancando.value ?: anunciado
        val dito = s.passos.indexOfFirst { it.chave == destino?.chave }
        irPara(maxOf(dito, s.passo + 1))
    }

    fun anterior() = irPara(estado.value.passo - 1)

    /** "Próximo pendente": pula direto para o obrigatório que falta. */
    fun irParaPendente() {
        val s = estado.value
        val ordem = s.ordem ?: return
        Roteiro.proximoPendente(ordem, s.passo)?.let(::irPara) ?: irPara(s.passos.lastIndex)
    }

    // --- checklist -----------------------------------------------------------

    /**
     * Guarda a resposta. Se o toque terminou o item, a tela passa sozinha para o
     * próximo depois de uma pausa curta, que aparece na barra de baixo.
     */
    fun responder(item: ItemChecklist, valor: Resposta?) {
        val s = estado.value
        val vez = mexidas
        val destino = s.ordem
            ?.let { Roteiro.avancoSozinho(it, s.passo, item, valor, corrigindo = terminado == item.id) }
            ?.let(s.passos::getOrNull)
        terminado = item.id.takeIf { destino != null }
        executar { ordem ->
            execucao.responder(ordem, item, valor).also { erro ->
                if (erro == null && destino != null && vez == mexidas) passarSozinho(destino)
            }
        }
    }

    /** Só começa a contar com a resposta já guardada: quem sai antes leva o item sem ela. */
    private fun passarSozinho(destino: Passo) {
        pausa?.cancel()
        avancando.value = destino
        pausa = viewModelScope.launch {
            delay(pausaDoAvancoMs)
            // Pela chave, e não pelo número: o checklist pode ter mudado numa sincronização.
            val para = estado.value.passos.indexOfFirst { it.chave == destino.chave }
            pausa = null
            if (para >= 0) irPara(para) else avancando.value = null
        }
    }

    /** Observação do item; vazia apaga. */
    fun observar(item: ItemChecklist, texto: String) = executar {
        val atual = it.checklist.firstOrNull { i -> i.id == item.id } ?: item
        if (texto.trim() == atual.observacao.orEmpty()) {
            null
        } else {
            execucao.responder(it, atual, atual.valor, texto, agendar = atual.agendar)
        }
    }

    /** "Deixar para a visita de volta": o item conta como cumprido, e o fim da vistoria pergunta quem volta. */
    fun deixarParaDepois(item: ItemChecklist, deixar: Boolean) = executar {
        val atual = it.checklist.firstOrNull { i -> i.id == item.id } ?: item
        execucao.responder(it, atual, atual.valor, agendar = deixar)
    }

    // --- fotos ---------------------------------------------------------------

    /**
     * A foto que a câmera devolveu (nula: a pessoa desistiu). A crua sai depois de
     * preparada. Faltando mais, a câmera abre de novo — e só com esta já guardada:
     * o Android pode fechar o app enquanto a câmera está na frente.
     */
    fun fotoTirada(itemId: String?, foto: OrigemFoto?) {
        if (foto == null) return
        val vez = mexidas
        prepararFoto(itemId, depois = { if (itemId != null) pedirOutraFoto(itemId, vez) }) { ordem ->
            execucao.anexarFoto(ordem, itemId, foto, daCamera = true).also { arquivos.descartarOrigem(foto) }
        }
    }

    private suspend fun pedirOutraFoto(itemId: String, vez: Int) {
        val ordem = ordens.observar(ordemId).first() ?: return
        val naTela = Roteiro.passos(ordem).getOrNull(salvo[CHAVE_PASSO] ?: 0) as? Passo.Item
        if (vez == mexidas && naTela?.itemId == itemId && Roteiro.fotosQueFaltam(ordem, itemId) > 0) {
            eventos.send(EventoExecucao.AbrirCamera(itemId))
        }
    }

    fun fotoDaGaleria(itemId: String?, foto: OrigemFoto) = prepararFoto(itemId) { ordem ->
        execucao.anexarFoto(ordem, itemId, foto, daCamera = false).also { arquivos.descartarOrigem(foto) }
    }

    /** O vídeo que a câmera gravou (nulo: a pessoa desistiu). */
    fun videoGravado(itemId: String?, video: OrigemFoto?) {
        if (video == null || itemId == null) return
        prepararFoto(itemId) { ordem ->
            execucao.anexarVideo(ordem, itemId, video).also { arquivos.descartarOrigem(video) }
        }
    }

    fun removerFoto(anexo: AnexoOs) = executar { execucao.removerFoto(it, anexo) }

    /** `depois` só roda se a foto ficou guardada. */
    private fun prepararFoto(itemId: String?, depois: suspend () -> Unit = {}, bloco: suspend (Ordem) -> String?) {
        guardar {
            preparandoFoto.value = itemId.orEmpty()
            val erro = try {
                // O Android pode fechar o app com a câmera aberta. Ele volta do zero, e a foto chega
                // antes de a OS ser lida do banco: espera por ela, em vez de perder a foto calado.
                val ordem = withTimeoutOrNull(10_000) { ordens.observar(ordemId).filterNotNull().first() }
                if (ordem == null) "Não deu para guardar: esta OS não está mais neste celular." else bloco(ordem)
            } finally {
                preparandoFoto.value = null
            }
            if (erro == null) depois() else eventos.send(EventoExecucao.Mensagem(erro))
        }
    }

    // --- conclusão -----------------------------------------------------------

    fun mudarConclusao(form: FormConclusao) {
        conclusao.value = form
        salvo[CHAVE_RESOLVIDO] = form.resolvido
        salvo[CHAVE_LAUDO] = form.laudo
        salvo[CHAVE_ASSINANTE] = form.assinante
        salvo[CHAVE_TECNICO] = form.tecnicoId
        salvo[CHAVE_DIA] = form.dia
    }

    fun assinar(desenho: ImageBitmap) = executar { execucao.assinar(it, desenho) }

    fun concluir() = executar(ocupando = true) {
        val form = conclusao.value
        // Item deixado para depois pede quem volta — se o celular já conhece a lista.
        val deixou = it.checklist.any { i -> i.agendar }
        if (deixou && form.tecnicoId == null && estado.value.tecnicos.isNotEmpty()) {
            return@executar "Escolha quem volta para os itens deixados para depois."
        }
        val volta = form.tecnicoId?.takeIf { deixou }?.let { quem -> AgendamentoPedido(quem, form.dia) }
        execucao.agir(
            it,
            AcaoOs.CONCLUIR,
            resolvido = form.resolvido,
            laudo = form.laudo,
            assinaturaNome = form.assinante,
            agendamento = volta,
        ).also { erro -> if (erro == null) salvo[CHAVE_CONCLUIDA] = true }
    }

    // --- ações da OS ---------------------------------------------------------

    fun agir(acao: AcaoOs, motivo: String? = null) = executar(ocupando = true) { ordem ->
        val erro = execucao.agir(ordem, acao, motivo)
        if (erro == null) {
            when (acao) {
                AcaoOs.DESLOCAMENTO -> eventos.send(
                    EventoExecucao.Mensagem("Saída registrada. Quer avisar o cliente?", avisarCliente = ordem.cliente.telefone != null),
                )
                AcaoOs.INICIAR, AcaoOs.RETOMAR -> {
                    // Com o atendimento em curso, vai direto para o que falta.
                    val atual = ordens.observar(ordemId).filterNotNull().first()
                    irPara(Roteiro.passoInicial(atual))
                }
                AcaoOs.PAUSAR -> eventos.send(EventoExecucao.Mensagem("Atendimento pausado. Retome quando voltar."))
                AcaoOs.NAO_ATENDIDA -> eventos.send(EventoExecucao.Fechar)
                AcaoOs.CONCLUIR -> Unit
            }
        }
        erro
    }

    // --- notas, fila e avisos ------------------------------------------------

    fun anotar(texto: String, aoConseguir: () -> Unit) = executar {
        execucao.anotar(it, texto).also { erro ->
            if (erro == null) {
                aoConseguir()
                eventos.send(EventoExecucao.Mensagem("Nota guardada. O escritório vê assim que subir."))
            }
        }
    }

    // --- materiais -----------------------------------------------------------

    fun registrarMaterial(item: ItemEstoque, quantidade: Double) = executar { o ->
        estoqueRepo?.registrar(o, item, quantidade) ?: "O estoque não está disponível."
    }

    fun confirmarPrevisto(previsto: MaterialPrevisto, quantidade: Double) = executar { o ->
        estoqueRepo?.confirmarPrevisto(o, previsto, quantidade) ?: "O estoque não está disponível."
    }

    fun confirmarTodosPrevistos() = executar { o -> estoqueRepo?.confirmarTodos(o) ?: "O estoque não está disponível." }

    fun corrigirMaterial(material: MaterialUsado, quantidade: Double) = executar { o ->
        estoqueRepo?.corrigir(o, material, quantidade) ?: "O estoque não está disponível."
    }

    fun removerMaterial(material: MaterialUsado) = executar { o -> estoqueRepo?.remover(o, material) ?: "O estoque não está disponível." }

    fun atualizarEstoque() = viewModelScope.launch {
        val ok = estoqueRepo?.atualizar() == true
        if (!ok) eventos.send(EventoExecucao.Mensagem("Sem sinal: a lista do estoque é a última que o celular viu."))
    }

    fun descartar(envioId: String) = viewModelScope.launch { execucao.descartar(envioId) }

    fun tentarDeNovo(envioIds: List<String>) = viewModelScope.launch { execucao.tentarDeNovo(envioIds) }

    fun enviarAgora() = execucao.enviarAgora()

    fun dispensarAviso(id: Long) = viewModelScope.launch { execucao.dispensarAviso(id) }

    // -------------------------------------------------------------------------

    /**
     * Termina mesmo que a pessoa feche a tela no meio: ler o GPS leva até 5 s, e a
     * conclusão ou a foto não podem se perder nesse intervalo.
     */
    private fun guardar(bloco: suspend CoroutineScope.() -> Unit) {
        (escopoDoApp ?: viewModelScope).launch(Dispatchers.Main.immediate, block = bloco)
    }

    /** Roda contra a OS de agora; a frase de erro, se houver, vira mensagem no rodapé. */
    private fun executar(ocupando: Boolean = false, bloco: suspend (Ordem) -> String?) {
        val ordem = estado.value.ordem ?: return
        if (ocupando && ocupado.value) return
        guardar {
            if (ocupando) ocupado.value = true
            val erro = try {
                bloco(ordem)
            } finally {
                if (ocupando) ocupado.value = false
            }
            erro?.let { eventos.send(EventoExecucao.Mensagem(it)) }
        }
    }

    private companion object {
        const val CHAVE_PASSO = "passo"

        /** A tela ainda não escolheu em que passo abrir. */
        const val SEM_PASSO = -1
        const val CHAVE_CONCLUIDA = "concluida"
        const val CHAVE_RESOLVIDO = "resolvido"
        const val CHAVE_LAUDO = "laudo"
        const val CHAVE_ASSINANTE = "assinante"
        const val CHAVE_TECNICO = "tecnico"
        const val CHAVE_DIA = "dia"
    }
}
