package br.com.selebi.app.nucleo.modelo

import br.com.selebi.app.funcionalidade.ordens.normalizar
import kotlinx.datetime.DateTimeUnit
import kotlinx.datetime.LocalDate
import kotlinx.datetime.plus
import kotlin.math.abs
import kotlin.math.roundToLong

/**
 * O estoque da empresa, como o site cadastra (Estoque → Saldo). O app guarda a
 * lista no celular para achar o material sem sinal; o saldo é o da última
 * sincronização e só informa — usar além do saldo não trava, como no site.
 */
data class ItemEstoque(
    val id: String,
    val nome: String,
    val unidade: String,
    val saldo: Double,
    val codigo: String? = null,
    /** O código de barras (EAN), para o leitor achar o item. */
    val ean: String? = null,
)

/** O material registrado como usado na OS — o que desconta do estoque. */
data class MaterialUsado(
    val id: String,
    val itemId: String,
    val nome: String,
    val unidade: String,
    val quantidade: Double,
    val observacao: String? = null,
    /** Registrado aqui e ainda esperando sinal. */
    val pendente: Boolean = false,
)

/** O material previsto da OS (na instalação, o kit do projeto). Não desconta nada até ser confirmado. */
data class MaterialPrevisto(
    val id: String,
    /** Nulo: o kit cita algo que ainda não é item do estoque. */
    val itemId: String?,
    val nome: String,
    val unidade: String,
    val quantidade: Double,
)

/** Uma linha do passo "Materiais": o previsto e o que já foi registrado do mesmo item, lado a lado. */
data class LinhaMaterial(
    val previsto: MaterialPrevisto?,
    val usado: MaterialUsado?,
) {
    val nome: String get() = usado?.nome ?: previsto!!.nome
    val unidade: String get() = usado?.unidade ?: previsto!!.unidade
}

/** Uma linha do "O que levar": o material somado de todas as OS do dia. */
data class ParaLevar(
    /** O item do estoque, ou o nome quando o kit cita algo que ainda não é item. */
    val chave: String,
    val nome: String,
    val unidade: String,
    val quantidade: Double,
    /** O que o estoque diz que tem. Nulo quando não é item do estoque. */
    val saldo: Double? = null,
) {
    /** Quanto o estoque fica devendo para esta carga. */
    val falta: Double get() = saldo?.let { RegrasEstoque.arredondar((quantidade - it).coerceAtLeast(0.0)) } ?: 0.0
}

/** O material para carregar no carro: de que dia, para quantas OS e a lista. */
data class CargaDoDia(val dia: LocalDate, val ordens: Int, val itens: List<ParaLevar>)

/**
 * As contas do estoque no celular, sem tela: busca, leitor de código e o
 * cruzamento do previsto com o usado. Iguais às do site (`src/estoque/regras.ts`).
 */
object RegrasEstoque {
    const val QUANTIDADE_MAXIMA = 100_000.0

    /** "2,5", "10" → número; nulo se não servir (zero, negativo, texto). */
    fun quantidade(texto: String): Double? {
        val n = texto.trim().replace(".", "").replace(',', '.').toDoubleOrNull() ?: return null
        if (n <= 0 || n > QUANTIDADE_MAXIMA || n.isNaN()) return null
        return arredondar(n)
    }

    /** Contagem aceita zero (não tem nenhum). */
    fun contado(texto: String): Double? {
        val n = texto.trim().replace(".", "").replace(',', '.').toDoubleOrNull() ?: return null
        if (n < 0 || n > 1_000_000 || n.isNaN()) return null
        return arredondar(n)
    }

    fun arredondar(n: Double): Double = (n * 1000).roundToLong() / 1000.0

    /** "10", "2,5", "1.234" — como a tela mostra. */
    fun legivel(n: Double): String {
        val r = arredondar(n)
        val inteiro = r.toLong()
        val frac = abs(r - inteiro)
        val milhar = abs(inteiro).toString().reversed().chunked(3).joinToString(".").reversed()
        val base = (if (r < 0) "-" else "") + milhar
        if (frac < 0.0005) return base
        val decimais = ((frac * 1000).roundToLong()).toString().padStart(3, '0').trimEnd('0')
        return "$base,$decimais"
    }

    /** O EAN/GTIN válido (8, 12, 13 ou 14 dígitos, com o dígito verificador certo). Nulo se não for. */
    fun eanValido(bruto: String?): String? {
        val d = bruto.orEmpty().filter { it.isDigit() }
        if (d.length !in setOf(8, 12, 13, 14) || d.all { it == '0' }) return null
        val corpo = d.dropLast(1).reversed()
        val soma = corpo.mapIndexed { i, c -> (c - '0') * (if (i % 2 == 0) 3 else 1) }.sum()
        return if ((10 - soma % 10) % 10 == d.last() - '0') d else null
    }

    /** O item do código lido: pelo EAN, pelo código do fornecedor ou pelo nome exato. Nulo se nenhum ou mais de um. */
    fun porCodigo(itens: List<ItemEstoque>, lido: String): ItemEstoque? {
        val t = lido.trim()
        if (t.isEmpty()) return null
        val ean = eanValido(t)
        val achados = itens.filter {
            (ean != null && it.ean == ean) ||
                (it.codigo != null && it.codigo.trim().equals(t, ignoreCase = true)) ||
                chave(it.nome) == chave(t)
        }
        return achados.singleOrNull()
    }

    /** A lista filtrada pelo que foi digitado: cada palavra precisa aparecer no nome ou no código. */
    fun buscar(itens: List<ItemEstoque>, texto: String, limite: Int = 50): List<ItemEstoque> {
        val palavras = normalizar(texto).split(' ', '-', '/').filter { it.isNotBlank() }
        if (palavras.isEmpty()) return itens.take(limite)
        return itens.filter { i ->
            val alvo = normalizar("${i.nome} ${i.codigo.orEmpty()} ${i.ean.orEmpty()}")
            palavras.all { it in alvo }
        }.take(limite)
    }

    /**
     * O que o passo "Materiais" mostra: cada previsto com o que já foi
     * registrado do mesmo item, e depois o que foi registrado fora do previsto.
     */
    fun linhas(ordem: Ordem): List<LinhaMaterial> {
        val usados = ordem.materiais.toMutableList()
        val linhas = ordem.previstos.map { p ->
            val usado = p.itemId?.let { id -> usados.firstOrNull { it.itemId == id } }
            if (usado != null) usados.remove(usado)
            LinhaMaterial(p, usado)
        }
        return linhas + usados.map { LinhaMaterial(null, it) }
    }

    /** Previstos com item do estoque e ainda não registrados — o "confirmar tudo". */
    fun previstosAConfirmar(ordem: Ordem): List<MaterialPrevisto> =
        linhas(ordem).filter { it.usado == null && it.previsto?.itemId != null }.mapNotNull { it.previsto }

    /**
     * O que esta pessoa precisa levar: o previsto das OS dela, somado item por item. Vale o dia
     * de hoje; sem nada a levar hoje, o de amanhã, para quem carrega o carro na véspera.
     *
     * A OS que já está em atendimento não entra (o material dela já está lá), e o que já foi
     * registrado como usado sai da conta.
     */
    fun oQueLevar(ordens: List<Ordem>, usuarioId: String?, hoje: LocalDate, estoque: List<ItemEstoque>): CargaDoDia? {
        if (usuarioId == null) return null
        val minhas = ordens.filter { it.aberta && it.status != StatusOs.EM_ANDAMENTO && it.responsavel?.id == usuarioId }
        for (dia in listOf(hoje, hoje.plus(1, DateTimeUnit.DAY))) {
            val porOrdem = minhas.filter { it.agendadaPara?.date == dia }.map(::previstoSemUso).filter { it.isNotEmpty() }
            if (porOrdem.isEmpty()) continue
            val itens = porOrdem.flatten()
                .groupBy { it.itemId ?: (chave(it.nome) + "|" + chave(it.unidade)) }
                .map { (chave, iguais) ->
                    val p = iguais.first()
                    ParaLevar(
                        chave = chave,
                        nome = p.nome,
                        unidade = p.unidade,
                        quantidade = arredondar(iguais.sumOf { it.quantidade }),
                        saldo = p.itemId?.let { id -> estoque.firstOrNull { it.id == id }?.saldo },
                    )
                }
            return CargaDoDia(dia, porOrdem.size, itens)
        }
        return null
    }

    private fun previstoSemUso(ordem: Ordem): List<MaterialPrevisto> = linhas(ordem).mapNotNull { l ->
        l.previsto?.let { p -> p.copy(quantidade = arredondar(p.quantidade - (l.usado?.quantidade ?: 0.0))) }?.takeIf { it.quantidade > 0 }
    }

    /** O wizard mostra o passo "Materiais"? Vistoria não usa material. */
    fun temPasso(ordem: Ordem): Boolean = ordem.tipo != TipoOs.VISTORIA

    private fun chave(t: String): String = normalizar(t).filter { it.isLetterOrDigit() }
}
