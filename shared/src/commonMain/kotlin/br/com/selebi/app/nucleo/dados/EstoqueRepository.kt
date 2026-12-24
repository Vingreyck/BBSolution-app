package br.com.selebi.app.nucleo.dados

import br.com.selebi.app.nucleo.banco.PendenteEntidade
import br.com.selebi.app.nucleo.modelo.ItemEstoque
import br.com.selebi.app.nucleo.modelo.MaterialPrevisto
import br.com.selebi.app.nucleo.modelo.MaterialUsado
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.RegrasEstoque
import br.com.selebi.app.nucleo.rede.ContagemPedido
import br.com.selebi.app.nucleo.rede.ExecutorApi
import br.com.selebi.app.nucleo.rede.ItemEstoqueDto
import br.com.selebi.app.nucleo.rede.LinhaContagemDto
import br.com.selebi.app.nucleo.rede.Resultado
import br.com.selebi.app.nucleo.rede.SelebiApi
import br.com.selebi.app.nucleo.util.Datas
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.datetime.Instant
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json
import kotlin.uuid.ExperimentalUuidApi
import kotlin.uuid.Uuid

/** Uma linha da contagem pela metade, como fica guardada no celular. */
@Serializable
data class LinhaContada(
    val itemId: String,
    val contado: String,
    val ean: String? = null,
    /** Quando este número foi contado. O que entrar ou sair depois disso não se perde, mesmo que a contagem suba à noite. */
    val em: Long? = null,
)

@Serializable
data class ContagemGuardada(val idCliente: String, val linhas: List<LinhaContada> = emptyList())

/**
 * O estoque no celular: a lista que o site cadastra (para achar o material
 * sem sinal), o material usado na OS e a contagem de inventário.
 *
 * Material e contagem passam pela [FilaEnvio], como tudo o que o técnico faz:
 * com sinal sobe em segundos, sem sinal espera. Cada função devolve a frase do
 * problema, ou nulo quando deu certo.
 */
class EstoqueRepository(
    private val api: SelebiApi,
    private val executor: ExecutorApi,
    private val preferencias: PreferenciasApp,
    private val fila: FilaEnvio,
    private val sessao: SessaoRepository,
    private val json: Json,
) {
    private val lista = ListSerializer(ItemEstoqueDto.serializer())

    /** A última lista que o celular viu, ordenada pelo nome. */
    val itens: Flow<List<ItemEstoque>> = preferencias.estoque.map { texto ->
        texto?.let { runCatching { json.decodeFromString(lista, it) }.getOrNull() }.orEmpty()
            .map { ItemEstoque(it.id, it.nome, it.unidade, it.saldo, it.codigo, it.ean) }
            .sortedBy { it.nome.lowercase() }
    }

    val atualizadoEm: Flow<Instant?> = preferencias.estoqueEm

    /** Busca a lista no servidor. Sem sinal (ou servidor antigo), fica a que já estava. */
    suspend fun atualizar(): Boolean {
        val r = executor.executar { api.estoque() }
        if (r !is Resultado.Ok) return false
        preferencias.guardarEstoque(json.encodeToString(lista, r.valor.itens), Datas.lerInstante(r.valor.geradoEm) ?: Datas.agoraMesmo())
        return true
    }

    // --- material usado na OS -----------------------------------------------

    private fun podeMexer(ordem: Ordem): String? = when {
        ordem.status.encerrada -> "A OS já foi encerrada: o material dela é corrigido pelo escritório."
        else -> null
    }

    /** Registra o material usado: desconta do estoque quando subir. */
    suspend fun registrar(ordem: Ordem, item: ItemEstoque, quantidade: Double, observacao: String? = null): String? {
        val usuario = sessao.usuarioAtual() ?: return "Sua sessão acabou. Entre de novo."
        podeMexer(ordem)?.let { return it }
        if (quantidade <= 0 || quantidade > RegrasEstoque.QUANTIDADE_MAXIMA) return "Diga a quantidade usada (maior que zero)."
        enfileirar(
            ordem.id,
            usuario.id,
            MaterialNaFila("registrar", item.id, item.nome, item.unidade, RegrasEstoque.arredondar(quantidade), observacao?.trim()?.take(500)?.ifBlank { null }),
        )
        return null
    }

    /** Confirma o previsto como usado, na quantidade dada (o técnico pode ajustar). */
    suspend fun confirmarPrevisto(ordem: Ordem, previsto: MaterialPrevisto, quantidade: Double): String? {
        val itemId = previsto.itemId ?: return "Este item do kit ainda não está no estoque: adicione pelo botão de baixo."
        return registrar(ordem, ItemEstoque(itemId, previsto.nome, previsto.unidade, 0.0), quantidade, "Previsto no kit")
    }

    /** "Confirmar tudo": cada previsto com item e ainda não registrado, na quantidade prevista. */
    suspend fun confirmarTodos(ordem: Ordem): String? {
        val lista = RegrasEstoque.previstosAConfirmar(ordem)
        if (lista.isEmpty()) return "Não há previsto para confirmar."
        for (p in lista) confirmarPrevisto(ordem, p, p.quantidade)?.let { return it }
        return null
    }

    /**
     * Corrige a quantidade. Material que nunca saiu do celular muda na própria
     * fila; o que já saiu (mesmo sem resposta) recebe a correção pelo mesmo id.
     */
    suspend fun corrigir(ordem: Ordem, material: MaterialUsado, quantidade: Double): String? {
        val usuario = sessao.usuarioAtual() ?: return "Sua sessão acabou. Entre de novo."
        podeMexer(ordem)?.let { return it }
        if (quantidade <= 0 || quantidade > RegrasEstoque.QUANTIDADE_MAXIMA) return "Para tirar o material, use a lixeira."
        val q = RegrasEstoque.arredondar(quantidade)
        if (!fila.corrigirSeNaoSaiu(material.id, q)) {
            enfileirar(ordem.id, usuario.id, MaterialNaFila("corrigir", material.itemId, material.nome, material.unidade, q, materialId = material.id))
        }
        return null
    }

    /** Tira o material da OS: o que tinha saído volta para o estoque. */
    suspend fun remover(ordem: Ordem, material: MaterialUsado): String? {
        val usuario = sessao.usuarioAtual() ?: return "Sua sessão acabou. Entre de novo."
        podeMexer(ordem)?.let { return it }
        if (!fila.descartarSeNaoSaiu(material.id)) {
            enfileirar(ordem.id, usuario.id, MaterialNaFila("remover", material.itemId, material.nome, material.unidade, materialId = material.id))
        }
        return null
    }

    private suspend fun enfileirar(ordemId: String, usuarioId: String, m: MaterialNaFila) {
        fila.enfileirar(
            PendenteEntidade(
                idCliente = novoId(),
                ordemId = ordemId,
                usuarioId = usuarioId,
                tipo = TipoPendente.MATERIAL,
                corpoJson = json.encodeToString(MaterialNaFila.serializer(), m),
                itemId = null,
                criadoEm = Datas.agoraMs(),
            ),
        )
    }

    // --- contagem de inventário ---------------------------------------------

    val contagem: Flow<ContagemGuardada> = preferencias.contagem.map { texto ->
        texto?.let { runCatching { json.decodeFromString(ContagemGuardada.serializer(), it) }.getOrNull() }
            ?: ContagemGuardada(novoId())
    }

    suspend fun guardarContagem(c: ContagemGuardada) =
        preferencias.guardarContagem(json.encodeToString(ContagemGuardada.serializer(), c), dono = sessao.usuario?.id)

    suspend fun recomecarContagem() = preferencias.guardarContagem(null)

    /** Fecha a contagem: vai para a fila (o servidor ajusta o saldo de cada item contado) e o rascunho some. */
    suspend fun enviarContagem(c: ContagemGuardada, observacao: String?): String? {
        val usuario = sessao.usuarioAtual() ?: return "Sua sessão acabou. Entre de novo."
        val linhas = c.linhas.mapNotNull { l ->
            RegrasEstoque.contado(l.contado)?.let { n ->
                LinhaContagemDto(l.itemId, n, l.ean, contadoEm = l.em?.let { Instant.fromEpochMilliseconds(it).toString() })
            }
        }
        if (linhas.isEmpty()) return "Conte pelo menos um item."
        val pedido = ContagemPedido(c.idCliente, linhas, observacao?.trim()?.take(300)?.ifBlank { null })
        fila.enfileirar(
            PendenteEntidade(
                idCliente = c.idCliente,
                ordemId = "",
                usuarioId = usuario.id,
                tipo = TipoPendente.CONTAGEM,
                corpoJson = json.encodeToString(ContagemPedido.serializer(), pedido),
                criadoEm = Datas.agoraMs(),
            ),
        )
        recomecarContagem()
        return null
    }

    @OptIn(ExperimentalUuidApi::class)
    private fun novoId(): String = Uuid.random().toString()
}
