package br.com.selebi.app.nucleo.rastreio

import platform.UserNotifications.UNMutableNotificationContent
import platform.UserNotifications.UNNotificationRequest
import platform.UserNotifications.UNNotificationSound
import platform.UserNotifications.UNUserNotificationCenter

/**
 * "Chegou no cliente?" no iPhone: um aviso do próprio aparelho, sem servidor.
 *
 * Leva o `osId` como os avisos de OS, então o `AppDelegate` já sabe mostrar com o
 * app aberto e abrir a OS no toque. Sem a permissão de aviso o iOS só não mostra;
 * a tela da OS lembra do mesmo jeito.
 */
internal object AvisoDeChegadaIos {
    private const val ID = "chegada"

    fun mostrar(estado: EstadoRastreio) {
        val conteudo = UNMutableNotificationContent().apply {
            setTitle(Chegada.TITULO)
            setBody(Chegada.texto(estado))
            setSound(UNNotificationSound.defaultSound)
            setUserInfo(mapOf<Any?, Any?>("osId" to estado.ordemId))
        }
        val pedido = UNNotificationRequest.requestWithIdentifier(ID, content = conteudo, trigger = null)
        UNUserNotificationCenter.currentNotificationCenter().addNotificationRequest(pedido, withCompletionHandler = null)
    }

    /** Já começou o atendimento, ou a viagem acabou: a pergunta perdeu o sentido. */
    fun tirar() {
        UNUserNotificationCenter.currentNotificationCenter().removeDeliveredNotificationsWithIdentifiers(listOf(ID))
    }
}
