/*
 * MIT License
 * Copyright (c) 2026 DuoShell Contributors
 */
package dev.duoshell.app.ssh

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.PipedInputStream
import java.io.PipedOutputStream
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.put
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class HerdrConnectReaderClientTest {

    private val testJson = Json { ignoreUnknownKeys = true }

    @Test
    fun `wire frame codec round trips data credit and close frames and rejects truncated or oversized frames`() {
        val dataPayload = "hello-ansi-\u001b[1mbold\u001b[0m".toByteArray(Charsets.UTF_8)
        val encodedData = encodeHerdrWireFrame(channel = 7, kind = HERDR_WIRE_KIND_DATA, payload = dataPayload)
        val encodedCredit = encodeHerdrCreditFrame(channel = 7, creditBytes = 1024)
        val encodedClose = encodeHerdrCloseFrame(channel = 7)

        val stream = ByteArrayInputStream(encodedData + encodedCredit + encodedClose)
        val frame1 = readHerdrWireFrame(stream)!!
        assertEquals(7, frame1.channel)
        assertEquals(HERDR_WIRE_KIND_DATA, frame1.kind)
        assertArrayEquals(dataPayload, frame1.payload)

        val frame2 = readHerdrWireFrame(stream)!!
        assertEquals(7, frame2.channel)
        assertEquals(HERDR_WIRE_KIND_CREDIT, frame2.kind)
        assertArrayEquals(byteArrayOf(0x00, 0x04, 0x00, 0x00), frame2.payload)

        val frame3 = readHerdrWireFrame(stream)!!
        assertEquals(7, frame3.channel)
        assertEquals(HERDR_WIRE_KIND_CLOSE, frame3.kind)
        assertEquals(0, frame3.payload.size)

        assertNull(readHerdrWireFrame(stream))

        val truncatedHeader = ByteArrayInputStream(byteArrayOf(1, 2, 3))
        assertThrows(IOException::class.java) {
            readHerdrWireFrame(truncatedHeader)
        }

        val oversizedHeader = encodeHerdrWireFrame(channel = 0, kind = 0, payload = ByteArray(16))
        assertThrows(IOException::class.java) {
            readHerdrWireFrame(ByteArrayInputStream(oversizedHeader), maxPayloadBytes = 8)
        }
    }

    @Test
    fun `readHerdrJsonLine stops cleanly at newline without consuming subsequent binary frames`() {
        val jsonLine = """{"jsonrpc":"2.0","id":1,"result":{"version":"1.0"}}""" + "\r\n"
        val frameBytes = encodeHerdrWireFrame(channel = 3, kind = HERDR_WIRE_KIND_DATA, payload = "abc".toByteArray())
        val combined = ByteArrayInputStream(jsonLine.toByteArray(Charsets.UTF_8) + frameBytes)

        val parsedLine = readHerdrJsonLine(combined)
        assertEquals("""{"jsonrpc":"2.0","id":1,"result":{"version":"1.0"}}""", parsedLine)

        val nextFrame = readHerdrWireFrame(combined)!!
        assertEquals(3, nextFrame.channel)
        assertEquals("abc", nextFrame.payload.toString(Charsets.UTF_8))
    }

    @Test
    fun `buildHerdrConnectCommand validates session and builds fish-safe command`() {
        val plain = buildHerdrConnectCommand(null)
        assertTrue(plain.startsWith("/bin/sh -c '"))
        assertTrue(plain.endsWith("'"))
        assertTrue(plain.contains("exec hc connect"))
        assertFalse(plain.contains("HC_SESSION"))

        val withSession = buildHerdrConnectCommand("work_1")
        assertTrue(withSession.contains("HC_SESSION=\"work_1\"; export HC_SESSION;"))

        assertThrows(IllegalArgumentException::class.java) {
            buildHerdrConnectCommand("bad; rm -rf /")
        }
    }

    @Test
    fun `fetchHerdrStyledHistory completes hello attach credit flow control and close frame`() = runBlocking {
        val clientToServerIn = PipedInputStream(64 * 1024)
        val clientOut = PipedOutputStream(clientToServerIn)
        val serverToClientIn = PipedInputStream(64 * 1024)
        val serverOut = PipedOutputStream(serverToClientIn)
        val capturedCreditTotal = ByteArrayOutputStream()

        val serverJob = launch(Dispatchers.IO) {
            val helloLine = readHerdrJsonLine(clientToServerIn)!!
            val helloObj = testJson.parseToJsonElement(helloLine).jsonObject
            assertEquals("hello", (helloObj["method"] as JsonPrimitive).content)
            assertEquals(
                true,
                helloObj["params"]?.jsonObject?.get("framed")?.let { (it as JsonPrimitive).booleanOrNull }
            )
            serverOut.write(("""{"jsonrpc":"2.0","id":1,"result":{"ok":true}}""" + "\n").toByteArray(Charsets.UTF_8))
            serverOut.flush()

            val attachFrame = readHerdrWireFrame(clientToServerIn)!!
            assertEquals(0, attachFrame.channel)
            val attachObj = testJson.parseToJsonElement(attachFrame.payload.toString(Charsets.UTF_8)).jsonObject
            assertEquals("terminal.attach", (attachObj["method"] as JsonPrimitive).content)
            val params = attachObj["params"]!!.jsonObject
            assertEquals("t7h", (params["terminal"] as JsonPrimitive).content)
            assertEquals(true, (params["observe"] as JsonPrimitive).booleanOrNull)
            assertEquals(300, (params["history"] as JsonPrimitive).intOrNull)

            val attachResp = buildJsonObject {
                put("jsonrpc", "2.0")
                put("id", 2)
                put(
                    "result",
                    buildJsonObject {
                        put("channel", 5)
                        put(
                            "terminal",
                            buildJsonObject {
                                put("address", "t7h")
                                put("name", "agy-main")
                                put("cols", 126)
                                put("rows", 28)
                                put("reported", true)
                            }
                        )
                    }
                )
            }.toString().toByteArray(Charsets.UTF_8)
            serverOut.write(encodeHerdrWireFrame(channel = 0, kind = HERDR_WIRE_KIND_DATA, payload = attachResp))
            val chunk1 = "\u001b[1m> Prompt\u001b[0m\r\n".toByteArray(Charsets.UTF_8)
            val chunk2 = "  Body \u001b[38;5;12mcode\u001b[0m\r\n".toByteArray(Charsets.UTF_8)
            serverOut.write(encodeHerdrWireFrame(channel = 5, kind = HERDR_WIRE_KIND_DATA, payload = chunk1))
            serverOut.write(encodeHerdrWireFrame(channel = 5, kind = HERDR_WIRE_KIND_DATA, payload = chunk2))
            serverOut.write(encodeHerdrCloseFrame(channel = 5))
            serverOut.flush()

            val creditFrame1 = readHerdrWireFrame(clientToServerIn)!!
            val creditFrame2 = readHerdrWireFrame(clientToServerIn)!!
            assertEquals(HERDR_WIRE_KIND_CREDIT, creditFrame1.kind)
            assertEquals(HERDR_WIRE_KIND_CREDIT, creditFrame2.kind)
            capturedCreditTotal.write(creditFrame1.payload)
            capturedCreditTotal.write(creditFrame2.payload)
        }

        val result = fetchHerdrStyledHistory(
            target = "t7h",
            session = "dev",
            options = HerdrStyledFetchOptions(lines = 300, timeoutMs = 4_000L)
        ) { command, _, block ->
            assertTrue(command.contains("exec hc connect"))
            block(
                BidirectionalExecChannel(
                    stdout = serverToClientIn,
                    stdin = clientOut,
                    close = {
                        runCatching { serverOut.close() }
                        runCatching { clientOut.close() }
                    }
                )
            )
        }
        serverJob.join()

        assertTrue("Expected success but got ${result.exceptionOrNull()}", result.isSuccess)
        val payload = result.getOrThrow()
        assertEquals(126, payload.cols)
        assertEquals(28, payload.rows)
        assertEquals("agy-main", payload.title)
        assertEquals(true, payload.isAgent)
        assertEquals(
            "\u001b[1m> Prompt\u001b[0m\r\n  Body \u001b[38;5;12mcode\u001b[0m\r\n",
            payload.ansiBytes.toString(Charsets.UTF_8)
        )
        assertEquals(8, capturedCreditTotal.size())
    }

    @Test
    fun `fetchHerdrStyledHistory settles on idle timeout and returns failure on attach error`() = runBlocking {
        val clientToServerIn = PipedInputStream(64 * 1024)
        val clientOut = PipedOutputStream(clientToServerIn)
        val serverToClientIn = PipedInputStream(64 * 1024)
        val serverOut = PipedOutputStream(serverToClientIn)
        var closeFrameSeen = false

        val serverJob = launch(Dispatchers.IO) {
            readHerdrJsonLine(clientToServerIn)
            serverOut.write(("""{"jsonrpc":"2.0","id":1,"result":{"ok":true}}""" + "\n").toByteArray(Charsets.UTF_8))
            serverOut.flush()
            readHerdrWireFrame(clientToServerIn)
            val attachResp = """{"jsonrpc":"2.0","id":2,"result":{"channel":2,"terminal":{"address":"t8","cols":100,"rows":30,"foreground":{"name":"claude"}}}}"""
            serverOut.write(encodeHerdrWireFrame(0, HERDR_WIRE_KIND_DATA, attachResp.toByteArray(Charsets.UTF_8)))
            serverOut.write(
                encodeHerdrWireFrame(2, HERDR_WIRE_KIND_DATA, "Idle history\r\n".toByteArray(Charsets.UTF_8))
            )
            serverOut.flush()
            while (true) {
                val frame = runCatching { readHerdrWireFrame(clientToServerIn) }.getOrNull() ?: break
                if (frame.kind == HERDR_WIRE_KIND_CLOSE && frame.channel == 2) {
                    closeFrameSeen = true
                    break
                }
            }
        }

        val idleRes = fetchHerdrStyledHistory(
            target = "t8",
            options = HerdrStyledFetchOptions(lines = 200, timeoutMs = 4_000L, idleCompleteMs = 60L, emptyIdleMs = 200L)
        ) { _, _, block ->
            block(
                BidirectionalExecChannel(
                    stdout = serverToClientIn,
                    stdin = clientOut,
                    close = {
                        runCatching { serverOut.close() }
                        runCatching { clientOut.close() }
                    }
                )
            )
        }
        serverJob.join()
        assertTrue(idleRes.isSuccess)
        assertTrue(closeFrameSeen)
        assertEquals("Idle history\r\n", idleRes.getOrThrow().ansiBytes.toString(Charsets.UTF_8))

        val errServerIn = PipedInputStream(64 * 1024)
        val errClientOut = PipedOutputStream(errServerIn)
        val errClientIn = PipedInputStream(64 * 1024)
        val errServerOut = PipedOutputStream(errClientIn)
        val errJob = launch(Dispatchers.IO) {
            readHerdrJsonLine(errServerIn)
            errServerOut.write(("""{"jsonrpc":"2.0","id":1,"result":{"ok":true}}""" + "\n").toByteArray(Charsets.UTF_8))
            errServerOut.flush()
            readHerdrWireFrame(errServerIn)
            errServerOut.write(
                encodeHerdrWireFrame(
                    0,
                    HERDR_WIRE_KIND_DATA,
                    """{"jsonrpc":"2.0","id":2,"error":{"code":-32000,"message":"finished"}}"""
                        .toByteArray(Charsets.UTF_8)
                )
            )
            errServerOut.flush()
        }
        val errRes = fetchHerdrStyledHistory(target = "t8") { _, _, block ->
            block(
                BidirectionalExecChannel(
                    stdout = errClientIn,
                    stdin = errClientOut,
                    close = {
                        runCatching { errServerOut.close() }
                        runCatching { errClientOut.close() }
                    }
                )
            )
        }
        errJob.join()
        assertTrue(errRes.isFailure)
        val errMsg = errRes.exceptionOrNull()?.message.orEmpty()
        assertTrue(errMsg.contains("finished"))
    }
}
