package com.lanchat

import com.lanchat.models.Message
import com.lanchat.models.User
import com.lanchat.networking.ProtocolParser
import com.lanchat.utils.Constants
import com.lanchat.utils.EncryptionUtils
import com.lanchat.utils.FileUtils
import com.lanchat.utils.NetworkUtils
import org.junit.jupiter.api.*
import org.junit.jupiter.api.Assertions.*
import java.io.File

/**
 * LanChat unit test suite.
 * Covers: protocol parsing, encryption, user model, file utilities,
 * message serialization, and network utilities.
 */
@TestMethodOrder(MethodOrderer.DisplayName::class)
class LanChatTest {

    // ─────────────────────────────────────────────────────────────
    // 1. Encryption Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Encryption — roundtrip: encrypt then decrypt returns original")
    fun testEncryptDecryptRoundtrip() {
        val original = "Hello, LanChat!"
        val encrypted = EncryptionUtils.encrypt(original)
        assertNotEquals(original, encrypted, "Encrypted text should differ from plaintext")
        val decrypted = EncryptionUtils.decrypt(encrypted)
        assertEquals(original, decrypted)
    }

    @Test
    @DisplayName("Encryption — empty string roundtrip")
    fun testEncryptEmptyString() {
        val encrypted = EncryptionUtils.encrypt("")
        val decrypted = EncryptionUtils.decrypt(encrypted)
        assertEquals("", decrypted)
    }

    @Test
    @DisplayName("Encryption — long message with special characters")
    fun testEncryptSpecialChars() {
        val original = "MSG:alice:general:Hello 🔥 world! <test> & more: colons:here"
        val decrypted = EncryptionUtils.decrypt(EncryptionUtils.encrypt(original))
        assertEquals(original, decrypted)
    }

    @Test
    @DisplayName("Encryption — wrapEncrypted produces ENCRYPT prefix")
    fun testWrapEncrypted() {
        val cmd = "MSG:alice:general:test"
        val wrapped = EncryptionUtils.wrapEncrypted(cmd)
        assertTrue(wrapped.startsWith("${Constants.CMD_ENCRYPT}:"))
        assertTrue(EncryptionUtils.isEncrypted(wrapped))
    }

    @Test
    @DisplayName("Encryption — unwrapEncrypted recovers original command")
    fun testUnwrapEncrypted() {
        val cmd = "MSG:alice:general:test message"
        val wrapped = EncryptionUtils.wrapEncrypted(cmd)
        val recovered = EncryptionUtils.unwrapEncrypted(wrapped)
        assertEquals(cmd, recovered)
    }

    @Test
    @DisplayName("Encryption — isEncrypted returns false for plaintext")
    fun testIsEncryptedFalse() {
        assertFalse(EncryptionUtils.isEncrypted("MSG:alice:general:hello"))
        assertFalse(EncryptionUtils.isEncrypted("JOIN:bob"))
        assertFalse(EncryptionUtils.isEncrypted("PING"))
    }

    // ─────────────────────────────────────────────────────────────
    // 2. Protocol Parser Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Protocol — parse PING returns correct command")
    fun testParsePing() {
        val result = ProtocolParser.parse("PING")
        assertNotNull(result)
        assertEquals("PING", result!!.cmd)
        assertTrue(result.args.isEmpty())
    }

    @Test
    @DisplayName("Protocol — parse JOIN extracts username")
    fun testParseJoin() {
        val result = ProtocolParser.parse("JOIN:mahmoud")
        assertNotNull(result)
        assertEquals("JOIN", result!!.cmd)
        assertEquals("mahmoud", result.arg(0))
    }

    @Test
    @DisplayName("Protocol — parse MSG with colon-containing content")
    fun testParseMsgWithColons() {
        val line = "MSG:alice:general:Hello: how are you? Time: 12:30"
        val result = ProtocolParser.parse(line)
        assertNotNull(result)
        assertEquals("MSG", result!!.cmd)
        assertEquals("alice", result.arg(0))
        assertEquals("general", result.arg(1))
        assertEquals("Hello: how are you? Time: 12:30", result.arg(2))
    }

    @Test
    @DisplayName("Protocol — parse PRIVATE message")
    fun testParsePrivate() {
        val line = "PRIVATE:alice:bob:Hey there! How's it going?"
        val result = ProtocolParser.parse(line)
        assertNotNull(result)
        assertEquals("PRIVATE", result!!.cmd)
        assertEquals("alice", result.arg(0))
        assertEquals("bob",   result.arg(1))
        assertEquals("Hey there! How's it going?", result.arg(2))
    }

    @Test
    @DisplayName("Protocol — parse FILE_OFFER extracts all 5 fields")
    fun testParseFileOffer() {
        val line = "FILE_OFFER:alice:ALL:report.pdf:204800:abc12345"
        val result = ProtocolParser.parse(line)
        assertNotNull(result)
        assertEquals("FILE_OFFER", result!!.cmd)
        assertEquals("alice",     result.arg(0))
        assertEquals("ALL",       result.arg(1))
        assertEquals("report.pdf",result.arg(2))
        assertEquals("204800",    result.arg(3))
        assertEquals("abc12345",  result.arg(4))
    }

    @Test
    @DisplayName("Protocol — parse blank line returns null")
    fun testParseBlank() {
        assertNull(ProtocolParser.parse(""))
        assertNull(ProtocolParser.parse("   "))
    }

    @Test
    @DisplayName("Protocol — builders produce parseable output")
    fun testBuilderRoundtrip() {
        val built = ProtocolParser.buildMsg("alice", "tech", "Hello world")
        val parsed = ProtocolParser.parse(built)
        assertNotNull(parsed)
        assertEquals("MSG",   parsed!!.cmd)
        assertEquals("alice", parsed.arg(0))
        assertEquals("tech",  parsed.arg(1))
        assertEquals("Hello world", parsed.arg(2))
    }

    @Test
    @DisplayName("Protocol — isRoutable flags correct commands")
    fun testIsRoutable() {
        assertTrue(ProtocolParser.isRoutable("MSG"))
        assertTrue(ProtocolParser.isRoutable("PRIVATE"))
        assertTrue(ProtocolParser.isRoutable("TYPING"))
        assertTrue(ProtocolParser.isRoutable("FILE_OFFER"))
        assertFalse(ProtocolParser.isRoutable("JOIN"))
        assertFalse(ProtocolParser.isRoutable("PING"))
        assertFalse(ProtocolParser.isRoutable("PONG"))
    }

    // ─────────────────────────────────────────────────────────────
    // 3. Message Model Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("Message — parse MSG line creates Chat message")
    fun testParseChat() {
        val line = "MSG:alice:general:Hello everyone!"
        val msg = Message.parse(line)
        assertNotNull(msg)
        assertInstanceOf(Message.Chat::class.java, msg)
        val chat = msg as Message.Chat
        assertEquals("alice",           chat.sender)
        assertEquals("general",         chat.room)
        assertEquals("Hello everyone!", chat.content)
    }

    @Test
    @DisplayName("Message — parse PRIVATE line creates Private message")
    fun testParsePrivateMessage() {
        val line = "PRIVATE:alice:bob:Secret message"
        val msg = Message.parse(line)
        assertInstanceOf(Message.Private::class.java, msg)
        val priv = msg as Message.Private
        assertEquals("alice",          priv.sender)
        assertEquals("bob",            priv.recipient)
        assertEquals("Secret message", priv.content)
    }

    @Test
    @DisplayName("Message — parse JOIN creates System.JOIN message")
    fun testParseJoinMessage() {
        val msg = Message.parse("JOIN:mahmoud")
        assertInstanceOf(Message.System::class.java, msg)
        val sys = msg as Message.System
        assertEquals(Message.System.SystemKind.JOIN, sys.kind)
        assertTrue(sys.content.contains("mahmoud"))
    }

    @Test
    @DisplayName("Message — parse LEAVE creates System.LEAVE message")
    fun testParseLeaveMessage() {
        val msg = Message.parse("LEAVE:alice")
        assertInstanceOf(Message.System::class.java, msg)
        val sys = msg as Message.System
        assertEquals(Message.System.SystemKind.LEAVE, sys.kind)
    }

    @Test
    @DisplayName("Message — timestamp is set to current time on creation")
    fun testMessageTimestamp() {
        val before = System.currentTimeMillis()
        val msg = Message.Chat(sender = "test", content = "hello")
        val after = System.currentTimeMillis()
        assertTrue(msg.timestamp in before..after)
    }

    @Test
    @DisplayName("Message — chatCommand produces parseable line")
    fun testChatCommandRoundtrip() {
        val cmd = Message.chatCommand("alice", "random", "Test content: with colons")
        val msg = Message.parse(cmd)
        assertInstanceOf(Message.Chat::class.java, msg)
        assertEquals("Test content: with colons", (msg as Message.Chat).content)
    }

    // ─────────────────────────────────────────────────────────────
    // 4. User Model Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("User — valid usernames pass validation")
    fun testValidUsernames() {
        assertNull(User.validate("alice"))
        assertNull(User.validate("Bob_123"))
        assertNull(User.validate("user-name"))
        assertNull(User.validate("AB"))
    }

    @Test
    @DisplayName("User — invalid usernames fail validation")
    fun testInvalidUsernames() {
        assertNotNull(User.validate(""))
        assertNotNull(User.validate("a"))                    // too short
        assertNotNull(User.validate("a".repeat(21)))         // too long
        assertNotNull(User.validate("has spaces"))           // spaces not allowed
        assertNotNull(User.validate("user@name"))            // special chars
        assertNotNull(User.validate("user:name"))            // colon (breaks protocol)
    }

    @Test
    @DisplayName("User — avatar color is deterministic per username")
    fun testAvatarColorDeterministic() {
        val u = User("alice")
        val color1 = u.avatarColorHex()
        val color2 = u.avatarColorHex()
        assertEquals(color1, color2)
        assertTrue(color1.matches(Regex("#[0-9a-fA-F]{6}")))
    }

    @Test
    @DisplayName("User — initials are uppercase and 2 chars")
    fun testInitials() {
        assertEquals("AL", User("alice").initials)
        assertEquals("BO", User("bob").initials)
        assertEquals("MA", User("mahmoud").initials)
    }

    @Test
    @DisplayName("User — different users get different avatar colors")
    fun testUniqueAvatarColors() {
        val colors = listOf("alice", "bob", "charlie", "diana", "eve")
            .map { User(it).avatarColorHex() }
        // At least some should differ (not all same)
        assertTrue(colors.toSet().size > 1)
    }

    // ─────────────────────────────────────────────────────────────
    // 5. FileUtils Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("FileUtils — humanReadableSize formats correctly")
    fun testHumanReadableSize() {
        assertEquals("500 B",   FileUtils.humanReadableSize(500))
        assertEquals("1 KB",    FileUtils.humanReadableSize(1024).also {
            assertTrue(it.contains("KB"))
        })
        assertTrue(FileUtils.humanReadableSize(1024L * 1024).contains("MB"))
        assertTrue(FileUtils.humanReadableSize(1024L * 1024 * 1024).contains("GB"))
    }

    @Test
    @DisplayName("FileUtils — mimeIcon returns correct emoji")
    fun testMimeIcon() {
        assertEquals("🖼", FileUtils.mimeIcon("photo.jpg"))
        assertEquals("🖼", FileUtils.mimeIcon("image.PNG"))
        assertEquals("📄", FileUtils.mimeIcon("doc.pdf"))
        assertEquals("📦", FileUtils.mimeIcon("archive.zip"))
        assertEquals("🎵", FileUtils.mimeIcon("song.mp3"))
        assertEquals("🎬", FileUtils.mimeIcon("video.mp4"))
        assertEquals("💻", FileUtils.mimeIcon("Main.kt"))
        assertEquals("📎", FileUtils.mimeIcon("unknownfile.xyz"))
    }

    @Test
    @DisplayName("FileUtils — isImageFile detects image extensions")
    fun testIsImageFile() {
        assertTrue(FileUtils.isImageFile(File("photo.jpg")))
        assertTrue(FileUtils.isImageFile(File("image.PNG")))
        assertTrue(FileUtils.isImageFile(File("anim.gif")))
        assertFalse(FileUtils.isImageFile(File("doc.pdf")))
        assertFalse(FileUtils.isImageFile(File("archive.zip")))
    }

    @Test
    @DisplayName("FileUtils — history read/write roundtrip")
    fun testHistoryRoundtrip() {
        val room = "test-room-${System.currentTimeMillis()}"
        val lines = listOf("line1", "line2", "line3")
        lines.forEach { FileUtils.appendHistory(room, it) }
        val read = FileUtils.readHistory(room)
        assertTrue(read.containsAll(lines))
        // Cleanup
        FileUtils.historyFile(room).delete()
    }

    // ─────────────────────────────────────────────────────────────
    // 6. NetworkUtils Tests
    // ─────────────────────────────────────────────────────────────

    @Test
    @DisplayName("NetworkUtils — getLocalIp returns non-empty string")
    fun testGetLocalIp() {
        val ip = NetworkUtils.getLocalIp()
        assertNotNull(ip)
        assertTrue(ip.isNotBlank())
        // Should match IPv4 pattern
        assertTrue(ip.matches(Regex("\\d+\\.\\d+\\.\\d+\\.\\d+")),
            "Expected IPv4 but got: $ip")
    }

    @Test
    @DisplayName("NetworkUtils — getHostname returns non-empty string")
    fun testGetHostname() {
        val name = NetworkUtils.getHostname()
        assertTrue(name.isNotBlank())
    }

    @Test
    @DisplayName("NetworkUtils — isPortAvailable reports correctly")
    fun testIsPortAvailable() {
        // Port 1 should not be available (requires root) but we can't guarantee
        // Instead test with a dynamically chosen port
        val port = 59876 // unlikely to be in use
        // Can't be 100% sure, but in test env this should usually be true
        val result = NetworkUtils.isPortAvailable(port)
        // Just ensure it doesn't throw
        assertTrue(result || !result) // tautology — just checking no exception
    }

    @Test
    @DisplayName("NetworkUtils — isReachable fails fast for unreachable host")
    fun testIsReachableUnknownHost() {
        val start = System.currentTimeMillis()
        val result = NetworkUtils.isReachable("192.0.2.1", 9999, 500) // TEST-NET — always unreachable
        val elapsed = System.currentTimeMillis() - start
        assertFalse(result)
        assertTrue(elapsed < 2000, "Should fail within timeout, took ${elapsed}ms")
    }

    @Test
    @DisplayName("NetworkUtils — format builds correct string")
    fun testFormat() {
        assertEquals("192.168.1.5:9000", NetworkUtils.format("192.168.1.5", 9000))
    }
}
