// SPDX-License-Identifier: GPL-3.0-only
// Copyright (C) 2026 Pratyush (pratyush997) and contributors

package tv.nuvio.installer.core

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.Extensions
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.asn1.x509.GeneralNames
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.pkcs.jcajce.JcaPKCS10CertificationRequest
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.File
import java.math.BigInteger
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.KeyPair
import java.security.cert.X509Certificate
import java.time.Duration
import java.time.Instant
import java.util.Base64
import java.util.Collections
import java.util.Date
import java.util.zip.ZipInputStream
import kotlin.concurrent.thread

/**
 * A stand-in for a Samsung TV's installer connection (SDB): enough of the protocol to install on.
 * Like a real TV, it only accepts a package whose distributor certificate lists its [duid], and,
 * with [needsProfile], only after that certificate's device profile was uploaded.
 */
class FakeTv(
    val duid: String,
    private val tizen: String,
    private val getduid: String = "$duid\n",
    private val needsProfile: Boolean = false,
    /** Only accepts packages signed by this author, as a TV does for an app it already has. */
    var onlyAuthor: X509Certificate? = null,
    /** How many times the app list leaves out an app that was just installed. */
    private var hiddenReads: Int = 0,
    /** How many `getduid` commands get no answer at all, like a TV that has just woken up. */
    private var silentDuids: Int = 0,
    /** How many `getduid` commands make it close the connection, like #44's TV. */
    private var droppedDuids: Int = 0,
    /** How many `getduid` commands it ends without printing anything. */
    private var blankDuids: Int = 0,
    /** Closes the connection during the next install, after "install start" unless [dropsSilently]. */
    var dropDuringInstall: Boolean = false,
    private val dropsSilently: Boolean = false,
    /** Whether the install that [dropDuringInstall] cut off still finishes on the TV. */
    private val installsAfterDrop: Boolean = true,
) : AutoCloseable {
    private val server = ServerSocket(0, 5, InetAddress.getLoopbackAddress())
    val port: Int = server.localPort

    /** What was done to the TV, in order: "profile", "package", "reject" and "install". */
    val actions: MutableList<String> = Collections.synchronizedList(ArrayList())
    val apps: MutableMap<String, String> = Collections.synchronizedMap(LinkedHashMap())
    private val files: MutableMap<String, ByteArray> = Collections.synchronizedMap(HashMap())

    init {
        thread(isDaemon = true) {
            while (!server.isClosed) {
                val socket = runCatching { server.accept() }.getOrNull() ?: break
                thread(isDaemon = true) { runCatching { socket.use(::serve) } }
            }
        }
    }

    override fun close() = server.close()

    private fun packet(command: String, arg0: Int, arg1: Int, data: ByteArray = ByteArray(0)): ByteArray {
        val id = ByteBuffer.wrap(command.toByteArray()).order(ByteOrder.LITTLE_ENDIAN).int
        return ByteBuffer.allocate(24 + data.size).order(ByteOrder.LITTLE_ENDIAN)
            .putInt(id).putInt(arg0).putInt(arg1).putInt(data.size).putInt(data.sumOf { it.toInt() and 0xff }).putInt(id.inv())
            .put(data).array()
    }

    private fun serve(socket: Socket) {
        val input = DataInputStream(socket.getInputStream())
        val out = socket.getOutputStream()
        val syncs = HashMap<Int, ByteArrayOutputStream>()
        while (true) {
            val header = ByteArray(24).also(input::readFully)
            val fields = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val client = fields.getInt(4)
            val data = ByteArray(fields.getInt(12)).also(input::readFully)
            when (String(header, 0, 4)) {
                "CNXN" -> out.write(packet("CNXN", 0x01000000, 4096, "device::".toByteArray()))
                "OPEN" -> {
                    val remote = client + 1000
                    val service = String(data).trimEnd('\u0000')
                    out.write(packet("OKAY", remote, client))
                    if (service == "sync:") {
                        syncs[client] = ByteArrayOutputStream()
                    } else if (service == "shell:0 getduid" && silentDuids > 0) {
                        silentDuids--
                    } else if (service == "shell:0 getduid" && droppedDuids > 0) {
                        droppedDuids--
                        return
                    } else if (service == "shell:0 getduid" && blankDuids > 0) {
                        blankDuids--
                        out.write(packet("CLSE", remote, client))
                    } else if (service.startsWith("shell:0 vd_appinstall ") && dropDuringInstall) {
                        dropDuringInstall = false
                        val id = service.split(' ')[2]
                        if (installsAfterDrop) reply(service)
                        val started = "app_id[$id] install start\n"
                        if (!dropsSilently) out.write(packet("WRTE", remote, client, started.toByteArray()))
                        out.flush()
                        return
                    } else {
                        val reply = reply(service).toByteArray()
                        if (reply.isNotEmpty()) reply.toList().chunked(4000).forEach { out.write(packet("WRTE", remote, client, it.toByteArray())) }
                        out.write(packet("CLSE", remote, client))
                    }
                }
                "WRTE" -> syncs[client]?.let { sync ->
                    sync.write(data)
                    out.write(packet("OKAY", client + 1000, client))
                    if (data.size == 8 && String(data, 0, 4) == "DONE") {
                        store(sync.toByteArray())
                        out.write(packet("WRTE", client + 1000, client, "OKAY".toByteArray() + ByteArray(4)))
                    }
                }
            }
        }
    }

    /** Saves the file in a sync upload: SEND + "path,mode", then DATA chunks, then DONE. */
    private fun store(upload: ByteArray) {
        val buffer = ByteBuffer.wrap(upload).order(ByteOrder.LITTLE_ENDIAN)
        fun id() = String(ByteArray(4).also { buffer.get(it) })
        check(id() == "SEND")
        val path = String(ByteArray(buffer.int).also { buffer.get(it) }).substringBeforeLast(',')
        val content = ByteArrayOutputStream()
        while (id() == "DATA") content.write(ByteArray(buffer.int).also { buffer.get(it) })
        files[path] = content.toByteArray()
        actions += if (path.endsWith("device-profile.xml")) "profile" else "package"
    }

    private fun reply(service: String): String {
        val command = service.removePrefix("shell:0 ")
        return when {
            service == "capability:" -> "secure_protocol:enabled\nplatform_version:$tizen\n"
            command == "getduid" -> getduid
            command == "vd_applist" -> appList()
            command.startsWith("ls -l ") -> files[command.removePrefix("ls -l ")]?.let { "-rwxr-xr-x 1 owner users ${it.size} 2026-12-02 12:00 x\n" }.orEmpty()
            command.startsWith("vd_appinstall ") -> command.split(' ').let { install(it[1], it[2]) }
            else -> ""
        }
    }

    private fun appList(): String {
        val separator = "-".repeat(93)
        val hide = apps.isNotEmpty() && hiddenReads > 0
        if (hide) hiddenReads--
        return apps.entries.filterNot { hide }.joinToString("") { (id, version) -> "$separator\napp_tizen_id = $id\napp_version = $version\n" } +
            "$separator\napp_tizen_id = other.app\napp_version = 1.0\n$separator\n"
    }

    private fun install(id: String, path: String): String {
        val entries = HashMap<String, String>()
        ZipInputStream(ByteArrayInputStream(files.getValue(path))).use { zip ->
            while (true) entries[(zip.nextEntry ?: break).name] = String(zip.readBytes())
        }
        fun certificates(name: String) = Regex("<X509Certificate>([^<]+)</X509Certificate>").findAll(entries.getValue(name)).map {
            SamsungCertificates.parseCertificate(Base64.getMimeDecoder().decode(it.groupValues[1]))
        }.toList()
        val distributor = certificates("signature1.xml")
        val listed = distributor.any { duid in TizenStudioCertificate.duids(it) }
        val profile = files.entries.firstOrNull { it.key.endsWith("/device-profile.xml") }?.let { String(it.value) }.orEmpty()
        // FakeSamsung's profile names the public key it belongs to.
        val registered = distributor.any { FakeSamsung.profileFor(it.publicKey.encoded) == profile }
        val sameAuthor = onlyAuthor?.let { it in certificates("author-signature.xml") } ?: true
        if (!listed || !sameAuthor || needsProfile && !registered) {
            actions += "reject"
            return "app_id[$id] install start\napp_id[$id] install failed[118, -12]\nspend time for wascmd is [900]ms\n"
        }
        actions += "install"
        val config = entries.getValue("config.xml")
        apps[Regex("<tizen:application id=\"([^\"]+)\"").find(config)!!.groupValues[1]] = Regex("<widget[^>]* version=\"([^\"]+)\"").find(config)!!.groupValues[1]
        return "app_id[$id] install start\napp_id[$id] installing[100]\napp_id[$id] install completed\nspend time for wascmd is [900]ms\n"
    }
}

/** A stand-in for Samsung's certificate service: issues certificates from the requests it gets. */
class FakeSamsung(private val givesProfile: Boolean = true) : AutoCloseable {
    companion object {
        fun profileFor(publicKey: ByteArray) =
            "<?xml version=\"1.0\"?><profile key=\"${Base64.getEncoder().encodeToString(publicKey)}\"/>"
    }

    private val caKeys: KeyPair = TestCerts.keys()
    private val authorCa = TestCerts.cert("Author CA", "Author CA", caKeys, caKeys.private, ca = true)
    private val partnerCa = TestCerts.cert("Partner CA", "Partner CA", caKeys, caKeys.private, ca = true)
    private var serial = 1L

    /** The requests it answered, in order: "author", "distributor" and "profile". */
    val requests: MutableList<String> = Collections.synchronizedList(ArrayList())

    private val server = HttpServer.create(InetSocketAddress(InetAddress.getLoopbackAddress(), 0), 0).apply {
        createContext("/apis/v3/authors") { answer(it, "author") { csr -> issue(csr, "Author CA") } }
        createContext("/apis/v3/distributors") { answer(it, "distributor") { csr -> issue(csr, "Partner CA") } }
        createContext("/apis/v1/distributors") { answer(it, "profile") { csr -> if (givesProfile) profileFor(csr.publicKey.encoded) else null } }
        start()
    }

    override fun close() = server.stop(0)

    /** The app's client for this service, with this service's CAs already downloaded. */
    fun client(directory: File): SamsungCertificates {
        directory.mkdirs()
        File(directory, SamsungCertificates.AUTHOR_CA).writeBytes(authorCa.encoded)
        File(directory, SamsungCertificates.PARTNER_CA).writeBytes(partnerCa.encoded)
        File(directory, SamsungCertificates.PUBLIC_CA).writeBytes(partnerCa.encoded)
        val url = "http://127.0.0.1:${server.address.port}"
        return SamsungCertificates(directory, url, "$url/no-index")
    }

    /** An identity as 1.6.1 and older saved it: for [duid], without a device profile, its certificate listing [listed]. */
    fun oldIdentity(duid: String, listed: String = duid, lastInstall: String? = null): SigningIdentity {
        val authorKeys = TestCerts.keys()
        val distributorKeys = TestCerts.keys()
        val author = TestCerts.cert("Nuvio", "Author CA", authorKeys, caKeys.private)
        val names = GeneralNames(GeneralName(GeneralName.uniformResourceIdentifier, "URN:tizen:deviceid=${listed.replace(" ", "%20")}"))
        val distributor = certificate(X500Name("CN=TizenSDK"), distributorKeys.public, "Partner CA", names)
        fun bundle(keys: KeyPair, leaf: X509Certificate, ca: X509Certificate) =
            Base64.getEncoder().encodeToString(Pkcs12.write(keys.private, listOf(leaf, ca), "pw"))
        return SigningIdentity(
            authorCert = bundle(authorKeys, author, authorCa),
            distributorCert = bundle(distributorKeys, distributor, partnerCa),
            distributorXML = DeviceProfile.encode("-----BEGIN CERTIFICATE-----\nMIIB\n-----END CERTIFICATE-----"),
            password = "pw", duid = duid, createdAt = "2026-11-01T00:00:00Z", lastSuccessfulInstallAt = lastInstall,
        )
    }

    private fun answer(exchange: HttpExchange, what: String, reply: (JcaPKCS10CertificationRequest) -> String?) {
        val body = String(exchange.requestBody.readBytes())
        requests += what
        val pem = body.substringAfter("-----BEGIN CERTIFICATE REQUEST-----").substringBefore("-----END")
        val text = reply(JcaPKCS10CertificationRequest(Base64.getMimeDecoder().decode(pem)))
        val bytes = (text ?: "unavailable").toByteArray()
        exchange.sendResponseHeaders(if (text != null) 200 else 503, bytes.size.toLong())
        exchange.responseBody.use { it.write(bytes) }
    }

    private fun issue(csr: JcaPKCS10CertificationRequest, issuer: String): String {
        val names = csr.getAttributes(PKCSObjectIdentifiers.pkcs_9_at_extensionRequest).firstOrNull()
            ?.let { GeneralNames.fromExtensions(Extensions.getInstance(it.attrValues.getObjectAt(0)), Extension.subjectAlternativeName) }
        val cert = certificate(csr.subject, csr.publicKey, issuer, names)
        return "-----BEGIN CERTIFICATE-----\n" + Base64.getMimeEncoder().encodeToString(cert.encoded) + "\n-----END CERTIFICATE-----\n"
    }

    private fun certificate(subject: X500Name, key: java.security.PublicKey, issuer: String, names: GeneralNames?): X509Certificate {
        val builder = JcaX509v3CertificateBuilder(
            X500Name("CN=$issuer"), BigInteger.valueOf(serial++), Date.from(Instant.now().minus(Duration.ofDays(1))),
            Date.from(Instant.now().plus(Duration.ofDays(365))), subject, key,
        )
        if (names != null) builder.addExtension(Extension.subjectAlternativeName, false, names)
        return JcaX509CertificateConverter().getCertificate(builder.build(JcaContentSignerBuilder("SHA256withRSA").build(caKeys.private)))
    }
}
