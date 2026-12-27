package com.lin0721.linmusic.core.lanlink

import com.lin0721.linmusic.core.aiguide.AiGuideClient
import com.lin0721.linmusic.core.aiguide.AiGuideCredential
import com.lin0721.linmusic.core.aiguide.AiGuideProvider
import com.lin0721.linmusic.core.aiguide.AiGuideConfigStore
import com.lin0721.linmusic.core.aiguide.AiGuideRepository
import com.lin0721.linmusic.core.aiguide.AiGuideSyncEntry
import com.lin0721.linmusic.core.aiguide.AiGuideTrack
import com.lin0721.linmusic.core.aiguide.MAX_SYNC_TEXT_CHARS
import com.lin0721.linmusic.core.auth.StoredAccount
import com.lin0721.linmusic.core.auth.UserPreferences
import com.lin0721.linmusic.core.cache.MetadataCache
import com.lin0721.linmusic.core.i18n.ResolvedLanguage
import com.lin0721.linmusic.core.playlistexternal.PlaylistExternalTrackStore
import com.lin0721.linmusic.core.preferences.PreferencesStores
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import kotlinx.serialization.builtins.serializer
import kotlinx.serialization.encodeToString
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.nio.file.Files
import java.util.Collections
import java.util.concurrent.CopyOnWriteArrayList

private const val OLD = 1_600_000_000_000L
private const val NEW = 1_700_000_000_000L
private const val PING_COUNT = 500L

class LanLinkAiGuideSyncTest {

    private lateinit var dir: File

    private class Device(val cache: MetadataCache, val repository: AiGuideRepository) {
        suspend fun put(key: String, text: String, at: Long) = cache.write(key, String.serializer(), text, at)
        suspend fun text(key: String): String? = cache.read(key, String.serializer())
    }

    @Before
    fun setUp() {
        dir = Files.createTempDirectory("melodia-lanlink-guide").toFile()
    }

    @After
    fun tearDown() {
        dir.deleteRecursively()
    }

    private fun device(name: String): Device {
        val cache = MetadataCache.scoped(File(dir, name)) { "global" }
        val config = AiGuideConfigStore(PreferencesStores.get(File(dir, "${name}_cfg.preferences_pb")))
        return Device(cache, AiGuideRepository(config, AiGuideClient(), cache))
    }

    private suspend fun awaitUntil(condition: suspend () -> Boolean) = withTimeout(10_000L) {
        while (!condition()) delay(20)
    }

    // 两端账号刻意不同
    private fun connected(
        host: Device,
        client: Device,
        block: suspend (LanLinkSession, LanLinkSession, List<LanLinkMessage>) -> Unit
    ) = runBlocking {
        val hostUsers = UserPreferences(PreferencesStores.get(File(dir, "host_user.preferences_pb")))
        val clientUsers = UserPreferences(PreferencesStores.get(File(dir, "client_user.preferences_pb")))
        hostUsers.upsertAccount(StoredAccount(uid = 1L, nickname = "Host"))
        clientUsers.upsertAccount(StoredAccount(uid = 2L, nickname = "Client"))
        val key = LanLinkCrypto.randomBytes(LanLinkCrypto.AES_KEY_BYTES)
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val accept = async(Dispatchers.IO) { listener.accept() }
            val clientSocket = Socket(listener.inetAddress, listener.localPort)
            val forwarded = CopyOnWriteArrayList<LanLinkMessage>()
            fun session(socket: Socket, isHost: Boolean, device: Device, users: UserPreferences) = LanLinkSession(
                socket = socket,
                sessionKey = key,
                isHost = isHost,
                peerDeviceId = "peer",
                peerDeviceName = "Peer",
                store = PlaylistExternalTrackStore(
                    PreferencesStores.get(File(dir, "ext_$isHost.preferences_pb"))
                ),
                userPreferences = users,
                onUnpairedByPeer = {},
                onSyncStateChanged = { _, _ -> },
                onMessageReceived = { forwarded += it },
                peerProtocolVersion = LanLinkConstants.PROTOCOL_VERSION,
                aiGuideRepository = device.repository
            )
            val hostSession = session(accept.await(), true, host, hostUsers)
            val clientSession = session(clientSocket, false, client, clientUsers)
            val jobs = listOf(
                launch(Dispatchers.IO) { hostSession.runUntilClosed() },
                launch(Dispatchers.IO) { clientSession.runUntilClosed() }
            )
            try {
                block(hostSession, clientSession, forwarded)
            } finally {
                clientSession.close()
                hostSession.close()
                withTimeout(5_000L) { jobs.forEach { it.join() } }
            }
        }
    }

    @Test
    fun exchangesMissingAndNewerEntriesBothWaysDespiteAccountMismatch() {
        val host = device("host")
        val client = device("client")
        runBlocking {
            host.put("ne_1_zh", "仅电脑", OLD)
            client.put("ne_2_zh", "仅手机", OLD)
            host.put("ne_3_zh", "电脑新版", NEW)
            client.put("ne_3_zh", "手机旧版", OLD)
        }
        connected(host, client) { _, _, forwarded ->
            awaitUntil {
                client.text("ne_1_zh") == "仅电脑" && host.text("ne_2_zh") == "仅手机" &&
                    client.text("ne_3_zh") == "电脑新版"
            }
            assertEquals("电脑新版", host.text("ne_3_zh"))
            assertEquals(NEW / 1000, client.cache.modifiedAt("ne_3_zh")!! / 1000)
            assertEquals(OLD / 1000, host.cache.modifiedAt("ne_2_zh")!! / 1000)
            assertTrue(forwarded.none { it is LanLinkMessage.AiGuideEntries || it is LanLinkMessage.AiGuideManifest })
        }
    }

    @Test
    fun backfillLargerThanOneBatchArrivesInBothDirections() {
        val host = device("host")
        val client = device("client")
        val body = "导".repeat(20_000)
        runBlocking {
            repeat(30) {
                host.put("ne_${it + 1}_zh", body, OLD)
                client.put("ne_${it + 101}_zh", body, OLD)
            }
        }
        connected(host, client) { _, _, _ ->
            awaitUntil { host.repository.syncManifest().size == 60 && client.repository.syncManifest().size == 60 }
        }
    }

    @Test
    fun syncedEntriesAreNotAnnouncedAsGenerated() = runBlocking {
        val target = device("target")
        val generated = Collections.synchronizedList(mutableListOf<String>())
        val job = launch(Dispatchers.Unconfined) { target.repository.generatedKeys.collect { generated += it } }

        assertTrue(target.repository.applySynced(AiGuideSyncEntry("ne_1_zh", "正文", NEW)))
        assertFalse(target.repository.applySynced(AiGuideSyncEntry("ne_1_zh", "更旧", OLD)))
        assertFalse(target.repository.applySynced(AiGuideSyncEntry("ne_1_zh", "同时刻", NEW)))

        assertTrue(generated.isEmpty())
        assertEquals("正文", target.text("ne_1_zh"))
        job.cancel()
    }

    @Test
    fun invalidEntriesAreSkippedAndFutureTimeIsClamped() = runBlocking {
        val target = device("target")
        val repository = target.repository
        listOf("../x", "ne_0_zh", "ne_1_fr", "local_xyz_zh", "ne_1_zh.json").forEach {
            assertFalse(it, repository.applySynced(AiGuideSyncEntry(it, "正文", NEW)))
        }
        assertFalse(repository.applySynced(AiGuideSyncEntry("ne_1_zh", "  ", NEW)))
        assertFalse(repository.applySynced(AiGuideSyncEntry("ne_1_zh", "长".repeat(MAX_SYNC_TEXT_CHARS + 1), NEW)))
        assertFalse(repository.applySynced(AiGuideSyncEntry("ne_1_zh", "正文", 0L)))
        assertNull(target.text("ne_1_zh"))

        assertTrue(repository.applySynced(AiGuideSyncEntry("local_0123456789abcdef_en", "text", Long.MAX_VALUE)))
        assertTrue(target.cache.modifiedAt("local_0123456789abcdef_en")!! <= System.currentTimeMillis())
    }

    @Test
    fun legacyPeersNeverReceiveGuideMessages() {
        val v1 = LanLinkConstants.PROTOCOL_VERSION_V1
        assertNull(LanLinkMessage.AiGuideManifest(emptyMap()).projectForProtocol(v1))
        assertNull(LanLinkMessage.AiGuideEntries(emptyList()).projectForProtocol(v1))
        val legacy = LanLinkJson.decodeFromString<LanLinkMessage>(
            """{"type":"account_exchange","uid":1}"""
        ) as LanLinkMessage.AccountExchange
        assertFalse(legacy.aiGuideSync)
        assertTrue(
            LanLinkJson.encodeToString<LanLinkMessage>(LanLinkMessage.AccountExchange(1L, aiGuideSync = true))
                .contains("aiGuideSync")
        )
    }

    @Test
    fun peerWithoutCapabilityGetsNothing() = runBlocking {
        val sent = CopyOnWriteArrayList<LanLinkMessage>()
        val source = device("source")
        source.put("ne_1_zh", "正文", OLD)
        val sync = LanLinkAiGuideSync(source.repository) { sent += it }
        val jobs = sync.start(this)

        sync.onPeerManifest(emptyMap())
        delay(200)
        assertTrue(sent.isEmpty())

        sync.onPeerSupported()
        sync.onPeerManifest(emptyMap())
        awaitUntil { sent.size == 2 }
        assertTrue(sent[0] is LanLinkMessage.AiGuideManifest)
        assertEquals("ne_1_zh", (sent[1] as LanLinkMessage.AiGuideEntries).entries.single().key)
        jobs.forEach { it.cancel() }
    }

    @Test
    fun pongsStayOrderedAndEndWithLatestPing() = runBlocking {
        val key = LanLinkCrypto.randomBytes(LanLinkCrypto.AES_KEY_BYTES)
        ServerSocket(0, 1, InetAddress.getByName("127.0.0.1")).use { listener ->
            val accept = async(Dispatchers.IO) { listener.accept() }
            Socket(listener.inetAddress, listener.localPort).use { peer ->
                val session = LanLinkSession(
                    socket = accept.await(),
                    sessionKey = key,
                    isHost = true,
                    peerDeviceId = "peer",
                    peerDeviceName = "Peer",
                    store = PlaylistExternalTrackStore(PreferencesStores.get(File(dir, "ext.preferences_pb"))),
                    userPreferences = UserPreferences(PreferencesStores.get(File(dir, "user.preferences_pb"))),
                    onUnpairedByPeer = {},
                    onSyncStateChanged = { _, _ -> }
                )
                val job = launch(Dispatchers.IO) { session.runUntilClosed() }
                val cipher = LanLinkSessionCipher(key, isHost = false)
                val pongs = mutableListOf<Long>()
                withContext(Dispatchers.IO) {
                    peer.soTimeout = 5_000
                    for (timestampMs in 1L..PING_COUNT) {
                        val ping = LanLinkJson.encodeToString<LanLinkMessage>(LanLinkMessage.Ping(timestampMs))
                        LanLinkFrameCodec.writeFrame(peer.getOutputStream(), cipher.encryptFrame(ping.encodeToByteArray()))
                    }
                    while (pongs.lastOrNull() != PING_COUNT) {
                        val frame = LanLinkFrameCodec.readFrame(peer.getInputStream())!!
                        val message = LanLinkJson.decodeFromString<LanLinkMessage>(cipher.decryptFrame(frame).decodeToString())
                        if (message is LanLinkMessage.Pong) pongs += message.timestampMs
                    }
                }
                assertEquals(pongs.sorted(), pongs)
                session.close()
                withTimeout(5_000L) { job.join() }
            }
        }
    }

    @Test
    fun batchesStayWithinByteLimit() = runBlocking {
        val sent = CopyOnWriteArrayList<LanLinkMessage>()
        val source = device("source")
        repeat(12) { source.put("ne_${it + 1}_zh", "导".repeat(20_000), OLD) }
        val sync = LanLinkAiGuideSync(source.repository) { sent += it }
        val jobs = sync.start(this)

        sync.onPeerSupported()
        sync.onPeerManifest(emptyMap())
        awaitUntil { sent.filterIsInstance<LanLinkMessage.AiGuideEntries>().sumOf { it.entries.size } == 12 }

        val batches = sent.filterIsInstance<LanLinkMessage.AiGuideEntries>()
        assertTrue(batches.size > 1)
        batches.forEach {
            assertTrue(LanLinkJson.encodeToString<LanLinkMessage>(it).encodeToByteArray().size <= 256 * 1024)
        }
        jobs.forEach { it.cancel() }
    }

    @Test
    fun locallyGeneratedEntryIsPushedWhileConnected() {
        val host = device("host")
        val client = device("client")
        val server = MockWebServer()
        server.enqueue(
            MockResponse()
                .setHeader("Content-Type", "text/event-stream")
                .setBody("data: {\"choices\":[{\"delta\":{\"content\":\"新导听\"}}]}\n\ndata: [DONE]\n\n")
        )
        server.start()
        try {
            runBlocking {
                val config = AiGuideConfigStore(PreferencesStores.get(File(dir, "host_cfg.preferences_pb")))
                config.selectProvider(AiGuideProvider.CUSTOM)
                config.saveCredential(
                    AiGuideProvider.CUSTOM,
                    AiGuideCredential(apiKey = "k", model = "m", baseUrl = server.url("/v1").toString())
                )
                client.put("ne_9_zh", "手机已有", OLD)
            }
            connected(host, client) { _, _, _ ->
                // 补传完成说明握手已结束
                awaitUntil { host.text("ne_9_zh") != null }
                host.repository.generate(
                    AiGuideTrack(songId = 5L, title = "t", artist = "a", album = "b"),
                    ResolvedLanguage.ZH_CN
                ).collect {}
                awaitUntil { client.text("ne_5_zh") == "新导听" }
            }
        } finally {
            server.shutdown()
        }
    }
}
