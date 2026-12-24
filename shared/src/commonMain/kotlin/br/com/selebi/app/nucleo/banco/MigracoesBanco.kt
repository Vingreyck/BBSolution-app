package br.com.selebi.app.nucleo.banco

import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Da versão 3 para a 4: a OS ganha o material usado e o previsto (estoque,
 * 21/12/2026), guardados em JSON na própria linha da OS. As OS que já estão no
 * celular ficam com as listas vazias até a próxima sincronização. A fila de
 * envio não é tocada.
 */
val MIGRACAO_3_4: Migration = object : Migration(3, 4) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `ordem` ADD COLUMN `materiaisJson` TEXT NOT NULL DEFAULT '[]'")
        connection.execSQL("ALTER TABLE `ordem` ADD COLUMN `previstosJson` TEXT NOT NULL DEFAULT '[]'")
    }
}

/**
 * Da versão 2 para a 3: o item do checklist ganha quatro colunas.
 *
 * `exigeObservacao` (`nao`, `sem_foto` ou `sempre`), `permiteAgendar`,
 * `aceitaVideo` e `agendar`. As linhas que já estão no celular ficam com os
 * valores de antes (observação opcional, sem vídeo, sem agendar) — a próxima
 * sincronização traz as regras novas do servidor. A fila de envio não é tocada.
 */
val MIGRACAO_2_3: Migration = object : Migration(2, 3) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `checklist_item` ADD COLUMN `exigeObservacao` TEXT NOT NULL DEFAULT 'nao'")
        connection.execSQL("ALTER TABLE `checklist_item` ADD COLUMN `permiteAgendar` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `checklist_item` ADD COLUMN `aceitaVideo` INTEGER NOT NULL DEFAULT 0")
        connection.execSQL("ALTER TABLE `checklist_item` ADD COLUMN `agendar` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Da versão 4 para a 5: a OS ganha o lugar do cliente pela visita anterior, e se
 * ele vale para a Rota. Fica vazio até a próxima sincronização. A fila de envio
 * não é tocada.
 */
val MIGRACAO_4_5: Migration = object : Migration(4, 5) {
    override fun migrate(connection: SQLiteConnection) {
        connection.execSQL("ALTER TABLE `ordem` ADD COLUMN `visitaLatitude` REAL")
        connection.execSQL("ALTER TABLE `ordem` ADD COLUMN `visitaLongitude` REAL")
        connection.execSQL("ALTER TABLE `ordem` ADD COLUMN `visitaValeParaRota` INTEGER NOT NULL DEFAULT 0")
    }
}

/**
 * Todas. O Android, o iPhone e os testes usam esta mesma lista: uma migração
 * esquecida em um deles só apareceria no celular do técnico, na atualização.
 */
val MIGRACOES: Array<Migration> = arrayOf(MIGRACAO_2_3, MIGRACAO_3_4, MIGRACAO_4_5)
