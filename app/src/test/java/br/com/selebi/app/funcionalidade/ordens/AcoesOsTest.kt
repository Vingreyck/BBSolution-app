package br.com.selebi.app.funcionalidade.ordens

import br.com.selebi.app.amostras.AmostrasExecucao
import br.com.selebi.app.nucleo.modelo.ClienteResumo
import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.modelo.LugarDaVisita
import br.com.selebi.app.nucleo.modelo.UsinaResumo
import br.com.selebi.app.nucleo.modelo.rotaPelaVisita
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** O botão Rota. O site faz a mesma conta em `src/os/destino.ts`: os dois mandam ao mesmo lugar. */
class AcoesOsTest {
    private val visita = LugarDaVisita(Coordenada(-10.68, -37.42), valeParaRota = true)

    private fun ordem(
        endereco: String? = "Povoado Carrilho, S/N",
        cidade: String? = "Itabaiana",
        uf: String? = "SE",
        usina: UsinaResumo? = null,
        visitaAnterior: LugarDaVisita? = null,
    ) = AmostrasExecucao.vistoriaAgendada().copy(
        cliente = ClienteResumo("c1", "Cliente", null, endereco, cidade, uf),
        usina = usina,
        visitaAnterior = visitaAnterior,
    )

    private fun usina(latitude: Double?, longitude: Double?) = UsinaResumo("us1", "Usina", 5.0, latitude, longitude)

    @Test
    fun `a usina que sabe onde fica ganha da visita anterior`() {
        val os = ordem(usina = usina(-10.9115, -37.0514), visitaAnterior = visita)
        assertEquals("-10.9115,-37.0514", AcoesOs.destinoDaRota(os))
        assertFalse(os.rotaPelaVisita)
    }

    @Test
    fun `sem saber da usina, vai ao lugar da visita anterior com prova`() {
        listOf(null, usina(null, null), usina(0.0, 0.0)).forEach {
            val os = ordem(usina = it, visitaAnterior = visita)
            assertEquals("$it", "-10.68,-37.42", AcoesOs.destinoDaRota(os))
            assertTrue("$it", os.rotaPelaVisita)
        }
    }

    @Test
    fun `visita sem prova nao guia ninguem - vai pelo endereco`() {
        val os = ordem(visitaAnterior = visita.copy(valeParaRota = false))
        assertEquals("Povoado Carrilho, Itabaiana, SE, Brasil", AcoesOs.destinoDaRota(os))
        assertFalse(os.rotaPelaVisita)
    }

    @Test
    fun `o endereco sai do jeito que o mapa entende`() {
        assertEquals("Rua X, 12, Centro, Itabaiana, SE, Brasil", AcoesOs.destinoDaRota(ordem("Rua X, 12 · Centro")))
        assertEquals("só a cidade já ajuda", "Itabaiana, SE, Brasil", AcoesOs.destinoDaRota(ordem(endereco = null)))
        assertEquals("nada para mostrar", "", AcoesOs.destinoDaRota(ordem(null, null, null)))
    }
}
