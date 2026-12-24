package br.com.selebi.app.funcionalidade.ordens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.RadioButtonUnchecked
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import br.com.selebi.app.nucleo.design.tema.SelebiTema
import br.com.selebi.app.nucleo.modelo.CargaDoDia
import br.com.selebi.app.nucleo.modelo.ParaLevar
import br.com.selebi.app.nucleo.modelo.RegrasEstoque
import kotlinx.datetime.LocalDate

/** Quantas linhas aparecem antes do "ver todos": o cartão não pode empurrar a lista de OS para fora da tela. */
private const val A_VISTA = 5

private val conjunto = listSaver<Set<String>, String>(save = { it.toList() }, restore = { it.toSet() })

/**
 * "O que levar hoje": o material previsto das OS do dia, já somado, para carregar o
 * carro antes de sair. Tocar marca o que já foi separado.
 *
 * A marca é só conferência, neste celular. Quem desconta do estoque continua sendo o
 * passo Materiais de cada OS.
 */
@Composable
fun CartaoOQueLevar(carga: CargaDoDia, hoje: LocalDate) {
    var aberto by rememberSaveable { mutableStateOf(false) }
    var separados by rememberSaveable(carga.dia.toString(), stateSaver = conjunto) { mutableStateOf(emptySet()) }
    val feitos = carga.itens.count { it.chave in separados }
    // Um a mais não vale um botão: "ver mais 1" ocupa o mesmo lugar da linha.
    val cabeTudo = aberto || carga.itens.size <= A_VISTA + 1
    val visiveis = if (cabeTudo) carga.itens else carga.itens.take(A_VISTA)
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.55f)),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(top = 14.dp, bottom = 8.dp)) {
            Row(
                Modifier.padding(horizontal = 14.dp).padding(bottom = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary, modifier = Modifier.size(24.dp))
                Column(Modifier.weight(1f)) {
                    Text(if (carga.dia == hoje) "O que levar hoje" else "O que levar amanhã", style = MaterialTheme.typography.titleMedium)
                    Text(
                        (if (carga.ordens == 1) "Para 1 OS" else "Para ${carga.ordens} OS") +
                            if (feitos == 0) " · toque no que já separou" else " · $feitos de ${carga.itens.size} separados",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            visiveis.forEach { item ->
                LinhaLevar(item, item.chave in separados) { marcou ->
                    separados = if (marcou) separados + item.chave else separados - item.chave
                }
            }
            if (carga.itens.size > A_VISTA + 1) {
                TextButton(onClick = { aberto = !aberto }, modifier = Modifier.padding(horizontal = 6.dp)) {
                    Text(if (aberto) "Mostrar menos" else "Ver os ${carga.itens.size} itens")
                }
            }
        }
    }
}

@Composable
private fun LinhaLevar(item: ParaLevar, separado: Boolean, aoMarcar: (Boolean) -> Unit) {
    val c = SelebiTema.cores
    val apagado = MaterialTheme.colorScheme.onSurfaceVariant
    Row(
        Modifier
            .fillMaxWidth()
            .toggleable(value = separado, role = Role.Checkbox, onValueChange = aoMarcar)
            .heightIn(min = 48.dp)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Icon(
            if (separado) Icons.Outlined.CheckCircle else Icons.Outlined.RadioButtonUnchecked,
            contentDescription = null,
            tint = if (separado) c.sucesso else MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(24.dp),
        )
        Column(Modifier.weight(1f)) {
            Text(
                buildAnnotatedString {
                    withStyle(SpanStyle(fontWeight = FontWeight.SemiBold)) {
                        append("${RegrasEstoque.legivel(item.quantidade)} ${item.unidade}")
                    }
                    append("  ${item.nome}")
                },
                style = MaterialTheme.typography.bodyMedium,
                color = if (separado) apagado else MaterialTheme.colorScheme.onSurface,
            )
            if (item.falta > 0 && !separado) {
                val tem = item.saldo ?: 0.0
                Text(
                    if (tem <= 0) "Sem saldo no estoque" else "O estoque só tem ${RegrasEstoque.legivel(tem)} ${item.unidade}",
                    style = MaterialTheme.typography.labelMedium,
                    color = c.alerta,
                )
            }
        }
    }
}
