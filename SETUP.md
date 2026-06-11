# LanChat — Setup Guide

## Prerequisites

| Requirement | Version | Check |
|-------------|---------|-------|
| Java JDK    | 17 or 21 | `java -version` |
| JavaFX      | 11–21   | bundled or via OpenJFX |
| Gradle      | 8.x     | `./gradlew --version` |

---

## Option A — Run the pre-built JAR (quickest)

```bash
# Linux / macOS
java --module-path /usr/share/openjfx/lib \
     --add-modules javafx.controls,javafx.fxml,javafx.graphics,javafx.media \
     -jar build/libs/LanChat-1.0.0.jar

# Or use the provided script:
./run-client.sh         # GUI client
./run-server.sh 9000    # headless server on port 9000
```

```bat
REM Windows — run-client.bat
run-client.bat
run-server.bat 9000
```

---

## Option B — Build from Source

### 1. Install Java 17 or 21

**Ubuntu / Debian**
```bash
sudo apt-get install openjdk-21-jdk openjfx
```

**macOS (Homebrew)**
```bash
brew install openjdk@21
brew install --cask temurin21
# JavaFX is included with Temurin 21 on macOS
```

**Windows**
- Download [Eclipse Temurin 21](https://adoptium.net) (Full JDK with JavaFX)
- Or: install [OpenJDK 21](https://jdk.java.net/21/) and download JavaFX SDK from [gluonhq.com](https://gluonhq.com/products/javafx/)

### 2. Build the project

```bash
cd LanChat

# Linux / macOS
./gradlew clean build

# Windows
gradlew.bat clean build
```

> The build produces `build/libs/LanChat-1.0.0.jar`

### 3. Run

```bash
./gradlew run                           # GUI (auto-launches login screen)
./gradlew run --args="--server"         # Headless server (default port 9000)
./gradlew run --args="--server --port 9999"  # Custom port
./gradlew run --args="--version"        # Print version
```

---

## Multi-machine LAN Setup

```
┌─────────────────────┐     ┌─────────────────────┐     ┌─────────────────────┐
│  Machine A          │     │  Machine B           │     │  Machine C          │
│  192.168.1.10       │◄────│  192.168.1.20        │────►│  192.168.1.30       │
│  [Server + Client]  │     │  [Client]            │     │  [Client]           │
└─────────────────────┘     └─────────────────────┘     └─────────────────────┘
        TCP:9000                                                (same network)
        UDP:9001 (discovery)
```

**Step 1 — Start the server on Machine A**
```bash
./run-server.sh       # or via Gradle: ./gradlew run --args="--server"
```

**Step 2 — Launch clients on B, C, …**
```bash
./run-client.sh
```
- Select **"Join existing server"**
- Click **"⟳ Auto-Discover"** — the app will find Machine A automatically via UDP broadcast
- Or type `192.168.1.10` manually
- Enter your username → Connect

---

## Firewall Configuration

Allow these ports through your firewall:

| Port | Protocol | Purpose |
|------|----------|---------|
| 9000 | TCP | Main chat traffic |
| 9001 | UDP | Server auto-discovery |
| 9002 | TCP | File transfers (dynamic) |

**Linux (UFW)**
```bash
sudo ufw allow 9000/tcp
sudo ufw allow 9001/udp
sudo ufw allow 9002/tcp
```

**Windows (PowerShell — run as Administrator)**
```powershell
New-NetFirewallRule -DisplayName "LanChat TCP"  -Direction Inbound -Protocol TCP -LocalPort 9000,9002 -Action Allow
New-NetFirewallRule -DisplayName "LanChat UDP"  -Direction Inbound -Protocol UDP -LocalPort 9001    -Action Allow
```

**macOS**
```bash
# macOS will prompt automatically when LanChat first tries to listen
# Accept the dialog or add rules via System Preferences → Security → Firewall
```

---

## Running Tests

```bash
# All tests (unit + integration)
./gradlew test

# Or directly with the standalone JUnit runner:
java -jar /usr/share/java/junit-platform-console-standalone-1.9.1.jar \
  --classpath build/libs/LanChat-1.0.0.jar:build/libs/LanChat-tests.jar \
  --scan-classpath
```

---

## Headless Server — Systemd Service (Linux)

```ini
# /etc/systemd/system/lanchat.service
[Unit]
Description=LanChat LAN Chat Server
After=network.target

[Service]
Type=simple
User=lanchat
WorkingDirectory=/opt/lanchat
ExecStart=/usr/bin/java -jar /opt/lanchat/LanChat-1.0.0.jar --server --port 9000
Restart=on-failure
RestartSec=5

[Install]
WantedBy=multi-user.target
```

```bash
sudo systemctl daemon-reload
sudo systemctl enable lanchat
sudo systemctl start lanchat
sudo systemctl status lanchat
```

---

## Troubleshooting

| Problem | Solution |
|---------|----------|
| `No module javafx.controls` | Install OpenJFX: `sudo apt install openjfx` |
| Auto-Discover finds nothing | Check firewall — UDP 9001 must be open |
| `Address already in use` | Change port in Constants.kt or use `--port <n>` |
| Username taken | Pick a different username |
| File transfer fails | Check firewall for TCP port 9002 |
| Log files location | `LanChat/logs/lanchat-YYYY-MM-DD.log` |
| Chat history location | `LanChat/history/<room>.txt` |
| Received files location | `LanChat/downloads/` |

---

## Configuration (Constants.kt)

Edit `src/main/kotlin/com/lanchat/utils/Constants.kt` and rebuild:

```kotlin
const val TCP_PORT = 9000          // change the port
const val MAX_CLIENTS = 50         // server capacity
const val MAX_FILE_SIZE_BYTES = 100L * 1024 * 1024   // 100MB limit
const val PING_INTERVAL_MS = 15000L                   // heartbeat frequency
```
