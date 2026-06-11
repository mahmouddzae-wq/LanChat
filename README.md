# ◈ LanChat — Local Network Chat Application

> A real-time, LAN-only chat system inspired by Discord/Slack.  
> **No internet required** — works entirely within your Wi-Fi or Ethernet network.

[![Kotlin](https://img.shields.io/badge/Kotlin-1.9.21-7F52FF?logo=kotlin)](https://kotlinlang.org)
[![JavaFX](https://img.shields.io/badge/JavaFX-21-blue)](https://openjfx.io)
[![License](https://img.shields.io/badge/License-MIT-green)](LICENSE)

---

## 📸 UI Overview

```
┌───────────┬─────────────────┬───────────────────────────────┬────────────────┐
│ Server    │   Sidebar       │        Chat Area              │  Online Users  │
│ Strip     │                 │                               │                │
│  (72px)   │  # general      │  ◈ # general                  │  ONLINE — 3    │
│           │  # random       │  ─────────────────────────    │                │
│  ◈        │  # tech         │  Mahmoud  10:42               │  [M] Mahmoud   │
│           │                 │  ┌────────────────────────┐   │  [A] Alice     │
│  +        │  ◎ Alice        │  │ Hey everyone!  🔥      │   │  [B] Bob       │
│           │  ◎ Bob          │  └────────────────────────┘   │                │
│           │                 │                               │                │
│           │  [●] Mahmoud    │  [+] [____Type here___] 😊 ➤  │                │
└───────────┴─────────────────┴───────────────────────────────┴────────────────┘
```

---

## ✨ Features

### Core
| Feature | Status |
|---------|--------|
| Real-time group chat | ✅ |
| Multiple rooms (#general, #random, #tech) | ✅ |
| Private / DM messaging | ✅ |
| File sharing (images, PDFs, ZIPs, etc.) | ✅ |
| Drag & drop file sharing | ✅ |
| Online user list | ✅ |
| Typing indicators | ✅ |
| Message timestamps | ✅ |
| Join / leave notifications | ✅ |

### Networking
| Feature | Status |
|---------|--------|
| TCP sockets for all chat traffic | ✅ |
| UDP broadcast auto-discovery | ✅ |
| AES-128 message encryption | ✅ |
| Multi-client server (up to 50) | ✅ |
| Auto-reconnect on drop | ✅ |
| Heartbeat / ping-pong | ✅ |
| Headless server mode | ✅ |

### UI
| Feature | Status |
|---------|--------|
| Dark mode (Discord-inspired) | ✅ |
| Color-coded user avatars | ✅ |
| Emoji picker | ✅ |
| Chat history persistence (per room) | ✅ |
| Structured logging (file + console) | ✅ |

---

## 🏗️ Architecture

```
src/main/kotlin/com/lanchat/
├── Main.kt                      ← Entry point (GUI or headless server)
│
├── models/
│   ├── Message.kt               ← Sealed class hierarchy for all message types
│   └── User.kt                  ← User data model + validation
│
├── networking/
│   ├── TcpManager.kt            ← Buffered TCP I/O + transparent encryption
│   └── UdpDiscovery.kt          ← UDP broadcast server discovery
│
├── server/
│   ├── ChatServer.kt            ← Main server (accept loop, broadcast, routing)
│   └── ClientHandler.kt         ← Per-client thread (handshake, dispatch)
│
├── client/
│   ├── ChatClient.kt            ← Client connection + event callbacks
│   └── ChatUI.kt                ← JavaFX UI (login screen + chat screen)
│
└── utils/
    ├── Constants.kt             ← All configuration constants
    ├── EncryptionUtils.kt       ← AES-128/CBC encryption
    ├── FileUtils.kt             ← File transfer + history persistence
    └── Logger.kt                ← Async thread-safe logger
```

### Communication Protocol

LanChat uses a simple line-based text protocol over TCP, with each message terminated by `\n`:

```
JOIN:<username>                          ← Client announces identity
MSG:<sender>:<room>:<content>            ← Broadcast chat message
PRIVATE:<from>:<to>:<content>            ← Direct message
TYPING:<username>:<room>                 ← Typing started
STOP_TYPING:<username>                   ← Typing stopped
FILE_OFFER:<from>:<to>:<name>:<sz>:<id>  ← File transfer offer
FILE_ACCEPT:<id>:<port>                  ← Receiver accepts
FILE_REJECT:<id>                         ← Receiver declines
FILE_DONE:<id>                           ← Transfer complete
USERLIST:<u1,u2,...>                     ← Server pushes user list
ROOM_LIST:<r1,r2,...>                    ← Server pushes room list
SERVER_MSG:<content>                     ← System notification
PING / PONG                              ← Heartbeat
LEAVE:<username>                         ← Disconnection notice
ENCRYPT:<base64_ciphertext>              ← Encrypted wrapper (default)
```

Every protocol line is wrapped with AES-128/CBC encryption before being sent over the wire:
```
Wire format: ENCRYPT:<base64(AES_CBC(inner_command))>\n
```

---

## 🚀 Setup & Running

### Prerequisites

| Tool | Version |
|------|---------|
| JDK | 17 or 21 |
| Kotlin | 1.9+ (bundled via Gradle) |
| Gradle | 8+ (via wrapper) |

### Quick Start

```bash
# Clone or unzip the project
cd LanChat

# Build
./gradlew build          # Linux / macOS
gradlew.bat build        # Windows

# Run GUI client
./gradlew run

# Run headless server only
./gradlew run --args="--server"

# Headless server on custom port
./gradlew run --args="--server --port 9999"

# Build fat JAR
./gradlew jar

# Run the JAR
java -jar build/libs/LanChat-1.0.0.jar
java -jar build/libs/LanChat-1.0.0.jar --server --port 9000
```

### Multi-machine Setup

**Machine A (server + client):**
1. Launch LanChat → click **"Host a new server"** → set username → Connect
2. Server starts automatically on the same machine

**Machine B, C, … (clients):**
1. Launch LanChat → click **"Join existing server"**
2. Either click **"⟳ Auto-Discover"** to find the server automatically
3. Or manually enter Machine A's IP address
4. Set your username → Connect

---

## 📁 Project Structure

```
LanChat/
├── build.gradle.kts             ← Gradle build (Kotlin DSL)
├── settings.gradle.kts
├── README.md
│
├── src/main/
│   ├── kotlin/com/lanchat/      ← All Kotlin source files
│   └── resources/
│       └── styles/
│           └── dark-theme.css   ← JavaFX dark theme
│
└── LanChat/                     ← Runtime output (created on first run)
    ├── downloads/               ← Received files
    ├── history/                 ← Persisted chat history per room
    └── logs/                    ← Daily log files
```

---

## 🔐 Security

- All TCP messages are wrapped with **AES-128/CBC** encryption by default
- The shared key (`LanChatAES128Key`) is embedded in the app — suitable for trusted LAN environments
- For production use, integrate **ECDH key exchange** at handshake time
- UDP discovery packets are unencrypted (only `LANCHAT_DISCOVERY_PING/PONG`)
- Maximum file size: **100 MB** per transfer

---

## ⚙️ Configuration

All tuneable parameters live in `Constants.kt`:

| Constant | Default | Description |
|----------|---------|-------------|
| `TCP_PORT` | 9000 | Main chat port |
| `UDP_PORT` | 9001 | Discovery broadcast port |
| `MAX_CLIENTS` | 50 | Max simultaneous users |
| `PING_INTERVAL_MS` | 15000 | Heartbeat interval |
| `MAX_FILE_SIZE_BYTES` | 100MB | File transfer limit |
| `MAX_HISTORY_MSGS` | 500 | Per-room history buffer |
| `MAX_RECONNECT_ATTEMPTS` | 5 | Auto-reconnect retries |

---

## 🧵 Threading Model

```
Main Thread          → JavaFX UI (renders messages, handles events)
Client-IO Thread     → TCP read loop (one per client connection)
UDP-Discovery-Server → Broadcasts pong responses (server side)
UDP-Discovery-Client → Scans for servers (client side)
Server-Accept Thread → Accepts new TCP connections
ClientHandler-N      → One thread per connected client (server side)
Server-Ping Thread   → Sends PING, evicts dead connections
LanChat-Logger       → Async log queue drainer
```

All inter-thread communication to the UI goes through `Platform.runLater()`.

---

## 🛠️ Extending LanChat

### Add a new message type
1. Add a case to the `Message` sealed class in `Message.kt`
2. Add a protocol constant to `Constants.kt`
3. Handle it in `ClientHandler.dispatch()` (server)
4. Handle it in `ChatClient.dispatch()` (client)
5. Render it in `ChatUI.MessageCell` (UI)

### Add authentication
- Extend the handshake in `ClientHandler` to require a password hash
- Add a password field to the login screen in `ChatUI.showLoginScreen()`

### Add chat rooms dynamically
- Server: maintain a room registry, persist to disk
- Client: send `ROOM_JOIN` command, server echoes to all
- UI: `showAddRoomDialog()` already plumbed

---

## 📝 License

MIT — free to use, modify, and distribute.

---

*Built with ♥ using Kotlin + JavaFX — demonstrating socket programming, multithreading, protocol design, and modern UI.*
