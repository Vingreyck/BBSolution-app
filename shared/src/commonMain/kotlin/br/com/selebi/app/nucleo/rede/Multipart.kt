package br.com.selebi.app.nucleo.rede

import io.ktor.http.ContentType
import io.ktor.http.content.OutgoingContent
import io.ktor.utils.io.ByteWriteChannel
import io.ktor.utils.io.writeFully
import kotlinx.io.buffered
import kotlinx.io.files.Path
import kotlinx.io.files.SystemFileSystem
import kotlin.random.Random

/**
 * O corpo de um formulário `multipart/form-data`, escrito à mão.
 *
 * Feito aqui, e não pelo montador do Ktor, porque o leitor de formulário do
 * servidor (`req.formData()` do Node) só aceita o nome do campo **entre aspas**
 * (`name="arquivo"`). O Ktor escreve `name=arquivo`, sem aspas, e põe um
 * `Content-Length` dentro de cada parte: o servidor responde "esperava um
 * formulário multipart" e nenhuma foto sobe. O `AnexoMultipartTest` confere o
 * que sai daqui com o mesmo leitor.
 */
class CorpoMultipart(val limite: String, val bytes: ByteArray) {
    val tipo: String get() = tipoMultipart(limite)
}

/** O que vai em volta do arquivo no formulário: os campos antes dele e o fecho depois. */
class MolduraMultipart(val limite: String, val antes: ByteArray, val depois: ByteArray) {
    val tipo: String get() = tipoMultipart(limite)
}

private const val FIM_DE_LINHA = "\r\n"

private fun tipoMultipart(limite: String) = "multipart/form-data; boundary=$limite"

private fun novoLimite(): String = "selebi" + Random.nextLong().toULong().toString(16) + Random.nextLong().toULong().toString(16)

fun molduraMultipart(
    campos: List<Pair<String, String>>,
    nomeCampoArquivo: String,
    nomeArquivo: String,
    tipoArquivo: String,
    limite: String = novoLimite(),
): MolduraMultipart {
    val antes = buildString {
        for ((nome, valor) in campos) {
            append("--$limite$FIM_DE_LINHA")
            append("Content-Disposition: form-data; name=\"${escapar(nome)}\"$FIM_DE_LINHA$FIM_DE_LINHA")
            append(valor)
            append(FIM_DE_LINHA)
        }
        append("--$limite$FIM_DE_LINHA")
        append("Content-Disposition: form-data; name=\"${escapar(nomeCampoArquivo)}\"; filename=\"${escapar(nomeArquivo)}\"$FIM_DE_LINHA")
        append("Content-Type: $tipoArquivo$FIM_DE_LINHA$FIM_DE_LINHA")
    }
    return MolduraMultipart(limite, antes.encodeToByteArray(), "$FIM_DE_LINHA--$limite--$FIM_DE_LINHA".encodeToByteArray())
}

/** O formulário inteiro na memória: serve para foto, que já vem reduzida. */
fun montarMultipart(
    campos: List<Pair<String, String>>,
    nomeCampoArquivo: String,
    nomeArquivo: String,
    tipoArquivo: String,
    conteudo: ByteArray,
    limite: String = novoLimite(),
): CorpoMultipart {
    val m = molduraMultipart(campos, nomeCampoArquivo, nomeArquivo, tipoArquivo, limite)
    val bytes = ByteArray(m.antes.size + conteudo.size + m.depois.size)
    m.antes.copyInto(bytes)
    conteudo.copyInto(bytes, m.antes.size)
    m.depois.copyInto(bytes, m.antes.size + conteudo.size)
    return CorpoMultipart(limite, bytes)
}

/**
 * O mesmo formulário com o arquivo lido do disco aos poucos, na hora de mandar.
 * É como o vídeo sobe: inteiro na memória, 50 MB (e mais 50 da cópia) fechavam o
 * app num celular simples, e a fila parava nele para sempre.
 */
class FormularioEmPedacos(private val moldura: MolduraMultipart, private val arquivo: Path, tamanho: Long) :
    OutgoingContent.WriteChannelContent() {
    override val contentType: ContentType = ContentType.parse(moldura.tipo)
    override val contentLength: Long = moldura.antes.size + tamanho + moldura.depois.size

    override suspend fun writeTo(channel: ByteWriteChannel) {
        channel.writeFully(moldura.antes)
        SystemFileSystem.source(arquivo).buffered().use { entrada ->
            val pedaco = ByteArray(64 * 1024)
            while (true) {
                val lidos = entrada.readAtMostTo(pedaco)
                if (lidos < 0) break
                channel.writeFully(pedaco, 0, lidos)
            }
        }
        channel.writeFully(moldura.depois)
    }
}

/** Aspas e quebra de linha dentro do nome quebrariam o cabeçalho. */
private fun escapar(texto: String): String =
    texto.replace("\\", "\\\\").replace("\"", "%22").replace("\r", "%0D").replace("\n", "%0A")
