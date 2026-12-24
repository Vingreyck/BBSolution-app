package br.com.selebi.app.nucleo.rede

import br.com.selebi.app.nucleo.banco.OrdemComChecklist
import br.com.selebi.app.nucleo.banco.paraEntidade
import br.com.selebi.app.nucleo.banco.paraModelo
import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.modelo.LugarDaVisita
import br.com.selebi.app.nucleo.modelo.Ordem
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** A OS como o servidor manda, passando pelas colunas do celular até a tela. */
class OrdemDoServidorTest {
    private fun ler(campos: String): Ordem {
        val texto = """{"id":"os1","numero":7,"tipo":"instalacao","status":"agendada","descricao":"Instalar",
            "criadoEm":"2026-12-01T10:00:00.000Z","cliente":{"id":"c1","nome":"Cliente"}$campos}"""
        val dto = ModuloRede.json().decodeFromString(OrdemDto.serializer(), texto)
        return OrdemComChecklist(dto.paraEntidade(), emptyList(), emptyList(), emptyList()).paraModelo()
    }

    @Test
    fun `o lugar da visita anterior chega inteiro, sem arredondar, e diz se vale para a rota`() {
        val lugar = Coordenada(-10.9163021, -37.1996407)
        fun visita(resto: String) =
            ler(""","visitaAnterior":{"latitude":-10.9163021,"longitude":-37.1996407$resto}""").visitaAnterior
        assertEquals(LugarDaVisita(lugar, valeParaRota = true), visita(""","valeParaRota":true"""))
        assertEquals(LugarDaVisita(lugar, valeParaRota = false), visita(""","valeParaRota":false"""))
        assertEquals("na dúvida, a rota vai pelo endereço", LugarDaVisita(lugar, valeParaRota = false), visita(""))
    }

    @Test
    fun `primeira visita, ou servidor antigo - sem lugar`() {
        assertNull(ler(""","visitaAnterior":null""").visitaAnterior)
        assertNull(ler("").visitaAnterior)
    }
}
