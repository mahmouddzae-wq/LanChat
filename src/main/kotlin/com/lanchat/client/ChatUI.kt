package com.lanchat.client

import com.lanchat.models.Message
import com.lanchat.models.User
import com.lanchat.networking.UdpDiscovery
import com.lanchat.server.ChatServer
import com.lanchat.utils.Constants
import com.lanchat.utils.FileUtils
import com.lanchat.utils.Logger
import javafx.application.Application
import javafx.application.Platform
import javafx.beans.property.SimpleBooleanProperty
import javafx.beans.property.SimpleStringProperty
import javafx.collections.FXCollections
import javafx.collections.ObservableList
import javafx.geometry.Insets
import javafx.geometry.Pos
import javafx.scene.Node
import javafx.scene.Scene
import javafx.scene.control.*
import javafx.scene.image.Image
import javafx.scene.image.ImageView
import javafx.scene.input.KeyCode
import javafx.scene.input.TransferMode
import javafx.scene.layout.*
import javafx.scene.paint.Color
import javafx.scene.shape.Circle
import javafx.scene.shape.Rectangle
import javafx.scene.text.Font
import javafx.scene.text.FontWeight
import javafx.stage.FileChooser
import javafx.stage.Stage
import javafx.stage.StageStyle
import java.io.File
import java.util.concurrent.atomic.AtomicBoolean
import kotlin.concurrent.thread

/**
 * Main JavaFX application — LanChat Desktop Client.
 *
 * Layout:
 *  ┌─────────────────────────────────────────────────────────────┐
 *  │  [Server Panel]   [Room/DM Panel]   [Chat Area]   [Users]  │
 *  │   72px              180px            flex          200px    │
 *  └─────────────────────────────────────────────────────────────┘
 *
 * Inspired by Discord's three-column layout with a dark industrial aesthetic.
 */
class ChatUI : Application() {

    private val TAG = "ChatUI"

    // ─── State ────────────────────────────────────────────────────
    private var client: ChatClient? = null
    private var server: ChatServer? = null
    private val isConnected   = SimpleBooleanProperty(false)
    private val currentRoom   = SimpleStringProperty(Constants.ROOM_GENERAL)
    private val currentDm     = SimpleStringProperty("")
    private val currentUser   = SimpleStringProperty("")
    private val typingText    = SimpleStringProperty("")
    private val onlineUsers:  ObservableList<String> = FXCollections.observableArrayList()
    private val rooms:        ObservableList<String> = FXCollections.observableArrayList(Constants.DEFAULT_ROOMS)

    // Per-room message lists (room/dm → messages)
    private val messageHistory = mutableMapOf<String, ObservableList<Message>>()
    private fun messagesFor(key: String) = messageHistory.getOrPut(key) { FXCollections.observableArrayList() }

    private var activeMessagesView: ListView<Message>? = null
    private var typingTimer: java.util.Timer? = null
    private var isCurrentlyTyping = false

    // ─── UI nodes ─────────────────────────────────────────────────
    private lateinit var primaryStage: Stage
    private lateinit var chatListView: ListView<Message>
    private lateinit var inputField: TextArea
    private lateinit var sendButton: Button
    private lateinit var roomListView: ListView<String>
    private lateinit var userListView: ListView<String>
    private lateinit var statusLabel: Label
    private lateinit var channelHeader: Label
    private lateinit var typingLabel: Label
    private lateinit var mainSplit: BorderPane
    private lateinit var contentArea: BorderPane

    // ─── Launch ───────────────────────────────────────────────────

    override fun start(stage: Stage) {
        primaryStage = stage
        FileUtils.ensureDirectories()
        showLoginScreen()
    }

    // ─────────────────────────────────────────────────────────────
    // SCREEN 1: Login / Connection Setup
    // ─────────────────────────────────────────────────────────────

    private fun showLoginScreen() {
        val root = StackPane()
        root.style = "-fx-background-color: #1e1f22;"

        // Background grid pattern
        val gridCanvas = createGridBackground()
        root.children.add(gridCanvas)

        val card = VBox(20.0)
        card.alignment = Pos.CENTER
        card.padding = Insets(40.0)
        card.maxWidth = 440.0
        card.style = """
            -fx-background-color: #2b2d31;
            -fx-background-radius: 16;
            -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.6), 30, 0, 0, 8);
        """.trimIndent()

        // Logo + title
        val titleBox = VBox(8.0).apply { alignment = Pos.CENTER }
        val logoLabel = Label("◈ LanChat")
        logoLabel.style = """
            -fx-font-size: 32px;
            -fx-font-weight: bold;
            -fx-text-fill: #5865f2;
            -fx-font-family: 'JetBrains Mono', 'Consolas', monospace;
        """.trimIndent()
        val subLabel = Label("Local Network Messenger  v${Constants.VERSION}")
        subLabel.style = "-fx-font-size: 12px; -fx-text-fill: #80848e;"
        titleBox.children.addAll(logoLabel, subLabel)

        val divider = Separator()
        divider.style = "-fx-background-color: #3d3f45;"

        // Username field
        val userField = styledTextField("Username", "Enter your display name…")

        // Connection mode
        val modeLabel = sectionLabel("Connection Mode")
        val modeToggle = ToggleGroup()
        val joinBtn   = RadioButton("Join existing server").apply {
            style = radioStyle(); toggleGroup = modeToggle; isSelected = true
        }
        val hostBtn   = RadioButton("Host a new server").apply {
            style = radioStyle(); toggleGroup = modeToggle
        }
        val modeBox   = HBox(20.0, joinBtn, hostBtn).apply { alignment = Pos.CENTER_LEFT }

        // Server address
        val addrLabel = sectionLabel("Server Address")
        val addrField = styledTextField("Server IP", "192.168.x.x  (or use Auto-Discover)")
        val discoverBtn = Button("⟳  Auto-Discover").apply {
            style = outlineButtonStyle()
            maxWidth = Double.MAX_VALUE
        }
        val discoverStatus = Label("").apply {
            style = "-fx-font-size: 11px; -fx-text-fill: #80848e;"
        }

        // Port
        val portLabel = sectionLabel("TCP Port")
        val portField = styledTextField("Port", "${Constants.TCP_PORT}")

        // Error label
        val errorLabel = Label("").apply {
            style = "-fx-text-fill: #f23f43; -fx-font-size: 12px;"
            isVisible = false
            maxWidth = Double.MAX_VALUE
        }

        // Connect button
        val connectBtn = Button("Connect  →").apply {
            style = primaryButtonStyle()
            maxWidth = Double.MAX_VALUE
            prefHeight = 44.0
        }

        // Wiring

        hostBtn.selectedProperty().addListener { _, _, hosting ->
            addrField.isDisable = hosting
            discoverBtn.isDisable = hosting
            addrLabel.isDisable = hosting
        }

        discoverBtn.setOnAction {
            discoverStatus.text = "Scanning network…"
            discoverStatus.style = "-fx-font-size: 11px; -fx-text-fill: #f0b232;"
            discoverBtn.isDisable = true
            ChatClient.discoverServers(
                onFound = { info ->
                    Platform.runLater {
                        addrField.text = info.ip
                        portField.text = info.port.toString()
                        discoverStatus.text = "✓ Found: ${info.ip}:${info.port}"
                        discoverStatus.style = "-fx-font-size: 11px; -fx-text-fill: #23a55a;"
                    }
                },
                onDone = { list ->
                    Platform.runLater {
                        discoverBtn.isDisable = false
                        if (list.isEmpty()) {
                            discoverStatus.text = "No servers found on this network"
                            discoverStatus.style = "-fx-font-size: 11px; -fx-text-fill: #f23f43;"
                        }
                    }
                }
            )
        }

        connectBtn.setOnAction {
            errorLabel.isVisible = false
            val uname = userField.text.trim()
            val error = User.validate(uname)
            if (error != null) {
                showError(errorLabel, error); return@setOnAction
            }
            val hosting = hostBtn.isSelected
            val port = portField.text.trim().toIntOrNull() ?: Constants.TCP_PORT
            val ip   = if (hosting) "localhost" else addrField.text.trim()

            if (!hosting && ip.isBlank()) {
                showError(errorLabel, "Please enter a server IP or use Auto-Discover")
                return@setOnAction
            }

            currentUser.set(uname)
            connectBtn.isDisable = true
            connectBtn.text = "Connecting…"

            if (hosting) {
                startServer(port)
                Thread.sleep(600) // let server boot
            }
            launchClient(uname, ip, port, errorLabel, connectBtn)
        }

        card.children.addAll(
            titleBox, divider, modeLabel, modeBox,
            addrLabel, addrField, discoverBtn, discoverStatus,
            portLabel, portField,
            sectionLabel("Identity"), userField,
            errorLabel, connectBtn
        )

        root.children.add(card)
        StackPane.setAlignment(card, Pos.CENTER)

        val scene = Scene(root, Constants.WINDOW_WIDTH, Constants.WINDOW_HEIGHT)
        scene.stylesheets.add(javaClass.getResource("/styles/dark-theme.css")?.toExternalForm() ?: "")
        primaryStage.scene = scene
        primaryStage.title = Constants.APP_NAME
        primaryStage.isResizable = true
        primaryStage.show()
    }

    // ─────────────────────────────────────────────────────────────
    // SCREEN 2: Main Chat Interface
    // ─────────────────────────────────────────────────────────────

    private fun showChatScreen() {
        val root = BorderPane()
        root.style = "-fx-background-color: #1e1f22;"

        // Left column 1: server icon strip (72px wide)
        val serverStrip = buildServerStrip()

        // Left column 2: rooms + DMs sidebar (180px)
        val sidebar = buildSidebar()

        // Center: chat area
        val center = buildChatArea()

        // Right: online users panel
        val usersPanel = buildUsersPanel()

        val leftStack = HBox(serverStrip, sidebar)

        root.left   = leftStack
        root.center = center
        root.right  = usersPanel

        val scene = Scene(root, Constants.WINDOW_WIDTH, Constants.WINDOW_HEIGHT)
        scene.stylesheets.add(javaClass.getResource("/styles/dark-theme.css")?.toExternalForm() ?: "")

        // Drag-and-drop file support
        scene.setOnDragOver { ev ->
            if (ev.dragboard.hasFiles() && isConnected.get()) {
                ev.acceptTransferModes(TransferMode.COPY)
            }
            ev.consume()
        }
        scene.setOnDragDropped { ev ->
            val files = ev.dragboard.files
            files.firstOrNull()?.let { handleFileShare(it) }
            ev.isDropCompleted = true
            ev.consume()
        }

        primaryStage.scene = scene
        primaryStage.title = "${Constants.APP_NAME} — ${currentUser.get()}"
    }

    // ─── Server icon strip ────────────────────────────────────────

    private fun buildServerStrip(): VBox {
        val strip = VBox(8.0)
        strip.alignment = Pos.TOP_CENTER
        strip.padding = Insets(12.0, 8.0, 12.0, 8.0)
        strip.prefWidth = 72.0
        strip.minWidth  = 72.0
        strip.style = "-fx-background-color: #1e1f22;"

        val homeIcon = serverIcon("◈", "#5865f2", selected = true)
        val Tooltip1 = Tooltip("LanChat")
        Tooltip.install(homeIcon, Tooltip1)

        val addIcon = serverIcon("+", "#313338")
        addIcon.style += "-fx-cursor: hand;"
        Tooltip.install(addIcon, Tooltip("Add Room"))
        addIcon.setOnMouseClicked { showAddRoomDialog() }

        strip.children.addAll(homeIcon, Separator().apply { style = "-fx-background-color: #3d3f45; -fx-padding: 4 0 4 0;" }, addIcon)
        return strip
    }

    private fun serverIcon(label: String, bg: String, selected: Boolean = false): StackPane {
        val circle = StackPane()
        circle.prefWidth  = 48.0
        circle.prefHeight = 48.0
        val borderRadius  = if (selected) "24" else "16"
        circle.style = """
            -fx-background-color: $bg;
            -fx-background-radius: $borderRadius;
            -fx-cursor: hand;
        """.trimIndent()
        val lbl = Label(label)
        lbl.style = "-fx-font-size: 18px; -fx-font-weight: bold; -fx-text-fill: #ffffff;"
        circle.children.add(lbl)
        return circle
    }

    // ─── Sidebar: rooms + DMs ─────────────────────────────────────

    private fun buildSidebar(): VBox {
        val sidebar = VBox()
        sidebar.prefWidth = Constants.SIDEBAR_WIDTH
        sidebar.minWidth  = Constants.SIDEBAR_WIDTH
        sidebar.style = "-fx-background-color: #2b2d31;"

        // Sidebar header
        val header = HBox()
        header.prefHeight = 48.0
        header.alignment = Pos.CENTER_LEFT
        header.padding = Insets(0.0, 12.0, 0.0, 16.0)
        header.style = "-fx-background-color: #2b2d31; -fx-border-color: #1e1f22; -fx-border-width: 0 0 1 0;"
        val serverName = Label("LanChat Server")
        serverName.style = "-fx-font-weight: bold; -fx-font-size: 14px; -fx-text-fill: #f2f3f5;"
        HBox.setHgrow(serverName, Priority.ALWAYS)
        val settingsBtn = Label("⚙").apply {
            style = "-fx-font-size: 16px; -fx-text-fill: #80848e; -fx-cursor: hand;"
            setOnMouseClicked { showSettingsDialog() }
        }
        header.children.addAll(serverName, settingsBtn)

        // Rooms section
        val roomsSection = buildSidebarSection("TEXT CHANNELS", rooms, isRoom = true)

        // DMs section
        val dmSection = buildSidebarSection("DIRECT MESSAGES", onlineUsers, isRoom = false)

        VBox.setVgrow(roomsSection, Priority.ALWAYS)
        sidebar.children.addAll(header, roomsSection, dmSection)

        // Status bar at bottom
        val statusBar = buildStatusBar()
        sidebar.children.add(statusBar)

        return sidebar
    }

    private fun buildSidebarSection(title: String, items: ObservableList<String>, isRoom: Boolean): VBox {
        val section = VBox(2.0)
        section.padding = Insets(8.0, 0.0, 4.0, 0.0)

        val titleLabel = Label(title)
        titleLabel.style = "-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #80848e; -fx-padding: 4 16 4 16;"

        val listView = ListView(items)
        listView.style = "-fx-background-color: transparent; -fx-border-color: transparent;"
        VBox.setVgrow(listView, Priority.ALWAYS)

        if (isRoom) {
            roomListView = listView
            listView.setCellFactory { RoomCell(isRoom = true) }
            listView.selectionModel.selectedItemProperty().addListener { _, _, room ->
                room?.let { switchToRoom(it) }
            }
            // Pre-select general
            listView.selectionModel.select(Constants.ROOM_GENERAL)
        } else {
            userListView = listView
            listView.setCellFactory { RoomCell(isRoom = false) }
            listView.selectionModel.selectedItemProperty().addListener { _, _, user ->
                user?.let { switchToDm(it) }
            }
        }

        section.children.addAll(titleLabel, listView)
        return section
    }

    private fun buildStatusBar(): HBox {
        val bar = HBox(8.0)
        bar.alignment = Pos.CENTER_LEFT
        bar.padding = Insets(8.0, 12.0, 8.0, 12.0)
        bar.style = "-fx-background-color: #232428;"

        val avatar = buildAvatarCircle(currentUser.get(), 28.0)
        val nameLabel = Label(currentUser.get())
        nameLabel.style = "-fx-font-weight: bold; -fx-font-size: 13px; -fx-text-fill: #f2f3f5;"

        val statusDot = Circle(5.0, Color.web("#23a55a"))

        statusLabel = Label("Online")
        statusLabel.style = "-fx-font-size: 11px; -fx-text-fill: #80848e;"

        val infoBox = VBox(1.0, nameLabel, statusLabel)
        HBox.setHgrow(infoBox, Priority.ALWAYS)

        bar.children.addAll(avatar, infoBox, statusDot)
        return bar
    }

    // ─── Chat area ────────────────────────────────────────────────

    private fun buildChatArea(): BorderPane {
        contentArea = BorderPane()
        contentArea.style = "-fx-background-color: #313338;"

        // Top: channel header
        val headerBar = buildChannelHeader()
        contentArea.top = headerBar

        // Center: messages
        chatListView = ListView()
        chatListView.style = "-fx-background-color: transparent; -fx-border-color: transparent;"
        chatListView.setCellFactory { MessageCell(currentUser.get()) }
        chatListView.setItems(messagesFor(currentRoom.get()))
        activeMessagesView = chatListView
        contentArea.center = chatListView

        // Bottom: input area
        val inputArea = buildInputArea()
        contentArea.bottom = inputArea

        return contentArea
    }

    private fun buildChannelHeader(): HBox {
        val header = HBox(12.0)
        header.alignment = Pos.CENTER_LEFT
        header.padding = Insets(12.0, 16.0, 12.0, 16.0)
        header.style = """
            -fx-background-color: #313338;
            -fx-border-color: #1e1f22;
            -fx-border-width: 0 0 1 0;
            -fx-effect: dropshadow(gaussian, rgba(0,0,0,0.2), 4, 0, 0, 2);
        """.trimIndent()

        val hashLabel = Label("#")
        hashLabel.style = "-fx-font-size: 20px; -fx-text-fill: #80848e; -fx-font-weight: bold;"

        channelHeader = Label(Constants.ROOM_GENERAL)
        channelHeader.style = "-fx-font-size: 16px; -fx-font-weight: bold; -fx-text-fill: #f2f3f5;"

        val separator = Label("│")
        separator.style = "-fx-text-fill: #3d3f45; -fx-font-size: 18px;"

        val descLabel = Label("LAN chat channel")
        descLabel.style = "-fx-font-size: 13px; -fx-text-fill: #80848e;"
        HBox.setHgrow(descLabel, Priority.ALWAYS)

        val searchBtn = Label("🔍")
        searchBtn.style = "-fx-font-size: 16px; -fx-text-fill: #80848e; -fx-cursor: hand;"
        val pinBtn = Label("📌")
        pinBtn.style = "-fx-font-size: 14px; -fx-text-fill: #80848e; -fx-cursor: hand;"

        header.children.addAll(hashLabel, channelHeader, separator, descLabel, searchBtn, pinBtn)
        return header
    }

    private fun buildInputArea(): VBox {
        val container = VBox(4.0)
        container.padding = Insets(0.0, 16.0, 16.0, 16.0)
        container.style = "-fx-background-color: #313338;"

        // Typing indicator
        typingLabel = Label("")
        typingLabel.style = "-fx-font-size: 11px; -fx-text-fill: #80848e; -fx-padding: 2 0 0 0;"
        typingLabel.textProperty().bind(typingText)

        // Input row
        val inputRow = HBox(8.0)
        inputRow.alignment = Pos.BOTTOM_CENTER

        // Attach file button
        val attachBtn = Button("+")
        attachBtn.style = """
            -fx-background-color: #4e5058;
            -fx-text-fill: #b5bac1;
            -fx-font-size: 18px;
            -fx-font-weight: bold;
            -fx-background-radius: 50%;
            -fx-min-width: 36px;
            -fx-min-height: 36px;
            -fx-max-width: 36px;
            -fx-max-height: 36px;
            -fx-cursor: hand;
            -fx-padding: 0;
        """.trimIndent()
        attachBtn.setOnAction { openFileChooser() }
        Tooltip.install(attachBtn, Tooltip("Attach file (or drag & drop)"))

        // Text input
        inputField = TextArea()
        inputField.promptText = "Message #${currentRoom.get()}"
        inputField.isWrapText = true
        inputField.prefRowCount = 1
        inputField.maxHeight = 120.0
        inputField.style = """
            -fx-background-color: #383a40;
            -fx-text-fill: #f2f3f5;
            -fx-prompt-text-fill: #80848e;
            -fx-background-radius: 8;
            -fx-border-radius: 8;
            -fx-border-color: transparent;
            -fx-font-size: 14px;
            -fx-padding: 8 12 8 12;
        """.trimIndent()
        HBox.setHgrow(inputField, Priority.ALWAYS)

        // Emoji button
        val emojiBtn = Label("😊")
        emojiBtn.style = "-fx-font-size: 18px; -fx-cursor: hand;"
        emojiBtn.setOnMouseClicked { showEmojiPicker() }

        // Send button
        sendButton = Button("➤")
        sendButton.style = primaryButtonStyle().replace("14px", "16px") + """
            -fx-min-width: 36px;
            -fx-min-height: 36px;
            -fx-max-width: 36px;
            -fx-max-height: 36px;
            -fx-background-radius: 8;
            -fx-padding: 0;
        """.trimIndent()
        sendButton.disableProperty().bind(isConnected.not())
        sendButton.setOnAction { sendMessage() }

        // Keyboard shortcut: Enter = send, Shift+Enter = newline
        inputField.setOnKeyPressed { ev ->
            if (ev.code == KeyCode.ENTER && !ev.isShiftDown) {
                ev.consume()
                sendMessage()
            }
        }

        // Typing detection
        inputField.textProperty().addListener { _, _, newVal ->
            handleTypingIndicator(newVal.isNotBlank())
        }

        // Update prompt text when room changes
        currentRoom.addListener { _, _, room ->
            inputField.promptText = "Message #$room"
        }
        currentDm.addListener { _, _, dm ->
            if (dm.isNotBlank()) inputField.promptText = "Message @$dm"
        }

        inputRow.children.addAll(attachBtn, inputField, emojiBtn, sendButton)
        container.children.addAll(typingLabel, inputRow)
        return container
    }

    // ─── Users panel ──────────────────────────────────────────────

    private fun buildUsersPanel(): VBox {
        val panel = VBox()
        panel.prefWidth = 200.0
        panel.minWidth  = 200.0
        panel.style = "-fx-background-color: #2b2d31;"

        val header = Label("ONLINE — ${onlineUsers.size}")
        header.style = "-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #80848e; -fx-padding: 16 12 8 12;"
        onlineUsers.addListener(javafx.collections.ListChangeListener { _ ->
            Platform.runLater {
                header.text = "ONLINE — ${onlineUsers.size}"
            }
        })

        val userList = ListView(onlineUsers)
        userList.style = "-fx-background-color: transparent; -fx-border-color: transparent;"
        VBox.setVgrow(userList, Priority.ALWAYS)
        userList.setCellFactory { UserCell(currentUser.get()) }
        userList.setOnMouseClicked { ev ->
            if (ev.clickCount == 2) {
                userList.selectionModel.selectedItem?.let { switchToDm(it) }
            }
        }
        Tooltip.install(userList, Tooltip("Double-click to open DM"))

        panel.children.addAll(header, userList)
        return panel
    }

    // ─────────────────────────────────────────────────────────────
    // Navigation
    // ─────────────────────────────────────────────────────────────

    private fun switchToRoom(room: String) {
        currentRoom.set(room)
        currentDm.set("")
        channelHeader.text = room
        chatListView.items = messagesFor("room:$room")
        roomListView.selectionModel.select(room)
    }

    private fun switchToDm(targetUser: String) {
        if (targetUser == currentUser.get()) return
        currentDm.set(targetUser)
        currentRoom.set("")
        channelHeader.text = targetUser
        chatListView.items = messagesFor("dm:$targetUser")
    }

    // ─────────────────────────────────────────────────────────────
    // Send Logic
    // ─────────────────────────────────────────────────────────────

    private fun sendMessage() {
        val text = inputField.text.trim()
        if (text.isBlank() || client == null) return
        inputField.clear()
        sendButton.isDisable = true

        thread(isDaemon = true) {
            try {
                val dm = currentDm.get()
                if (dm.isNotBlank()) {
                    client!!.sendPrivate(dm, text)
                    val msg = Message.Private(
                        sender = currentUser.get(), recipient = dm, content = text
                    )
                    Platform.runLater { addMessage("dm:$dm", msg); scrollToBottom() }
                } else {
                    val room = currentRoom.get().ifBlank { Constants.ROOM_GENERAL }
                    client!!.sendChat(room, text)
                }
                client!!.sendStopTyping()
                isCurrentlyTyping = false
            } finally {
                Platform.runLater { sendButton.isDisable = !isConnected.get() }
            }
        }
    }

    private fun addMessage(key: String, msg: Message) {
        messagesFor(key).add(msg)
    }

    private fun scrollToBottom() {
        chatListView.scrollTo(chatListView.items.size - 1)
    }

    // ─────────────────────────────────────────────────────────────
    // Typing Indicators
    // ─────────────────────────────────────────────────────────────

    private fun handleTypingIndicator(hasText: Boolean) {
        if (hasText && !isCurrentlyTyping) {
            isCurrentlyTyping = true
            client?.sendTyping(currentRoom.get().ifBlank { Constants.ROOM_GENERAL })
        }
        typingTimer?.cancel()
        if (isCurrentlyTyping) {
            typingTimer = java.util.Timer(true)
            typingTimer!!.schedule(object : java.util.TimerTask() {
                override fun run() {
                    isCurrentlyTyping = false
                    client?.sendStopTyping()
                }
            }, 3000)
        }
    }

    // ─────────────────────────────────────────────────────────────
    // File Sharing
    // ─────────────────────────────────────────────────────────────

    private fun openFileChooser() {
        val chooser = FileChooser()
        chooser.title = "Select file to share"
        chooser.extensionFilters.addAll(
            FileChooser.ExtensionFilter("All Files", "*.*"),
            FileChooser.ExtensionFilter("Images", "*.jpg", "*.jpeg", "*.png", "*.gif"),
            FileChooser.ExtensionFilter("Documents", "*.pdf", "*.docx", "*.txt"),
            FileChooser.ExtensionFilter("Archives", "*.zip", "*.rar", "*.7z")
        )
        val file = chooser.showOpenDialog(primaryStage)
        file?.let { handleFileShare(it) }
    }

    private fun handleFileShare(file: File) {
        if (file.length() > Constants.MAX_FILE_SIZE_BYTES) {
            showAlert("File too large", "Max file size is ${FileUtils.humanReadableSize(Constants.MAX_FILE_SIZE_BYTES)}")
            return
        }
        val target = currentDm.get().ifBlank { "ALL" }
        client?.offerFile(file, target) ?: return
        val sysMsg = Message.System(
            content = "${FileUtils.mimeIcon(file.name)} Shared '${file.name}' (${FileUtils.humanReadableSize(file.length())})",
            kind    = Message.System.SystemKind.INFO
        )
        Platform.runLater { addMessage(currentChatKey(), sysMsg); scrollToBottom() }
        Logger.info(TAG, "File offer sent: ${file.name}")
    }

    private fun currentChatKey(): String {
        val dm = currentDm.get()
        return if (dm.isNotBlank()) "dm:$dm" else "room:${currentRoom.get()}"
    }

    // ─────────────────────────────────────────────────────────────
    // Connect / Disconnect
    // ─────────────────────────────────────────────────────────────

    private fun startServer(port: Int) {
        server = ChatServer(port)
        server!!.start()
        Logger.info(TAG, "Server started on port $port")
    }

    private fun launchClient(username: String, ip: String, port: Int, errorLabel: Label, connectBtn: Button) {
        client = ChatClient(username, ip, port)
        client!!.listener = object : ChatClient.EventListener {

            override fun onConnected() {
                Platform.runLater {
                    isConnected.set(true)
                    showChatScreen()
                    Logger.info(TAG, "UI switched to chat screen")
                }
            }

            override fun onDisconnected(reason: String) {
                Platform.runLater {
                    isConnected.set(false)
                    statusLabel.text = reason
                    statusLabel.style = "-fx-font-size: 11px; -fx-text-fill: #f23f43;"
                }
            }

            override fun onMessageReceived(message: Message) {
                Platform.runLater { handleIncomingMessage(message) }
            }

            override fun onUserListUpdated(users: List<String>) {
                Platform.runLater {
                    onlineUsers.setAll(users)
                }
            }

            override fun onRoomListUpdated(rooms: List<String>) {
                Platform.runLater {
                    this@ChatUI.rooms.setAll(rooms)
                }
            }

            override fun onTyping(username: String, room: String, isTyping: Boolean) {
                Platform.runLater {
                    typingText.set(if (isTyping) "$username is typing…" else "")
                }
            }

            override fun onFileOffer(offer: Message.FileOffer) {
                Platform.runLater { showFileOfferDialog(offer) }
            }

            override fun onError(message: String) {
                Platform.runLater {
                    connectBtn.isDisable = false
                    connectBtn.text = "Connect  →"
                    showError(errorLabel, message)
                }
            }
        }
        client!!.connect()
    }

    private fun handleIncomingMessage(message: Message) {
        when (message) {
            is Message.Chat -> {
                addMessage("room:${message.room}", message)
                if (message.room == currentRoom.get()) scrollToBottom()
            }
            is Message.Private -> {
                val key = if (message.sender == currentUser.get()) "dm:${message.recipient}"
                          else "dm:${message.sender}"
                addMessage(key, message)
                if (currentDm.get() == message.sender || currentDm.get() == message.recipient) scrollToBottom()
            }
            is Message.System -> {
                val key = currentChatKey()
                addMessage(key, message)
                scrollToBottom()
            }
            else -> { /* typing, pong, etc handled in client */ }
        }
    }

    // ─────────────────────────────────────────────────────────────
    // Dialogs
    // ─────────────────────────────────────────────────────────────

    private fun showFileOfferDialog(offer: Message.FileOffer) {
        val dialog = Alert(Alert.AlertType.CONFIRMATION)
        dialog.title = "File Transfer"
        dialog.headerText = "${offer.sender} wants to send you a file"
        dialog.contentText = "${FileUtils.mimeIcon(offer.fileName)} ${offer.fileName}\n" +
                             "Size: ${FileUtils.humanReadableSize(offer.fileSize)}"
        dialog.dialogPane.style = "-fx-background-color: #2b2d31; -fx-text-fill: #f2f3f5;"

        val acceptBtn = ButtonType("Accept", ButtonBar.ButtonData.OK_DONE)
        val rejectBtn = ButtonType("Reject", ButtonBar.ButtonData.CANCEL_CLOSE)
        dialog.buttonTypes.setAll(acceptBtn, rejectBtn)

        dialog.showAndWait().ifPresent { btn ->
            if (btn == acceptBtn) client?.acceptFileOffer(offer.id)
            else client?.rejectFileOffer(offer.id)
        }
    }

    private fun showEmojiPicker() {
        val emojis = listOf("😀","😂","❤️","👍","🎉","🔥","✅","⚡","🚀","💡","🛠","📦","💻","🎯","🤝","🙏","😎","🤔","💯","✨")
        val popup = javafx.stage.Popup()
        val flow = javafx.scene.layout.FlowPane(4.0, 4.0)
        flow.style = "-fx-background-color: #2b2d31; -fx-padding: 8; -fx-background-radius: 8;"
        flow.prefWidth = 260.0
        emojis.forEach { emoji ->
            val lbl = Label(emoji)
            lbl.style = "-fx-font-size: 20px; -fx-cursor: hand; -fx-padding: 2;"
            lbl.setOnMouseClicked {
                inputField.appendText(emoji)
                popup.hide()
                inputField.requestFocus()
            }
            flow.children.add(lbl)
        }
        popup.content.add(flow)
        val bounds = sendButton.localToScreen(sendButton.boundsInLocal)
        popup.show(primaryStage, bounds.minX - 200, bounds.minY - 200)
    }

    private fun showAddRoomDialog() {
        val dialog = TextInputDialog()
        dialog.title = "Add Channel"
        dialog.headerText = "Create a new text channel"
        dialog.contentText = "Channel name:"
        dialog.dialogPane.style = "-fx-background-color: #2b2d31;"
        dialog.showAndWait().ifPresent { name ->
            val clean = name.trim().toLowerCase().replace(" ", "-")
            if (clean.isNotBlank() && !rooms.contains(clean)) {
                Platform.runLater { rooms.add(clean) }
            }
        }
    }

    private fun showSettingsDialog() {
        val dialog = Alert(Alert.AlertType.INFORMATION)
        dialog.title = "LanChat Settings"
        dialog.headerText = "Connection Info"
        dialog.contentText = "User:   ${currentUser.get()}\n" +
                             "Status: ${if (isConnected.get()) "Connected" else "Disconnected"}\n" +
                             "Server: ${server?.let { "localhost:${it.getPort()}" } ?: "remote"}\n" +
                             "Rooms:  ${rooms.joinToString()}"
        dialog.dialogPane.style = "-fx-background-color: #2b2d31; -fx-text-fill: #f2f3f5;"
        dialog.showAndWait()
    }

    private fun showAlert(title: String, content: String) {
        val a = Alert(Alert.AlertType.WARNING)
        a.title = title; a.contentText = content
        a.dialogPane.style = "-fx-background-color: #2b2d31;"
        a.showAndWait()
    }

    // ─────────────────────────────────────────────────────────────
    // Style helpers
    // ─────────────────────────────────────────────────────────────

    private fun styledTextField(id: String, prompt: String): TextField {
        val f = TextField()
        f.promptText = prompt
        f.id = id
        f.style = """
            -fx-background-color: #1e1f22;
            -fx-text-fill: #f2f3f5;
            -fx-prompt-text-fill: #4e5058;
            -fx-background-radius: 6;
            -fx-border-radius: 6;
            -fx-border-color: #3d3f45;
            -fx-border-width: 1;
            -fx-padding: 10 12 10 12;
            -fx-font-size: 14px;
        """.trimIndent()
        return f
    }

    private fun sectionLabel(text: String): Label {
        val l = Label(text)
        l.style = "-fx-font-size: 11px; -fx-font-weight: bold; -fx-text-fill: #80848e; -fx-text-transform: uppercase;"
        return l
    }

    private fun primaryButtonStyle() = """
        -fx-background-color: #5865f2;
        -fx-text-fill: white;
        -fx-font-size: 14px;
        -fx-font-weight: bold;
        -fx-background-radius: 8;
        -fx-cursor: hand;
        -fx-padding: 8 20 8 20;
    """.trimIndent()

    private fun outlineButtonStyle() = """
        -fx-background-color: transparent;
        -fx-text-fill: #5865f2;
        -fx-font-size: 13px;
        -fx-border-color: #5865f2;
        -fx-border-width: 1.5;
        -fx-border-radius: 6;
        -fx-background-radius: 6;
        -fx-cursor: hand;
        -fx-padding: 8 14 8 14;
    """.trimIndent()

    private fun radioStyle() = "-fx-text-fill: #b5bac1; -fx-font-size: 13px; -fx-cursor: hand;"

    private fun createGridBackground(): javafx.scene.canvas.Canvas {
        val canvas = javafx.scene.canvas.Canvas(Constants.WINDOW_WIDTH, Constants.WINDOW_HEIGHT)
        val gc = canvas.graphicsContext2D
        gc.stroke = Color.web("#2b2d31")
        gc.lineWidth = 0.5
        val step = 32.0
        var x = 0.0; while (x < Constants.WINDOW_WIDTH) { gc.strokeLine(x, 0.0, x, Constants.WINDOW_HEIGHT); x += step }
        var y = 0.0; while (y < Constants.WINDOW_HEIGHT) { gc.strokeLine(0.0, y, Constants.WINDOW_WIDTH, y); y += step }
        return canvas
    }

    private fun buildAvatarCircle(name: String, size: Double): StackPane {
        val user = User(name)
        val pane = StackPane()
        pane.prefWidth = size; pane.prefHeight = size
        pane.style = "-fx-background-color: ${user.avatarColorHex()}; -fx-background-radius: ${size / 2};"
        val label = Label(user.initials)
        label.style = "-fx-font-size: ${size * 0.35}px; -fx-font-weight: bold; -fx-text-fill: white;"
        pane.children.add(label)
        return pane
    }

    private fun showError(label: Label, msg: String) {
        label.text = "⚠ $msg"
        label.isVisible = true
    }

    // ─────────────────────────────────────────────────────────────
    // Cleanup
    // ─────────────────────────────────────────────────────────────

    override fun stop() {
        Logger.info(TAG, "Application closing")
        client?.disconnect()
        server?.stop()
        Logger.flush()
    }

    // ─────────────────────────────────────────────────────────────
    // Custom list cells
    // ─────────────────────────────────────────────────────────────

    /** Sidebar room / DM item */
    private inner class RoomCell(private val isRoom: Boolean) : ListCell<String>() {
        override fun updateItem(item: String?, empty: Boolean) {
            super.updateItem(item, empty)
            if (empty || item == null) { graphic = null; text = null; style = ""; return }

            val row = HBox(8.0)
            row.alignment = Pos.CENTER_LEFT
            row.padding = Insets(4.0, 12.0, 4.0, 12.0)
            row.style = "-fx-cursor: hand;"

            val icon = Label(if (isRoom) "#" else "◎")
            icon.style = "-fx-font-size: 14px; -fx-text-fill: #80848e;"

            val nameLabel = Label(item)
            nameLabel.style = "-fx-font-size: 14px; -fx-text-fill: #8e9297;"

            row.children.addAll(icon, nameLabel)
            graphic = row; text = null
        }
    }

    /** Users panel item */
    private inner class UserCell(private val me: String) : ListCell<String>() {
        override fun updateItem(item: String?, empty: Boolean) {
            super.updateItem(item, empty)
            if (empty || item == null) { graphic = null; text = null; style = ""; return }

            val row = HBox(8.0)
            row.alignment = Pos.CENTER_LEFT
            row.padding = Insets(4.0, 12.0, 4.0, 12.0)

            val avatar = buildAvatarCircle(item, 32.0)
            val dot = Circle(5.0, Color.web("#23a55a"))
            val avatarStack = StackPane(avatar, dot).apply {
                StackPane.setAlignment(dot, Pos.BOTTOM_RIGHT)
            }

            val nameLabel = Label(item + if (item == me) " (you)" else "")
            nameLabel.style = "-fx-font-size: 13px; -fx-text-fill: #b5bac1; -fx-font-weight: ${if (item == me) "bold" else "normal"};"

            row.children.addAll(avatarStack, nameLabel)
            graphic = row; text = null
        }
    }

    /** Chat message bubble cell */
    private inner class MessageCell(private val me: String) : ListCell<Message>() {
        override fun updateItem(item: Message?, empty: Boolean) {
            super.updateItem(item, empty)
            if (empty || item == null) { graphic = null; text = null; style = "-fx-background-color: transparent;"; return }
            style = "-fx-background-color: transparent; -fx-padding: 2 0 2 0;"
            graphic = when (item) {
                is Message.Chat    -> buildChatBubble(item)
                is Message.Private -> buildPrivateBubble(item)
                is Message.System  -> buildSystemMessage(item)
                else               -> null
            }
            text = null
        }

        private fun buildChatBubble(msg: Message.Chat): Node {
            val isMine = msg.sender == me
            val row = HBox(10.0)
            row.alignment = if (isMine) Pos.CENTER_RIGHT else Pos.CENTER_LEFT
            row.padding = Insets(2.0, 12.0, 2.0, 12.0)
            row.maxWidth = Double.MAX_VALUE

            val avatar = buildAvatarCircle(msg.sender, 36.0)

            val bubble = VBox(4.0)
            bubble.maxWidth = 480.0

            val meta = HBox(8.0)
            meta.alignment = Pos.CENTER_LEFT
            val nameLabel = Label(if (isMine) "You" else msg.sender)
            nameLabel.style = "-fx-font-size: 12px; -fx-font-weight: bold; " +
                    "-fx-text-fill: ${if (isMine) "#5865f2" else User(msg.sender).avatarColorHex()};"
            val timeLabel = Label(msg.formattedTime())
            timeLabel.style = "-fx-font-size: 10px; -fx-text-fill: #80848e;"
            meta.children.addAll(nameLabel, timeLabel)

            val content = Label(msg.content)
            content.isWrapText = true
            content.style = """
                -fx-background-color: ${if (isMine) "#5865f2" else "#383a40"};
                -fx-text-fill: #f2f3f5;
                -fx-padding: 8 12 8 12;
                -fx-background-radius: ${if (isMine) "12 2 12 12" else "2 12 12 12"};
                -fx-font-size: 14px;
                -fx-line-spacing: 2;
            """.trimIndent()

            bubble.children.addAll(meta, content)
            if (isMine) row.children.addAll(bubble, avatar)
            else row.children.addAll(avatar, bubble)
            return row
        }

        private fun buildPrivateBubble(msg: Message.Private): Node {
            val isMine = msg.sender == me
            val row = HBox(10.0)
            row.alignment = if (isMine) Pos.CENTER_RIGHT else Pos.CENTER_LEFT
            row.padding = Insets(2.0, 12.0, 2.0, 12.0)

            val avatar = buildAvatarCircle(msg.sender, 36.0)
            val content = Label(msg.content)
            content.isWrapText = true
            content.maxWidth = 400.0
            content.style = """
                -fx-background-color: ${if (isMine) "#eb459e" else "#383a40"};
                -fx-text-fill: #f2f3f5;
                -fx-padding: 8 12 8 12;
                -fx-background-radius: 12;
                -fx-font-size: 14px;
                -fx-border-color: #eb459e;
                -fx-border-width: 1;
                -fx-border-radius: 12;
            """.trimIndent()

            val dmTag = Label("DM")
            dmTag.style = "-fx-font-size: 9px; -fx-text-fill: #eb459e; -fx-font-weight: bold; -fx-padding: 0 0 2 0;"
            val bubble = VBox(2.0, dmTag, content)
            if (isMine) row.children.addAll(bubble, avatar)
            else row.children.addAll(avatar, bubble)
            return row
        }

        private fun buildSystemMessage(msg: Message.System): Node {
            val row = HBox()
            row.alignment = Pos.CENTER
            row.padding = Insets(4.0, 16.0, 4.0, 16.0)

            val color = when (msg.kind) {
                Message.System.SystemKind.JOIN    -> "#23a55a"
                Message.System.SystemKind.LEAVE   -> "#f0b232"
                Message.System.SystemKind.ERROR   -> "#f23f43"
                Message.System.SystemKind.WARNING -> "#f0b232"
                else -> "#80848e"
            }
            val lbl = Label(msg.content)
            lbl.style = "-fx-font-size: 12px; -fx-text-fill: $color; -fx-font-style: italic;"
            row.children.add(lbl)
            return row
        }
    }
}
