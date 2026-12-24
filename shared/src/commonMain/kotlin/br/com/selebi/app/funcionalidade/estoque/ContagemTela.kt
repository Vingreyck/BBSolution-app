package br.com.selebi.app.funcionalidade.estoque

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Add
import androidx.compose.material.icons.outlined.CheckCircle
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.QrCodeScanner
import androidx.compose.material.icons.outlined.Remove
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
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
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import br.com.selebi.app.funcionalidade.execucao.LeitorDeCodigo
import br.com.selebi.app.nucleo.dados.ContagemGuardada
import br.com.selebi.app.nucleo.dados.EstoqueRepository
import br.com.selebi.app.nucleo.dados.LinhaContada
import br.com.selebi.app.nucleo.design.componentes.BotaoPrincipal
import br.com.selebi.app.nucleo.design.componentes.fecharTecladoAoTocarFora
import br.com.selebi.app.nucleo.design.tema.SelebiTema
import br.com.selebi.app.nucleo.modelo.ItemEstoque
import br.com.selebi.app.nucleo.modelo.RegrasEstoque
import br.com.selebi.app.nucleo.plataforma.rememberLeitorCodigo
import br.com.selebi.app.nucleo.vmDoNucleo
import br.com.selebi.app.nucleo.util.Datas
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

data class EstadoContagem(
    val carregado: Boolean = false,
    val itens: List<ItemEstoque> = emptyList(),
    val contagem: ContagemGuardada = ContagemGuardada(""),
) {
    /** O que já foi contado, o mais recente em cima. */
    val contados: List<Pair<ItemEstoque, LinhaContada>>
        get() = contagem.linhas.mapNotNull { l -> itens.firstOrNull { it.id == l.itemId }?.let { it to l } }

    val ajustes: Int
        get() = contados.count { (item, l) -> RegrasEstoque.contado(l.contado)?.let { kotlin.math.abs(it - item.saldo) >= 0.0005 } == true }
}

/**
 * A contagem de inventário pelo celular: a câmera lê o código de barras, cada
 * leitura soma 1 (ou digita-se o total), e ao fechar o saldo de cada item
 * contado passa a ser o número contado. O que foi contado fica guardado no
 * celular até fechar — a loja inteira pode levar a tarde, sem sinal no fundo.
 */
class ContagemViewModel(
    private val estoque: EstoqueRepository,
    /** O escopo do app: o último número é gravado mesmo que a tela feche em seguida. */
    private val escopoDoApp: CoroutineScope? = null,
) : ViewModel() {
    private val eventos = Channel<String>(Channel.BUFFERED)
    val mensagens: Flow<String> = eventos.receiveAsFlow()

    /**
     * A contagem de agora. A tela lê e escreve aqui, e o celular grava atrás, na ordem.
     * Passando pelo arquivo a cada letra, quem digitava depressa perdia algarismo.
     */
    private val contagem = MutableStateFlow<ContagemGuardada?>(null)
    private var enviando = false

    val estado: StateFlow<EstadoContagem> = combine(estoque.itens, contagem) { itens, c ->
        EstadoContagem(c != null, itens, c ?: ContagemGuardada(""))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), EstadoContagem())

    init {
        viewModelScope.launch { contagem.value = estoque.contagem.first() }
        viewModelScope.launch { estoque.atualizar() }
    }

    private fun noCelular(bloco: suspend CoroutineScope.() -> Unit) {
        (escopoDoApp ?: viewModelScope).launch(Dispatchers.Main.immediate, block = bloco)
    }

    private fun mudar(bloco: (ContagemGuardada) -> ContagemGuardada) {
        val nova = bloco(contagem.value ?: return)
        contagem.value = nova
        noCelular { estoque.guardarContagem(nova) }
    }

    /** +1 no item (sobe para o topo da lista). `ean`: código lido que o item ainda não tinha. */
    fun somar(item: ItemEstoque, ean: String? = null) = mudar { c ->
        val ja = c.linhas.firstOrNull { it.itemId == item.id }
        val atual = ja?.let { RegrasEstoque.contado(it.contado) } ?: 0.0
        val nova = LinhaContada(item.id, RegrasEstoque.legivel(atual + 1).replace(".", ""), ja?.ean ?: ean, em = Datas.agoraMs())
        c.copy(linhas = listOf(nova) + c.linhas.filterNot { it.itemId == item.id })
    }

    fun definir(itemId: String, texto: String) = mudar { c ->
        c.copy(linhas = c.linhas.map { if (it.itemId == itemId) it.copy(contado = texto, em = Datas.agoraMs()) else it })
    }

    fun tirar(itemId: String) = mudar { c -> c.copy(linhas = c.linhas.filterNot { it.itemId == itemId }) }

    fun recomecar() = noCelular {
        estoque.recomecarContagem()
        contagem.value = estoque.contagem.first()
    }

    fun ler(lido: String): ItemEstoque? = RegrasEstoque.porCodigo(estado.value.itens, lido)

    fun enviar(aoEnviar: () -> Unit) {
        val fechada = contagem.value ?: return
        if (enviando) return
        enviando = true
        noCelular {
            try {
                val erro = estoque.enviarContagem(fechada, null)
                if (erro != null) {
                    eventos.send(erro)
                } else {
                    contagem.value = estoque.contagem.first()
                    aoEnviar()
                }
            } finally {
                enviando = false
            }
        }
    }
}

@Composable
fun ContagemTela(aoVoltar: (() -> Unit)?, vm: ContagemViewModel = vmDoNucleo { ContagemViewModel(it.estoque, it.escopo) }) {
    val estado by vm.estado.collectAsStateWithLifecycle()
    val rodape = remember { SnackbarHostState() }
    var enviada by rememberSaveable { mutableStateOf(false) }
    LaunchedEffect(Unit) { vm.mensagens.collect { rodape.showSnackbar(it) } }
    val leitor = rememberLeitorCodigo(aoFalhar = { })
    ContagemConteudo(
        estado = estado,
        rodape = rodape,
        enviada = enviada,
        leitor = leitor,
        aoVoltar = aoVoltar,
        aoSomar = vm::somar,
        aoDefinir = vm::definir,
        aoTirar = vm::tirar,
        aoRecomecar = vm::recomecar,
        aoEnviar = { vm.enviar { enviada = true } },
        aoNovaContagem = { enviada = false },
    )
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ContagemConteudo(
    estado: EstadoContagem,
    rodape: SnackbarHostState = remember { SnackbarHostState() },
    enviada: Boolean = false,
    leitor: LeitorDeCodigo = { it(null) },
    aoVoltar: (() -> Unit)? = null,
    aoSomar: (ItemEstoque, String?) -> Unit = { _, _ -> },
    aoDefinir: (String, String) -> Unit = { _, _ -> },
    aoTirar: (String) -> Unit = {},
    aoRecomecar: () -> Unit = {},
    aoEnviar: () -> Unit = {},
    aoNovaContagem: () -> Unit = {},
) {
    val c = SelebiTema.cores
    var busca by rememberSaveable { mutableStateOf("") }
    var desconhecido by rememberSaveable { mutableStateOf<String?>(null) }
    var confirmarRecomeco by rememberSaveable { mutableStateOf(false) }
    var ultimo by remember { mutableStateOf<String?>(null) }

    fun lerCodigo() = leitor { lido ->
        if (lido == null) return@leitor
        val item = RegrasEstoque.porCodigo(estado.itens, lido)
        if (item != null) {
            aoSomar(item, null)
            ultimo = "${item.nome}: +1"
        } else {
            desconhecido = RegrasEstoque.eanValido(lido) ?: lido
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                navigationIcon = {
                    if (aoVoltar != null) {
                        IconButton(onClick = aoVoltar) { Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Voltar") }
                    }
                },
                title = { Text("Contagem do estoque") },
                actions = {
                    if (estado.contados.isNotEmpty() && !enviada) {
                        TextButton(onClick = { confirmarRecomeco = true }) { Text("Recomeçar") }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface),
            )
        },
        bottomBar = {
            if (!enviada) {
                Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shadowElevation = 8.dp) {
                    Column(Modifier.navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            "${estado.contados.size} ${if (estado.contados.size == 1) "item contado" else "itens contados"} · " +
                                "${estado.ajustes} ${if (estado.ajustes == 1) "ajuste" else "ajustes"} no saldo",
                            style = MaterialTheme.typography.labelLarge,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        BotaoPrincipal("Fechar a contagem", aoEnviar, habilitado = estado.contados.isNotEmpty(), icone = Icons.Outlined.CheckCircle)
                    }
                }
            }
        },
        snackbarHost = { SnackbarHost(rodape) },
        containerColor = MaterialTheme.colorScheme.surface,
    ) { espaco ->
        if (enviada) {
            Column(
                Modifier.fillMaxSize().padding(espaco).padding(24.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Icon(Icons.Outlined.CheckCircle, contentDescription = null, tint = c.sucesso, modifier = Modifier.size(56.dp))
                Text("Contagem fechada", style = MaterialTheme.typography.headlineSmall)
                Text(
                    "Sobe para o estoque do site assim que tiver sinal. O saldo de cada item contado passa a ser o número contado.",
                    style = MaterialTheme.typography.bodyLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                TextButton(onClick = aoNovaContagem) { Text("Começar outra contagem") }
            }
            return@Scaffold
        }
        LazyColumn(
            Modifier.fillMaxSize().padding(espaco).fecharTecladoAoTocarFora(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    BotaoPrincipal("Ler código de barras", ::lerCodigo, icone = Icons.Outlined.QrCodeScanner)
                    ultimo?.let { Text(it, style = MaterialTheme.typography.labelLarge, color = c.sucesso) }
                    OutlinedTextField(
                        value = busca,
                        onValueChange = { busca = it.take(60) },
                        placeholder = { Text("Ou procure pelo nome") },
                        leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                        trailingIcon = if (busca.isNotEmpty()) {
                            { IconButton(onClick = { busca = "" }) { Icon(Icons.Outlined.Close, contentDescription = "Limpar") } }
                        } else {
                            null
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.medium,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    if (estado.carregado && estado.itens.isEmpty()) {
                        Text(
                            "O celular ainda não tem a lista do estoque. Abra com sinal, ou cadastre os itens no site primeiro.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = c.alerta,
                        )
                    }
                }
            }
            if (busca.isNotBlank()) {
                val achados = RegrasEstoque.buscar(estado.itens, busca, limite = 20)
                items(achados, key = { "busca-${it.id}" }) { item ->
                    Row(
                        Modifier.fillMaxWidth().clickable { aoSomar(item, null); ultimo = "${item.nome}: +1"; busca = "" }
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Text(item.nome, style = MaterialTheme.typography.bodyLarge, modifier = Modifier.weight(1f))
                        Icon(Icons.Outlined.Add, contentDescription = "Contar ${item.nome}", tint = MaterialTheme.colorScheme.primary)
                    }
                }
            }
            if (estado.contados.isEmpty() && busca.isBlank()) {
                item {
                    Text(
                        "Leia o código de cada peça (cada leitura soma 1) ou procure pelo nome e digite o total. O que não for contado fica como está.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.padding(horizontal = 16.dp),
                    )
                }
            }
            items(estado.contados, key = { it.first.id }) { (item, linha) ->
                LinhaContagem(item, linha, aoDefinir, aoTirar)
            }
        }
    }

    desconhecido?.let { codigo ->
        FolhaLigarCodigo(
            codigo = codigo,
            itens = estado.itens,
            aoLigar = { item ->
                aoSomar(item, RegrasEstoque.eanValido(codigo))
                ultimo = "${item.nome}: código gravado ao fechar, +1"
                desconhecido = null
            },
            aoFechar = { desconhecido = null },
        )
    }

    if (confirmarRecomeco) {
        AlertDialog(
            onDismissRequest = { confirmarRecomeco = false },
            title = { Text("Começar de novo?") },
            text = { Text("O que foi contado neste celular é apagado. Nada foi lançado ainda.") },
            confirmButton = { TextButton(onClick = { confirmarRecomeco = false; aoRecomecar() }) { Text("Apagar e recomeçar") } },
            dismissButton = { TextButton(onClick = { confirmarRecomeco = false }) { Text("Cancelar") } },
        )
    }
}

@Composable
private fun LinhaContagem(item: ItemEstoque, linha: LinhaContada, aoDefinir: (String, String) -> Unit, aoTirar: (String) -> Unit) {
    val c = SelebiTema.cores
    val n = RegrasEstoque.contado(linha.contado)
    val diferenca = n?.let { it - item.saldo }
    Surface(color = MaterialTheme.colorScheme.surfaceContainerLowest, shape = MaterialTheme.shapes.medium, modifier = Modifier.padding(horizontal = 16.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(item.nome, style = MaterialTheme.typography.titleSmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    Text(
                        "No sistema: ${RegrasEstoque.legivel(item.saldo)} ${item.unidade}" + when {
                            diferenca == null -> ""
                            kotlin.math.abs(diferenca) < 0.0005 -> " · confere"
                            diferenca > 0 -> " · +${RegrasEstoque.legivel(diferenca)}"
                            else -> " · ${RegrasEstoque.legivel(diferenca)}"
                        } + if (linha.ean != null && item.ean == null) " · código novo" else "",
                        style = MaterialTheme.typography.labelMedium,
                        color = when {
                            diferenca == null || kotlin.math.abs(diferenca) < 0.0005 -> MaterialTheme.colorScheme.onSurfaceVariant
                            diferenca < 0 -> c.perigo
                            else -> c.alerta
                        },
                    )
                }
                IconButton(onClick = { aoTirar(item.id) }) { Icon(Icons.Outlined.Close, contentDescription = "Tirar ${item.nome} da contagem") }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilledTonalIconButton(
                    onClick = { aoDefinir(item.id, RegrasEstoque.legivel(((n ?: 0.0) - 1).coerceAtLeast(0.0)).replace(".", "")) },
                    modifier = Modifier.size(48.dp),
                ) { Icon(Icons.Outlined.Remove, contentDescription = "Menos um") }
                OutlinedTextField(
                    value = linha.contado,
                    onValueChange = { novo -> aoDefinir(item.id, novo.filter { it.isDigit() || it == ',' }.take(10)) },
                    suffix = { Text(item.unidade) },
                    isError = n == null,
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                    shape = MaterialTheme.shapes.medium,
                    modifier = Modifier.weight(1f),
                )
                FilledTonalIconButton(
                    onClick = { aoDefinir(item.id, RegrasEstoque.legivel((n ?: 0.0) + 1).replace(".", "")) },
                    modifier = Modifier.size(48.dp),
                ) { Icon(Icons.Outlined.Add, contentDescription = "Mais um") }
            }
        }
    }
}

/** Código lido que nenhum item tem: escolher de qual item é (fica gravado nele ao fechar). */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun FolhaLigarCodigo(codigo: String, itens: List<ItemEstoque>, aoLigar: (ItemEstoque) -> Unit, aoFechar: () -> Unit) {
    var busca by rememberSaveable { mutableStateOf("") }
    androidx.compose.material3.ModalBottomSheet(
        onDismissRequest = aoFechar,
        sheetState = androidx.compose.material3.rememberModalBottomSheetState(skipPartiallyExpanded = true),
    ) {
        Column(Modifier.padding(horizontal = 16.dp).padding(bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Código sem item", style = MaterialTheme.typography.titleLarge)
            Text(
                "O código $codigo não é de nenhum item. De qual item é? Ele fica gravado, e a próxima leitura já acha.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedTextField(
                value = busca,
                onValueChange = { busca = it.take(60) },
                placeholder = { Text("Procure o item") },
                leadingIcon = { Icon(Icons.Outlined.Search, contentDescription = null) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(RegrasEstoque.buscar(itens.filter { it.ean == null }, busca, limite = 40), key = { it.id }) { item ->
                    Text(
                        item.nome,
                        style = MaterialTheme.typography.bodyLarge,
                        modifier = Modifier.fillMaxWidth().clickable { aoLigar(item) }.padding(vertical = 12.dp),
                    )
                    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.4f))
                }
            }
            TextButton(onClick = aoFechar) { Text("Deixar para lá") }
        }
    }
}
