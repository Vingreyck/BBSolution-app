package br.com.selebi.app.nucleo.modelo

import br.com.selebi.app.amostras.AmostrasExecucao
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
}
