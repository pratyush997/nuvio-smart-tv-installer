// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertTrue

/** The Nuvio TV package checks, for the old service layout (1.6.1 and earlier) and the loader layout (1.6.2 on). */
class WgtPackageTest {
    private val lines = ArrayList<String>()
    private val events = object : InstallerEvents {
        override fun log(level: LogLevel, text: String) { lines += text }
    }

    private val config = """<?xml version="1.0" encoding="UTF-8"?>
        <widget xmlns="http://www.w3.org/ns/widgets" xmlns:tizen="http://tizen.org/ns/widgets" id="http://x" version="1.6.5">
          <tizen:application id="NuvioTV001.NuvioTV" package="NuvioTV001" required_version="4.0"/>
          <feature name="http://tizen.org/feature/web.service"/>
          <tizen:privilege name="http://tizen.org/privilege/application.launch"/>
          <tizen:service id="NuvioTV001.EngineFsService" type="ui">
            <tizen:content src="services/tizen/enginefs-service.js"/>
          </tizen:service>
          <tizen:service id="NuvioTV001.PluginService" type="ui">
            <tizen:content src="services/tizen/plugin-service.js"/>
          </tizen:service>
        </widget>"""

    private val engineCode = "process.env.PORT = process.env.PORT || \"2710\";\nmodule.exports = {};"
    private val pluginCode = "var DEFAULT_PORT = 2711;\nvar pluginHttp = require(\"../plugin-http.cjs\");"

    private fun common() = mapOf(
        "config.xml" to config,
        "main.js" to "window.__NUVIO_TIZEN_PLUGIN_SERVICE_ENABLED__ = true; var id = \"NuvioTV001.PluginService\";",
        "index.html" to "<script type=\"module\">import * as service from \"wrt:service\";</script>",
        "services/plugin-http.cjs" to "module.exports = {};",
        "services/tizen/runtime/media-http.cjs" to "",
        "services/tizen/runtime/tx3g-subtitle-parser.cjs" to "",
        "services/tizen/runtime/tx3g-subtitle-service.cjs" to "",
        "services/tizen/runtime/embedded-text-subtitle-parser.cjs" to "",
    )

    /** Up to 1.6.1: each service's code sits in its .js entry point. */
    private fun oldLayout() = common() + mapOf(
        "services/tizen/enginefs-service.js" to engineCode,
        "services/tizen/plugin-service.js" to pluginCode,
    )

    /** From 1.6.2: the .js entry points are stubs that run the .cjs bundles through loader.cjs. */
    private fun loaderLayout() = common() + mapOf(
        "services/tizen/enginefs-service.js" to "process.env.PORT = process.env.PORT || \"2710\";\nmodule.exports = require(\"./loader.cjs\")(\"enginefs\", \"1.6.5\");",
        "services/tizen/enginefs-service.cjs" to engineCode,
        "services/tizen/plugin-service.js" to "module.exports = require(\"./loader.cjs\")(\"plugin\", \"1.6.5\");",
        "services/tizen/plugin-service.cjs" to pluginCode,
        "services/tizen/loader.cjs" to "module.exports = function loadService(name, version) {};",
    )

    private fun wgt(entries: Map<String, String>): File {
        val file = File.createTempFile("nuvio", ".wgt").apply { deleteOnExit() }
        ZipOutputStream(file.outputStream()).use { out ->
            entries.forEach { (name, text) -> out.putNextEntry(ZipEntry(name)); out.write(text.toByteArray()); out.closeEntry() }
        }
        return file
    }

    private fun refusal(entries: Map<String, String>) =
        assertFailsWith<InstallerException> { WgtPackage.validate(wgt(entries), events) }.message.orEmpty()

    @Test
    fun acceptsTheOldLayout() {
        val metadata = WgtPackage.validate(wgt(oldLayout()), events)
        assertEquals("NuvioTV001", metadata.packageId)
        assertTrue("Package includes the local Tizen Plugin Web Service." in lines)
    }

    @Test
    fun acceptsTheLoaderLayout() {
        val metadata = WgtPackage.validate(wgt(loaderLayout()), events)
        assertEquals("1.6.5", metadata.version)
        assertTrue("Package includes the local Tizen P2P Web Service." in lines)
        assertTrue("Package includes the local Tizen Plugin Web Service." in lines)
    }

    @Test
    fun checksTheBundleNotTheStub() {
        val wrongPort = loaderLayout() + ("services/tizen/plugin-service.cjs" to pluginCode.replace("2711", "2712"))
        assertTrue("PluginService fixed port 2711" in refusal(wrongPort))

        val fallback = loaderLayout() + ("services/tizen/enginefs-service.cjs" to "$engineCode\nvar FALLBACK_PORT = 11470;")
        assertTrue("EngineFS fallback port logic" in refusal(fallback))
    }

    @Test
    fun namesAMissingBundleOrLoader() {
        val noBundle = refusal(loaderLayout() - "services/tizen/plugin-service.cjs")
        assertTrue("services/tizen/plugin-service.cjs" in noBundle, noBundle)
        // Only the missing file: the stub is not the code that runs, so it is not checked.
        assertTrue("fixed port" !in noBundle && "plugin-http loader" !in noBundle, noBundle)

        val noLoader = refusal(loaderLayout() - "services/tizen/loader.cjs")
        assertTrue("Tizen P2P Web Service: services/tizen/loader.cjs" in noLoader, noLoader)
    }

    @Test
    fun stillRefusesEngineFsLoadingThePluginService() {
        for (target in listOf("./plugin-service.js", "./plugin-service.cjs")) {
            val coupled = loaderLayout() + ("services/tizen/enginefs-service.cjs" to "$engineCode\nrequire(\"$target\");")
            assertTrue("independent EngineFS and PluginService lifecycles" in refusal(coupled), target)
        }
    }
}
