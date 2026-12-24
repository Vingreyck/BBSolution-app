package br.com.selebi.app.nucleo.dados

import androidx.room.Room
import br.com.selebi.app.nucleo.arquivos.ArquivosOs
import br.com.selebi.app.nucleo.arquivos.PastasApp
import br.com.selebi.app.nucleo.arquivos.ProcessadorFotosAndroid
import br.com.selebi.app.nucleo.rede.ErroHttp
import br.com.selebi.app.nucleo.banco.AnexoEntidade
import br.com.selebi.app.nucleo.banco.PendenteEntidade
import br.com.selebi.app.nucleo.banco.SelebiBanco
import br.com.selebi.app.nucleo.banco.paraModelo
import br.com.selebi.app.nucleo.modelo.EsperaEnvio
import br.com.selebi.app.nucleo.modelo.MotivoEspera
import br.com.selebi.app.nucleo.modelo.Ordem
import br.com.selebi.app.nucleo.modelo.Resposta
import br.com.selebi.app.nucleo.modelo.StatusOs
import br.com.selebi.app.nucleo.rede.AcaoPedido
import br.com.selebi.app.nucleo.rede.AcaoResposta
import br.com.selebi.app.nucleo.rede.AlterarMembroPedido
import br.com.selebi.app.nucleo.rede.AnexoCriadoDto
import br.com.selebi.app.nucleo.rede.AnexoDto
import br.com.selebi.app.nucleo.rede.AnexoResposta
import br.com.selebi.app.nucleo.rede.AprovarPedido
import br.com.selebi.app.nucleo.rede.CadastroPedido
import br.com.selebi.app.nucleo.rede.CadastroResposta
import br.com.selebi.app.nucleo.rede.ClienteDto
import br.com.selebi.app.nucleo.rede.CodigoEmpresaPedido
import br.com.selebi.app.nucleo.rede.EmpresaDto
import br.com.selebi.app.nucleo.rede.EquipeResposta
import br.com.selebi.app.nucleo.rede.EuResposta
import br.com.selebi.app.nucleo.rede.ExecutorApi
import br.com.selebi.app.nucleo.rede.ItemChecklistDto
import br.com.selebi.app.nucleo.rede.LoginPedido
import br.com.selebi.app.nucleo.rede.LoginResposta
import br.com.selebi.app.nucleo.rede.ModuloRede
import br.com.selebi.app.nucleo.rede.NotaDto
import br.com.selebi.app.nucleo.rede.NotaPedido
import br.com.selebi.app.nucleo.rede.NotaResposta
import br.com.selebi.app.nucleo.rede.OrdemDto
import br.com.selebi.app.nucleo.rede.OrdemResposta
import br.com.selebi.app.nucleo.rede.OrdemTalvezResposta
import br.com.selebi.app.nucleo.rede.OrdensResposta
import br.com.selebi.app.nucleo.rede.RespostaItemResposta
import br.com.selebi.app.nucleo.rede.RespostaPedido
import br.com.selebi.app.nucleo.rede.SelebiApi
import br.com.selebi.app.nucleo.rede.SenhaProvisoriaResposta
import br.com.selebi.app.nucleo.rede.TrocarSenhaPedido
import br.com.selebi.app.nucleo.rede.paraJson
import br.com.selebi.app.nucleo.util.Datas
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File
import java.io.IOException
import kotlinx.datetime.Instant
import java.util.UUID

/**
 * A fila offline de ponta a ponta: banco de verdade (em memória) e um
 * servidor de mentira que aceita, recusa ou "perde o sinal".
 *
 * É aqui que se garante o que o técnico no telhado precisa: o que ele fez
 * vale na tela na hora, sobrevive à sincronização, sobe na ordem, e a recusa
 * do servidor não trava o resto.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class FilaEnvioTest {

    private lateinit var banco: SelebiBanco
    private lateinit var copia: CopiaLocal
    private lateinit var fila: FilaEnvio
    private lateinit var arquivos: ArquivosOs
    private val api = ApiFalsa()
    private val json = ModuloRede.json()
    private var relogio = 1_000L
    private var agendamentos = 0

    @Before
    fun montar() {
        val contexto = RuntimeEnvironment.getApplication()
        banco = Room.inMemoryDatabaseBuilder(contexto, SelebiBanco::class.java).allowMainThreadQueries().build()
        arquivos = ArquivosOs(PastasApp(contexto.filesDir.path, contexto.cacheDir.path), ProcessadorFotosAndroid(contexto))
        copia = CopiaLocal(banco, banco.ordens(), banco.pendentes(), arquivos, json)
        fila = FilaEnvio(
            banco, banco.pendentes(), banco.ordens(), banco.avisos(), copia, api, ExecutorApi(json), arquivos, json,
        ) { agendamentos++ }
    }

    @After
    fun desmontar() = banco.close()

    // --- montagem ---------------------------------------------------------------

    private fun dto(
        id: String = "os1",
        versao: String = "2026-09-25T12:00:00.000Z",
        status: String = "em_andamento",
        disjuntor: JsonElement? = null,
        disjuntorOk: Boolean = false,
        parede: JsonElement? = null,
        anexos: List<AnexoDto> = emptyList(),
        notas: List<NotaDto> = emptyList(),
        itens: List<ItemChecklistDto>? = null,
    ) = OrdemDto(
        id = id,
        numero = 1,
        tipo = "vistoria",
        status = status,
        descricao = "Vistoria de teste",
        criadoEm = "2026-09-20T10:00:00.000Z",
        cliente = ClienteDto("c1", "Cliente Teste"),
        checklist = itens ?: listOf(
            ItemChecklistDto("i1", 1, "Disjuntor — amperagem", obrigatorio = true, concluido = disjuntorOk, tipoResposta = "numero", fotosMinimas = 1, unidade = "A", valor = disjuntor),
            ItemChecklistDto("i2", 2, "Vai precisar rasgar parede?", obrigatorio = true, concluido = parede != null, tipoResposta = "sim_nao", valor = parede),
        ),
        anexos = anexos,
        notas = notas,
        atualizadoEm = versao,
    )

    private fun resposta(
        itemId: String,
        valor: Resposta?,
        usuario: String = "u1",
        observacao: String? = null,
        agendar: Boolean? = null,
        os: String = "os1",
    ) = PendenteEntidade(
        idCliente = UUID.randomUUID().toString(),
        ordemId = os,
        usuarioId = usuario,
        tipo = TipoPendente.RESPOSTA,
        corpoJson = json.encodeToString(
            RespostaPedido.serializer(),
            RespostaPedido(valor.paraJson(), observacao, Datas.agoraMesmo().toString(), agendar),
        ),
        itemId = itemId,
        criadoEm = relogio++,
    )

    private fun acao(nome: String, usuario: String = "u1") = PendenteEntidade(
        idCliente = UUID.randomUUID().toString(),
        ordemId = "os1",
        usuarioId = usuario,
        tipo = TipoPendente.ACAO,
        corpoJson = json.encodeToString(AcaoPedido.serializer(), AcaoPedido(UUID.randomUUID().toString(), nome, motivo = "Aguardando peça")),
        criadoEm = relogio++,
    )

    private fun foto(itemId: String): PendenteEntidade {
        val id = UUID.randomUUID().toString()
        val arquivo = File(arquivos.pastaDa("os1"), "$id.jpg").apply { writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 1, 2, 3)) }
        return PendenteEntidade(
            idCliente = id,
            ordemId = "os1",
            usuarioId = "u1",
            tipo = TipoPendente.ANEXO,
            corpoJson = json.encodeToString(AnexoNaFila.serializer(), AnexoNaFila("foto", itemId, Datas.agoraMesmo().toString())),
            itemId = itemId,
            arquivo = arquivo.path,
            criadoEm = relogio++,
        )
    }

    private suspend fun ordem(): Ordem = banco.ordens().buscar("os1")!!.paraModelo()

    private fun recusa(status: Int, erro: String, mensagem: String): ErroHttp =
        ErroHttp(status, """{"erro":"$erro","mensagem":"$mensagem"}""")

    // --- o que vale na tela -------------------------------------------------------

    @Test
    fun `resposta sem sinal vale na hora e sobrevive a sincronizacao`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(false)))
        assertTrue(ordem().checklist.first { it.id == "i2" }.concluido)
        assertEquals(1, agendamentos)

        // A lista chega de novo, ainda sem a resposta (ela não subiu): o item continua verde.
        copia.gravarTodas(listOf(dto()))
        val item = ordem().checklist.first { it.id == "i2" }
        assertTrue(item.concluido)
        assertEquals(Resposta.Marcado(false), item.valor)
    }

    @Test
    fun `foto que espera sinal conta para o item e nao some na sincronizacao`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i1", Resposta.Numero(40.0)))
        assertFalse("sem a foto, o disjuntor não está cumprido", ordem().checklist.first().concluido)

        fila.enfileirar(foto("i1"))
        assertTrue(ordem().checklist.first().concluido)

        copia.gravarTodas(listOf(dto()))
        val depois = ordem()
        assertTrue(depois.checklist.first().concluido)
        assertEquals(1, depois.fotosDo("i1").size)
        assertTrue(depois.fotosDo("i1").single().pendente)
    }

    @Test
    fun `resposta nova do mesmo item toma o lugar da que nao subiu`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i1", Resposta.Numero(40.0)))
        fila.enfileirar(resposta("i1", Resposta.Numero(50.0)))
        val fila = banco.pendentes().todos()
        assertEquals(1, fila.size)
        assertEquals(Resposta.Numero(50.0), ordem().checklist.first().valor)
    }

    @Test
    fun `lista velha nao passa por cima da OS nova`() = runBlocking {
        copia.gravarUma(dto(versao = "2026-09-25T12:05:00.000Z", parede = JsonPrimitive(true)))
        // A lista pedida antes chega depois, com a OS de 12:00.
        copia.gravarTodas(listOf(dto(versao = "2026-09-25T12:00:00.000Z")))
        assertEquals(Resposta.Marcado(true), ordem().checklist.first { it.id == "i2" }.valor)
    }

    @Test
    fun `nota escrita sem sinal aparece como pendente e sobrevive a sincronizacao`() = runBlocking {
        copia.gravarTodas(listOf(dto(notas = listOf(NotaDto("n1", "Portão pelo lado da padaria.", "u9", "Paula", "2026-09-24T10:00:00.000Z")))))
        fila.enfileirar(
            PendenteEntidade(
                idCliente = "nota-1", ordemId = "os1", usuarioId = "u1", tipo = TipoPendente.NOTA,
                corpoJson = json.encodeToString(NotaPedido.serializer(), NotaPedido("nota-1", "Chegou só um inversor.", "2026-09-25T13:00:00Z")),
                criadoEm = relogio++,
            ),
        )
        copia.gravarTodas(listOf(dto(notas = listOf(NotaDto("n1", "Portão pelo lado da padaria.", "u9", "Paula", "2026-09-24T10:00:00.000Z")))))
        val notas = ordem().notas
        assertEquals(listOf("Portão pelo lado da padaria.", "Chegou só um inversor."), notas.map { it.texto })
        assertTrue(notas.last().pendente)
    }

    // --- o envio ------------------------------------------------------------------

    @Test
    fun `envio aceito sai da fila e a OS passa a ser a do servidor`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:01:00.000Z", parede = JsonPrimitive(true)), avisos = listOf("Anotado.")) }

        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().isEmpty())
        assertTrue(ordem().checklist.first { it.id == "i2" }.concluido)
    }

    @Test
    fun `sem sinal para no primeiro e tenta depois, sem mandar fora de ordem`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i1", Resposta.Numero(40.0)))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoResponder = { _, _ -> throw IOException("sem rede") }

        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
        assertEquals(1, api.chamadas.size)
        val pendentes = banco.pendentes().todos()
        assertEquals(2, pendentes.size)
        assertEquals(1, pendentes.first().tentativas)
        assertNull(pendentes.first().erro)
    }

    @Test
    fun `recusa do servidor fica marcada, a tela volta a ser a dele e o resto sobe`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(acao("pausar"))
        assertEquals(StatusOs.AGUARDANDO_PECA, ordem().status)
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))

        api.aoAgir = { _, _ -> throw recusa(409, "transicao_invalida", "Não dá para pausar uma OS que está \\\"Concluída\\\".") }
        api.aoBuscar = { OrdemResposta(dto(versao = "2026-09-25T12:02:00.000Z", status = "concluida")) }
        api.aoResponder = { _, _ -> throw recusa(409, "os_encerrada", "A OS já foi encerrada; o checklist não muda mais.") }

        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        val pendentes = banco.pendentes().todos()
        assertEquals(2, pendentes.size)
        assertTrue(pendentes.all { it.erro != null })
        assertTrue(pendentes.first().erro!!.startsWith("Não dá para pausar"))
        // A tela mostra a OS como o servidor tem: concluída, sem a resposta recusada.
        val agora = ordem()
        assertEquals(StatusOs.CONCLUIDA, agora.status)
        assertNull(agora.checklist.first { it.id == "i2" }.valor)

        // O técnico viu e descartou.
        pendentes.forEach { fila.descartar(it.idCliente) }
        assertTrue(banco.pendentes().todos().isEmpty())
    }

    @Test
    fun `a fila diz por que esta esperando e limpa quando sobe`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        assertNull(fila.espera.value)

        api.aoResponder = { _, _ -> throw IOException("sem rede") }
        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
        assertEquals(EsperaEnvio(MotivoEspera.SEM_SINAL), fila.espera.value)

        // Com internet ligada mas o servidor dando erro, a tela precisa dizer isso, com o número.
        api.aoResponder = { _, _ -> throw recusa(500, "interno", "Erro interno.") }
        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
        assertEquals(EsperaEnvio(MotivoEspera.SERVIDOR, 500), fila.espera.value)

        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:01:00.000Z"), avisos = emptyList()) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertNull(fila.espera.value)
    }

    @Test
    fun `sessao vencida limpa o motivo da espera`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoResponder = { _, _ -> throw IOException("sem rede") }
        fila.enviar("u1")
        assertNotNull(fila.espera.value)

        api.aoResponder = { _, _ -> throw recusa(401, "sessao_invalida", "Entre de novo.") }
        assertEquals(ResultadoEnvio.SEM_SESSAO, fila.enviar("u1"))
        assertNull(fila.espera.value)
    }

    @Test
    fun `observacao obrigatoria e agendar valem na tela na hora e sobem no pedido`() = runBlocking {
        val aterramento = ItemChecklistDto(
            "i3", 3, "Aterramento", obrigatorio = true, tipoResposta = "escolha",
            opcoes = listOf("Existe e está bom", "Não existe"), fotosMinimas = 1, exigeObservacao = "sempre",
        )
        val sombra = ItemChecklistDto(
            "i4", 4, "Sombra sobre o telhado", obrigatorio = true, tipoResposta = "escolha",
            opcoes = listOf("Sem sombra", "Muita sombra"), fotosMinimas = 1, exigeObservacao = "sem_foto", permiteAgendar = true,
        )
        copia.gravarTodas(listOf(dto(itens = listOf(aterramento, sombra))))
        // A foto do aterramento já está no celular.
        banco.ordens().salvarAnexos(
            listOf(AnexoEntidade("a1", "os1", "i3", "foto", Datas.agoraMesmo().toString(), pendente = true, enviadoPorId = "u1")),
        )
        suspend fun item(id: String) = ordem().checklist.first { it.id == id }

        // Com a foto, mas sem a observação que o item sempre pede: não está cumprido.
        fila.enfileirar(resposta("i3", Resposta.Texto("Não existe")))
        assertFalse(item("i3").concluido)
        // A observação chega junto: cumprido, e o pedido leva a observação.
        fila.enfileirar(resposta("i3", Resposta.Texto("Não existe"), observacao = "Sem haste no poste."))
        assertTrue(item("i3").concluido)
        assertEquals("Sem haste no poste.", item("i3").observacao)

        // Sem foto, a explicação vale no lugar dela; "agendar" também deixa o item cumprido.
        fila.enfileirar(resposta("i4", null, agendar = true))
        assertTrue(item("i4").concluido)
        assertTrue(item("i4").agendar)

        // Responder o item de verdade tira ele da visita de volta, e sem foto nem explicação não cumpre.
        fila.enfileirar(resposta("i4", Resposta.Texto("Muita sombra"), agendar = false))
        assertFalse(item("i4").agendar)
        assertFalse(item("i4").concluido)

        // O que sobe para o servidor leva o estado inteiro.
        val enviados = mutableMapOf<String, RespostaPedido>()
        api.aoResponder = { itemId, pedido ->
            enviados[itemId] = pedido
            RespostaItemResposta(dto(itens = listOf(aterramento, sombra), versao = "2026-09-25T12:09:00.000Z"))
        }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals("Sem haste no poste.", enviados.getValue("i3").observacao)
        assertEquals(false, enviados.getValue("i4").agendar)
    }

    @Test
    fun `app desatualizado nao recusa nem apaga nada e a fila espera a atualizacao`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoResponder = { _, _ -> throw recusa(426, "app_desatualizado", "Atualize o app.") }

        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
        assertEquals(EsperaEnvio(MotivoEspera.APP_DESATUALIZADO, 426), fila.espera.value)
        val pendente = banco.pendentes().todos().single()
        assertNull("426 não vira recusa: o trabalho de campo continua guardado", pendente.erro)

        // Depois de atualizar, o mesmo envio sobe.
        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:09:00.000Z", parede = JsonPrimitive(true))) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().isEmpty())
    }

    @Test
    fun `sessao vencida para a fila sem perder nada`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoResponder = { _, _ -> throw recusa(401, "sessao_invalida", "Entre de novo.") }
        assertEquals(ResultadoEnvio.SEM_SESSAO, fila.enviar("u1"))
        assertEquals(1, banco.pendentes().todos().size)
        assertNull(banco.pendentes().todos().single().erro)
    }

    @Test
    fun `foto aceita ganha o nome do id do servidor e continua aparecendo`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val p = foto("i1")
        fila.enfileirar(p)
        api.aoAnexar = { _, _ ->
            AnexoResposta(
                AnexoCriadoDto("srv-1"),
                dto(versao = "2026-09-25T12:03:00.000Z", anexos = listOf(AnexoDto("srv-1", "i1", "foto", "2026-09-25T12:03:00.000Z", "u1"))),
            )
        }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))

        val anexo = ordem().anexos.single()
        assertEquals("srv-1", anexo.id)
        assertFalse(anexo.pendente)
        assertNotNull("a miniatura continua vindo do arquivo local", anexo.arquivoLocal)
        assertTrue(File(anexo.arquivoLocal!!).exists())
        assertFalse(File(p.arquivo!!).exists())
        assertEquals("idCliente vai no formulário", p.idCliente, api.ultimoIdClienteDeFoto)
    }

    @Test
    fun `outra pessoa entra neste celular - a fila da anterior e descartada`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i1", Resposta.Numero(40.0), usuario = "u1"))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true), usuario = "u2"))
        fila.descartarDeOutros("u2")
        assertEquals(listOf("u2"), banco.pendentes().todos().map { it.usuarioId })
    }

    @Test
    fun `a fila de uma pessoa nao sobe em nome de outra`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true), usuario = "u1"))
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u2"))
        assertTrue(api.chamadas.isEmpty())
    }

    // --- estoque (21/12/2026) -----------------------------------------------------

    private fun material(acao: String, itemId: String = "e1", quantidade: Double = 2.0, materialId: String? = null) = PendenteEntidade(
        idCliente = UUID.randomUUID().toString(),
        ordemId = "os1",
        usuarioId = "u1",
        tipo = TipoPendente.MATERIAL,
        corpoJson = json.encodeToString(
            MaterialNaFila.serializer(),
            MaterialNaFila(acao, itemId, "Microinversor", "un", quantidade, materialId = materialId),
        ),
        criadoEm = relogio++,
    )

    @Test
    fun `material sem sinal vale na hora, sobrevive a sincronizacao e sobe com o idCliente`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val m = material("registrar")
        fila.enfileirar(m)
        val local = ordem().materiais.single()
        assertEquals(2.0, local.quantidade, 0.0)
        assertTrue("registrado aqui fica marcado como esperando sinal", local.pendente)

        copia.gravarTodas(listOf(dto()))
        assertEquals("a lista que chega não apaga o material que não subiu", 1, ordem().materiais.size)

        api.aoRegistrarMaterial = { _, pedido ->
            br.com.selebi.app.nucleo.rede.MaterialResposta(
                dto(versao = "2026-09-25T13:00:00.000Z").copy(
                    materiais = listOf(br.com.selebi.app.nucleo.rede.MaterialDto("srv1", pedido.itemId, "Microinversor", "un", pedido.quantidade)),
                ),
            )
        }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals(m.idCliente, api.materiaisRecebidos.single().idCliente)
        val final = ordem().materiais.single()
        assertEquals("srv1", final.id)
        assertFalse(final.pendente)
    }

    @Test
    fun `corrigir e remover mexem no material do servidor na copia local`() = runBlocking {
        copia.gravarTodas(
            listOf(dto().copy(materiais = listOf(br.com.selebi.app.nucleo.rede.MaterialDto("srv1", "e1", "Microinversor", "un", 2.0)))),
        )
        fila.enfileirar(material("corrigir", quantidade = 3.0, materialId = "srv1"))
        assertEquals(3.0, ordem().materiais.single().quantidade, 0.0)
        fila.enfileirar(material("remover", materialId = "srv1"))
        assertTrue(ordem().materiais.isEmpty())
    }

    @Test
    fun `descartar o material que nao subiu tira da copia local`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val m = material("registrar")
        fila.enfileirar(m)
        fila.descartar(m.idCliente)
        assertTrue(ordem().materiais.isEmpty())
        assertTrue(banco.pendentes().todos().isEmpty())
    }

    // --- o que não pode se perder (23/12/2026) --------------------------------------

    @Test
    fun `senha provisoria por trocar segura a fila sem recusar nada`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(acao("pausar"))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoAgir = { _, _ -> throw recusa(403, "trocar_senha", "Troque a senha provisória para continuar.") }

        assertEquals(ResultadoEnvio.SEM_SESSAO, fila.enviar("u1"))
        assertEquals("para no primeiro: tudo daria o mesmo erro", 1, api.chamadas.size)
        assertTrue(banco.pendentes().todos().all { it.erro == null })
        assertEquals(2, banco.pendentes().todos().size)

        // Trocada a senha, sobe tudo, na ordem.
        api.aoAgir = { _, _ -> AcaoResposta(dto(versao = "2026-09-25T12:01:00.000Z", status = "aguardando_peca")) }
        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:02:00.000Z", parede = JsonPrimitive(true))) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().isEmpty())
    }

    @Test
    fun `resposta que o app nao entende espera, por mais que se repita`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoResponder = { _, _ -> error("corpo que não é o nosso") }
        repeat(8) { assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1")) }
        val p = banco.pendentes().todos().single()
        assertNull("antes, na quinta vez virava recusa", p.erro)
        assertEquals(8, p.tentativas)
        assertTrue(ordem().checklist.first { it.id == "i2" }.concluido)
    }

    @Test
    fun `so e recusa o que o BB-Selebi respondeu`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        for (status in listOf(302, 403, 404)) {
            api.aoResponder = { _, _ -> throw ErroHttp(status, "<html>quem respondeu foi outro</html>") }
            assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
            assertNull("HTTP $status sem o nosso código não é recusa", banco.pendentes().todos().single().erro)
        }
        api.aoBuscar = { OrdemResposta(dto(versao = "2026-09-25T12:02:00.000Z")) }
        api.aoResponder = { _, _ -> throw ErroHttp(413, "<html>413</html>") }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().single().erro!!.contains("grande demais"))
    }

    @Test
    fun `item que insiste em falhar segura so a OS dele`() = runBlocking {
        copia.gravarTodas(listOf(dto(), dto(id = "os2", itens = listOf(ItemChecklistDto("j1", 1, "Quadro", tipoResposta = "sim_nao")))))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        fila.enfileirar(resposta("i1", Resposta.Numero(40.0)))
        fila.enfileirar(resposta("j1", Resposta.Marcado(true), os = "os2"))
        api.aoResponder = { item, _ ->
            if (item == "j1") RespostaItemResposta(dto(id = "os2", versao = "2026-09-25T12:01:00.000Z")) else throw recusa(500, "interno", "Erro interno.")
        }

        repeat(2) { assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1")) }
        assertEquals("nas primeiras vezes pode ser o servidor inteiro fora: para ali", listOf("resposta:i2", "resposta:i2"), api.chamadas)

        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
        assertEquals("a outra OS sobe", "resposta:j1", api.chamadas.last())
        assertFalse("o resto da OS presa espera: a ordem dela importa", api.chamadas.contains("resposta:i1"))
        assertEquals(listOf("os1", "os1"), banco.pendentes().todos().map { it.ordemId })
        assertEquals("a tela continua dizendo por que falta subir", EsperaEnvio(MotivoEspera.SERVIDOR, 500), fila.espera.value)
    }

    @Test
    fun `a OS que ja insistiu em falhar vai por ultimo na rodada seguinte`() = runBlocking {
        copia.gravarTodas(listOf(dto(), dto(id = "os2", itens = listOf(ItemChecklistDto("j1", 1, "Quadro", tipoResposta = "sim_nao")))))
        // O vídeo cortado aos 10 minutos: saiu três vezes e não teve resposta nenhuma.
        banco.pendentes().inserir(resposta("i2", Resposta.Marcado(true)).copy(tentativas = FilaEnvio.INSISTENCIA))
        fila.enfileirar(resposta("i1", Resposta.Numero(40.0)))
        fila.enfileirar(resposta("j1", Resposta.Marcado(true), os = "os2"))
        api.aoResponder = { item, _ ->
            RespostaItemResposta(dto(id = if (item == "j1") "os2" else "os1", versao = "2026-09-25T12:01:00.000Z"))
        }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals("a outra OS primeiro, e a presa na ordem dela", listOf("resposta:j1", "resposta:i2", "resposta:i1"), api.chamadas)
    }

    @Test
    fun `pedido ilegivel vira recusa em vez de travar a fila`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        banco.pendentes().inserir(resposta("i1", Resposta.Numero(40.0)).copy(corpoJson = "{quebrado"))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoBuscar = { OrdemResposta(dto()) }
        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:01:00.000Z", parede = JsonPrimitive(true))) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().single().erro!!.contains("ilegível"))
    }

    // --- tentar de novo ---------------------------------------------------------------

    @Test
    fun `o recusado tentado de novo volta a valer na tela e sobe`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(resposta("i2", Resposta.Marcado(true)))
        api.aoBuscar = { OrdemResposta(dto(versao = "2026-09-25T12:02:00.000Z")) }
        api.aoResponder = { _, _ -> throw recusa(409, "validacao", "Ainda não.") }
        fila.enviar("u1")
        val recusado = banco.pendentes().todos().single()
        assertNotNull(recusado.erro)
        assertNull(ordem().checklist.first { it.id == "i2" }.valor)

        val antes = agendamentos
        fila.tentarDeNovo(listOf(recusado.idCliente))
        assertEquals("a fila anda na hora", antes + 1, agendamentos)
        assertEquals(Resposta.Marcado(true), ordem().checklist.first { it.id == "i2" }.valor)

        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:03:00.000Z", parede = JsonPrimitive(true))) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().isEmpty())
    }

    @Test
    fun `a conclusao tentada de novo vai depois da foto que faltava`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        fila.enfileirar(acao("concluir"))
        api.aoBuscar = { OrdemResposta(dto(versao = "2026-09-25T12:02:00.000Z")) }
        api.aoAgir = { _, _ -> throw recusa(409, "falta_foto", "Falta a foto do disjuntor.") }
        fila.enviar("u1")
        val conclusao = banco.pendentes().todos().single()

        fila.enfileirar(foto("i1"))
        fila.tentarDeNovo(listOf(conclusao.idCliente))
        assertEquals(listOf(TipoPendente.ANEXO, TipoPendente.ACAO), banco.pendentes().todos().map { it.tipo })
        assertEquals(StatusOs.CONCLUIDA, ordem().status)

        // As outras voltam ao lugar de origem: o "iniciar" precisa ir antes das fotos.
        val iniciar = acao("iniciar").copy(criadoEm = 1, erro = "Recusado antes.")
        banco.pendentes().inserir(iniciar)
        fila.tentarDeNovo(listOf(iniciar.idCliente))
        assertEquals(iniciar.idCliente, banco.pendentes().todos().first().idCliente)
    }

    @Test
    fun `fazer de novo tira da fila a recusa antiga`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        banco.pendentes().inserir(acao("concluir").copy(erro = "Falta a foto."))
        banco.pendentes().inserir(acao("pausar").copy(erro = "Outra coisa."))
        banco.pendentes().inserir(resposta("i1", Resposta.Numero(40.0)).copy(erro = "Não serviu."))

        fila.enfileirar(resposta("i1", Resposta.Numero(50.0)))
        fila.enfileirar(acao("concluir"))
        val restou = banco.pendentes().todos()
        assertEquals("só a pausa, que ninguém refez, continua recusada", 1, restou.count { it.erro != null })
        assertEquals(3, restou.size)
    }

    // --- a foto e o endereço dela -------------------------------------------------------

    private val enderecoAntigo = "/var/mobile/Containers/Data/Application/ANTIGO/Library/Application Support/selebi/os/os1/"

    private fun aceitarFotos() {
        api.aoAnexar = { _, _ ->
            AnexoResposta(
                AnexoCriadoDto("srv-1"),
                dto(versao = "2026-09-25T12:03:00.000Z", anexos = listOf(AnexoDto("srv-1", "i1", "foto", "2026-09-25T12:03:00.000Z", "u1"))),
            )
        }
    }

    @Test
    fun `iPhone atualizou o app - a foto sobe mesmo com a pasta em outro endereco`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val p = foto("i1")
        val nome = File(p.arquivo!!).name
        fila.enfileirar(p.copy(arquivo = enderecoAntigo + nome))
        assertTrue("a miniatura acha a foto", File(ordem().fotosDo("i1").single().arquivoLocal!!).exists())

        // A faxina compara pelo nome: a foto que espera sinal não é apagada.
        arquivos.faxina(ordensVivas = emptySet(), emUso = setOf(enderecoAntigo + nome))
        assertTrue(File(p.arquivo!!).exists())

        aceitarFotos()
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().isEmpty())
        assertTrue(File(ordem().anexos.single().arquivoLocal!!).exists())
    }

    @Test
    fun `foto dada por sumida volta a subir sozinha quando e achada`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val achada = foto("i1")
        banco.pendentes().inserir(achada.copy(arquivo = enderecoAntigo + File(achada.arquivo!!).name, erro = FilaEnvio.FOTO_SUMIU))
        val sumida = foto("i1").also { File(it.arquivo!!).delete() }
        banco.pendentes().inserir(sumida.copy(erro = FilaEnvio.FOTO_SUMIU))

        aceitarFotos()
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals(1, api.chamadas.count { it == "anexo" })
        assertEquals("a que não existe mesmo continua avisando", sumida.idCliente, banco.pendentes().todos().single().idCliente)
    }

    @Test
    fun `o que a versao antiga recusou por causa da senha provisoria volta a subir`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        banco.pendentes().inserir(resposta("i2", Resposta.Marcado(true)).copy(erro = FilaEnvio.SENHA_PROVISORIA, tentativas = 1))
        api.aoResponder = { _, _ -> throw recusa(403, "trocar_senha", FilaEnvio.SENHA_PROVISORIA) }
        assertEquals("ainda não trocou: espera, sem virar recusa de novo", ResultadoEnvio.SEM_SESSAO, fila.enviar("u1"))
        assertNull(banco.pendentes().todos().single().erro)

        api.aoResponder = { _, _ -> RespostaItemResposta(dto(versao = "2026-09-25T12:03:00.000Z", parede = JsonPrimitive(true))) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertTrue(banco.pendentes().todos().isEmpty())
    }

    // --- o material que já saiu -----------------------------------------------------------

    private fun comMateriais(vararg m: br.com.selebi.app.nucleo.rede.MaterialDto, versao: String = "2026-09-25T13:00:00.000Z") =
        dto(versao = versao).copy(materiais = m.toList())

    private fun doServidor(id: String, quantidade: Double) = br.com.selebi.app.nucleo.rede.MaterialDto(id, "e1", "Microinversor", "un", quantidade)

    @Test
    fun `corrigir material que nunca saiu muda o proprio registro`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val m = material("registrar")
        fila.enfileirar(m)
        assertTrue(fila.corrigirSeNaoSaiu(m.idCliente, 5.0))
        assertEquals(5.0, ordem().materiais.single().quantidade, 0.0)
        api.aoRegistrarMaterial = { _, p -> br.com.selebi.app.nucleo.rede.MaterialResposta(comMateriais(doServidor("srv1", p.quantidade)), "srv1") }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals("um registro só, já com a quantidade certa", listOf(5.0), api.materiaisRecebidos.map { it.quantidade })
    }

    @Test
    fun `material que pode ter chegado recebe a correcao pelo mesmo id, e nao um registro novo`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val m = material("registrar")
        fila.enfileirar(m)
        api.aoRegistrarMaterial = { _, _ -> throw IOException("o servidor gravou, a resposta se perdeu") }
        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))

        assertFalse(fila.corrigirSeNaoSaiu(m.idCliente, 5.0))
        fila.enfileirar(material("corrigir", quantidade = 5.0, materialId = m.idCliente))
        assertEquals(5.0, ordem().materiais.single().quantidade, 0.0)

        // O registro sobe com o mesmo id (o servidor reconhece), e a correção vai pelo id que ele devolveu.
        api.aoRegistrarMaterial = { _, p -> br.com.selebi.app.nucleo.rede.MaterialResposta(comMateriais(doServidor("srv1", p.quantidade)), "srv1", repetida = true) }
        api.aoCorrigirMaterial = { _, _ -> throw IOException("sem sinal de novo") }
        assertEquals(ResultadoEnvio.TENTAR_DE_NOVO, fila.enviar("u1"))
        assertEquals("a tela não volta para a quantidade velha", 5.0, ordem().materiais.single().quantidade, 0.0)

        api.aoCorrigirMaterial = { _, p -> OrdemTalvezResposta(comMateriais(doServidor("srv1", p.quantidade), versao = "2026-09-25T13:05:00.000Z")) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals("corrigir:srv1:5.0", api.chamadas.last())
        assertEquals(setOf(m.idCliente), api.materiaisRecebidos.map { it.idCliente }.toSet())
        assertEquals(1, ordem().materiais.size)
    }

    @Test
    fun `corrigir duas vezes sem sinal o que ja esta no servidor nao cria outro material`() = runBlocking {
        copia.gravarTodas(listOf(comMateriais(doServidor("srv1", 2.0))))
        for (q in listOf(3.0, 4.0)) {
            assertFalse(fila.corrigirSeNaoSaiu("srv1", q))
            fila.enfileirar(material("corrigir", quantidade = q, materialId = "srv1"))
        }
        assertEquals(1, ordem().materiais.size)
        assertEquals(4.0, ordem().materiais.single().quantidade, 0.0)
        assertEquals("só a última correção sobe", 1, banco.pendentes().todos().size)

        assertFalse("está no servidor: precisa da retirada", fila.descartarSeNaoSaiu("srv1"))
        fila.enfileirar(material("remover", materialId = "srv1"))
        assertTrue(ordem().materiais.isEmpty())
        api.aoRemoverMaterial = { OrdemTalvezResposta(comMateriais(versao = "2026-09-25T13:05:00.000Z")) }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals(listOf("remover:srv1"), api.chamadas)
    }

    @Test
    fun `registro recusado leva junto a correcao e a retirada que vinham atras`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        api.aoBuscar = { OrdemResposta(dto(versao = "2026-09-25T12:02:00.000Z")) }
        api.aoRegistrarMaterial = { _, _ -> throw IOException("sem sinal") }
        val corrigido = material("registrar")
        fila.enfileirar(corrigido)
        fila.enviar("u1")
        fila.enfileirar(material("corrigir", quantidade = 7.0, materialId = corrigido.idCliente))
        val removido = material("registrar", itemId = "e2")
        fila.enfileirar(removido)
        fila.enfileirar(material("remover", itemId = "e2", materialId = removido.idCliente))

        api.aoRegistrarMaterial = { _, _ -> throw recusa(400, "validacao", "Esse item não está no estoque.") }
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        val restou = banco.pendentes().todos().single()
        assertEquals("o que foi tirado depois não vira recusa na tela", corrigido.idCliente, restou.idCliente)
        assertEquals(7.0, json.decodeFromString(MaterialNaFila.serializer(), restou.corpoJson).quantidade, 0.0)
        assertTrue(ordem().materiais.isEmpty())
    }

    @Test
    fun `contagem sobe sem ser de OS e vira aviso`() = runBlocking {
        copia.gravarTodas(listOf(dto()))
        val id = UUID.randomUUID().toString()
        fila.enfileirar(
            PendenteEntidade(
                idCliente = id,
                ordemId = "",
                usuarioId = "u1",
                tipo = TipoPendente.CONTAGEM,
                corpoJson = json.encodeToString(
                    br.com.selebi.app.nucleo.rede.ContagemPedido.serializer(),
                    br.com.selebi.app.nucleo.rede.ContagemPedido(id, listOf(br.com.selebi.app.nucleo.rede.LinhaContagemDto("e1", 5.0))),
                ),
                criadoEm = relogio++,
            ),
        )
        assertEquals(ResultadoEnvio.TUDO_ENVIADO, fila.enviar("u1"))
        assertEquals(id, api.contagensRecebidas.single().idCliente)
        assertNotNull("vai o relógio deste celular, para o servidor acertar a hora da contagem", api.contagensRecebidas.single().enviadoEm)
        assertNotNull("a OS não é tocada pela contagem", banco.ordens().buscar("os1"))
        assertTrue(banco.pendentes().todos().isEmpty())
    }
}
