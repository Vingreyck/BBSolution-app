package br.com.selebi.app.nucleo.dados

import android.Manifest
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowSystemClock
import java.time.Duration

/** O ponto de uma ação quando o GPS não responde a tempo: o último que o celular conhecia, e de quando ele é. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LocalizacaoAndroidTest {
    private val app = RuntimeEnvironment.getApplication()
    private val gerente = app.getSystemService(LocationManager::class.java)
    private val localizacao = LocalizacaoAndroid(app)

    @Before
    fun ligar() {
        shadowOf(app).grantPermissions(Manifest.permission.ACCESS_FINE_LOCATION)
        shadowOf(gerente).setProviderEnabled(LocationManager.GPS_PROVIDER, true)
        // O celular está ligado há uma hora: dá para ter leitura antiga.
        ShadowSystemClock.advanceBy(Duration.ofHours(1))
    }

    private fun conhecida(provedor: String, segundosAtras: Long, latitude: Double, erro: Float) {
        shadowOf(gerente).setLastKnownLocation(
            provedor,
            Location(provedor).also {
                it.latitude = latitude
                it.longitude = -37.05
                it.accuracy = erro
                it.time = System.currentTimeMillis() - segundosAtras * 1_000
                it.elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos() - segundosAtras * 1_000_000_000
            },
        )
    }

    private fun ler() = runBlocking { localizacao.atual(limiteMs = 50) }

    @Test
    fun `o ultimo ponto conhecido so conta como recente no primeiro minuto`() {
        conhecida(LocationManager.GPS_PROVIDER, 40, -10.91, 8f)
        assertEquals(Ponto(-10.91, -37.05, 8.0, recente = true), ler())
        conhecida(LocationManager.GPS_PROVIDER, 300, -10.91, 8f)
        assertEquals(Ponto(-10.91, -37.05, 8.0, recente = false), ler())
        conhecida(LocationManager.GPS_PROVIDER, 900, -10.91, 8f)
        assertNull("de quinze minutos atrás já não serve", ler())
    }

    @Test
    fun `entre a antiga mais precisa e a de agora, vale a de agora`() {
        conhecida(LocationManager.GPS_PROVIDER, 480, -10.99, 5f)
        conhecida(LocationManager.NETWORK_PROVIDER, 20, -10.91, 30f)
        assertEquals(Ponto(-10.91, -37.05, 30.0, recente = true), ler())
    }
}
