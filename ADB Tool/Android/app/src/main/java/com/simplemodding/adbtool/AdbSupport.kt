package com.simplemodding.adbtool

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import io.github.muntashirakon.adb.AbsAdbConnectionManager
import io.github.muntashirakon.adb.AdbStream
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.withTimeoutOrNull
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.math.BigInteger
import java.net.Inet4Address
import java.security.KeyFactory
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.cert.Certificate
import java.security.cert.CertificateFactory
import java.security.spec.PKCS8EncodedKeySpec
import java.util.Date
import java.util.concurrent.TimeUnit

/**
 * The phone's own adb identity. It is created once and reused, so a headset that has paired with this phone
 * keeps trusting it.
 */
object AdbKeys {
    private var cached: Pair<PrivateKey, Certificate>? = null

    @Synchronized
    fun get(context: Context): Pair<PrivateKey, Certificate> {
        cached?.let { return it }
        val keyFile = File(context.filesDir, "adb_private.key")
        val certFile = File(context.filesDir, "adb_cert.der")

        if (keyFile.exists() && certFile.exists()) {
            try {
                val key = KeyFactory.getInstance("RSA").generatePrivate(PKCS8EncodedKeySpec(keyFile.readBytes()))
                val cert = certFile.inputStream().use { CertificateFactory.getInstance("X.509").generateCertificate(it) }
                return (key to cert).also { cached = it }
            } catch (_: Exception) {
                // Unreadable files: fall through and make a fresh identity (the headset will ask to pair again).
            }
        }

        val pair = KeyPairGenerator.getInstance("RSA").apply { initialize(2048) }.generateKeyPair()
        val name = X500Name("CN=SimpleModding ADB")
        val now = System.currentTimeMillis()
        val builder = JcaX509v3CertificateBuilder(
            name,
            BigInteger.valueOf(now),
            Date(now - 86_400_000L),
            Date(now + 3650L * 86_400_000L),
            name,
            pair.public,
        )
        val signer = JcaContentSignerBuilder("SHA256withRSA").build(pair.private)
        val cert: Certificate = JcaX509CertificateConverter().getCertificate(builder.build(signer))

        keyFile.writeBytes(pair.private.encoded)
        certFile.writeBytes(cert.encoded)
        return (pair.private to cert).also { cached = it }
    }
}

/** One adb connection (one headset). */
class AdbManager(context: Context) : AbsAdbConnectionManager() {
    private val keys = AdbKeys.get(context)

    init {
        setApi(Build.VERSION.SDK_INT)
        setTimeout(20, TimeUnit.SECONDS)
    }

    override fun getPrivateKey(): PrivateKey = keys.first

    override fun getCertificate(): Certificate = keys.second

    override fun getDeviceName(): String = "SimpleModding"
}

/** Runs a one-shot shell command on the headset and returns what it printed. */
fun AbsAdbConnectionManager.shell(command: String): String {
    val stream: AdbStream = openStream("shell:$command")
    return try {
        stream.openInputStream().readBytes().toString(Charsets.UTF_8).replace("\r", "").trim()
    } finally {
        runCatching { stream.close() }
    }
}

data class MdnsHit(val name: String, val host: String, val port: Int)

const val SERVICE_PAIRING = "_adb-tls-pairing._tcp"
const val SERVICE_CONNECT = "_adb-tls-connect._tcp"

/**
 * Looks for adb services on the local network (the same discovery `adb pair` does on a computer).
 * The built-in library helper only finds services running on this same phone, so this is our own.
 *
 * With [stopAfterFirst] it returns as soon as one service is found; otherwise it collects for the whole [waitMs].
 * [onlyHost] ignores services from any other IP address. [exclude] skips (host, port) pairs that already failed, which
 * matters because Android can keep reporting a port the headset stopped using.
 */
@Suppress("DEPRECATION")
suspend fun discoverServices(
    context: Context,
    type: String,
    waitMs: Long,
    stopAfterFirst: Boolean,
    onlyHost: String? = null,
    exclude: Set<Pair<String, Int>> = emptySet(),
): List<MdnsHit> {
    val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as NsdManager
    val hits = java.util.Collections.synchronizedList(ArrayList<MdnsHit>())
    val first = CompletableDeferred<Unit>()
    val lock = Any()
    val queue = ArrayDeque<NsdServiceInfo>()
    var busy = false
    var stopped = false

    fun hostOf(info: NsdServiceInfo): String? {
        if (Build.VERSION.SDK_INT >= 34) {
            val all = info.hostAddresses
            return (all.firstOrNull { it is Inet4Address } ?: all.firstOrNull())?.hostAddress
        }
        return info.host?.hostAddress
    }

    lateinit var pump: () -> Unit

    val resolveListener = object : NsdManager.ResolveListener {
        override fun onResolveFailed(info: NsdServiceInfo, errorCode: Int) {
            synchronized(lock) {
                busy = false
                // Only one lookup can run at a time on older Android versions; try this one again later.
                if (errorCode == NsdManager.FAILURE_ALREADY_ACTIVE) queue.addLast(info)
            }
            pump()
        }

        override fun onServiceResolved(info: NsdServiceInfo) {
            val host = hostOf(info)
            synchronized(lock) { busy = false }
            if (host != null && (onlyHost == null || onlyHost == host) && (host to info.port) !in exclude) {
                val hit = MdnsHit(info.serviceName, host, info.port)
                if (hits.none { it.name == hit.name && it.host == hit.host && it.port == hit.port }) hits.add(hit)
                if (stopAfterFirst) first.complete(Unit)
            }
            pump()
        }
    }

    pump = {
        val next = synchronized(lock) {
            if (busy || stopped) null else queue.removeFirstOrNull()?.also { busy = true }
        }
        if (next != null) {
            try {
                nsd.resolveService(next, resolveListener)
            } catch (_: Exception) {
                synchronized(lock) { busy = false }
            }
        }
    }

    val discovery = object : NsdManager.DiscoveryListener {
        override fun onDiscoveryStarted(serviceType: String) {}
        override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {}
        override fun onDiscoveryStopped(serviceType: String) {}
        override fun onServiceLost(info: NsdServiceInfo) {}
        override fun onServiceFound(info: NsdServiceInfo) {
            synchronized(lock) { queue.addLast(info) }
            pump()
        }
    }

    nsd.discoverServices(type, NsdManager.PROTOCOL_DNS_SD, discovery)
    try {
        withTimeoutOrNull(waitMs) { first.await() }
    } finally {
        synchronized(lock) { stopped = true; queue.clear() }
        runCatching { nsd.stopServiceDiscovery(discovery) }
    }
    return hits.toList()
}
