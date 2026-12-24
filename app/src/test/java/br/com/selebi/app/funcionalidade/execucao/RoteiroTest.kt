package br.com.selebi.app.funcionalidade.execucao

import br.com.selebi.app.amostras.AmostrasExecucao
import br.com.selebi.app.nucleo.modelo.AcaoOs
import br.com.selebi.app.nucleo.modelo.Envio
import br.com.selebi.app.nucleo.modelo.AnexoOs
import br.com.selebi.app.nucleo.modelo.EsperaEnvio
import br.com.selebi.app.nucleo.modelo.ExigeObservacao
import br.com.selebi.app.nucleo.modelo.ItemChecklist
import br.com.selebi.app.nucleo.modelo.MotivoEspera
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.Resposta
import br.com.selebi.app.nucleo.modelo.StatusOs
import br.com.selebi.app.nucleo.modelo.TipoEnvio
import br.com.selebi.app.nucleo.modelo.TipoResposta
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlinx.datetime.Instant

/** O wizard sem tela: quais passos, onde abre, para onde pula. */
class RoteiroTest {
    private val agendada = AmostrasExecucao.vistoriaAgendada()
    private val emCampo = AmostrasExecucao.vistoriaEmCampo()

    @Test
    fun `chegada, um passo por item e a conclusao`() {
        val passos = Roteiro.passos(emCampo)
        assertEquals(emCampo.checklist.size + 2, passos.size)
        assertEquals(Passo.Chegada, passos.first())
        assertEquals(Passo.Conclusao, passos.last())
        assertEquals(Passo.Item("v05", 5, 17), passos[5])
    }

    @Test
    fun `instalacao tem o passo de materiais antes da conclusao, a vistoria nao`() {
        val instalacao = AmostrasExecucao.instalacaoParaConcluir()
        val passos = Roteiro.passos(instalacao)
        assertEquals(instalacao.checklist.size + 3, passos.size)
        assertEquals(Passo.Materiais, passos[passos.lastIndex - 1])
        assertEquals("Materiais", Roteiro.rotulo(Passo.Materiais, instalacao))
        assertFalse(Roteiro.passos(emCampo).contains(Passo.Materiais))
    }

    @Test
    fun `fora de atendimento abre na chegada e nao deixa responder`() {
        assertEquals(0, Roteiro.passoInicial(agendada))
        assertFalse(Roteiro.podeResponder(agendada))
        assertFalse(Roteiro.podeResponder(emCampo.copy(status = StatusOs.AGUARDANDO_PECA)))
        assertTrue(Roteiro.podeResponder(emCampo))
    }

    @Test
    fun `em atendimento abre no primeiro obrigatorio que falta`() {
        // v05, o disjuntor: tem resposta, mas falta a foto.
        assertEquals(5, Roteiro.passoInicial(emCampo))
    }

    @Test
    fun `tocar num item do detalhe abre nele`() {
        assertEquals(12, Roteiro.passoInicial(agendada, itemId = "v12"))
        assertEquals(0, Roteiro.passoInicial(agendada, itemId = "nao-existe"))
    }

    @Test
    fun `tudo cumprido abre na conclusao`() {
        val pronta = emCampo.copy(checklist = emCampo.checklist.map { it.copy(concluido = true) })
        assertEquals(Roteiro.passos(pronta).lastIndex, Roteiro.passoInicial(pronta))
    }

    @Test
    fun `proximo pendente da a volta no checklist`() {
        assertEquals(7, Roteiro.proximoPendente(emCampo, depoisDe = 5))
        // Do último item, volta para o começo: o primeiro obrigatório que falta é o v05.
        assertEquals(5, Roteiro.proximoPendente(emCampo, depoisDe = 17))
        val pronta = emCampo.copy(checklist = emCampo.checklist.map { it.copy(concluido = true) })
        assertNull(Roteiro.proximoPendente(pronta, depoisDe = 3))
    }

    // --- passar sozinho para o próximo item ------------------------------------

    private val sim = Resposta.Marcado(true)
    private val nao = Resposta.Marcado(false)

    private fun item(
        id: String,
        tipo: TipoResposta = TipoResposta.SIM_NAO,
        feito: Boolean = false,
        fotosMinimas: Int = 0,
        ajuda: String? = null,
        observacao: String? = null,
        exige: ExigeObservacao = ExigeObservacao.NAO,
        obrigatorio: Boolean = true,
    ) = ItemChecklist(
        id, 0, "Item $id", obrigatorio = obrigatorio, concluido = feito, observacao = observacao, ajuda = ajuda,
        tipoResposta = tipo, fotosMinimas = fotosMinimas, exigeObservacao = exige,
    )

    private fun os(vararg itens: ItemChecklist): Ordem = emCampo.copy(checklist = itens.toList(), anexos = emptyList())

    private fun Ordem.comFoto(itemId: String) = copy(anexos = anexos + AnexoOs("foto-$itemId-${anexos.size}", itemId, "foto", null))

    private fun avanco(ordem: Ordem, itemId: String, valor: Resposta?, passo: Int = ordem.checklist.indexOfFirst { it.id == itemId } + 1) =
        Roteiro.avancoSozinho(ordem, passo, ordem.checklist.first { it.id == itemId }, valor)

    @Test
    fun `o toque que cumpre o item leva ao proximo, seja sim ou nao`() {
        val ordem = os(item("a"), item("b"), item("c"))
        assertEquals(2, avanco(ordem, "a", sim))
        assertEquals(2, avanco(ordem, "a", nao))
        val outros = os(item("a", TipoResposta.CHECK), item("b", TipoResposta.ESCOLHA), item("c"))
        assertEquals(2, avanco(outros, "a", sim))
        assertEquals(3, avanco(outros, "b", Resposta.Texto("Bipolar")))
    }

    @Test
    fun `pula os que ja estao cumpridos, para em opcional que falta, e nunca volta sozinho`() {
        assertEquals(4, avanco(os(item("a"), item("b"), item("c", feito = true), item("d")), "b", sim))
        assertEquals(3, avanco(os(item("a"), item("b"), item("c", obrigatorio = false)), "b", sim))
        // O "a" ficou para trás: vai para a revisão, que lista o que falta, e não de volta para ele.
        assertEquals(4, avanco(os(item("a"), item("b"), item("c", feito = true)), "b", sim))
    }

    @Test
    fun `no fim do checklist vai para os materiais, ou para a revisao`() {
        val vistoria = os(item("a", feito = true), item("b"))
        assertEquals(Passo.Conclusao, Roteiro.passos(vistoria)[avanco(vistoria, "b", sim)!!])
        val instalacao = AmostrasExecucao.instalacaoParaConcluir().copy(checklist = vistoria.checklist)
        assertEquals(Passo.Materiais, Roteiro.passos(instalacao)[avanco(instalacao, "b", sim)!!])
    }

    @Test
    fun `com foto ou observacao faltando, fica no item`() {
        val ordem = os(item("a", fotosMinimas = 1), item("b", exige = ExigeObservacao.SEMPRE), item("c"))
        assertNull(avanco(ordem, "a", sim))
        assertNull(avanco(ordem, "b", nao))
        // Quem fotografou antes de responder já terminou o item no toque.
        assertEquals(2, avanco(ordem.comFoto("a"), "a", sim))
    }

    @Test
    fun `so passa sozinho o que se responde com um toque`() {
        val tipos = listOf(TipoResposta.NUMERO, TipoResposta.TEXTO, TipoResposta.MULTIPLA, TipoResposta.SERIAL, TipoResposta.FOTO)
        val valores = listOf(Resposta.Numero(4.0), Resposta.Texto("x"), Resposta.Lista(listOf("x")), Resposta.Lista(listOf("ABCD")), sim)
        tipos.zip(valores).forEach { (tipo, valor) ->
            assertNull(tipo.name, avanco(os(item("a", tipo), item("b")).comFoto("a"), "a", valor))
        }
    }

    @Test
    fun `corrigir ou desmarcar nao passa sozinho`() {
        val ordem = os(item("a", feito = true), item("b", TipoResposta.CHECK), item("c"))
        assertNull(avanco(ordem, "a", nao))
        assertNull(avanco(ordem, "b", null))
        // Consertar o toque que acabou de dar é outra coisa: a pessoa está indo para a frente.
        assertEquals(2, Roteiro.avancoSozinho(ordem, 1, ordem.checklist[0], nao, corrigindo = true))
    }

    @Test
    fun `item que estava na visita de volta so passa quando a resposta o termina`() {
        val guardado = item("a", fotosMinimas = 1).copy(permiteAgendar = true, agendar = true)
        val ordem = os(guardado, item("b"))
        assertNull(avanco(ordem, "a", sim))
        assertEquals(2, avanco(ordem.comFoto("a"), "a", sim))
    }

    @Test
    fun `fica quando a ajuda pede foto ou explicacao que o item nao cobra`() {
        val dano = "Se sim, fotografe e descreva na observação."
        val ordem = os(item("a", ajuda = dano), item("b"))
        assertNull(avanco(ordem, "a", sim))
        assertNull("só a foto não basta", avanco(ordem.comFoto("a"), "a", sim))
        val pronto = os(item("a", ajuda = dano, observacao = "trinca no módulo 3"), item("b")).comFoto("a")
        assertEquals(2, avanco(pronto, "a", sim))
        // "Se sim": quem respondeu "não" já terminou.
        assertEquals(2, avanco(ordem, "a", nao))
        // Ajuda que só explica não segura ninguém.
        val explica = "Voltaram depois de instalados: telhas quebradas e infiltração de água."
        assertEquals(2, avanco(os(item("a", ajuda = explica), item("b")), "a", sim))
    }

    @Test
    fun `escolher outro espera a pessoa escrever qual`() {
        val ordem = os(item("a", TipoResposta.ESCOLHA), item("b"))
        assertNull(avanco(ordem, "a", Resposta.Texto("Outra")))
        assertNull(avanco(ordem, "a", Resposta.Texto("Outro equipamento")))
        assertEquals(2, avanco(os(item("a", TipoResposta.ESCOLHA, observacao = "Sofar"), item("b")), "a", Resposta.Texto("Outra")))
        assertEquals(2, avanco(ordem, "a", Resposta.Texto("Growatt")))
    }

    @Test
    fun `fora de atendimento, ou com a tela ja em outro passo, nao passa`() {
        val ordem = os(item("a"), item("b"), item("c"))
        assertNull(avanco(ordem.copy(status = StatusOs.AGUARDANDO_PECA), "a", sim))
        // O toque atrasado no item que está saindo da tela.
        assertNull(avanco(ordem, "a", sim, passo = 2))
    }

    @Test
    fun `a barra diz para onde vai`() {
        val passos = Roteiro.passos(AmostrasExecucao.instalacaoParaConcluir())
        assertEquals("indo para o item 2", Roteiro.recadoDoAvanco(passos[2]))
        assertEquals("indo para os materiais", Roteiro.recadoDoAvanco(Passo.Materiais))
        assertEquals("indo para a revisão", Roteiro.recadoDoAvanco(Passo.Conclusao))
    }

    // --- a câmera que abre de novo ----------------------------------------------

    @Test
    fun `a camera abre de novo enquanto faltar foto obrigatoria`() {
        val ordem = os(item("a", TipoResposta.FOTO, fotosMinimas = 3), item("b"), item("c", TipoResposta.FOTO))
        assertTrue(Roteiro.faltaFotoDepoisDesta(ordem, "a"))
        assertTrue(Roteiro.faltaFotoDepoisDesta(ordem.comFoto("a"), "a"))
        assertFalse("esta é a terceira", Roteiro.faltaFotoDepoisDesta(ordem.comFoto("a").comFoto("a"), "a"))
        assertFalse("não pede foto", Roteiro.faltaFotoDepoisDesta(ordem, "b"))
        assertFalse("pede uma só", Roteiro.faltaFotoDepoisDesta(ordem, "c"))
        assertFalse(Roteiro.faltaFotoDepoisDesta(ordem.copy(status = StatusOs.AGUARDANDO_PECA), "a"))
        assertFalse(Roteiro.faltaFotoDepoisDesta(ordem, "nao-existe"))
    }

    @Test
    fun `indice agrupa por secao na ordem do modelo`() {
        val secoes = Roteiro.secoes(emCampo)
        assertEquals(
            listOf("Cliente e unidade", "Padrão de entrada", "Quadro e cabos", "Telhado", "Inversor e futuro"),
            secoes.map { it.first },
        )
        assertEquals(listOf(4, 5, 6, 7, 8), secoes[1].second.map { it.first })
    }

    @Test
    fun `rotulo do passo`() {
        assertEquals("Item 5 de 17 · Padrão de entrada", Roteiro.rotulo(Roteiro.passos(emCampo)[5], emCampo))
    }

    @Test
    fun `fila em palavras`() {
        fun envio(tipo: TipoEnvio, itemId: String? = null, acao: AcaoOs? = null) =
            Envio("x", emCampo.id, tipo, itemId, acao, Instant.fromEpochSeconds(0), null)
        assertEquals("Foto · Disjuntor do padrão — amperagem", Roteiro.descrever(envio(TipoEnvio.FOTO, "v05"), emCampo))
        assertEquals("Conclusão da OS", Roteiro.descrever(envio(TipoEnvio.ACAO, acao = AcaoOs.CONCLUIR), emCampo))
        assertEquals("Assinatura do cliente", Roteiro.descrever(envio(TipoEnvio.ASSINATURA), emCampo))
    }

    @Test
    fun `a fila explica por que esta parada, e o que muda no iPhone`() {
        fun envio(erro: String? = null) = Envio("x", emCampo.id, TipoEnvio.FOTO, "v05", null, Instant.fromEpochSeconds(0), erro)
        fun resumo(envios: List<Envio>, online: Boolean, espera: EsperaEnvio?, fechado: Boolean) =
            Roteiro.resumoDaFila(envios, online, espera, fechado)

        assertEquals("Tudo o que você fez nesta OS já está no BB-Selebi.", resumo(emptyList(), true, null, true))
        assertTrue(resumo(listOf(envio("recusado")), true, null, true).startsWith("O servidor recusou"))

        // Sem sinal: no Android sobe com o app fechado; no iPhone só com ele aberto.
        assertTrue(resumo(listOf(envio()), false, null, true).endsWith("mesmo com o app fechado."))
        assertTrue(resumo(listOf(envio()), false, null, false).endsWith("Abra o BB-Selebi quando tiver sinal."))
        assertFalse(resumo(listOf(envio()), false, null, false).contains("app fechado"))

        // Internet ligada e fila parada: o servidor, com o número do erro.
        val servidor = EsperaEnvio(MotivoEspera.SERVIDOR, 500)
        assertEquals(
            "O servidor está com problema (erro 500). Está tudo guardado aqui e o app tenta de novo sozinho.",
            resumo(listOf(envio()), true, servidor, true),
        )
        assertTrue(resumo(listOf(envio()), true, servidor, false).endsWith("Deixe o BB-Selebi aberto."))
        assertTrue(resumo(listOf(envio()), true, EsperaEnvio(MotivoEspera.SERVIDOR), true).startsWith("O servidor está com problema."))

        assertTrue(resumo(listOf(envio()), true, EsperaEnvio(MotivoEspera.SEM_SINAL), true).startsWith("O sinal está fraco"))
        assertTrue(resumo(listOf(envio()), true, EsperaEnvio(MotivoEspera.APP_DESATUALIZADO, 426), true).startsWith("Esta versão do BB-Selebi está desatualizada"))

        // Subindo agora, sem espera.
        assertTrue(resumo(listOf(envio()), true, null, true).startsWith("Subindo."))
        assertTrue(resumo(listOf(envio()), true, null, false).endsWith("aberto até terminar."))
    }

    @Test
    fun `o recado do fim so manda guardar o celular onde o envio segue sozinho`() {
        assertTrue(Roteiro.recadoDoFim(online = true, sobeComAppFechado = true).contains("Pode guardar o celular"))
        assertTrue(Roteiro.recadoDoFim(online = false, sobeComAppFechado = true).contains("mesmo com o app fechado"))
        // iPhone: o envio para com o app fechado, e dizer o contrário fazia a OS não chegar.
        assertTrue(Roteiro.recadoDoFim(online = true, sobeComAppFechado = false).contains("Deixe o app aberto"))
        assertTrue(Roteiro.recadoDoFim(online = false, sobeComAppFechado = false).contains("Abra o BB-Selebi quando tiver sinal"))
    }

    @Test
    fun `mensagens prontas para o cliente`() {
        assertEquals(
            "Olá, Antônio! Aqui é Diego, da BB Soluções. Estou a caminho para a vistoria (OS #0049).",
            Roteiro.mensagemACaminho(agendada, "Diego Andrade", "BB Soluções"),
        )
        assertEquals(
            "Olá, Antônio! Estou a caminho para a vistoria (OS #0049).",
            Roteiro.mensagemACaminho(agendada, null, null),
        )
        assertTrue(
            Roteiro.mensagemRelatorio(agendada, "https://x/r/abc", "BB Soluções")
                .endsWith("(OS #0049), da BB Soluções:\nhttps://x/r/abc"),
        )
    }
}
