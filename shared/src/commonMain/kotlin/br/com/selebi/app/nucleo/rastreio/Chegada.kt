package br.com.selebi.app.nucleo.rastreio

import br.com.selebi.app.nucleo.modelo.Campo
import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.modelo.ModoRastreio
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlin.math.roundToInt

/** A caminho desta OS, e já a esta distância do cliente. */
data class PertoDoCliente(val ordemId: String, val metros: Int)

/**
 * Percebe que o técnico chegou, para o app perguntar "Chegou no cliente?".
 *
 * Só pergunta. Quem começa o atendimento é ele, com o dedo: a hora do "Cheguei"
 * é a que o cliente lê no relatório, e o GPS erra. Pelo mesmo motivo, passar na
 * porta não conta: vale quem está perto e parado (ou a pé) por [PARADO_MS].
 *
 * Sem saber onde o cliente fica (usina sem coordenada, na primeira visita) não há
 * o que comparar, e nada muda na tela.
 */
class Chegada {
    private val _perto = MutableStateFlow<PertoDoCliente?>(null)
    val perto: StateFlow<PertoDoCliente?> = _perto.asStateFlow()

    private var ordemId: String? = null
    private var paradoDesdeMs: Long? = null
    private var perguntou = false

    /** Uma leitura do GPS. Verdadeiro na hora de perguntar: uma vez por viagem. */
    fun ler(estado: EstadoRastreio, aqui: Coordenada, precisao: Float?, velocidade: Float?, agoraMs: Long): Boolean {
        val destino = estado.destino
        if (estado.modo != ModoRastreio.DESLOCAMENTO || destino == null) {
            esquecer()
            return false
        }
        if (estado.ordemId != ordemId) esquecer()
        ordemId = estado.ordemId
        // Leitura vaga não diz nem que chegou nem que saiu.
        if (precisao != null && precisao > PRECISAO_M) return false

        val metros = Campo.distanciaMetros(aqui, destino).roundToInt()
        if (metros > RAIO_M) {
            _perto.value = null
            paradoDesdeMs = null
            // Parou perto, mas não era lá, e foi embora: a próxima chegada pergunta de novo.
            if (metros > LONGE_M) perguntou = false
            return false
        }
        _perto.value = PertoDoCliente(estado.ordemId, metros)
        if (velocidade != null && velocidade > A_PE_MS) {
            paradoDesdeMs = null
            return false
        }
        val desde = paradoDesdeMs ?: agoraMs.also { paradoDesdeMs = it }
        if (perguntou || agoraMs - desde < PARADO_MS) return false
        perguntou = true
        return true
    }

    /** A viagem acabou, ou mudou de cliente. */
    fun esquecer() {
        ordemId = null
        paradoDesdeMs = null
        perguntou = false
        _perto.value = null
    }

    companion object {
        /** O pino do portal nem sempre cai em cima do telhado, e em rua cheia se estaciona longe. */
        const val RAIO_M = 200
        const val LONGE_M = 1_000
        const val PRECISAO_M = 100f

        /** 2,5 m/s = 9 km/h: andando depressa, ou manobrando. */
        const val A_PE_MS = 2.5f

        /** Um semáforo perto do cliente costuma abrir antes disso. */
        const val PARADO_MS = 30_000L

        const val TITULO = "Chegou no cliente?"

        fun texto(estado: EstadoRastreio): String =
            "${estado.numeroFormatado} · ${estado.cliente.substringBefore(" (").trim()}. Toque para começar o atendimento."
    }
}
