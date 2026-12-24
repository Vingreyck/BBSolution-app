package br.com.selebi.app.nucleo.rede

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.InputStream
import java.net.InetAddress
import java.net.ServerSocket
import kotlin.concurrent.thread

/**
 * O envio da foto, conferido do jeito que importa: manda pelo `SelebiApiKtor`
 * para um servidor local e guarda o que chegou em `build/captura-anexo/`. Daí o
 * leitor de formulário do servidor (`req.formData()` do Node, que é quem recusava
 * a foto com "esperava um formulário multipart") lê o mesmo arquivo — ver
 * `conferir-anexo.mjs`.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnexoMultipartTest {

    private fun linha(entrada: InputStream): String? {
        val b = ByteArrayOutputStream()
        while (true) {
            val c = entrada.read()
            if (c < 0) return if (b.size() == 0) null else b.toString(Charsets.ISO_8859_1)
            if (c == '\n'.code) return b.toString(Charsets.ISO_8859_1).trimEnd('\r')
            b.write(c)
        }
    }

    private class Recebido(val cabecalhos: String, val corpo: ByteArray, val picotado: Boolean, val tamanhoAnunciado: Int)

    /** Um servidor de um pedido só: guarda o que chegou, byte a byte, e recusa. */
    private fun receber(
        portador: PortadorToken = PortadorToken().apply { token = "token-de-teste" },
        eventos: EventosSessao = EventosSessao(),
        status: String = "400 Bad Request",
        antesDeResponder: () -> Unit = {},
        enviar: suspend (SelebiApiKtor) -> Unit,
    ): Recebido {
        val corpo = ByteArrayOutputStream()
        val cabecalhos = StringBuilder()
        var tamanho = -1
        var picotado = false

        val servidor = ServerSocket(0, 1, InetAddress.getByName("127.0.0.1"))
        val ouvindo = thread {
            servidor.accept().use { s ->
                val entrada = s.getInputStream().buffered()
                cabecalhos.appendLine(linha(entrada))
                while (true) {
                    val l = linha(entrada) ?: break
                    if (l.isEmpty()) break
                    cabecalhos.appendLine(l)
                    if (l.startsWith("Content-Length:", ignoreCase = true)) tamanho = l.substringAfter(':').trim().toInt()
                    if (l.startsWith("Transfer-Encoding:", ignoreCase = true) && l.contains("chunked", true)) picotado = true
                }
                if (picotado) {
                    while (true) {
                        val n = (linha(entrada) ?: break).trim().toInt(16)
                        if (n == 0) break
                        corpo.write(entrada.readNBytes(n))
                        linha(entrada)
                    }
                } else if (tamanho >= 0) {
                    corpo.write(entrada.readNBytes(tamanho))
                }
                antesDeResponder()
                val resposta = """{"erro":"x","mensagem":"capturado"}""".toByteArray()
                s.getOutputStream().apply {
                    write("HTTP/1.1 $status\r\nContent-Type: application/json\r\nContent-Length: ${resposta.size}\r\nConnection: close\r\n\r\n".toByteArray())
                    write(resposta)
                    flush()
                }
            }
        }
        try {
            val api = SelebiApiKtor(
                base = "http://127.0.0.1:${servidor.localPort}/",
                portador = portador,
                eventos = eventos,
                json = ModuloRede.json(),
            )
            runBlocking { runCatching { enviar(api) } }
            ouvindo.join(10_000)
        } finally {
            servidor.close()
        }
        return Recebido(cabecalhos.toString(), corpo.toByteArray(), picotado, tamanho)
    }

    private suspend fun SelebiApiKtor.mandar(arquivo: ArquivoEnvio, categoria: String) = anexar(
        id = "11111111-1111-4111-8111-111111111111",
        arquivo = arquivo,
        idCliente = "22222222-2222-4222-8222-222222222222",
        categoria = categoria,
        itemId = "33333333-3333-4333-8333-333333333333",
        capturadoEm = "2026-10-16T12:00:00Z",
        latitude = "-10.68",
        longitude = "-37.42",
    )

    @Test
    fun `o envio da foto chega como multipart que o servidor sabe ler`() {
        val pasta = File("build/captura-anexo").apply { mkdirs() }
        val foto = File(pasta, "foto.jpg").apply {
            writeBytes(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte()) + ByteArray(2000) { (it % 251).toByte() })
        }
        val r = receber { it.mandar(ArquivoEnvio(foto.path, "foto.jpg", "image/jpeg"), "foto") }

        File(pasta, "cabecalhos.txt").writeText(r.cabecalhos)
        File(pasta, "corpo.bin").writeBytes(r.corpo)
        assertTrue("O servidor de teste não recebeu nada.", r.corpo.isNotEmpty())

        val texto = r.corpo.toString(Charsets.ISO_8859_1)
        assertTrue(texto.contains("name=\"arquivo\"; filename=\"foto.jpg\""))
        assertTrue(texto.contains("name=\"idCliente\""))
        assertFalse("Sem Content-Length dentro das partes.", texto.contains("Content-Length:"))
    }

    /**
     * Sessão vencida derruba para o login. Mas o vídeo que começou a subir com a sessão
     * antiga recebe o "não" dele depois, e não pode derrubar quem já entrou de novo.
     */
    @Test
    fun `so o nao para a sessao de agora derruba para o login`() {
        val foto = File("build/captura-anexo").apply { mkdirs() }.resolve("pequena.jpg").apply { writeBytes(ByteArray(300)) }
        fun avisosCom(aoResponder: (PortadorToken) -> Unit): Int = runBlocking {
            val eventos = EventosSessao()
            val portador = PortadorToken().apply { token = "token-antigo" }
            var avisos = 0
            val ouvinte = launch(Dispatchers.Unconfined) { eventos.expirou.collect { avisos++ } }
            withContext(Dispatchers.IO) {
                receber(portador, eventos, "401 Unauthorized", { aoResponder(portador) }) {
                    it.mandar(ArquivoEnvio(foto.path, "pequena.jpg", "image/jpeg"), "foto")
                }
            }
            ouvinte.cancel()
            avisos
        }
        assertEquals(1, avisosCom { })
        assertEquals("entrou de novo enquanto subia", 0, avisosCom { it.token = "token-novo" })
        assertEquals("já estava fora", 0, avisosCom { it.token = null })
    }

    /** O vídeo vai do disco, em pedaços: chega igual, byte a byte, e com o tamanho dito antes. */
    @Test
    fun `o video grande sobe em pedacos e chega inteiro`() {
        val pasta = File("build/captura-anexo").apply { mkdirs() }
        val bytes = ByteArray(7 * 1024 * 1024 + 13).also { java.util.Random(7).nextBytes(it) }
        val video = File(pasta, "video.mp4").apply { writeBytes(bytes) }
        val r = receber { it.mandar(ArquivoEnvio(video.path, "video.mp4", "video/mp4"), "video") }
        File(pasta, "cabecalhos-video.txt").writeText(r.cabecalhos)
        File(pasta, "corpo-video.bin").writeBytes(r.corpo)
        video.delete()

        assertFalse("O tamanho vai no cabeçalho, sem picotar.", r.picotado)
        assertEquals(r.tamanhoAnunciado, r.corpo.size)
        val limite = r.cabecalhos.substringAfter("boundary=").lineSequence().first().trim()
        val fecho = "\r\n--$limite--\r\n".toByteArray()
        val comeco = r.corpo.size - fecho.size - bytes.size
        assertTrue(comeco > 0)
        assertTrue("O arquivo chega igual.", bytes.contentEquals(r.corpo.copyOfRange(comeco, comeco + bytes.size)))
        assertTrue(fecho.contentEquals(r.corpo.copyOfRange(r.corpo.size - fecho.size, r.corpo.size)))
        val antes = r.corpo.copyOfRange(0, comeco).toString(Charsets.ISO_8859_1)
        assertTrue(antes.endsWith("name=\"arquivo\"; filename=\"video.mp4\"\r\nContent-Type: video/mp4\r\n\r\n"))
        assertTrue(antes.contains("name=\"categoria\"\r\n\r\nvideo\r\n"))
        assertFalse(antes.contains("Content-Length:"))
    }

    @Test
    fun `o corpo escrito a mao tem os campos certos`() {
        val c = montarMultipart(
            campos = listOf("idCliente" to "abc", "categoria" to "foto"),
            nomeCampoArquivo = "arquivo",
            nomeArquivo = "a\"b.jpg",
            tipoArquivo = "image/jpeg",
            conteudo = byteArrayOf(1, 2, 3),
            limite = "L",
        )
        val t = c.bytes.toString(Charsets.ISO_8859_1)
        assertTrue(t.startsWith("--L\r\nContent-Disposition: form-data; name=\"idCliente\"\r\n\r\nabc\r\n"))
        assertTrue(t.contains("filename=\"a%22b.jpg\""))
        assertTrue(t.endsWith("\r\n--L--\r\n"))
        assertEquals("multipart/form-data; boundary=L", c.tipo)
    }
}
