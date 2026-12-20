// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import java.io.File
import java.nio.file.Files
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import kotlin.test.AfterTest
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

/** Whole installs against [FakeTv], with certificates from [FakeSamsung]. */
class FakeTvInstallTest {
    private val directory: File = Files.createTempDirectory("fake-tv").toFile()
    private val store = IdentityStore(File(directory, "identities"))
    private val log = ArrayList<String>()
    private val closeLater = ArrayList<AutoCloseable>()
    private val duid = "TESTDUID00001"

    @AfterTest
    fun cleanUp() {
        closeLater.forEach { it.close() }
        directory.deleteRecursively()
    }

    private fun <T : AutoCloseable> T.closed(): T = also { closeLater += it }

    private val wgt: File by lazy {
        File(directory, "demo.wgt").also { file ->
            val config = """<?xml version="1.0" encoding="UTF-8"?>
                <widget xmlns="http://www.w3.org/ns/widgets" xmlns:tizen="http://tizen.org/ns/widgets" id="http://x" version="1.2.0">
                <tizen:application id="AbCdEf1234.Demo" package="AbCdEf1234" required_version="2.3"/><content src="index.html"/><name>Demo</name></widget>"""
            ZipOutputStream(file.outputStream()).use { out ->
                for ((name, text) in mapOf("config.xml" to config, "index.html" to "<html/>", "big.bin" to "x".repeat(20_000))) {
                    out.putNextEntry(ZipEntry(name)); out.write(text.toByteArray()); out.closeEntry()
                }
            }
        }
    }

    private fun install(tv: FakeTv, samsung: FakeSamsung, allowSignIn: Boolean = true, dropWaitMs: Long = 90_000) {
        val events = object : InstallerEvents {
            override fun log(level: LogLevel, text: String) { synchronized(log) { log += text } }
        }
        val session = SamsungSession().apply { remember(SamsungAccess("token", "user", "someone@example.com")) }
        TizenInstaller(
            File(directory, "work"), store, samsung.client(File(directory, "ca")), events,
            openLogin = { error("The browser should not open") }, session = session, sdbPort = tv.port,
        ).apply {
            duidTimeoutMs = 500
            dropPauseMs = 100
            this.dropWaitMs = dropWaitMs
        }.install("127.0.0.1", wgt, InstallTarget.Custom(TizenPackage.inspect(wgt)), allowSignIn)
    }

    private fun saved() = store.candidatesFor(duid)

    @Test
    fun firstInstallOnANewTv() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "9.0").closed()
        install(tv, samsung)
        assertEquals(listOf("package", "install"), tv.actions)
        assertEquals("1.2.0", tv.apps["AbCdEf1234.Demo"])
        assertEquals(listOf("author", "distributor", "profile"), samsung.requests)
        assertNotNull(saved().single().lastSuccessfulInstallAt)

        // The next install uses the saved certificate.
        install(tv, samsung)
        assertEquals(3, samsung.requests.size)
        assertEquals(listOf("package", "install", "package", "install"), tv.actions)
    }

    @Test
    fun aTvThatPrintsAMessageBeforeItsDuid() {
        val message = "Failed open device: Operation not permitted"
        val samsung = FakeSamsung().closed()
        // What 1.6.1 saved on this TV.
        store.save(samsung.oldIdentity(message))
        val tv = FakeTv(duid, "8.0", getduid = "$message\r\n$duid\r\n").closed()
        install(tv, samsung)
        assertEquals(listOf("package", "install"), tv.actions)
        assertEquals(listOf(duid), SharedProfile.duidsOf(saved().single()))
        assertTrue(log.contains("TV DUID: $duid"))
    }

    @Test
    fun aTvThatDropsItsFirstDuidRequestIsAskedOnANewConnection() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.0", droppedDuids = 1).closed()
        install(tv, samsung)
        assertEquals(listOf("package", "install"), tv.actions)
        assertEquals(2, log.count { it.startsWith("Connecting to Samsung TV") })
        assertTrue(log.any { it.startsWith("The TV did not give its ID the first time: The TV closed the connection.") }, log.toString())
    }

    @Test
    fun aTvThatStallsItsFirstDuidRequestIsAskedOnANewConnection() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.0", silentDuids = 1).closed()
        install(tv, samsung)
        assertEquals(listOf("package", "install"), tv.actions)
        assertTrue("The TV did not give its ID the first time: Timed out waiting for TV command: 0 getduid" in log, log.toString())
    }

    @Test
    fun aTvThatAnswersItsFirstDuidRequestWithNothingIsAskedOnANewConnection() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.0", blankDuids = 1).closed()
        install(tv, samsung)
        assertEquals(listOf("package", "install"), tv.actions)
        assertEquals(2, log.count { it.startsWith("Connecting to Samsung TV") })
    }

    @Test
    fun aTvThatDropsBothDuidRequestsFails() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.0", droppedDuids = 2).closed()
        assertTrue(assertFailsWith<InstallerException> { install(tv, samsung) }.message!!.startsWith("The TV closed the connection."))
        assertEquals(2, log.count { it.startsWith("Connecting to Samsung TV") })
        assertTrue(samsung.requests.isEmpty() && tv.actions.isEmpty())
    }

    @Test
    fun aTvThatClosesTheConnectionDuringTheInstall() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.5", dropDuringInstall = true).closed()
        install(tv, samsung)
        // Installed once, not retried with the other id on the lost connection.
        assertEquals(listOf("package", "install"), tv.actions)
        assertTrue("The TV closed the connection during the install. Connecting again to check the result..." in log)
        assertTrue(log.any { it.startsWith("Verified on the TV: AbCdEf1234.Demo 1.2.0") }, log.toString())
        assertNotNull(saved().single().lastSuccessfulInstallAt)
    }

    @Test
    fun aTvThatClosesTheConnectionBeforePrintingAnything() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.5", dropDuringInstall = true, dropsSilently = true).closed()
        install(tv, samsung)
        assertEquals("1.2.0", tv.apps["AbCdEf1234.Demo"])
        assertTrue("The TV closed the connection during the install. Connecting again to check the result..." in log)
        assertNotNull(saved().single().lastSuccessfulInstallAt)
    }

    @Test
    fun aReinstallLostWithTheConnectionIsNotCalledASuccess() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.5").closed()
        install(tv, samsung)
        val firstSuccess = saved().single().lastSuccessfulInstallAt
        // Same file again: the app list looks the same whether or not this install finished.
        tv.dropDuringInstall = true
        val error = assertFailsWith<InstallerException> { install(tv, samsung) }
        assertTrue(error.message!!.contains("can't tell whether this install finished"), error.message)
        assertEquals(firstSuccess, saved().single().lastSuccessfulInstallAt)
    }

    @Test
    fun anInstallLostWithTheConnectionFailsOnce() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "5.5", dropDuringInstall = true, installsAfterDrop = false).closed()
        val error = assertFailsWith<InstallerException> { install(tv, samsung, dropWaitMs = 300) }
        assertEquals("The TV closed the connection during the install, and Demo 1.2.0 is not on it. Try again.", error.message)
        assertTrue(tv.apps.isEmpty())
        // The other id was not tried on the lost connection.
        assertEquals(1, log.count { it == "Installing on the TV (this can take a minute)..." })
        assertNull(saved().single().lastSuccessfulInstallAt)
    }

    @Test
    fun aTvThatGivesNoDuidGetsNoCertificate() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "8.0", getduid = "Failed open device: Operation not permitted\n").closed()
        assertTrue(assertFailsWith<InstallerException> { install(tv, samsung) }.message!!.contains("did not give its ID"))
        assertTrue(samsung.requests.isEmpty() && tv.actions.isEmpty())
    }

    @Test
    fun tizen4IsRegisteredBeforeTheFirstInstall() {
        val samsung = FakeSamsung().closed()
        val tv = FakeTv(duid, "4.0", needsProfile = true).closed()
        install(tv, samsung)
        assertEquals(listOf("profile", "package", "install"), tv.actions)
    }

    @Test
    fun tizen4RenewsACertificateSavedWithoutAProfile() {
        val samsung = FakeSamsung().closed()
        val old = samsung.oldIdentity(duid)
        store.save(old)
        // The app on the TV came from this author, so only it may update it.
        val tv = FakeTv(duid, "4.0", needsProfile = true, onlyAuthor = old.author().chain.first()).closed()
        install(tv, samsung)
        // Both ids are tried with the old certificate, then the renewed one is registered and accepted.
        assertEquals(listOf("package", "reject", "reject", "profile", "package", "install"), tv.actions)
        assertEquals(listOf("distributor", "profile"), samsung.requests)
        assertEquals(old.authorCert, saved().single().authorCert)
        assertTrue("Certificate: made 2026-11-01, lists this TV: yes, registration file: no, installed on this TV before: no." in log)
        assertNotNull(DeviceProfile.of(saved().single()))
    }

    @Test
    fun theAutomaticUpdateNeverRenews() {
        val samsung = FakeSamsung().closed()
        store.save(samsung.oldIdentity(duid))
        val tv = FakeTv(duid, "4.0", needsProfile = true).closed()
        assertFailsWith<InstallerException> { install(tv, samsung, allowSignIn = false) }
        assertTrue(samsung.requests.isEmpty())
    }

    @Test
    fun tizen4KeepsACertificateThatWorksWithoutAProfile() {
        val samsung = FakeSamsung().closed()
        val old = samsung.oldIdentity(duid, lastInstall = "2026-11-01T00:00:00Z")
        store.save(old)
        val tv = FakeTv(duid, "4.0").closed()
        install(tv, samsung)
        assertEquals(listOf("package", "install"), tv.actions)
        assertTrue(samsung.requests.isEmpty())
        assertEquals(old.distributorCert, saved().single().distributorCert)
    }

    @Test
    fun aMissingProfileOnlyMattersOnTizen4() {
        val samsung = FakeSamsung(givesProfile = false).closed()
        install(FakeTv(duid, "9.0").closed(), samsung)
        assertNull(DeviceProfile.of(saved().single()))

        val old = FakeTv(duid, "4.0", needsProfile = true).closed()
        val error = assertFailsWith<InstallerException> { install(old, samsung) }
        assertTrue(TizenInstaller.isCertificateRejection(error.message!!), error.message)
        assertTrue("install" !in old.actions)
    }

    @Test
    fun aNewerTvIsNeverRenewed() {
        val samsung = FakeSamsung().closed()
        store.save(samsung.oldIdentity(duid, listed = "ANOTHERTV0001"))
        val tv = FakeTv(duid, "9.0").closed()
        assertTrue(assertFailsWith<InstallerException> { install(tv, samsung) }.message!!.contains("rejected"))
        assertEquals(listOf("package", "reject", "reject"), tv.actions)
        assertTrue(samsung.requests.isEmpty())
    }

    @Test
    fun theNextSavedCertificateIsTried() {
        val samsung = FakeSamsung().closed()
        store.save(samsung.oldIdentity(duid, listed = "ANOTHERTV0001"))
        val good = samsung.oldIdentity(duid)
        File(store.directory, "duid-backup-1.json").writeText(good.toJson())
        val tv = FakeTv(duid, "9.0").closed()
        install(tv, samsung)
        assertEquals(listOf("package", "reject", "reject", "package", "install"), tv.actions)
        assertEquals(good.fingerprint, saved().first().fingerprint)
    }

    @Test
    fun anAppInstalledWithAnotherCertificateSaysSo() {
        val samsung = FakeSamsung().closed()
        store.save(samsung.oldIdentity(duid))
        val tv = FakeTv(duid, "9.0", onlyAuthor = samsung.oldIdentity(duid).author().chain.first()).closed()
        tv.apps["AbCdEf1234.Demo"] = "1.0.0"
        val error = assertFailsWith<MissingIdentityException> { install(tv, samsung) }
        assertTrue(error.message!!.contains("different certificate"), error.message)
    }

    @Test
    fun aSlowTvThatListsTheAppLate() {
        val tv = FakeTv(duid, "4.0", hiddenReads = 2).closed()
        install(tv, FakeSamsung().closed())
        assertEquals(2, log.count { it.contains("is not one of them yet") })
        assertEquals(1, tv.actions.count { it == "install" })
    }
}
