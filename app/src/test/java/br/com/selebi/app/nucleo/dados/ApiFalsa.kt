package br.com.selebi.app.nucleo.dados

import br.com.selebi.app.nucleo.rede.AcaoPedido
import br.com.selebi.app.nucleo.rede.AcaoResposta
import br.com.selebi.app.nucleo.rede.AcompanhamentoResposta
import br.com.selebi.app.nucleo.rede.AlterarMembroPedido
import br.com.selebi.app.nucleo.rede.AnexoResposta
import br.com.selebi.app.nucleo.rede.AparelhoPedido
import br.com.selebi.app.nucleo.rede.AprovarPedido
import br.com.selebi.app.nucleo.rede.CadastroPedido
import br.com.selebi.app.nucleo.rede.CadastroResposta
import br.com.selebi.app.nucleo.rede.CodigoEmpresaPedido
import br.com.selebi.app.nucleo.rede.EmpresaDto
import br.com.selebi.app.nucleo.rede.EquipeResposta
import br.com.selebi.app.nucleo.rede.FalhaPedido
import br.com.selebi.app.nucleo.rede.FalhaResposta
import br.com.selebi.app.nucleo.rede.EuResposta
import br.com.selebi.app.nucleo.rede.LoginPedido
import br.com.selebi.app.nucleo.rede.LoginResposta
import br.com.selebi.app.nucleo.rede.NotaPedido
import br.com.selebi.app.nucleo.rede.NotaResposta
import br.com.selebi.app.nucleo.rede.OrdemResposta
import br.com.selebi.app.nucleo.rede.OrdemTalvezResposta
import br.com.selebi.app.nucleo.rede.OrdensResposta
import br.com.selebi.app.nucleo.rede.PosicoesPedido
import br.com.selebi.app.nucleo.rede.PosicoesResposta
import br.com.selebi.app.nucleo.rede.RespostaItemResposta
import br.com.selebi.app.nucleo.rede.RespostaPedido
import br.com.selebi.app.nucleo.rede.SelebiApi
import br.com.selebi.app.nucleo.rede.SenhaProvisoriaResposta
import br.com.selebi.app.nucleo.rede.TecnicosResposta
import br.com.selebi.app.nucleo.rede.TrilhaDto
import br.com.selebi.app.nucleo.rede.ExcluirContaPedido
import br.com.selebi.app.nucleo.rede.ExclusaoResposta
import br.com.selebi.app.nucleo.rede.TrocarSenhaPedido
import br.com.selebi.app.nucleo.rede.ArquivoEnvio
import br.com.selebi.app.nucleo.rede.EventoSse
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.emptyFlow

/** O servidor de mentira: cada teste diz como ele responde. */
internal class ApiFalsa : SelebiApi {
    val chamadas = mutableListOf<String>()
    var ultimoIdClienteDeFoto: String? = null
    var aoAgir: (String, AcaoPedido) -> AcaoResposta = { _, _ -> error("ação não esperada") }
    var aoResponder: (String, RespostaPedido) -> RespostaItemResposta = { _, _ -> error("resposta não esperada") }
    var aoAnexar: (String, String) -> AnexoResposta = { _, _ -> error("foto não esperada") }
    var aoBuscar: (String) -> OrdemResposta = { error("busca não esperada") }

    override suspend fun acao(id: String, pedido: AcaoPedido): AcaoResposta {
        chamadas += "acao:${pedido.acao}"
        return aoAgir(id, pedido)
    }

    override suspend fun responder(id: String, itemId: String, pedido: RespostaPedido): RespostaItemResposta {
        chamadas += "resposta:$itemId"
        return aoResponder(itemId, pedido)
    }

    override suspend fun anexar(
        id: String,
        arquivo: ArquivoEnvio,
        idCliente: String,
        categoria: String,
        itemId: String?,
        capturadoEm: String?,
        latitude: String?,
        longitude: String?,
    ): AnexoResposta {
        chamadas += "anexo"
        ultimoIdClienteDeFoto = idCliente
        return aoAnexar(id, idCliente)
    }

    override suspend fun ordem(id: String): OrdemResposta = aoBuscar(id)

    var aoEnviarPosicoes: (PosicoesPedido) -> PosicoesResposta = { error("posições não esperadas") }
    val lotesDePosicoes = mutableListOf<PosicoesPedido>()

    override suspend fun enviarPosicoes(pedido: PosicoesPedido): PosicoesResposta {
        chamadas += "posicoes:${pedido.pontos.size}"
        lotesDePosicoes += pedido
        return aoEnviarPosicoes(pedido)
    }

    override suspend fun acompanhamento(): AcompanhamentoResposta = error("")
    override fun acompanhamentoAoVivo(): Flow<EventoSse> = emptyFlow()
    override suspend fun trilha(id: String): TrilhaDto = error("")

    override suspend fun anotar(id: String, pedido: NotaPedido): NotaResposta = error("nota não esperada")
    override suspend fun resolverEmpresa(pedido: CodigoEmpresaPedido): EmpresaDto = error("")
    override suspend fun cadastrar(pedido: CadastroPedido): CadastroResposta = error("")
    var aoEntrar: (LoginPedido) -> LoginResposta = { error("login não esperado") }
    override suspend fun entrar(pedido: LoginPedido): LoginResposta = aoEntrar(pedido)
    override suspend fun sair(): Unit = error("")
    override suspend fun eu(): EuResposta = error("")
    var aoTrocarSenha: (TrocarSenhaPedido) -> EuResposta = { error("troca de senha não esperada") }
    override suspend fun trocarSenha(pedido: TrocarSenhaPedido): EuResposta = aoTrocarSenha(pedido)
    override suspend fun excluirConta(pedido: ExcluirContaPedido): ExclusaoResposta = error("")
    override suspend fun ordens(): OrdensResposta = error("")
    override suspend fun removerAnexo(id: String, anexoId: String): OrdemTalvezResposta = error("")
    override suspend fun baixarAnexo(id: String, anexoId: String): ByteArray = error("")
    val aparelhosRegistrados = mutableListOf<AparelhoPedido>()
    override suspend fun registrarAparelho(pedido: AparelhoPedido) { aparelhosRegistrados += pedido }
    override suspend fun tecnicos(): TecnicosResposta = TecnicosResposta()
    val falhasEnviadas = mutableListOf<FalhaPedido>()
    override suspend fun enviarFalha(pedido: FalhaPedido): FalhaResposta = FalhaResposta().also { falhasEnviadas += pedido }
    override suspend fun equipe(): EquipeResposta = error("")
    override suspend fun aprovar(id: String, pedido: AprovarPedido): Unit = error("")
    override suspend fun recusar(id: String): Unit = error("")
    override suspend fun alterarMembro(id: String, pedido: AlterarMembroPedido): Unit = error("")
    override suspend fun redefinirSenha(id: String): SenhaProvisoriaResposta = error("")

    // Estoque
    var aoRegistrarMaterial: (String, br.com.selebi.app.nucleo.rede.MaterialPedido) -> br.com.selebi.app.nucleo.rede.MaterialResposta =
        { _, _ -> error("material não esperado") }
    val materiaisRecebidos = mutableListOf<br.com.selebi.app.nucleo.rede.MaterialPedido>()
    override suspend fun registrarMaterial(id: String, pedido: br.com.selebi.app.nucleo.rede.MaterialPedido): br.com.selebi.app.nucleo.rede.MaterialResposta {
        chamadas += "material:${pedido.itemId}"
        materiaisRecebidos += pedido
        return aoRegistrarMaterial(id, pedido)
    }
    var aoCorrigirMaterial: (String, br.com.selebi.app.nucleo.rede.MaterialCorrecaoPedido) -> OrdemTalvezResposta = { _, _ -> error("correção não esperada") }
    override suspend fun corrigirMaterial(id: String, materialId: String, pedido: br.com.selebi.app.nucleo.rede.MaterialCorrecaoPedido): OrdemTalvezResposta {
        chamadas += "corrigir:$materialId:${pedido.quantidade}"
        return aoCorrigirMaterial(materialId, pedido)
    }
    var aoRemoverMaterial: (String) -> OrdemTalvezResposta = { error("retirada não esperada") }
    override suspend fun removerMaterial(id: String, materialId: String): OrdemTalvezResposta {
        chamadas += "remover:$materialId"
        return aoRemoverMaterial(materialId)
    }
    val contagensRecebidas = mutableListOf<br.com.selebi.app.nucleo.rede.ContagemPedido>()
    override suspend fun contagem(pedido: br.com.selebi.app.nucleo.rede.ContagemPedido): br.com.selebi.app.nucleo.rede.ContagemResposta {
        chamadas += "contagem"
        contagensRecebidas += pedido
        return br.com.selebi.app.nucleo.rede.ContagemResposta("ct1", pedido.linhas.size, 1)
    }
}
