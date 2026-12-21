package br.com.selebi.app.funcionalidade.execucao

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.automirrored.outlined.ArrowForward
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.CloudUpload
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.DoneAll
import androidx.compose.material.icons.outlined.Inventory2
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedIconButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import br.com.selebi.app.nucleo.design.componentes.BotaoPrincipal
import br.com.selebi.app.nucleo.design.tema.SelebiTema
import br.com.selebi.app.nucleo.modelo.ItemEstoque
import br.com.selebi.app.nucleo.modelo.LinhaMaterial
import br.com.selebi.app.nucleo.modelo.MaterialPrevisto
import br.com.selebi.app.nucleo.modelo.MaterialUsado
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.RegrasEstoque

/*
 * O passo "Materiais" do wizard: o que foi usado nesta OS, que desconta do
 * estoque do site. Na instalação, a OS já chega com o kit do projeto previsto —
 * o técnico só confirma ou ajusta as quantidades. O resto se acha pelo nome ou
 * pelo leitor de código de barras, na lista do estoque guardada no celular.
 */

@Composable
fun ConteudoMateriais(estado: ExecucaoEstado, acoes: AcoesExecucao) {
    val ordem = estado.ordem ?: return
    val habilitado = !ordem.status.encerrada
    val linhas = RegrasEstoque.linhas(ordem)
    val aConfirmar = RegrasEstoque.previstosAConfirmar(ordem)
    var adicionando by rememberSaveable { mutableStateOf(false) }

    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Materiais", style = MaterialTheme.typography.headlineSmall)
        Text(
            if (ordem.previstos.isNotEmpty()) {
                "O kit do projeto já está aqui. Confira as quantidades e confirme: o que você confirmar sai do estoque."
            } else {
                "Registre o material e o equipamento usados nesta OS. Sai do estoque na hora, mesmo sem sinal."
            },
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        if (aConfirmar.isNotEmpty() && habilitado) {
            OutlinedButton(
                onClick = acoes.aoConfirmarTodosPrevistos,
                modifier = Modifier.fillMaxWidth().heightIn(min = 52.dp),
                shape = MaterialTheme.shapes.medium,
            ) {
                Icon(Icons.Outlined.DoneAll, contentDescription = null, modifier = Modifier.size(20.dp))
                Text(
                    if (aConfirmar.size == 1) "  Confirmar o previsto" else "  Confirmar os ${aConfirmar.size} previstos",
                    style = MaterialTheme.typography.labelLarge,
                )
            }
        }

        if (linhas.isEmpty()) {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("Nenhum material registrado ainda.", style = MaterialTheme.typography.bodyLarge)
                }
            }
        } else {
            Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium, modifier = Modifier.fillMaxWidth()) {
                Column {
                    linhas.forEachIndexed { i, linha ->
                        if (i > 0) HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.5f))
                        LinhaDoMaterial(linha, habilitado, acoes)
                    }
                }
            }
        }

        BotaoPrincipal(
            "Adicionar material",
            { adicionando = true },
            habilitado = habilitado,
            icone = Icons.Outlined.Add,
        )
        if (!habilitado) {
            Text(
                "A OS está encerrada: o material dela é corrigido pelo escritório.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        FimDaRolagem()
    }

    if (adicionando) {
        FolhaAdicionarMaterial(
            itens = estado.estoque,
            leitor = acoes.aoLerCodigo,
            aoAtualizar = acoes.aoAtualizarEstoque,
            aoEscolher = { item, quantidade ->
                adicionando = false
                acoes.aoRegistrarMaterial(item, quantidade)
            },
            aoFechar = { adicionando = false },
        )
    }
}

/** Uma linha: o nome, de onde veio (previsto/enviando), e a quantidade com − e +. */
@Composable
private fun LinhaDoMaterial(linha: LinhaMaterial, habilitado: Boolean, acoes: AcoesExecucao) {
    val c = SelebiTema.cores
    val usado = linha.usado
    val previsto = linha.previsto
    // O previsto ainda não confirmado começa na quantidade do kit; o usado, na registrada.
    val base = usado?.quantidade ?: previsto?.quantidade ?: 1.0
    var rascunho by rememberSaveable(usado?.id ?: previsto?.id) { mutableStateOf(RegrasEstoque.legivel(base)) }
    val numero = RegrasEstoque.quantidade(rascunho)
    val mudou = numero != null && usado != null && numero != usado.quantidade

    Column(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Column(Modifier.weight(1f)) {
                Text(linha.nome, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val selo = when {
                    usado?.pendente == true -> "Esperando sinal para subir"
                    usado != null && previsto != null -> "Confirmado · previsto ${RegrasEstoque.legivel(previsto.quantidade)} ${previsto.unidade}"
                    usado != null -> "Registrado"
                    previsto?.itemId == null -> "Previsto no kit · ainda não está no estoque"
                    else -> "Previsto no kit · não confirmado"
                }
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    when {
                        usado?.pendente == true -> Icon(Icons.Outlined.CloudUpload, null, Modifier.size(14.dp), tint = c.alerta)
                        usado != null -> Icon(Icons.Outlined.CheckCircle, null, Modifier.size(14.dp), tint = c.sucesso)
                        else -> Unit
                    }
                    Text(
                        selo,
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            usado?.pendente == true -> c.alerta
                            usado != null -> c.sucesso
                            else -> MaterialTheme.colorScheme.onSurfaceVariant
                        },
                    )
                }
            }
            if (usado != null && habilitado) {
                IconButton(onClick = { acoes.aoRemoverMaterial(usado) }) {
                    Icon(Icons.Outlined.DeleteOutline, contentDescription = "Tirar ${linha.nome} da OS", tint = c.perigo)
                }
            }
        }
        if (previsto?.itemId != null || usado != null) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(
                    onClick = { rascunho = RegrasEstoque.legivel(((numero ?: base) - 1).coerceAtLeast(1.0)) },
                    enabled = habilitado,
                    modifier = Modifier.size(48.dp),
                ) { Icon(Icons.Outlined.Remove, contentDescription = "Menos um") }
                OutlinedTextField(
                    value = rascunho,
                    onValueChange = { novo -> rascunho = novo.filter { it.isDigit() || it == ',' }.take(10) },
                    suffix = { Text(linha.unidade) },
                    isError = numero == null,
                    enabled = habilitado,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f).widthIn(min = 72.dp),
                )
                FilledTonalIconButton(
                    onClick = { rascunho = RegrasEstoque.legivel((numero ?: base) + 1) },
                    enabled = habilitado,
                    modifier = Modifier.size(48.dp),
                ) { Icon(Icons.Outlined.Add, contentDescription = "Mais um") }
            }
            when {
                usado == null && previsto != null -> TextButton(
                    onClick = { numero?.let { acoes.aoConfirmarPrevisto(previsto, it) } },
                    enabled = habilitado && numero != null,
                ) { Text("Confirmar o uso (${numero?.let(RegrasEstoque::legivel) ?: "?"} ${linha.unidade})") }
                mudou -> TextButton(onClick = { acoes.aoCorrigirMaterial(usado!!, numero!!) }, enabled = habilitado) {
                    Text("Salvar ${RegrasEstoque.legivel(numero!!)} ${linha.unidade}")
                }
                else -> Unit
            }
        }
    }
}

@Composable
fun BarraMateriais(estado: ExecucaoEstado, acoes: AcoesExecucao) {
    val ordem = estado.ordem ?: return
    val aConfirmar = RegrasEstoque.previstosAConfirmar(ordem).size
    BarraDoPasso(
        aviso = when {
            aConfirmar == 1 -> "1 item previsto ainda não confirmado"
            aConfirmar > 1 -> "$aConfirmar itens previstos ainda não confirmados"
            ordem.materiais.isNotEmpty() -> "✓ ${ordem.materiais.size} ${if (ordem.materiais.size == 1) "material registrado" else "materiais registrados"}"
            else -> null
        },
        avisoPositivo = aConfirmar == 0 && ordem.materiais.isNotEmpty(),
    ) {
        OutlinedIconButton(onClick = acoes.aoAnterior, modifier = Modifier.size(56.dp), shape = MaterialTheme.shapes.medium) {
            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Voltar")
        }
        BotaoPrincipal("Revisar e concluir", acoes.aoProximo, Modifier.weight(1f), icone = Icons.AutoMirrored.Outlined.ArrowForward)
    }
}

/** O resumo do material na Revisão, que leva de volta ao passo. */
@Composable
fun ResumoMateriais(ordem: Ordem, aoAbrir: () -> Unit) {
    if (!RegrasEstoque.temPasso(ordem)) return
    val aConfirmar = RegrasEstoque.previstosAConfirmar(ordem).size
    val c = SelebiTema.cores
    Surface(
        color = MaterialTheme.colorScheme.surfaceContainerLowest,
        shape = MaterialTheme.shapes.medium,
        modifier = Modifier.fillMaxWidth().clickable(onClick = aoAbrir),
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(Icons.Outlined.Inventory2, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Column(Modifier.weight(1f)) {
                Text("Material usado", style = MaterialTheme.typography.titleSmall)
                Text(
                    when {
                        ordem.materiais.isEmpty() && aConfirmar == 0 -> "Nenhum registrado"
                        else -> ordem.materiais.joinToString(" · ") { "${RegrasEstoque.legivel(it.quantidade)} ${it.unidade} ${it.nome}" }
                            .ifBlank { "Nenhum confirmado ainda" }
                    },
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
                if (aConfirmar > 0) {
                    Text(
                        if (aConfirmar == 1) "1 previsto do kit sem confirmar" else "$aConfirmar previstos do kit sem confirmar",
                        style = MaterialTheme.typography.labelMedium,
                        color = c.alerta,
                    )
                }
            }
            Text("Ver", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
        }
    }
}

/**
 * A folha de adicionar: busca pelo nome (ou código) na lista do estoque e o
 * leitor de código de barras. Escolhido o item, a quantidade com − e +.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FolhaAdicionarMaterial(
    itens: List<ItemEstoque>,
    leitor: LeitorDeCodigo,
    aoAtualizar: () -> Unit,
    aoEscolher: (ItemEstoque, Double) -> Unit,
    aoFechar: () -> Unit,
) {
    var busca by rememberSaveable { mutableStateOf("") }
    var escolhidoId by rememberSaveable { mutableStateOf<String?>(null) }
    var quantidade by rememberSaveable { mutableStateOf("1") }
    var aviso by remember { mutableStateOf<String?>(null) }
    val escolhido = itens.firstOrNull { it.id == escolhidoId }
    val c = SelebiTema.cores

    ModalBottomSheet(onDismissRequest = aoFechar, sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (escolhido == null) {
                Text("Adicionar material", style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(
                        value = busca,
                        onValueChange = { busca = it.take(60); aviso = null },
                        placeholder = { Text("Nome ou código") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalIconButton(
                        onClick = {
                            leitor { lido ->
                                if (lido == null) return@leitor
                                val item = RegrasEstoque.porCodigo(itens, lido)
                                if (item != null) {
                                    escolhidoId = item.id
                                    quantidade = "1"
                                } else {
                                    aviso = "O código $lido não é de nenhum item do estoque."
                                }
                            }
                        },
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Outlined.QrCodeScanner, contentDescription = "Ler o código de barras") }
                }
                aviso?.let { Text(it, style = MaterialTheme.typography.bodyMedium, color = c.alerta) }
                if (itens.isEmpty()) {
                    Text(
                        "O celular ainda não tem a lista do estoque. Com sinal, atualize.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    TextButton(onClick = aoAtualizar) {
                        Icon(Icons.Outlined.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Atualizar a lista")
                    }
                } else {
                    val achados = RegrasEstoque.buscar(itens, busca)
                    if (achados.isEmpty()) {
                        Text("Nada com “$busca”. O item precisa estar no estoque do site.", style = MaterialTheme.typography.bodyMedium)
                    }
                    LazyColumn(Modifier.heightIn(max = 380.dp)) {
                        items(achados, key = { it.id }) { item ->
                            Row(
                                Modifier.fillMaxWidth().clickable { escolhidoId = item.id; quantidade = "1" }.padding(vertical = 12.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Text(item.nome, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                                Text(
                                    "${RegrasEstoque.legivel(item.saldo)} ${item.unidade}",
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (item.saldo <= 0) c.alerta else MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                            HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                        }
                    }
                }
            } else {
                val n = RegrasEstoque.quantidade(quantidade)
                Text(escolhido.nome, style = MaterialTheme.typography.titleLarge)
                Text(
                    "No estoque: ${RegrasEstoque.legivel(escolhido.saldo)} ${escolhido.unidade}" +
                        if (n != null && n > escolhido.saldo) " · vai ficar negativo até a nota entrar" else "",
                    style = MaterialTheme.typography.bodyMedium,
                    color = if (n != null && n > escolhido.saldo) c.alerta else MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    FilledTonalIconButton(
                        onClick = { quantidade = RegrasEstoque.legivel(((n ?: 1.0) - 1).coerceAtLeast(1.0)) },
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Outlined.Remove, contentDescription = "Menos um") }
                    OutlinedTextField(
                        value = quantidade,
                        onValueChange = { novo -> quantidade = novo.filter { it.isDigit() || it == ',' }.take(10) },
                        label = { Text("Quantidade") },
                        suffix = { Text(escolhido.unidade) },
                        isError = n == null,
                        singleLine = true,
                        textStyle = MaterialTheme.typography.headlineSmall,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalIconButton(
                        onClick = { quantidade = RegrasEstoque.legivel((n ?: 0.0) + 1) },
                        modifier = Modifier.size(56.dp),
                    ) { Icon(Icons.Outlined.Add, contentDescription = "Mais um") }
                }
                BotaoPrincipal("Registrar", { n?.let { aoEscolher(escolhido, it) } }, habilitado = n != null, icone = Icons.Outlined.CheckCircle)
                TextButton(onClick = { escolhidoId = null }) { Text("Escolher outro item") }
            }
        }
    }
}

/** O mesmo, para o Preview e as capturas: as quantidades como texto. */
internal fun textoMaterial(m: MaterialUsado): String = "${RegrasEstoque.legivel(m.quantidade)} ${m.unidade} ${m.nome}"

internal fun textoPrevisto(p: MaterialPrevisto): String = "${RegrasEstoque.legivel(p.quantidade)} ${p.unidade} ${p.nome}"
