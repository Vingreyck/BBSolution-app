package br.com.selebi.app.nucleo.banco

import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import kotlinx.coroutines.runBlocking
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.io.File

/**
 * A atualização do app não pode apagar o que o técnico fez sem sinal: a fila de
 * envio (`pendente`) guarda foto, resposta e conclusão que não existem em outro
 * lugar. Cada teste cria o banco **como uma versão antiga do app o deixou** — a
 * partir do esquema exportado em `shared/schemas/…/N.json` —, abre com o app de
 * hoje e confere que a fila continua, com as colunas novas nos valores de antes.
 *
 * O próprio Room confere, ao abrir, que o banco migrado bate com as entidades;
 * se uma migração esquecesse uma coluna, abrir já falharia aqui.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class MigracaoBancoTest {

    private val contexto = RuntimeEnvironment.getApplication()
    private val esquemas = "../shared/schemas/br.com.selebi.app.nucleo.banco.SelebiBanco"

    /** O banco de antes, do jeito que o Room daquela versão o criou. */
    private fun criarNaVersao(versao: Int, encher: (SQLiteDatabase) -> Unit) {
        val arquivo = contexto.getDatabasePath(ARQUIVO).apply { parentFile?.mkdirs(); delete() }
        val esquema = JSONObject(File("$esquemas/$versao.json").readText()).getJSONObject("database")
        SQLiteDatabase.openOrCreateDatabase(arquivo, null).use { db ->
            val entidades = esquema.getJSONArray("entities")
            for (i in 0 until entidades.length()) {
                val e = entidades.getJSONObject(i)
                val tabela = e.getString("tableName")
                db.execSQL(e.getString("createSql").replace("${'$'}{TABLE_NAME}", tabela))
                val indices = e.optJSONArray("indices")
                for (j in 0 until (indices?.length() ?: 0)) {
                    db.execSQL(indices!!.getJSONObject(j).getString("createSql").replace("${'$'}{TABLE_NAME}", tabela))
                }
            }
            val preparo = esquema.getJSONArray("setupQueries")
            for (i in 0 until preparo.length()) db.execSQL(preparo.getString(i))
            db.execSQL(
                "INSERT INTO pendente (idCliente, ordemId, usuarioId, tipo, corpoJson, criadoEm, tentativas) " +
                    "VALUES ('p1', 'os1', 'u1', 'resposta', '{}', 1000, 0)",
            )
            encher(db)
            db.version = versao
        }
    }

    /** Abre com o app de hoje, com a mesma lista de migrações que vai no Android e no iPhone. */
    private fun conferirNoAppDeHoje(conferir: suspend (SelebiBanco) -> Unit) {
        val banco = Room.databaseBuilder(contexto, SelebiBanco::class.java, ARQUIVO)
            .addMigrations(*MIGRACOES)
            .allowMainThreadQueries()
            .build()
        try {
            runBlocking {
                assertEquals("a fila de envio não pode perder nada", listOf("p1"), banco.pendentes().todos().map { it.idCliente })
                conferir(banco)
            }
        } finally {
            banco.close()
        }
    }

    @Test
    fun `da versao 2, a fila e os itens ficam, com as colunas novas nos valores de antes`() {
        criarNaVersao(2) { db ->
            db.execSQL(
                "INSERT INTO checklist_item (id, ordemId, ordem, descricao, obrigatorio, concluido, tipoResposta, " +
                    "opcoesJson, fotosMinimas, apenasCamera) VALUES ('i1', 'os1', 1, 'Aterramento', 1, 0, 'escolha', '[]', 1, 1)",
            )
        }
        conferirNoAppDeHoje { banco ->
            val item = banco.ordens().buscarItem("i1")!!
            assertEquals("Aterramento", item.descricao)
            assertEquals("nao", item.exigeObservacao)
            assertFalse(item.permiteAgendar)
            assertFalse(item.aceitaVideo)
            assertFalse(item.agendar)
        }
    }

    @Test
    fun `da versao 3, a OS ganha o material vazio e a fila fica`() {
        criarNaVersao(3) { db ->
            db.execSQL(
                "INSERT INTO ordem (id, numero, tipo, status, prioridade, descricao, criadoEm, exigeAssinatura, historicoJson, " +
                    "cliente_id, cliente_nome) VALUES ('os1', 47, 'instalacao', 'em_andamento', 'normal', 'Instalar', " +
                    "'2026-12-01T10:00:00Z', 0, '[]', 'c1', 'Cliente')",
            )
        }
        conferirNoAppDeHoje { banco ->
            val os = banco.ordens().buscar("os1")!!
            assertEquals(47, os.ordem.numero)
            assertEquals("[]", os.ordem.materiaisJson)
            assertEquals("[]", os.ordem.previstosJson)
        }
    }

    @Test
    fun `da versao 4, a OS fica como estava, ainda sem o lugar da visita anterior`() {
        val cabo = """[{"id":"m1","itemId":"e1","nome":"Cabo 6 mm²","unidade":"m","quantidade":12.0,"pendente":true}]"""
        criarNaVersao(4) { db ->
            db.execSQL(
                "INSERT INTO ordem (id, numero, tipo, status, prioridade, descricao, criadoEm, exigeAssinatura, historicoJson, " +
                    "materiaisJson, previstosJson, cliente_id, cliente_nome, usina_id, usina_nome, usina_latitude, usina_longitude) " +
                    "VALUES ('os1', 48, 'corretiva', 'agendada', 'normal', 'Sem geração', '2026-12-20T10:00:00Z', 0, '[]', " +
                    "'$cabo', '[]', 'c1', 'Cliente', 'us1', 'Usina', -10.9115, -37.0514)",
            )
        }
        conferirNoAppDeHoje { banco ->
            val os = banco.ordens().buscar("os1")!!.paraModelo()
            assertEquals(48, os.numero)
            assertEquals("o material registrado sem sinal continua lá", listOf("Cabo 6 mm²"), os.materiais.map { it.nome })
            assertEquals(-10.9115, os.usina?.latitude!!, 0.0)
            assertNull(os.visitaAnterior)
        }
    }

    private companion object {
        const val ARQUIVO = "migracao.db"
    }
}
