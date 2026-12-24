package br.com.selebi.app.nucleo.rastreio

import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.modelo.ModoRastreio
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Quando o app pergunta "Chegou no cliente?", e quando fica quieto. */
class ChegadaTest {
    private val usina = Coordenada(-10.9115, -37.0514)
    private val caminho = EstadoRastreio("u1", "os1", 49, "Fulano de Tal (casa)", ModoRastreio.DESLOCAMENTO, usina)
    private val chegada = Chegada()

    /** Um ponto a tantos metros ao norte da usina. */
    private fun ponto(metros: Int) = Coordenada(usina.latitude + metros / 111_194.93, usina.longitude)

    private fun ler(
        segundo: Int,
        metros: Int,
        velocidade: Float? = 0f,
        precisao: Float? = 8f,
        estado: EstadoRastreio = caminho,
    ) = chegada.ler(estado, ponto(metros), precisao, velocidade, segundo * 1_000L)

    @Test
    fun `parado perto por meio minuto pergunta, e uma vez so`() {
        assertFalse(ler(0, 120))
        assertFalse(ler(25, 118))
        assertTrue(ler(30, 118))
        assertFalse("continua lá", ler(60, 90))
        assertFalse("andou até a porta", ler(600, 5, velocidade = 1.4f))
    }

    @Test
    fun `quem para e vai a pe ate a porta tambem chegou`() {
        assertFalse(ler(0, 150, velocidade = 0f))
        assertFalse(ler(15, 130, velocidade = 1.4f))
        assertTrue(ler(30, 110, velocidade = 1.4f))
    }

    @Test
    fun `passar na porta sem parar nao pergunta`() {
        // Uns 40 km/h, uma leitura a cada 5 s: entra no raio e sai dele.
        listOf(300, 245, 190, 135, 80, 25, 30, 85, 140, 195, 250).forEachIndexed { i, metros ->
            assertFalse("a $metros m", ler(i * 5, metros, velocidade = 11f))
        }
        assertNull(chegada.perto.value)
    }

    @Test
    fun `semaforo perto do cliente nao conta como chegada`() {
        assertFalse(ler(0, 180))
        assertFalse(ler(20, 180))
        assertFalse("abriu", ler(25, 150, velocidade = 8f))
        assertFalse("estacionou: conta do zero", ler(40, 40))
        assertFalse(ler(65, 40))
        assertTrue(ler(70, 40))
    }

    @Test
    fun `leitura vaga nao conta nem atrapalha`() {
        assertFalse(ler(0, 120))
        assertFalse("900 m de erro, longe", ler(10, 5_000, precisao = 900f))
        assertFalse("900 m de erro, em cima", ler(31, 0, precisao = 900f))
        assertTrue("a contagem não recomeçou", ler(35, 120))
    }

    @Test
    fun `aparelho que nao informa velocidade nem precisao tambem pergunta`() {
        assertFalse(ler(0, 60, velocidade = null, precisao = null))
        assertTrue(ler(30, 60, velocidade = null, precisao = null))
    }

    @Test
    fun `sem a coordenada da usina, ou ja atendendo, fica quieto`() {
        listOf(caminho.copy(destino = null), caminho.copy(modo = ModoRastreio.ECO)).forEach { estado ->
            assertFalse(ler(0, 10, estado = estado))
            assertFalse(ler(120, 10, estado = estado))
            assertNull(chegada.perto.value)
        }
    }

    @Test
    fun `parou perto, foi embora e voltou - pergunta de novo`() {
        ler(0, 150)
        assertTrue(ler(30, 150))
        ler(60, 600, velocidade = 10f)
        ler(90, 100)
        assertFalse("saiu só um pouco: ainda é a mesma chegada", ler(130, 100))
        ler(200, 1_500, velocidade = 10f)
        ler(400, 20)
        assertTrue(ler(430, 20))
    }

    @Test
    fun `outra OS comeca do zero`() {
        ler(0, 50)
        assertTrue(ler(30, 50))
        val outra = caminho.copy(ordemId = "os2")
        assertFalse(ler(35, 50, estado = outra))
        assertTrue(ler(65, 50, estado = outra))
    }

    @Test
    fun `a tela mostra a distancia so enquanto esta perto`() {
        ler(0, 900, velocidade = 12f)
        assertNull(chegada.perto.value)
        ler(30, 120, velocidade = 6f)
        assertEquals(PertoDoCliente("os1", 120), chegada.perto.value)
        ler(60, 900, velocidade = 12f)
        assertNull(chegada.perto.value)
        ler(90, 120)
        chegada.esquecer()
        assertNull(chegada.perto.value)
    }

    @Test
    fun `o aviso diz qual OS e de quem, sem o complemento do nome`() {
        assertEquals("#0049 · Fulano de Tal. Toque para começar o atendimento.", Chegada.texto(caminho))
    }
}
