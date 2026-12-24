package br.com.selebi.app.nucleo.modelo

import br.com.selebi.app.amostras.Amostras
import br.com.selebi.app.amostras.AmostrasExecucao
import br.com.selebi.app.amostras.plusDays
import br.com.selebi.app.amostras.withHour
import kotlinx.datetime.LocalDateTime
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** As contas do estoque no celular — as mesmas do site (`src/estoque/regras.ts`). */
class RegrasEstoqueTest {
    private val itens = AmostrasExecucao.estoque()

    @Test
    fun `quantidade aceita virgula e recusa zero e texto`() {
        assertEquals(2.5, RegrasEstoque.quantidade("2,5")!!, 0.0)
        assertEquals(1234.0, RegrasEstoque.quantidade("1.234")!!, 0.0)
        assertNull(RegrasEstoque.quantidade("0"))
        assertNull(RegrasEstoque.quantidade("dez"))
        assertEquals(0.0, RegrasEstoque.contado("0")!!, 0.0)
        assertNull(RegrasEstoque.contado("-1"))
    }

    @Test
    fun `numero legivel como no site`() {
        assertEquals("10", RegrasEstoque.legivel(10.0))
        assertEquals("2,5", RegrasEstoque.legivel(2.5))
        assertEquals("1.234", RegrasEstoque.legivel(1234.0))
        assertEquals("-3", RegrasEstoque.legivel(-3.0))
    }

    @Test
    fun `codigo de barras valido e leitor acha o item`() {
        assertEquals("7891234567895", RegrasEstoque.eanValido("789 1234 56789-5"))
        assertNull(RegrasEstoque.eanValido("7891234567890"))
        assertNull(RegrasEstoque.eanValido("SEM GTIN"))
        assertEquals("e4", RegrasEstoque.porCodigo(itens, "7891234567895")?.id)
        assertEquals("e3", RegrasEstoque.porCodigo(itens, "mc4")?.id)
        assertNull(RegrasEstoque.porCodigo(itens, "0000000000000"))
    }

    @Test
    fun `busca sem acento e por varias palavras`() {
        assertEquals(listOf("e2"), RegrasEstoque.buscar(itens, "modulo 710").map { it.id })
        assertEquals(listOf("e4", "e5"), RegrasEstoque.buscar(itens, "cabo 6").map { it.id })
        assertEquals(itens.size, RegrasEstoque.buscar(itens, "").size)
    }

    @Test
    fun `previsto e usado lado a lado, e o que falta confirmar`() {
        val ordem = AmostrasExecucao.instalacaoComMateriais()
        val linhas = RegrasEstoque.linhas(ordem)
        assertEquals(5, linhas.size)
        assertEquals("m1", linhas[0].usado?.id)
        assertNull("o conector previsto ainda não foi registrado", linhas[2].usado)
        assertEquals("o cabo foi registrado fora do previsto", "m3", linhas[4].usado?.id)
        assertEquals(listOf("p3"), RegrasEstoque.previstosAConfirmar(ordem).map { it.id })
    }

    @Test
    fun `vistoria nao tem passo de materiais`() {
        assertFalse(RegrasEstoque.temPasso(AmostrasExecucao.vistoriaEmCampo()))
        assertTrue(RegrasEstoque.temPasso(AmostrasExecucao.instalacaoParaConcluir()))
    }

    // --- o que levar (23/12/2026) ------------------------------------------------

    private val agora = Amostras.agora
    private val eu = Pessoa("u2", "Diego Andrade")

    private fun instalacao(id: String, dia: LocalDateTime, status: StatusOs = StatusOs.AGENDADA, quem: Pessoa = eu) =
        AmostrasExecucao.instalacaoComMateriais().copy(id = id, status = status, agendadaPara = dia, responsavel = quem, materiais = emptyList())

    @Test
    fun `o que levar soma o previsto das OS de hoje e aponta o que o estoque nao tem`() {
        val ordens = listOf(
            instalacao("a", agora),
            instalacao("b", agora.withHour(15)),
            instalacao("amanha", agora.plusDays(1)),
            instalacao("de-outro", agora, quem = Pessoa("u3", "Rafael Oliveira")),
            instalacao("ja-la", agora, status = StatusOs.EM_ANDAMENTO),
            instalacao("cancelada", agora, status = StatusOs.CANCELADA),
        )
        val carga = RegrasEstoque.oQueLevar(ordens, "u2", agora.date, itens)!!
        assertEquals(agora.date, carga.dia)
        assertEquals(2, carga.ordens)
        assertEquals(listOf(4.0, 16.0, 8.0, 4.0), carga.itens.map { it.quantidade })
        // O estoque tem 3 microinversores e a carga pede 4.
        assertEquals(1.0, carga.itens[0].falta, 0.0)
        assertEquals(0.0, carga.itens[1].falta, 0.0)
        // O que o kit cita e ainda não é item do estoque entra na lista, sem dizer que falta.
        assertNull(carga.itens[3].saldo)
        assertEquals(0.0, carga.itens[3].falta, 0.0)
    }

    @Test
    fun `o que ja foi registrado sai da conta, e sem nada hoje vale amanha`() {
        val parcial = instalacao("a", agora).copy(
            materiais = listOf(
                MaterialUsado("m1", "e1", "Microinversor Hoymiles HMS-2000-4T", "un", 2.0),
                MaterialUsado("m2", "e2", "Módulo Trina Vertex N 710 W", "un", 3.0),
            ),
        )
        assertEquals(listOf(5.0, 4.0, 2.0), RegrasEstoque.oQueLevar(listOf(parcial), "u2", agora.date, itens)!!.itens.map { it.quantidade })

        val amanha = RegrasEstoque.oQueLevar(listOf(instalacao("b", agora.plusDays(1))), "u2", agora.date, itens)!!
        assertEquals(agora.plusDays(1).date, amanha.dia)
        assertNull("depois de amanhã ainda não", RegrasEstoque.oQueLevar(listOf(instalacao("c", agora.plusDays(2))), "u2", agora.date, itens))
        assertNull(RegrasEstoque.oQueLevar(emptyList(), "u2", agora.date, itens))
    }
}
