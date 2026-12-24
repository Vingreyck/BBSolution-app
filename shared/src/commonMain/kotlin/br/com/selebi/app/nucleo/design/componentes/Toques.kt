package br.com.selebi.app.nucleo.design.componentes

import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput

/**
 * Conta que a pessoa tocou na tela, em qualquer lugar e antes de o toque chegar
 * ao botão — sem tirar o toque de ninguém.
 *
 * É o que para, na hora, o que o app ia fazer sozinho: passar para o próximo
 * item, abrir a câmera de novo.
 */
@Composable
fun Modifier.avisarAoTocar(aoTocar: () -> Unit): Modifier {
    val avisar by rememberUpdatedState(aoTocar)
    return pointerInput(Unit) {
        awaitEachGesture {
            awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
            avisar()
        }
    }
}
