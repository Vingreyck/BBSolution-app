package br.com.selebi.app

import android.content.Intent
import android.os.Bundle
import br.com.selebi.app.nucleo.NucleoDeTeste
import br.com.selebi.app.push.EXTRA_OS
import com.google.android.gms.tasks.Task
import com.google.android.gms.tasks.TaskCompletionSource
import com.google.firebase.messaging.FirebaseMessaging
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.Implementation
import org.robolectric.annotation.Implements
import org.robolectric.shadow.api.Shadow

/** O toque num aviso abre a OS uma vez só, e não a cada vez que o Android remonta a tela. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], shadows = [SemFirebase::class])
class MainActivityTest {
    private val app = RuntimeEnvironment.getApplication() as SelebiApp
    private val teste = NucleoDeTeste()
    private val osParaAbrir get() = teste.nucleo.push.osParaAbrir.value

    @Before
    fun montar() {
        // O núcleo de verdade usaria o cofre do celular e o banco no disco.
        SelebiApp::class.java.getDeclaredField("nucleo\$delegate").apply { isAccessible = true }.set(app, lazyOf(teste.nucleo))
    }

    @After
    fun fechar() = teste.fechar()

    private fun aviso(os: String) = Intent(app, MainActivity::class.java).putExtra(EXTRA_OS, os)
    private fun abrir(toque: Intent, guardado: Bundle? = null) = Robolectric.buildActivity(MainActivity::class.java, toque).create(guardado)

    @Test
    fun `girar o celular nao abre de novo a OS do aviso`() {
        val tela = abrir(aviso("os1"))
        assertEquals("os1", osParaAbrir)
        teste.nucleo.push.osAberta()

        val guardado = Bundle()
        tela.saveInstanceState(guardado).destroy()
        val girada = abrir(aviso("os1"), guardado)
        assertNull(osParaAbrir)

        girada.newIntent(aviso("os2"))
        assertEquals("um aviso novo continua abrindo", "os2", osParaAbrir)
    }

    @Test
    fun `voltar pelos recentes nao abre de novo a OS do aviso`() {
        abrir(aviso("os1").addFlags(Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY))
        assertNull(osParaAbrir)
    }
}

/** Sem isto, cada teste registraria um celular novo no Firebase de verdade. */
@Implements(FirebaseMessaging::class)
internal class SemFirebase {
    @Implementation
    fun getToken(): Task<String> = TaskCompletionSource<String>().task

    companion object {
        @JvmStatic
        @Implementation
        fun getInstance(): FirebaseMessaging = Shadow.newInstanceOf(FirebaseMessaging::class.java)
    }
}
