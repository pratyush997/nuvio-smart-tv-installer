// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.concurrent.thread
import kotlin.test.Test
import kotlin.test.assertEquals

/** Reads an app list from a TV that pauses in the middle of printing it. */
class AppListTest {
    private val separator = "-".repeat(93)

    private fun packet(command: String, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val id = ByteBuffer.wrap(command.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int
        return ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(id).putInt(arg0).putInt(arg1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(id.inv())
            .put(data).array()
    }

    /** Runs [read] against a TV that prints one app, waits [pauseMs], prints another and never closes the command. */
    private fun withSlowTv(pauseMs: Long, read: (SdbClient) -> String): String =
        ServerSocket(0, 1, InetAddress.getLoopbackAddress()).use { server ->
            thread(isDaemon = true) {
                runCatching {
                    server.accept().use { socket ->
                        val input = DataInputStream(socket.getInputStream())
                        val out = socket.getOutputStream()
                        while (true) {
                            val header = ByteArray(24).also(input::readFully)
                            val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
                            val command = String(header, 0, 4)
                            val client = fields.getInt(4)
                            input.readFully(ByteArray(fields.getInt(12)))
                            if (command == "CNXN") out.write(packet("CNXN", 0x01000000, 4096, "device::".toByteArray()))
                            if (command == "OPEN") {
                                out.write(packet("OKAY", 7, client))
                                out.write(packet("WRTE", 7, client, "$separator\napp_id = first.app\n$separator\n".toByteArray()))
                                Thread.sleep(pauseMs)
                                out.write(packet("WRTE", 7, client, "app_id = NuvioTV001.NuvioTV\n$separator\n".toByteArray()))
                            }
                        }
                    }
                }
            }
            SdbClient.connect("127.0.0.1", server.localPort).use(read)
        }

    @Test
    fun aPauseInTheListDoesNotCutItOff() {
        val usual = withSlowTv(1_000) { it.shell("0 vd_applist") }
        assertEquals(listOf("first.app"), TizenInstaller.parseAppList(usual).map { it["app_id"] })

        val patient = withSlowTv(1_000) { it.shell("0 vd_applist", TizenInstaller.APP_LIST_OPTIONS) }
        assertEquals(listOf("first.app", "NuvioTV001.NuvioTV"), TizenInstaller.parseAppList(patient).map { it["app_id"] })
    }
}
