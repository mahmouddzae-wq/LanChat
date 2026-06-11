# LanChat — Architecture & Design

## Overview

LanChat is a client-server LAN messenger built on plain Java sockets.
No external messaging framework (Netty, gRPC, etc.) is used — every byte
on the wire is directly controlled, making this an excellent demonstration
of low-level networking.

---

## System Diagram

```
┌──────────────────────────────────────────────────────────────────┐
│                        LAN (Wi-Fi / Ethernet)                    │
│                                                                  │
│  ┌─────────────────────────┐   UDP broadcast   ┌─────────────┐  │
│  │      ChatServer         │◄──────────────────│  UdpDisc.   │  │
│  │  (one per network)      │   PONG: ip:port   │  (client)   │  │
│  │                         │                   └─────────────┘  │
│  │  ServerSocket:9000      │                                     │
│  │  ┌───────────────────┐  │   TCP:9000   ┌──────────────────┐  │
│  │  │ ClientHandler #1  │◄─┼──────────────│   ChatClient     │  │
│  │  │ (thread)          │  │              │   + ChatUI (JFX) │  │
│  │  ├───────────────────┤  │   TCP:9000   └──────────────────┘  │
│  │  │ ClientHandler #2  │◄─┼──────────────────────┐             │
│  │  │ (thread)          │  │              ┌────────┴──────────┐  │
│  │  ├───────────────────┤  │              │   ChatClient      │  │
│  │  │ ClientHandler #N  │  │              │   + ChatUI (JFX)  │  │
│  │  └───────────────────┘  │              └───────────────────┘  │
│  │                         │                                     │
│  │  UDP:9001 (discovery)   │   File transfer: TCP (dynamic port) │
│  └─────────────────────────┘                                     │
└──────────────────────────────────────────────────────────────────┘
```

---

## Threading Model

```
Process
│
├── Main Thread ──────────────────────────────────────────────────────
│     JavaFX Application Thread
│     Handles all UI rendering and event handlers
│     All network results marshalled here via Platform.runLater()
│
├── Client-IO Thread ─────────────────────────────────────────────────
│     One per ChatClient instance
│     Blocking TCP reads in connectWithRetry() → receiveLoop()
│     Dispatches parsed messages to EventListener (on this thread)
│
├── Server-Accept Thread ─────────────────────────────────────────────
│     One per ChatServer
│     Blocks on serverSocket.accept()
│     Hands off each socket to a new ClientHandler via executor
│
├── ClientHandler-N Threads (server) ────────────────────────────────
│     One per connected client, managed by CachedThreadPool
│     Blocking read loop: handshake → dispatch → disconnect
│
├── Server-Ping Thread ───────────────────────────────────────────────
│     Sends PING every 15s; evicts dead connections
│
├── UDP-Discovery-Server Thread ──────────────────────────────────────
│     Listens for PING broadcasts, replies with PONG:port
│
├── UDP-Discovery-Client Thread ──────────────────────────────────────
│     Broadcasts PING, collects PONG responses
│
└── LanChat-Logger Thread ────────────────────────────────────────────
      Drains a LinkedBlockingQueue<LogEntry> to console + file
      Daemon thread — dies with the JVM
```

**Thread safety guarantees:**
- `ConcurrentHashMap` for client registry in `ChatServer`
- `CopyOnWriteArrayList` for room membership and history buffer
- `@Volatile` for connection flags (`running`, `connected`)
- All UI updates via `Platform.runLater()` (JavaFX threading contract)
- Logger uses `LinkedBlockingQueue` — lock-free producer, single consumer

---

## Wire Protocol

### Framing

Each message is a **UTF-8 text line terminated by `\n`**.  
Before being written to the socket it is **AES-128/CBC encrypted** and
Base64-encoded, wrapped as:

```
ENCRYPT:<base64_ciphertext>\n
```

The receiver decodes → decrypts → parses the inner command.

`PING` and `PONG` are sent as raw plaintext (no encryption) to keep
the heartbeat fast and encryption-independent.

### Command Reference

```
Direction   Command                              Meaning
────────────────────────────────────────────────────────────────────
C → S       JOIN:<username>                      Handshake: claim a name
C → S       MSG:<sender>:<room>:<content>        Broadcast chat message
C → S       PRIVATE:<from>:<to>:<content>        Direct message
C → S       TYPING:<username>:<room>             Typing started
C → S       STOP_TYPING:<username>               Typing stopped
C → S       FILE_OFFER:<f>:<t>:<name>:<sz>:<id> File transfer offer
C → S       FILE_ACCEPT:<id>:<port>              Accept (open recv socket)
C → S       FILE_REJECT:<id>                     Decline offer
C → S       FILE_DONE:<id>                       Transfer complete
C → S       ROOM_JOIN:<username>:<room>          Join a channel
C → S       REACT:<msgId>:<emoji>:<username>     Add emoji reaction
C → S       PING                                 Heartbeat probe
C → S       LEAVE:<username>                     Graceful disconnect

S → C       SERVER_MSG:<content>                 System notification
S → C       USERLIST:<u1,u2,...>                 Current online users
S → C       ROOM_LIST:<r1,r2,...>                Available rooms
S → C       JOIN:<username>                      Someone joined
S → C       LEAVE:<username>                     Someone left
S → C       PONG                                 Heartbeat reply
S → C       (any MSG, PRIVATE, TYPING, FILE_*)   Forwarded from sender
```

### State Machine (server-side per client)

```
  ACCEPTED
     │ (TCP connection received)
     ▼
  HANDSHAKE ──────────────────────────────────────────────► DROPPED
     │ (JOIN:username received, name valid + unique)          (timeout / bad name / dupe)
     ▼
  ACTIVE ─────────────────────────────────────────────────► DISCONNECTED
     │ (message loop running)                                 (client sends LEAVE / read EOF)
     │
     │  MSG → broadcast
     │  PRIVATE → route to target
     │  TYPING → broadcast (excluding sender)
     │  FILE_OFFER → route or broadcast
     │  PING → PONG
     │  LEAVE → cleanup
     ▼
  CLEANUP
     │ remove from registry, broadcast LEAVE + USERLIST
     ▼
  DONE
```

---

## Encryption Design

```
Plaintext command:   "MSG:alice:general:Hello world"
         │
         ▼  AES-128/CBC, key=LanChatAES128Key, static IV
Ciphertext bytes:    [0xA3 0x4F 0x12 ...]
         │
         ▼  Base64 encode
Wire string:         "ENCRYPT:o08SxKN3..."
         │
         ▼  append \n
Sent to socket:      "ENCRYPT:o08SxKN3...\n"
```

**Limitations of current design:**
- Static IV (should be random per-message for full IND-CPA security)
- Shared static key (should use ECDH key exchange per session)

**Production upgrade path:**
1. At handshake, exchange ephemeral Curve25519 public keys
2. Derive session key via ECDH + HKDF
3. Generate random 16-byte IV per message (prepend to ciphertext)
4. Use AES-256-GCM for authenticated encryption

---

## File Transfer Protocol

```
Sender                              Receiver
  │                                    │
  │── FILE_OFFER:alice:bob:f.pdf:... ─►│
  │                                    │  (user confirms in UI)
  │◄── FILE_ACCEPT:<id>:<port> ────────│  (receiver opens ServerSocket on free port)
  │                                    │
  │── TCP connect to receiver:port ───►│
  │── [file bytes streamed] ──────────►│
  │                                    │  (receiver saves to LanChat/downloads/)
  │── FILE_DONE:<id> ─────────────────►│
  │                                    │  (UI shows "Download complete")
```

The file transfer uses a **dedicated side-channel TCP connection** (separate
from the main chat socket) to avoid blocking the chat stream during large
transfers. The receiver binds on an ephemeral port (`ServerSocket(0)`) and
advertises it in `FILE_ACCEPT`.

---

## UI Architecture

```
ChatUI (Application)
│
├── showLoginScreen()    ← JavaFX Scene 1
│     VBox card
│     ├── Mode toggle (host / join)
│     ├── Auto-discover button → UdpDiscovery.discoverAsync()
│     └── Connect button → launchClient() + [optional] startServer()
│
└── showChatScreen()     ← JavaFX Scene 2
      BorderPane root
      ├── LEFT:  HBox(serverStrip, sidebar)
      │            serverStrip: 72px icon column
      │            sidebar:     rooms ListView + DMs ListView + status bar
      ├── CENTER: BorderPane(contentArea)
      │            TOP:    channel header bar
      │            CENTER: chatListView (custom MessageCell per message type)
      │            BOTTOM: input area (attach + TextArea + emoji + send)
      └── RIGHT:  usersPanel (online users ListView, UserCell)

Custom ListCell types:
  RoomCell    → sidebar channel / DM entries
  UserCell    → right-panel user avatars with status dot
  MessageCell → Chat bubble / Private bubble / System notice
```

---

## Package Dependency Graph

```
Main.kt
  └── client.ChatUI
        ├── client.ChatClient
        │     └── networking.TcpManager
        │     └── networking.UdpDiscovery
        ├── server.ChatServer
        │     └── server.ClientHandler
        │           └── networking.TcpManager
        │           └── (server back-ref for broadcast)
        └── models.{Message, User}

Shared by all:
  utils.{Constants, Logger, EncryptionUtils, FileUtils, NetworkUtils, AppSettings}
  networking.{ProtocolParser, FileTransferManager}
```

No circular dependencies. All utility packages are leaves.

---

## Scalability Notes

| Dimension | Current limit | How to scale |
|-----------|--------------|--------------|
| Clients | 50 (MAX_CLIENTS) | Increase constant; switch to NIO selector for 1000+ |
| Throughput | ~1000 msg/s | NIO + ring buffer (e.g., Disruptor) |
| History | 500 lines in-memory | Replace with SQLite via JDBC |
| File size | 100 MB | Add chunked resumable transfer + checksum |
| Rooms | Unlimited (in-memory list) | Persist room state to disk / DB |
| Discovery | UDP broadcast (subnet only) | Add multicast or mDNS for multi-subnet |
| Security | Shared AES key | ECDH key exchange at handshake |
