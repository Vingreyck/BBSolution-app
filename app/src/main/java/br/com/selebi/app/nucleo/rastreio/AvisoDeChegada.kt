package br.com.selebi.app.nucleo.rastreio

import android.annotation.SuppressLint
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.core.app.NotificationCompat
import br.com.selebi.app.MainActivity
import br.com.selebi.app.R
import br.com.selebi.app.push.EXTRA_OS

/**
 * "Chegou no cliente?": o aviso que aparece por cima do mapa quando o técnico
 * para perto do cliente. Tocar nele abre a OS no botão "Cheguei".
 *
 * Tem canal próprio, separado do "Em campo" (que é mudo) e do das OS: quem não
 * quiser a pergunta desliga só ela, nas configurações do Android.
 */
object AvisoDeChegada {
    const val CANAL = "chegada"
    const val NUMERO = 4702

    /** Sem a permissão de notificação (Android 13+), o Android só não mostra; a tela da OS lembra do mesmo jeito. */
    @SuppressLint("MissingPermission")
    fun mostrar(contexto: Context, estado: EstadoRastreio) {
        val gerente = contexto.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            gerente.createNotificationChannel(
                NotificationChannel(CANAL, "Chegada no cliente", NotificationManager.IMPORTANCE_HIGH).apply {
                    description = "Pergunta se você chegou quando o celular para perto do cliente, a caminho de uma OS."
                },
            )
        }
        val abrir = Intent(contexto, MainActivity::class.java)
            .addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP)
            .putExtra(EXTRA_OS, estado.ordemId)
        val texto = Chegada.texto(estado)
        val aviso = NotificationCompat.Builder(contexto, CANAL)
            .setSmallIcon(R.drawable.ic_notificacao_campo)
            .setContentTitle(Chegada.TITULO)
            .setContentText(texto)
            .setStyle(NotificationCompat.BigTextStyle().bigText(texto))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_REMINDER)
            .setAutoCancel(true)
            .setContentIntent(
                PendingIntent.getActivity(contexto, NUMERO, abrir, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE),
            )
            .build()
        runCatching { gerente.notify(NUMERO, aviso) }
    }

    /** Já começou o atendimento, ou a viagem acabou: a pergunta perdeu o sentido. */
    fun tirar(contexto: Context) {
        contexto.getSystemService(NotificationManager::class.java)?.cancel(NUMERO)
    }
}
