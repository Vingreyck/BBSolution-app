package br.com.selebi.app.nucleo.rastreio

import android.Manifest
import android.app.Notification
import android.app.NotificationManager
import android.content.Intent
import android.location.Location
import android.location.LocationManager
import android.os.Looper
import android.os.SystemClock
import br.com.selebi.app.nucleo.modelo.Coordenada
import br.com.selebi.app.nucleo.modelo.ModoRastreio
import br.com.selebi.app.push.EXTRA_OS
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ServiceController
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** O serviço de GPS de verdade, com um GPS de mentira: ele pergunta "Chegou?" e tira a pergunta. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ServicoRastreamentoTest {
    private val app = RuntimeEnvironment.getApplication()
    private val gps = app.getSystemService(LocationManager::class.java)
    private val avisos = app.getSystemService(NotificationManager::class.java)
    private val memoria = MemoriaRastreioAndroid(app)
    private val usina = Coordenada(-10.9115, -37.0514)
    private val caminho = EstadoRastreio("u1", "os1", 49, "Fulano de Tal", ModoRastreio.DESLOCAMENTO, usina)
    private lateinit var servico: ServiceController<ServicoRastreamento>

    @Before
    fun ligar() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(gps).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        memoria.salvar(caminho)
        val intent = Intent(app, ServicoRastreamento::class.java).setAction(ServicoRastreamento.ACAO_INICIAR)
        servico = Robolectric.buildService(ServicoRastreamento::class.java, intent).create().startCommand(0, 1)
    }

    @After
    fun desligar() {
        memoria.apagar()
        servico.destroy()
    }

    private fun pergunta(): Notification? = shadowOf(avisos).getNotification(AvisoDeChegada.NUMERO)

    /** O GPS responde: a tantos metros da usina, tantos segundos depois da última vez. */
    private fun leitura(metros: Int, depoisDe: Long = 5, velocidade: Float = 0f) {
        ShadowSystemClock.advanceBy(Duration.ofSeconds(depoisDe))
        for (provedor in gps.getProviders(true)) {
            shadowOf(gps).simulateLocation(
                Location(provedor).apply {
                    latitude = usina.latitude + metros / 111_194.93
                    longitude = usina.longitude
                    accuracy = 8f
                    speed = velocidade
                    time = System.currentTimeMillis()
                    elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                },
            )
        }
        shadowOf(Looper.getMainLooper()).idle()
    }

    @Test
    fun `parado na porta do cliente pergunta se chegou, e o toque leva a OS`() {
        leitura(3_000, velocidade = 14f)
        leitura(80)
        leitura(80, depoisDe = 20)
        assertNull("ainda não deu meio minuto", pergunta())
        leitura(80, depoisDe = 15)

        val aviso = pergunta()
        assertNotNull(aviso)
        assertEquals("Chegou no cliente?", aviso!!.extras.getString(Notification.EXTRA_TITLE))
        assertEquals(AvisoDeChegada.CANAL, aviso.channelId)
        assertEquals("os1", shadowOf(aviso.contentIntent).savedIntent.getStringExtra(EXTRA_OS))
        assertEquals(NotificationManager.IMPORTANCE_HIGH, avisos.getNotificationChannel(AvisoDeChegada.CANAL).importance)
    }

    @Test
    fun `comecou o atendimento, ou a OS saiu de campo - a pergunta some`() {
        leitura(80)
        leitura(80, depoisDe = 35)
        assertNotNull(pergunta())
        memoria.salvar(caminho.copy(modo = ModoRastreio.ECO))
        servico.startCommand(0, 2)
        assertNull(pergunta())
    }

    @Test
    fun `desligado por fora, a pergunta some junto`() {
        leitura(80)
        leitura(80, depoisDe = 35)
        assertNotNull(pergunta())
        memoria.apagar()
        leitura(80)
        assertNull(pergunta())
    }
}
