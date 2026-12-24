package br.com.selebi.app.funcionalidade.execucao

import br.com.selebi.app.nucleo.modelo.AcaoOs
import br.com.selebi.app.nucleo.modelo.Campo
import br.com.selebi.app.nucleo.modelo.Envio
import br.com.selebi.app.nucleo.modelo.EsperaEnvio
import br.com.selebi.app.nucleo.modelo.ItemChecklist
import br.com.selebi.app.nucleo.modelo.MotivoEspera
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.RegrasEstoque
import br.com.selebi.app.nucleo.modelo.RegrasOs
import br.com.selebi.app.nucleo.modelo.Resposta
import br.com.selebi.app.nucleo.modelo.StatusOs
import br.com.selebi.app.nucleo.modelo.TipoEnvio
import br.com.selebi.app.nucleo.modelo.TipoResposta

/*
 * O roteiro da execução — o wizard sem tela, para ser testado em
 * milissegundos.
 *
 *   Chegada → um passo por item do checklist → Conclusão
 *
 * Um item por tela, e não o formulário inteiro: no telhado, com uma mão no
 * celular, é o que cabe — a pergunta, o botão da câmera e o "próximo", todos
 * grandes. O técnico anda para a frente e para trás à vontade, pula o que vai
 * fazer depois, e a Conclusão lista o que ficou faltando. Nada trava no meio:
 * quem trava é a conclusão, como no servidor.
 */

sealed interface Passo {
    val chave: String

    data object Chegada : Passo {
        override val chave = "chegada"
    }

    /** `numero` conta de 1; `total` é o tamanho do checklist. */
    data class Item(val itemId: String, val numero: Int, val total: Int) : Passo {
        override val chave = "item-$itemId"
    }

    /** O material usado (e o previsto, na instalação). Não trava nada: é registro. */
    data object Materiais : Passo {
        override val chave = "materiais"
    }

    data object Conclusao : Passo {
        override val chave = "conclusao"
    }
}

object Roteiro {

    fun passos(ordem: Ordem): List<Passo> = buildList {
        add(Passo.Chegada)
        ordem.checklist.forEachIndexed { i, item -> add(Passo.Item(item.id, i + 1, ordem.checklist.size)) }
        if (RegrasEstoque.temPasso(ordem)) add(Passo.Materiais)
        add(Passo.Conclusao)
    }

    /** O checklist só recebe resposta com o atendimento em curso — é o que mantém o tempo em campo honesto. */
    fun podeResponder(ordem: Ordem): Boolean = ordem.status == StatusOs.EM_ANDAMENTO

    /**
     * Onde o wizard abre: no item pedido (o técnico tocou nele no detalhe);
     * em atendimento, no primeiro obrigatório que falta; sem nada faltando, na
     * conclusão; fora de atendimento, na chegada.
     */
    fun passoInicial(ordem: Ordem, itemId: String? = null): Int {
        val passos = passos(ordem)
        if (itemId != null) {
            val i = passos.indexOfFirst { it is Passo.Item && it.itemId == itemId }
            if (i >= 0) return i
        }
        if (!podeResponder(ordem)) return 0
        val falta = ordem.checklist.indexOfFirst { it.obrigatorio && !it.concluido }
            .takeIf { it >= 0 }
            ?: ordem.checklist.indexOfFirst { !it.concluido && it.valor == null && ordem.fotosDo(it.id).isEmpty() }
        return if (falta >= 0) falta + 1 else passos.lastIndex
    }

    /**
     * O próximo obrigatório pendente depois do passo `depoisDe`, dando a volta
     * no checklist. Nulo quando não falta nenhum.
     */
    fun proximoPendente(ordem: Ordem, depoisDe: Int): Int? {
        val itens = ordem.checklist
        if (itens.isEmpty()) return null
        val inicio = (depoisDe - 1).coerceIn(-1, itens.lastIndex) // passo → índice do item
        for (k in 1..itens.size) {
            val i = (inicio + k).mod(itens.size)
            if (itens[i].obrigatorio && !itens[i].concluido) return i + 1
        }
        return null
    }

    // --- o que a tela faz sozinha ----------------------------------------------

    /** Quanto a tela espera antes de passar sozinha: o tempo de ler a barra e tocar para ficar. */
    const val PAUSA_DO_AVANCO_MS = 900

    /** O que se responde com um toque só. Número, texto, lista e serial podem estar pela metade. */
    private val DE_UM_TOQUE = setOf(TipoResposta.SIM_NAO, TipoResposta.CHECK, TipoResposta.ESCOLHA)

    private val SE_SIM = Regex("^\\s*se sim\\b", RegexOption.IGNORE_CASE)
    private val PEDE_FOTO = Regex("\\bfoto", RegexOption.IGNORE_CASE)
    private val OUTRO = Regex("^\\s*outr[oa]s?\\b", RegexOption.IGNORE_CASE)
    private val PEDE_EXPLICACAO = Regex("observa[çc][ãa]o|descrev|expli(que|car)|anot[ea]", RegexOption.IGNORE_CASE)

    /**
     * Para onde a tela vai sozinha depois deste toque; nulo para ficar no item.
     *
     * Só passa o toque que **termina** o item: resposta dada, sem foto nem
     * observação faltando. Quem volta a um item já cumprido para corrigir fica
     * nele, a não ser que esteja consertando o toque que acabou de dar
     * (`corrigindo`).
     *
     * O destino é o próximo que ainda não está feito, sempre para a frente. Sem
     * nenhum, o passo depois do checklist: os materiais ou a revisão, que lista
     * o que ficou para trás.
     */
    fun avancoSozinho(ordem: Ordem, passo: Int, item: ItemChecklist, valor: Resposta?, corrigindo: Boolean = false): Int? {
        if (!podeResponder(ordem) || valor == null || item.tipoResposta !in DE_UM_TOQUE) return null
        val indice = ordem.checklist.indexOfFirst { it.id == item.id }
        // O toque que chega atrasado, com o item já saindo da tela, não conta.
        if (indice < 0 || passo != indice + 1) return null
        val atual = ordem.checklist[indice]
        if (atual.concluido && !corrigindo) return null
        val fotos = ordem.fotosDo(item.id).size
        // Responder tira o item da visita de volta: aqui ele conta só pelo que tem.
        if (!RegrasOs.cumprido(atual, valor, fotos, agendar = false) || pedeMais(atual, valor, fotos)) return null
        val proximo = (indice + 1..ordem.checklist.lastIndex).firstOrNull { !ordem.checklist[it].concluido }
        return (proximo ?: ordem.checklist.size) + 1
    }

    /**
     * O item já está cumprido, mas ainda sobra o que escrever ou fotografar? A tela não
     * pode sair antes disso:
     *  - "Outro" e "Outra" pedem que se diga qual;
     *  - a ajuda pede uma foto ou uma explicação que o item não cobra. Em "Algum módulo
     *    com dano?", ela diz "Se sim, fotografe e descreva na observação".
     */
    private fun pedeMais(item: ItemChecklist, valor: Resposta, fotos: Int): Boolean {
        if (valor is Resposta.Texto && OUTRO.containsMatchIn(valor.valor) && item.observacao.isNullOrBlank()) return true
        val ajuda = item.ajuda ?: return false
        if (SE_SIM.containsMatchIn(ajuda) && valor == Resposta.Marcado(false)) return false
        return (fotos == 0 && PEDE_FOTO.containsMatchIn(ajuda)) ||
            (item.observacao.isNullOrBlank() && PEDE_EXPLICACAO.containsMatchIn(ajuda))
    }

    /** O fim da frase da barra: "Item cumprido · indo para o item 7". */
    fun recadoDoAvanco(destino: Passo): String = when (destino) {
        Passo.Chegada -> "indo para a chegada"
        Passo.Materiais -> "indo para os materiais"
        Passo.Conclusao -> "indo para a revisão"
        is Passo.Item -> "indo para o item ${destino.numero}"
    }

    /** O título do lembrete de quem está a caminho e já chegou perto. */
    fun textoPerto(metros: Int): String =
        if (metros < 50) "Você está no local do cliente" else "Você está a ${Campo.metros(metros)} do cliente"

    /** Quantas fotos este item ainda pede agora. Nenhuma fora de atendimento. */
    fun fotosQueFaltam(ordem: Ordem, itemId: String): Int {
        val item = ordem.checklist.firstOrNull { it.id == itemId } ?: return 0
        return if (podeResponder(ordem)) RegrasOs.fotosQueFaltam(item, ordem.fotosDo(itemId).size) else 0
    }

    /** Tirada mais uma, ainda falta outra? É quando a câmera abre de novo sozinha. */
    fun faltaFotoDepoisDesta(ordem: Ordem, itemId: String): Boolean = fotosQueFaltam(ordem, itemId) > 1

    /** O checklist agrupado por seção, com o passo de cada item — o índice do wizard. */
    fun secoes(ordem: Ordem): List<Pair<String?, List<Pair<Int, ItemChecklist>>>> {
        val grupos = mutableListOf<Pair<String?, MutableList<Pair<Int, ItemChecklist>>>>()
        ordem.checklist.forEachIndexed { i, item ->
            val ultimo = grupos.lastOrNull()
            if (ultimo != null && ultimo.first == item.secao) {
                ultimo.second.add(i + 1 to item)
            } else {
                grupos.add(item.secao to mutableListOf(i + 1 to item))
            }
        }
        return grupos
    }

    /** "Item 5 de 17 · Padrão de entrada". */
    fun rotulo(passo: Passo, ordem: Ordem): String = when (passo) {
        Passo.Chegada -> "Chegada"
        Passo.Materiais -> "Materiais"
        Passo.Conclusao -> "Revisão e conclusão"
        is Passo.Item -> {
            val secao = ordem.checklist.firstOrNull { it.id == passo.itemId }?.secao
            "Item ${passo.numero} de ${passo.total}" + (secao?.let { " · $it" } ?: "")
        }
    }

    /**
     * O que dizer no alto da folha da fila: o que está acontecendo e o que fazer.
     *
     * O texto muda com o sistema: só o Android sobe com o app fechado, então só
     * ele pode dizer "não precisa esperar". No iPhone o técnico precisa saber
     * que o app tem que estar aberto.
     */
    fun resumoDaFila(envios: List<Envio>, online: Boolean, espera: EsperaEnvio?, sobeComAppFechado: Boolean): String {
        val esperando = envios.count { !it.recusado }
        val guardado = "Está tudo guardado aqui"
        val sozinho = if (sobeComAppFechado) "" else " Deixe o BB-Selebi aberto."
        return when {
            envios.isEmpty() -> "Tudo o que você fez nesta OS já está no BB-Selebi."
            esperando == 0 -> "O servidor recusou o que está abaixo. Veja o motivo, corrija e tente de novo, ou descarte."
            !online -> if (sobeComAppFechado) {
                "Sem sinal agora. $guardado e sobe sozinho quando a conexão voltar — mesmo com o app fechado."
            } else {
                "Sem sinal agora. $guardado e sobe quando a conexão voltar. Abra o BB-Selebi quando tiver sinal."
            }
            espera?.motivo == MotivoEspera.APP_DESATUALIZADO ->
                "Esta versão do BB-Selebi está desatualizada. Atualize o aplicativo na loja: $guardado e sobe depois da atualização."
            espera?.motivo == MotivoEspera.SERVIDOR ->
                "O servidor está com problema" + (espera.codigo?.let { " (erro $it)" } ?: "") +
                    ". $guardado e o app tenta de novo sozinho.$sozinho"
            espera?.motivo == MotivoEspera.SEM_SINAL ->
                "O sinal está fraco e o envio não completou. $guardado e o app tenta de novo sozinho.$sozinho"
            else -> if (sobeComAppFechado) "Subindo. Não precisa esperar com o app aberto." else "Subindo. Deixe o BB-Selebi aberto até terminar."
        }
    }

    /** O recado da tela de fim enquanto há o que subir. Só o Android sobe com o app fechado. */
    fun recadoDoFim(online: Boolean, sobeComAppFechado: Boolean): String = when {
        online && sobeComAppFechado -> "Subindo para o BB-Selebi. Pode guardar o celular."
        online -> "Subindo para o BB-Selebi. Deixe o app aberto até terminar."
        sobeComAppFechado -> "Está tudo guardado no celular e sobe sozinho quando o sinal voltar, mesmo com o app fechado."
        else -> "Está tudo guardado no celular. Abra o BB-Selebi quando tiver sinal, e o que falta sobe."
    }

    /** Uma linha da fila em palavras: "Foto · Disjuntor do padrão — amperagem". */
    fun descrever(envio: Envio, ordem: Ordem?): String {
        val item = envio.itemId?.let { id -> ordem?.checklist?.firstOrNull { it.id == id }?.descricao }
        return when (envio.tipo) {
            TipoEnvio.ACAO -> when (envio.acao) {
                AcaoOs.DESLOCAMENTO -> "Saiu para o local"
                AcaoOs.INICIAR -> "Atendimento iniciado"
                AcaoOs.PAUSAR -> "Pausa"
                AcaoOs.RETOMAR -> "Atendimento retomado"
                AcaoOs.CONCLUIR -> "Conclusão da OS"
                AcaoOs.NAO_ATENDIDA -> "Não atendida"
                null -> "Ação"
            }
            TipoEnvio.RESPOSTA -> "Resposta" + (item?.let { " · $it" } ?: "")
            TipoEnvio.FOTO -> "Foto" + (item?.let { " · $it" } ?: "")
            TipoEnvio.VIDEO -> "Vídeo" + (item?.let { " · $it" } ?: "")
            TipoEnvio.ASSINATURA -> "Assinatura do cliente"
            TipoEnvio.NOTA -> "Nota para o escritório"
            TipoEnvio.MATERIAL -> "Material usado"
            TipoEnvio.CONTAGEM -> "Contagem do estoque"
        }
    }

    /**
     * A mensagem pronta para avisar o cliente pelo WhatsApp que o técnico está
     * a caminho — o "já estou indo" que hoje sai digitado no sinal vermelho.
     */
    fun mensagemACaminho(ordem: Ordem, tecnico: String?, empresa: String?): String {
        val cliente = ordem.cliente.nome.trim().substringBefore(' ')
        val quem = listOfNotNull(tecnico?.trim()?.substringBefore(' '), empresa?.let { "da $it" })
            .joinToString(", ")
            .ifBlank { null }
        return buildString {
            append("Olá, $cliente! ")
            if (quem != null) append("Aqui é $quem. ")
            append("Estou a caminho para a ${ordem.tipo.rotulo.lowercase()} (OS ${ordem.numeroFormatado}).")
        }
    }

    /** O texto que acompanha o link do relatório. */
    fun mensagemRelatorio(ordem: Ordem, link: String, empresa: String?): String {
        val cliente = ordem.cliente.nome.trim().substringBefore(' ')
        return "Olá, $cliente! Segue o relatório da ${ordem.tipo.rotulo.lowercase()} " +
            "(OS ${ordem.numeroFormatado})" + (empresa?.let { ", da $it" } ?: "") + ":\n$link"
    }
}
