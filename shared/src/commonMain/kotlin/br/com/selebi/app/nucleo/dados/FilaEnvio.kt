package br.com.selebi.app.nucleo.dados

import br.com.selebi.app.nucleo.util.Datas
import br.com.selebi.app.nucleo.banco.emTransacao
import br.com.selebi.app.nucleo.arquivos.ArquivosOs
import br.com.selebi.app.nucleo.banco.AvisoDao
import br.com.selebi.app.nucleo.banco.AvisoEntidade
import br.com.selebi.app.nucleo.banco.OrdemDao
import br.com.selebi.app.nucleo.banco.PendenteDao
import br.com.selebi.app.nucleo.banco.PendenteEntidade
import br.com.selebi.app.nucleo.banco.SelebiBanco
import br.com.selebi.app.nucleo.modelo.EsperaEnvio
import br.com.selebi.app.nucleo.modelo.MotivoEspera
import br.com.selebi.app.nucleo.rede.AcaoPedido
import br.com.selebi.app.nucleo.rede.ContagemPedido
import br.com.selebi.app.nucleo.rede.MaterialCorrecaoPedido
import br.com.selebi.app.nucleo.rede.MaterialPedido
import br.com.selebi.app.nucleo.rede.ArquivoEnvio
import br.com.selebi.app.nucleo.rede.ErroApp
import br.com.selebi.app.nucleo.rede.ExecutorApi
import br.com.selebi.app.nucleo.rede.NotaPedido
import br.com.selebi.app.nucleo.rede.OrdemDto
import br.com.selebi.app.nucleo.rede.RespostaPedido
import br.com.selebi.app.nucleo.rede.Resultado
import br.com.selebi.app.nucleo.rede.SelebiApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.io.files.Path
import kotlinx.serialization.json.Json

/** Quem põe a fila para andar. No Android é o WorkManager; no iPhone, o próprio app; nos testes, nada. */
fun interface AgendadorEnvio {
    fun agendar()
}

enum class ResultadoEnvio {
    /** A fila desta pessoa esvaziou (ou só sobrou o que o servidor recusou). */
    TUDO_ENVIADO,

    /** Sem sinal, ou o servidor fora do ar: tenta de novo daqui a pouco. */
    TENTAR_DE_NOVO,

    /** A sessão acabou: a fila espera a pessoa entrar de novo. */
    SEM_SESSAO,
}

/**
 * A fila do que o técnico fez e ainda não chegou ao servidor.
 *
 * Cada ação, resposta, foto e nota entra aqui primeiro e é aplicada na cópia
 * local na hora — o técnico no telhado vê o item ficar verde sem sinal. Depois
 * a fila sobe, **na ordem em que as coisas aconteceram**: a foto do item antes
 * da conclusão, o "iniciar" antes do "pausar". Por isso ela para no primeiro
 * envio que falha por falta de sinal, em vez de pular e mandar o resto fora de
 * ordem. A ordem que importa é a de dentro de uma OS: o item que falhou
 * [INSISTENCIA] vezes segura a OS dele, e as outras seguem.
 *
 * Recusa do servidor (a OS foi cancelada pelo escritório, o serial não serve)
 * é outra coisa: não adianta repetir sozinho. O item fica marcado com o motivo,
 * a cópia local volta a ser a do servidor, e o técnico vê o aviso, corrige e
 * tenta de novo, ou descarta. **Só é recusa o que o BB-Selebi respondeu que
 * não aceita.** Erro passageiro, resposta que não é dele e senha provisória por
 * trocar são espera: nada do que foi feito em campo se perde por isso.
 *
 * Reenviar é seguro: cada linha leva o `idCliente` que o servidor usa para
 * reconhecer o que já recebeu.
 */
class FilaEnvio(
    private val banco: SelebiBanco,
    private val pendentes: PendenteDao,
    private val dao: OrdemDao,
    private val avisos: AvisoDao,
    private val copia: CopiaLocal,
    private val api: SelebiApi,
    private val executor: ExecutorApi,
    private val arquivos: ArquivosOs,
    private val json: Json,
    private val agendador: AgendadorEnvio,
) {
    private val trava = Mutex()

    private val _espera = MutableStateFlow<EsperaEnvio?>(null)

    /**
     * Por que a fila está parada, se está: sem sinal ou erro do servidor. Nulo
     * quando tudo sobe. Só na memória — o app recém-aberto não sabe até tentar.
     */
    val espera: StateFlow<EsperaEnvio?> = _espera.asStateFlow()

    fun observarTodos(): Flow<List<PendenteEntidade>> = pendentes.observarTodos()

    fun observarDa(ordemId: String): Flow<List<PendenteEntidade>> = pendentes.observarDa(ordemId)

    fun contar(): Flow<Int> = pendentes.contar()

    fun agendar() = agendador.agendar()

    /** Entra na fila e já vale na tela. */
    suspend fun enfileirar(p: PendenteEntidade) {
        banco.emTransacao {
            tirarSuperados(p)
            pendentes.inserir(p)
            copia.aplicar(p)
        }
        agendador.agendar()
    }

    /** O que está na fila e perde o sentido com a chegada deste. */
    private suspend fun tirarSuperados(novo: PendenteEntidade) {
        when (novo.tipo) {
            // Resposta nova do mesmo item toma o lugar da anterior: quem corrige "40" para
            // "50" sem sinal manda uma resposta, não duas. A que foi recusada também sai.
            TipoPendente.RESPOSTA ->
                novo.itemId?.let { item -> pendentes.respostasDoItem(item).forEach { pendentes.apagar(it.idCliente) } }
            // Fez de novo o que tinha sido recusado (concluir, depois da foto que faltava).
            TipoPendente.ACAO -> {
                val acao = nomeDaAcao(novo) ?: return
                pendentes.daOrdem(novo.ordemId)
                    .filter { it.erro != null && nomeDaAcao(it) == acao }
                    .forEach { pendentes.apagar(it.idCliente) }
            }
            // A quantidade corrigida é a final: só a última correção do material importa.
            TipoPendente.MATERIAL -> {
                val alvo = material(novo)?.materialId ?: return
                pendentes.daOrdem(novo.ordemId)
                    .filter { material(it)?.let { m -> m.acao == "corrigir" && m.materialId == alvo } == true }
                    .forEach { pendentes.apagar(it.idCliente) }
            }
        }
    }

    /**
     * Corrige a quantidade de um material que nunca saiu deste celular: muda o
     * próprio registro, e o servidor recebe um só.
     *
     * Falso quando ele já saiu alguma vez (ou já está no servidor): pode ter chegado
     * lá com a resposta perdida no caminho, e aí a correção vai atrás dele, pelo mesmo
     * id. Trocar por um registro novo descontava o material duas vezes.
     */
    suspend fun corrigirSeNaoSaiu(idCliente: String, quantidade: Double): Boolean = banco.emTransacao {
        val p = pendentes.buscar(idCliente)
        val m = p?.let(::material)?.takeIf { it.acao == "registrar" }
        if (p == null || m == null) return@emTransacao false
        val corpo = json.encodeToString(MaterialNaFila.serializer(), m.copy(quantidade = quantidade))
        if (pendentes.mudarSeNaoSaiu(idCliente, corpo) == 0) return@emTransacao false
        copia.aplicar(p.copy(corpoJson = corpo))
        true
    }

    /** Tira da OS um material que nunca saiu deste celular. Falso se já saiu: aí é a retirada que sobe. */
    suspend fun descartarSeNaoSaiu(idCliente: String): Boolean = banco.emTransacao {
        val p = pendentes.buscar(idCliente) ?: return@emTransacao false
        if (pendentes.apagarSeNaoSaiu(idCliente) == 0) return@emTransacao false
        copia.esquecerMaterial(p.ordemId, idCliente)
        true
    }

    /**
     * O técnico viu a recusa, resolveu o que faltava e manda de novo.
     *
     * Cada um volta ao seu lugar na fila, na ordem em que foi feito. A conclusão é a
     * exceção e vai por último: ela só passa com as fotos e respostas já no servidor,
     * inclusive as que foram refeitas depois da recusa.
     */
    suspend fun tentarDeNovo(idsCliente: Collection<String>) {
        val quais = idsCliente.mapNotNull { pendentes.buscar(it) }.filter { it.erro != null }
        if (quais.isEmpty()) return
        banco.emTransacao { quais.sortedBy { it.criadoEm }.forEach { reviver(it) } }
        agendador.agendar()
    }

    private suspend fun reviver(p: PendenteEntidade) {
        val ultimo = pendentes.ultimoDa(p.ordemId) ?: p.criadoEm
        val quando = if (ultimo > p.criadoEm && nomeDaAcao(p) == "concluir") ultimo + 1 else p.criadoEm
        pendentes.reviver(p.idCliente, quando)
        copia.aplicar(p.copy(erro = null, tentativas = 0, criadoEm = quando))
    }

    /**
     * O que versões antigas do app marcaram como recusa por engano volta a subir sozinho:
     *
     *  - a foto "sumida" que está, sim, no celular (no iPhone, atualizar o app muda o
     *    endereço da pasta, e a fila procurava no antigo);
     *  - o que esbarrou na senha provisória que ainda não tinha sido trocada.
     */
    private suspend fun recuperarEnganos(usuarioId: String) {
        val quais = pendentes.recusados(usuarioId).filter {
            it.erro == SENHA_PROVISORIA ||
                (it.erro == FOTO_SUMIU && it.tipo == TipoPendente.ANEXO && arquivos.temConteudo(it.arquivo))
        }
        if (quais.isNotEmpty()) banco.emTransacao { quais.forEach { reviver(it) } }
    }

    /**
     * Tira da fila: a foto que o técnico apagou antes de subir, ou o que o
     * servidor recusou e ele já viu.
     */
    suspend fun descartar(idCliente: String) {
        val p = pendentes.buscar(idCliente) ?: return
        banco.emTransacao {
            pendentes.apagar(idCliente)
            when (p.tipo) {
                TipoPendente.ANEXO -> {
                    dao.apagarAnexo(idCliente)
                    p.itemId?.let { copia.recalcular(it) }
                }
                TipoPendente.NOTA -> dao.apagarNota(idCliente)
                TipoPendente.MATERIAL -> copia.esquecerMaterial(p.ordemId, idCliente)
            }
        }
        arquivos.apagar(p.arquivo)
    }

    /** Outra pessoa entrou neste celular: o que era da anterior não sobe em nome de ninguém. */
    suspend fun descartarDeOutros(usuarioId: String) {
        pendentes.deOutros(usuarioId).forEach { descartar(it.idCliente) }
    }

    /** Sobe a fila desta pessoa, do mais velho para o mais novo. */
    suspend fun enviar(usuarioId: String): ResultadoEnvio = trava.withLock {
        recuperarEnganos(usuarioId)
        // As que já insistiram em falhar vão por último. Um vídeo que não sobe nos 10 minutos que o
        // Android dá ao serviço é cortado e recomeça: na frente, nunca deixaria a vez para as outras.
        var porUltimo = pendentes.insistentes(usuarioId, INSISTENCIA).toSet()
        // As OS com um item que insiste em falhar: ficam para a próxima rodada, e as outras seguem.
        val puladas = porUltimo.toMutableSet()
        var espera: EsperaEnvio? = null
        while (true) {
            val p = pendentes.proximo(usuarioId, puladas.toList())
            if (p == null) {
                if (porUltimo.isEmpty()) break
                puladas -= porUltimo
                porUltimo = emptySet()
                continue
            }
            // Conta antes de mandar: é o que diz, depois, se isto pode ter chegado ao servidor.
            // Zero linhas é que a pessoa tirou da fila neste instante.
            if (pendentes.contarTentativa(p.idCliente) == 0) continue
            when (val d = enviarUm(p)) {
                is Desfecho.Aceito -> aceito(p, d)
                is Desfecho.Recusado -> recusado(p, d.mensagem)
                is Desfecho.Depois -> {
                    espera = d.espera
                    val insistiu = p.tentativas + 1 >= INSISTENCIA && d.espera.motivo != MotivoEspera.APP_DESATUALIZADO
                    if (!insistiu) break
                    puladas += p.ordemId
                }
                Desfecho.SemSessao -> {
                    _espera.value = null
                    return@withLock ResultadoEnvio.SEM_SESSAO
                }
            }
        }
        _espera.value = espera
        if (espera == null) ResultadoEnvio.TUDO_ENVIADO else ResultadoEnvio.TENTAR_DE_NOVO
    }

    // -------------------------------------------------------------------------

    private sealed interface Desfecho {
        data class Aceito(
            val ordem: OrdemDto?,
            val avisos: List<String>,
            val anexoId: String? = null,
            val materialId: String? = null,
        ) : Desfecho
        data class Recusado(val mensagem: String) : Desfecho
        data class Depois(val espera: EsperaEnvio) : Desfecho
        data object SemSessao : Desfecho
    }

    private fun nomeDaAcao(p: PendenteEntidade): String? =
        if (p.tipo != TipoPendente.ACAO) null
        else runCatching { json.decodeFromString(AcaoPedido.serializer(), p.corpoJson).acao }.getOrNull()

    private fun material(p: PendenteEntidade): MaterialNaFila? =
        if (p.tipo != TipoPendente.MATERIAL) null
        else runCatching { json.decodeFromString(MaterialNaFila.serializer(), p.corpoJson) }.getOrNull()

    private suspend fun enviarUm(p: PendenteEntidade): Desfecho = try {
        enviarDoTipo(p)
    } catch (e: IllegalArgumentException) {
        // O pedido guardado não abre (é o que o leitor de JSON lança). Sem isto a fila inteira parava nele.
        Desfecho.Recusado("Este registro ficou ilegível no celular. Faça de novo.")
    }

    private suspend fun enviarDoTipo(p: PendenteEntidade): Desfecho = when (p.tipo) {
        TipoPendente.ACAO -> {
            val pedido = json.decodeFromString(AcaoPedido.serializer(), p.corpoJson)
            desfecho(executor.executar { api.acao(p.ordemId, pedido) }) { Desfecho.Aceito(it.ordem, it.avisos) }
        }
        TipoPendente.RESPOSTA -> {
            val itemId = p.itemId
            if (itemId == null) {
                Desfecho.Recusado("Resposta sem item.")
            } else {
                val pedido = json.decodeFromString(RespostaPedido.serializer(), p.corpoJson)
                desfecho(executor.executar { api.responder(p.ordemId, itemId, pedido) }) {
                    Desfecho.Aceito(it.ordem, it.avisos)
                }
            }
        }
        TipoPendente.ANEXO -> enviarAnexo(p)
        TipoPendente.NOTA -> {
            val pedido = json.decodeFromString(NotaPedido.serializer(), p.corpoJson)
            desfecho(executor.executar { api.anotar(p.ordemId, pedido) }) { Desfecho.Aceito(it.ordem, emptyList()) }
        }
        TipoPendente.MATERIAL -> {
            val m = json.decodeFromString(MaterialNaFila.serializer(), p.corpoJson)
            when (m.acao) {
                "registrar" -> desfecho(
                    executor.executar {
                        api.registrarMaterial(p.ordemId, MaterialPedido(p.idCliente, m.itemId, m.quantidade, m.observacao))
                    },
                ) { Desfecho.Aceito(it.ordem, emptyList(), materialId = it.materialId) }
                "corrigir" -> desfecho(
                    executor.executar { api.corrigirMaterial(p.ordemId, m.materialId.orEmpty(), MaterialCorrecaoPedido(m.quantidade)) },
                ) { Desfecho.Aceito(it.ordem, emptyList()) }
                "remover" -> desfecho(executor.executar { api.removerMaterial(p.ordemId, m.materialId.orEmpty()) }) {
                    Desfecho.Aceito(it.ordem, emptyList())
                }
                else -> Desfecho.Recusado("Esta versão do app não sabe enviar isto.")
            }
        }
        TipoPendente.CONTAGEM -> {
            val pedido = json.decodeFromString(ContagemPedido.serializer(), p.corpoJson)
            desfecho(executor.executar { api.contagem(pedido.copy(enviadoEm = Datas.agoraMesmo().toString())) }) {
                val texto = if (it.ajustes == 0) {
                    "Contagem lançada: o estoque já batia com o que foi contado."
                } else {
                    "Contagem lançada: ${it.ajustes} ${if (it.ajustes == 1) "ajuste" else "ajustes"} no saldo."
                }
                Desfecho.Aceito(null, listOf(texto))
            }
        }
        else -> Desfecho.Recusado("Esta versão do app não sabe enviar isto.")
    }

    private suspend fun enviarAnexo(p: PendenteEntidade): Desfecho {
        val caminho = arquivos.localizar(p.arquivo)?.takeIf { arquivos.temConteudo(it) }
            ?: return Desfecho.Recusado(FOTO_SUMIU)
        val dados = json.decodeFromString(AnexoNaFila.serializer(), p.corpoJson)
        val nome = Path(caminho).name
        val tipo = when (nome.substringAfterLast('.').lowercase()) {
            "png" -> "image/png"
            "mp4" -> "video/mp4"
            "mov" -> "video/quicktime"
            else -> "image/jpeg"
        }
        val resultado = executor.executar {
            api.anexar(
                id = p.ordemId,
                arquivo = ArquivoEnvio(caminho, nome, tipo),
                idCliente = p.idCliente,
                categoria = dados.categoria,
                itemId = dados.itemId,
                capturadoEm = dados.capturadoEm,
                latitude = dados.latitude?.toString(),
                longitude = dados.longitude?.toString(),
            )
        }
        return desfecho(resultado) { Desfecho.Aceito(it.ordem, emptyList(), anexoId = it.anexo.id) }
    }

    private fun <T> desfecho(r: Resultado<T>, ok: (T) -> Desfecho): Desfecho = when (r) {
        is Resultado.Ok -> ok(r.valor)
        is Resultado.Falha -> when (val e = r.erro) {
            ErroApp.SemConexao, ErroApp.TempoEsgotado -> Desfecho.Depois(EsperaEnvio(MotivoEspera.SEM_SINAL))
            is ErroApp.Servidor -> when {
                // Senha provisória que ainda não foi trocada é como estar fora: o servidor barra
                // tudo até a troca, e o que está na fila sobe depois dela.
                e.status == 401 || e.codigo == "trocar_senha" -> Desfecho.SemSessao
                // App velho demais: NADA é recusado nem apagado. Fica esperando a pessoa
                // atualizar, e sobe com a versão nova.
                e.status == 426 -> Desfecho.Depois(EsperaEnvio(MotivoEspera.APP_DESATUALIZADO, 426))
                // Servidor fora do ar, apressado ou sem o Drive: é esperar.
                e.status == 408 || e.status == 425 || e.status == 429 || e.status >= 500 ->
                    Desfecho.Depois(EsperaEnvio(MotivoEspera.SERVIDOR, e.status))
                // Sem o código do BB-Selebi, quem respondeu foi outro no caminho (o proxy, uma versão
                // do site sem esta rota). Não é recusa do que o técnico fez. Só o "grande demais" é.
                e.status == 413 && e.codigo == "http_413" ->
                    Desfecho.Recusado("O arquivo é grande demais para o servidor. Se for vídeo, grave um mais curto.")
                e.codigo == "http_${e.status}" -> Desfecho.Depois(EsperaEnvio(MotivoEspera.SERVIDOR, e.status))
                else -> Desfecho.Recusado(e.mensagem)
            }
            // Resposta que o app não entendeu. Pode ser passageiro, então nunca vira recusa.
            is ErroApp.Inesperado -> Desfecho.Depois(EsperaEnvio(MotivoEspera.SERVIDOR))
        }
    }

    private suspend fun aceito(p: PendenteEntidade, d: Desfecho.Aceito) {
        // A foto guardada passa a ter o nome do id do servidor — é por ele que a
        // cópia local a reencontra, sem baixar de novo.
        if (p.tipo == TipoPendente.ANEXO && d.anexoId != null) p.arquivo?.let { arquivos.renomear(it, d.anexoId) }
        banco.emTransacao {
            pendentes.apagar(p.idCliente)
            when (p.tipo) {
                TipoPendente.ANEXO -> dao.apagarAnexo(p.idCliente)
                TipoPendente.NOTA -> dao.apagarNota(p.idCliente)
                TipoPendente.MATERIAL -> d.materialId?.let { apontarPara(p, it) }
            }
            // A contagem não é de OS: não há cópia para gravar nem esquecer.
            if (p.tipo != TipoPendente.CONTAGEM) {
                if (d.ordem != null) copia.gravarUma(d.ordem) else copia.esquecer(p.ordemId)
            }
        }
        if (d.avisos.isNotEmpty()) {
            val agora = Datas.agoraMs()
            avisos.inserir(d.avisos.map { AvisoEntidade(ordemId = p.ordemId, texto = it, criadoEm = agora) })
        }
    }

    /** O que vinha atrás do registro: a correção e a retirada deste mesmo material. */
    private suspend fun atrasDe(p: PendenteEntidade): List<Pair<PendenteEntidade, MaterialNaFila>> =
        pendentes.daOrdem(p.ordemId).mapNotNull { d -> material(d)?.takeIf { it.materialId == p.idCliente }?.let { d to it } }

    /** O material ganhou o id do servidor: o que vinha atrás passa a apontar para ele, e a tela acompanha. */
    private suspend fun apontarPara(p: PendenteEntidade, materialId: String) {
        for ((d, m) in atrasDe(p)) {
            pendentes.mudarCorpo(d.idCliente, json.encodeToString(MaterialNaFila.serializer(), m.copy(materialId = materialId)))
        }
    }

    /**
     * O registro do material foi recusado, e a correção ou a retirada que vinham atrás
     * seriam recusadas também. A correção entra no próprio registro; a retirada leva o
     * registro junto. Devolve falso quando não sobrou nada para mostrar ao técnico.
     */
    private suspend fun juntarOQueVinhaAtras(p: PendenteEntidade): Boolean {
        val registro = material(p)?.takeIf { it.acao == "registrar" } ?: return true
        val atras = atrasDe(p)
        atras.forEach { (d, _) -> pendentes.apagar(d.idCliente) }
        if (atras.any { (_, m) -> m.acao == "remover" }) {
            pendentes.apagar(p.idCliente)
            return false
        }
        atras.lastOrNull()?.let { (_, m) ->
            pendentes.mudarCorpo(p.idCliente, json.encodeToString(MaterialNaFila.serializer(), registro.copy(quantidade = m.quantidade)))
        }
        return true
    }

    private suspend fun recusado(p: PendenteEntidade, mensagem: String) {
        banco.emTransacao {
            if (juntarOQueVinhaAtras(p)) pendentes.marcarErro(p.idCliente, mensagem)
            // A foto recusada não conta mais para o item; o arquivo fica até o técnico descartar.
            when (p.tipo) {
                TipoPendente.ANEXO -> {
                    dao.apagarAnexo(p.idCliente)
                    p.itemId?.let { copia.recalcular(it) }
                }
                TipoPendente.NOTA -> dao.apagarNota(p.idCliente)
                TipoPendente.MATERIAL -> copia.esquecerMaterial(p.ordemId, p.idCliente)
            }
        }
        if (p.tipo == TipoPendente.CONTAGEM) return
        // A cópia local ainda mostra o que o servidor recusou: volta a ser a dele.
        when (val r = executor.executar { api.ordem(p.ordemId) }) {
            is Resultado.Ok -> copia.gravarUma(r.valor.ordem)
            is Resultado.Falha -> if ((r.erro as? ErroApp.Servidor)?.status == 404) copia.esquecer(p.ordemId)
        }
    }

    companion object {
        /** Quantas vezes um item pode falhar antes de deixar de segurar as outras OS. */
        const val INSISTENCIA = 3

        /** É também a marca pela qual a foto é recuperada: mudar o texto deixa para trás as já recusadas. */
        const val FOTO_SUMIU = "A foto (ou o vídeo) sumiu do celular antes de subir. Faça de novo."

        /** A frase do servidor (`exigirApp`) quando falta trocar a senha provisória. */
        const val SENHA_PROVISORIA = "Troque a senha provisória para continuar."
    }
}
