package br.com.selebi.app.nucleo.dados

/**
 * Um ponto no mapa, com a margem de erro em metros. `recente`: lido no último minuto.
 * Falso é o último que o celular conhecia, e a pessoa já pode estar em outro lugar.
 */
data class Ponto(val latitude: Double, val longitude: Double, val precisao: Double?, val recente: Boolean = true) {
    companion object {
        const val RECENTE_MS = 60_000L
    }
}

/**
 * Onde o técnico está, na hora de uma ação — é o "no mapa" do histórico da OS
 * no site, como o IXC faz com o check-in.
 *
 * Nunca trava o trabalho: sem permissão, com o GPS desligado ou sem resposta
 * em alguns segundos, a ação segue sem o ponto.
 */
interface Localizacao {
    fun temPermissao(): Boolean

    /** O ponto de agora, ou o último conhecido de até 10 minutos atrás. */
    suspend fun atual(limiteMs: Long = 8_000): Ponto?
}
