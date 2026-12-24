package br.com.selebi.app.nucleo

import androidx.compose.ui.graphics.ImageBitmap
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.room.Room
import br.com.selebi.app.nucleo.arquivos.ArquivosOs
import br.com.selebi.app.nucleo.arquivos.DadosFoto
import br.com.selebi.app.nucleo.arquivos.PastasApp
import br.com.selebi.app.nucleo.arquivos.ProcessadorFotos
import br.com.selebi.app.nucleo.banco.SelebiBanco
import br.com.selebi.app.nucleo.dados.AgendadorEnvio
import br.com.selebi.app.nucleo.dados.ApiFalsa
import br.com.selebi.app.nucleo.dados.CofreSessao
import br.com.selebi.app.nucleo.dados.Conectividade
import br.com.selebi.app.nucleo.dados.Localizacao
import br.com.selebi.app.nucleo.dados.Ponto
import br.com.selebi.app.nucleo.dados.PreferenciasApp
import br.com.selebi.app.nucleo.dados.SessaoSalva
import br.com.selebi.app.nucleo.plataforma.OrigemFoto
import br.com.selebi.app.nucleo.rastreio.EstadoRastreio
import br.com.selebi.app.nucleo.rastreio.MemoriaRastreio
import br.com.selebi.app.nucleo.rastreio.MotorRastreio
import br.com.selebi.app.nucleo.rede.ClienteDto
import br.com.selebi.app.nucleo.rede.LugarDaVisitaDto
import br.com.selebi.app.nucleo.rede.EmpresaDto
import br.com.selebi.app.nucleo.rede.ItemChecklistDto
import br.com.selebi.app.nucleo.rede.OrdemDto
import br.com.selebi.app.nucleo.rede.PessoaDto
import br.com.selebi.app.nucleo.rede.UsinaDto
import br.com.selebi.app.nucleo.rede.UsuarioDto
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.runBlocking
import org.robolectric.RuntimeEnvironment
import java.io.File

/**
 * O app montado como de verdade, com um técnico já logado; de mentira é só o
 * mundo de fora: o banco fica na memória, e servidor, GPS e redutor de fotos
 * fazem o que o teste mandar. Precisa do Robolectric.
 */
internal class NucleoDeTeste {
    val gps = GpsFalso()
    val fotos = FotosFalsas()
    val banco: SelebiBanco =
        Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), SelebiBanco::class.java).allowMainThreadQueries().build()

    val nucleo = RuntimeEnvironment.getApplication().let { contexto ->
        Nucleo(
            banco = banco,
            cofre = Cofre(SessaoSalva("token", UsuarioDto("u1", "Pessoa de Teste", "52998224725", papel = "tecnico", empresa = EmpresaDto("emp", "BB Soluções")))),
            preferencias = PreferenciasApp(NaMemoria()),
            conectividade = object : Conectividade {
                override val online: Flow<Boolean> = flowOf(true)
            },
            localizacao = gps,
            arquivos = ArquivosOs(PastasApp(contexto.filesDir.path, contexto.cacheDir.path), fotos),
            memoriaRastreio = Memoria(),
            motorRastreio = object : MotorRastreio {
                override fun ligar(estado: EstadoRastreio, primeiro: Ponto?) = Unit
                override fun desligar() = Unit
            },
            agendador = { AgendadorEnvio { } },
            api = ApiFalsa(),
        )
    }

    /** Uma vistoria "os1" do técnico, com estes itens. */
    fun gravar(
        vararg itens: ItemChecklistDto,
        status: String = "em_andamento",
        usina: UsinaDto? = null,
        visitaAnterior: LugarDaVisitaDto? = null,
    ) = runBlocking {
        nucleo.copia.gravarTodas(
            listOf(
                OrdemDto(
                    id = "os1", numero = 1, tipo = "vistoria", status = status, descricao = "Vistoria de teste",
                    criadoEm = "2026-09-20T10:00:00.000Z", cliente = ClienteDto("c1", "Cliente Teste"), usina = usina,
                    responsavel = PessoaDto("u1", "Pessoa de Teste"),
                    checklist = itens.toList(), atualizadoEm = "2026-09-25T12:00:00.000Z", visitaAnterior = visitaAnterior,
                ),
            ),
        )
    }

    fun fechar() {
        nucleo.escopo.cancel()
        banco.close()
    }

    private class NaMemoria : DataStore<Preferences> {
        private val estado = MutableStateFlow(emptyPreferences())
        override val data: Flow<Preferences> = estado
        override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
            transform(estado.value).also { estado.value = it }
    }

    private class Cofre(private val salva: SessaoSalva) : CofreSessao {
        override suspend fun ler() = salva
        override suspend fun salvar(sessao: SessaoSalva) = Unit
        override suspend fun apagar() = Unit
    }

    private class Memoria : MemoriaRastreio {
        private var estado: EstadoRastreio? = null
        override fun ler() = estado
        override fun salvar(estado: EstadoRastreio) {
            this.estado = estado
        }
        override fun apagar() {
            estado = null
        }
    }
}

/** Um item obrigatório do checklist, "Item a". */
internal fun itemDeTeste(id: String, tipo: String = "sim_nao", fotos: Int = 0, feito: Boolean = false) =
    ItemChecklistDto(id, 0, "Item $id", obrigatorio = true, concluido = feito, tipoResposta = tipo, fotosMinimas = fotos)

/** Anota quanto tempo cada leitura teve, e responde quando o teste mandar. */
internal class GpsFalso : Localizacao {
    val limites = mutableListOf<Long>()
    val chamado = CompletableDeferred<Unit>()
    var demora: Long = 0
    var recente = true
    override fun temPermissao() = true
    override suspend fun atual(limiteMs: Long): Ponto {
        limites += limiteMs
        chamado.complete(Unit)
        delay(demora)
        return Ponto(-10.9, -37.05, 8.0, recente)
    }
}

/** Em vez de reduzir uma foto de verdade, grava três bytes. */
internal class FotosFalsas : ProcessadorFotos {
    var antes: suspend () -> Unit = {}
    var abre = true
    override suspend fun preparar(origem: OrigemFoto, destino: String, lado: Int, qualidade: Int): DadosFoto? {
        antes()
        if (!abre) return null
        File(destino).writeBytes(byteArrayOf(1, 2, 3))
        return DadosFoto(null, null, null)
    }
    override suspend fun miniatura(caminho: String, lado: Int): ImageBitmap? = null
    override fun limparCapturasAntigas() = Unit
}
