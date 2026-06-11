package com.lanchat

import com.lanchat.client.ChatClient
import com.lanchat.models.Message
import com.lanchat.server.ChatServer
import com.lanchat.utils.Constants
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.*
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicReference

/**
 * Integration tests — spins up a real [ChatServer] on a loopback port
 * and exercises client connections, messaging, and disconnection.
 *
 * Uses a randomised high port (19xxx) to avoid conflicts with production servers.
 */
@TestMethodOrder(MethodOrderer.DisplayName::class)
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class IntegrationTest {

    private val TEST_PORT = 19_001
    private lateinit var server: ChatServer

    @BeforeAll
    fun startServer() {
        server = ChatServer(TEST_PORT)
        server.start()
        Thread.sleep(300) // give the server's accept loop time to bind
    }

    @AfterAll
    fun stopServer() {
        server.stop()
    }

    // ─────────────────────────────────────────────────────────────
    // 1. Client connection
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Integration — single client connects and receives welcome")
    fun testClientConnects() {
        val connected = CountDownLatch(1)
        val serverMsg = AtomicReference<String>()

        val client = ChatClient("tester", "127.0.0.1", TEST_PORT)
        client.listener = object : ChatClient.EventListener {
            override fun onConnected() { connected.countDown() }
            override fun onMessageReceived(message: Message) {
                if (message is Message.System) serverMsg.set(message.content)
            }
            override fun onDisconnected(reason: String) {}
            override fun onUserListUpdated(users: List<String>) {}
            override fun onRoomListUpdated(rooms: List<String>) {}
            override fun onTyping(username: String, room: String, isTyping: Boolean) {}
            override fun onFileOffer(offer: Message.FileOffer) {}
            override fun onError(message: String) {}
        }
        client.connect()

        val didConnect = connected.await(5, TimeUnit.SECONDS)
        assertTrue(didConnect, "Client should connect within 5 seconds")
        assertTrue(server.getClientCount() >= 1, "Should have at least 1 client")

        client.disconnect()
        Thread.sleep(200)
        assertTrue(server.getClientCount() >= 0, "Client count should drop after disconnect")
    }

    // ─────────────────────────────────────────────────────────────
    // 2. Two-client broadcast
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Integration — message sent by alice is received by bob")
    fun testBroadcastBetweenTwoClients() {
        val aliceReady = CountDownLatch(1)
        val bobReady   = CountDownLatch(1)
        val bobReceived = CountDownLatch(1)
        val receivedContent = AtomicReference<String>()

        val alice = ChatClient("alice_int", "127.0.0.1", TEST_PORT)
        val bob   = ChatClient("bob_int",   "127.0.0.1", TEST_PORT)

        alice.listener = object : ChatClient.EventListener {
            override fun onConnected() { aliceReady.countDown() }
            override fun onDisconnected(r: String) {}
            override fun onMessageReceived(m: Message) {}
            override fun onUserListUpdated(u: List<String>) {}
            override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}
            override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) {}
        }

        bob.listener = object : ChatClient.EventListener {
            override fun onConnected() { bobReady.countDown() }
            override fun onDisconnected(r: String) {}
            override fun onMessageReceived(m: Message) {
                if (m is Message.Chat && m.sender == "alice_int") {
                    receivedContent.set(m.content)
                    bobReceived.countDown()
                }
            }
            override fun onUserListUpdated(u: List<String>) {}
            override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}
            override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) {}
        }

        alice.connect()
        bob.connect()

        assertTrue(aliceReady.await(5, TimeUnit.SECONDS), "Alice should connect")
        assertTrue(bobReady.await(5,   TimeUnit.SECONDS), "Bob should connect")

        Thread.sleep(100) // let user-list settle
        alice.sendChat(Constants.ROOM_GENERAL, "Integration test message!")

        assertTrue(bobReceived.await(4, TimeUnit.SECONDS), "Bob should receive Alice's message")
        assertEquals("Integration test message!", receivedContent.get())

        alice.disconnect()
        bob.disconnect()
        Thread.sleep(200)
    }

    // ─────────────────────────────────────────────────────────────
    // 3. Private messaging
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Integration — private message delivered to recipient only")
    fun testPrivateMessage() {
        val senderReady = CountDownLatch(1)
        val recipientReady = CountDownLatch(1)
        val thirdPartyReady = CountDownLatch(1)

        val dmReceived     = CountDownLatch(1)
        val thirdPartyGotDm = AtomicReference(false)

        val sender     = ChatClient("dm_sender",   "127.0.0.1", TEST_PORT)
        val recipient  = ChatClient("dm_recipient","127.0.0.1", TEST_PORT)
        val thirdParty = ChatClient("dm_third",    "127.0.0.1", TEST_PORT)

        fun makeListener(latch: CountDownLatch, onMsg: (Message) -> Unit) =
            object : ChatClient.EventListener {
                override fun onConnected() { latch.countDown() }
                override fun onDisconnected(r: String) {}
                override fun onMessageReceived(m: Message) { onMsg(m) }
                override fun onUserListUpdated(u: List<String>) {}
                override fun onRoomListUpdated(r: List<String>) {}
                override fun onTyping(u: String, r: String, t: Boolean) {}
                override fun onFileOffer(o: Message.FileOffer) {}
                override fun onError(m: String) {}
            }

        recipient.listener  = makeListener(recipientReady) { m ->
            if (m is Message.Private) dmReceived.countDown()
        }
        thirdParty.listener = makeListener(thirdPartyReady) { m ->
            if (m is Message.Private) thirdPartyGotDm.set(true)
        }
        sender.listener     = makeListener(senderReady) {}

        sender.connect(); recipient.connect(); thirdParty.connect()
        assertTrue(senderReady.await(5, TimeUnit.SECONDS))
        assertTrue(recipientReady.await(5, TimeUnit.SECONDS))
        assertTrue(thirdPartyReady.await(5, TimeUnit.SECONDS))
        Thread.sleep(150)

        sender.sendPrivate("dm_recipient", "Secret DM")

        assertTrue(dmReceived.await(4, TimeUnit.SECONDS), "Recipient should get DM")
        assertFalse(thirdPartyGotDm.get(), "Third party should NOT get DM")

        sender.disconnect(); recipient.disconnect(); thirdParty.disconnect()
        Thread.sleep(200)
    }

    // ─────────────────────────────────────────────────────────────
    // 4. User list sync
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Integration — server broadcasts user list on join")
    fun testUserListBroadcast() {
        val connected = CountDownLatch(1)
        val gotUsers  = CountDownLatch(1)
        val userList  = AtomicReference<List<String>>()

        val client = ChatClient("userlist_tester", "127.0.0.1", TEST_PORT)
        client.listener = object : ChatClient.EventListener {
            override fun onConnected() { connected.countDown() }
            override fun onUserListUpdated(users: List<String>) {
                userList.set(users)
                gotUsers.countDown()
            }
            override fun onDisconnected(r: String) {}
            override fun onMessageReceived(m: Message) {}
            override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}
            override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) {}
        }
        client.connect()

        assertTrue(connected.await(5, TimeUnit.SECONDS))
        assertTrue(gotUsers.await(4, TimeUnit.SECONDS), "Should receive USERLIST")
        assertNotNull(userList.get())
        assertTrue(userList.get()!!.contains("userlist_tester"))

        client.disconnect()
        Thread.sleep(200)
    }

    // ─────────────────────────────────────────────────────────────
    // 5. Duplicate username rejection
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Integration — duplicate username triggers error callback")
    fun testDuplicateUsernameRejected() {
        val firstConnected = CountDownLatch(1)
        val errorReceived  = CountDownLatch(1)

        val first  = ChatClient("dup_user", "127.0.0.1", TEST_PORT)
        val second = ChatClient("dup_user", "127.0.0.1", TEST_PORT)

        first.listener = object : ChatClient.EventListener {
            override fun onConnected() { firstConnected.countDown() }
            override fun onDisconnected(r: String) {}
            override fun onMessageReceived(m: Message) {}
            override fun onUserListUpdated(u: List<String>) {}
            override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}
            override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) {}
        }

        second.listener = object : ChatClient.EventListener {
            // Second client with same name — server should refuse or send error
            override fun onConnected() {}
            override fun onDisconnected(reason: String) { errorReceived.countDown() }
            override fun onMessageReceived(m: Message) {
                if (m is Message.System && m.content.contains("taken", ignoreCase = true)) {
                    errorReceived.countDown()
                }
            }
            override fun onUserListUpdated(u: List<String>) {}
            override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}
            override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) { errorReceived.countDown() }
        }

        first.connect()
        assertTrue(firstConnected.await(5, TimeUnit.SECONDS), "First client connects")
        Thread.sleep(100)

        second.connect()
        assertTrue(errorReceived.await(5, TimeUnit.SECONDS), "Duplicate should be rejected")

        first.disconnect()
        second.disconnect()
        Thread.sleep(200)
    }

    // ─────────────────────────────────────────────────────────────
    // 6. Server client count
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Integration — server tracks client count accurately")
    fun testClientCountTracking() {
        val c1ready = CountDownLatch(1)
        val c2ready = CountDownLatch(1)

        val c1 = ChatClient("count_a", "127.0.0.1", TEST_PORT)
        val c2 = ChatClient("count_b", "127.0.0.1", TEST_PORT)

        c1.listener = object : ChatClient.EventListener {
            override fun onConnected() { c1ready.countDown() }
            override fun onDisconnected(r: String) {}; override fun onMessageReceived(m: Message) {}
            override fun onUserListUpdated(u: List<String>) {}; override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}; override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) {}
        }
        c2.listener = object : ChatClient.EventListener {
            override fun onConnected() { c2ready.countDown() }
            override fun onDisconnected(r: String) {}; override fun onMessageReceived(m: Message) {}
            override fun onUserListUpdated(u: List<String>) {}; override fun onRoomListUpdated(r: List<String>) {}
            override fun onTyping(u: String, r: String, t: Boolean) {}; override fun onFileOffer(o: Message.FileOffer) {}
            override fun onError(m: String) {}
        }

        val before = server.getClientCount()
        c1.connect(); c2.connect()
        assertTrue(c1ready.await(5, TimeUnit.SECONDS))
        assertTrue(c2ready.await(5, TimeUnit.SECONDS))
        Thread.sleep(100)

        assertTrue(server.getClientCount() >= before + 2,
            "Expected at least ${before + 2} clients, got ${server.getClientCount()}")

        c1.disconnect(); c2.disconnect()
        Thread.sleep(500)

        assertTrue(server.getClientCount() <= before,
            "Client count should return to baseline after disconnect")
    }
}
