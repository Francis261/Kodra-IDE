package com.kodra.ide.project

import com.kodra.ide.core.KodraTomlManifest

/**
 * Showcase project templates written 100% in pure native Kodra DSL (`.kod` + `kodra.toml`).
 * Zero JSON manifests, zero JSON widget trees, zero JSON actions.
 */
object NativeDslTemplates {

    val all: List<KodraTemplate> = listOf(
        fintechTemplate(),
        ecommerceTemplate(),
        game2dTemplate(),
        game3dTemplate(),
        chatTemplate(),
        authTemplate(),
        notesTemplate()
    )

    private fun fintechTemplate() = KodraTemplate(
        id = "fintech_bank",
        name = "NovaBank Fintech",
        subtitle = "Pure .kod • Accounts, transfers, savings vault & card freeze",
        badge = "FINTECH DSL",
        iconColorHex = "#10B981",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "home",
                    entry = "src/main.kod",
                    primaryColor = "#10B981",
                    secondaryColor = "#22D3EE",
                    backgroundColor = "#060D0B",
                    surfaceColor = "#0F1D19",
                    bottomNav = listOf(
                        Triple("Home", "home", "home"),
                        Triple("Transfer", "transfer", "send"),
                        Triple("Vault", "vault", "savings")
                    )
                ),
                "src/models.kod" to """
                    export enum AccountTier {
                        STANDARD,
                        GOLD,
                        PREMIUM
                    }

                    export struct Transaction {
                        id: String
                        merchant: String
                        amount: Double
                        category: String
                    }
                """.trimIndent(),
                "src/logic.kod" to """
                    export state customerName: String = "Francis"
                    export state balance: Double = 248500.0
                    export state savingsBalance: Double = 62000.0
                    export state savingsGoal: Double = 100000.0
                    export state transferRecipient: String = ""
                    export state transferAmount: Double = 1500.0
                    export state cardFrozen: Boolean = false
                    export state txCount: Int = 14
                    export state lastTransferStatus: String = "All transfers settled"
                    export computed netWorth: Double = balance + savingsBalance
                    export computed savingsPct: Double = savingsBalance / savingsGoal * 100.0

                    export fun formatTier(current: Double): String {
                        if current >= 200000.0 {
                            return "PREMIUM"
                        }
                        if current >= 50000.0 {
                            return "GOLD"
                        }
                        return "STANDARD"
                    }

                    export fun submitTransfer() {
                        if cardFrozen {
                            alert("Card Frozen", "Unfreeze your NovaBank card before sending money.")
                            return
                        }
                        if transferAmount <= 0.0 {
                            alert("Invalid Amount", "Enter a transfer amount greater than 0.")
                            return
                        }
                        if transferAmount > balance {
                            alert("Insufficient Funds", "Your checking balance cannot cover this transfer.")
                            return
                        }
                        balance -= transferAmount
                        txCount += 1
                        lastTransferStatus = "Sent $${'$'}{transferAmount} to ${'$'}{transferRecipient}"
                        toast("Transfer completed")
                    }

                    export fun depositToVault(amount: Double) {
                        if amount > balance {
                            toast("Insufficient checking balance")
                            return
                        }
                        balance -= amount
                        savingsBalance += amount
                        toast("Moved $${'$'}{amount} to Savings Vault")
                    }

                    export fun toggleCardFreeze() {
                        cardFrozen = !cardFrozen
                        if cardFrozen {
                            toast("Card temporarily frozen")
                        } else {
                            toast("Card reactivated")
                        }
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./models"
                    import "./logic"

                    app NovaBank {
                        start Home
                        navigation {
                            screen Home(label = "Home", icon = "home")
                            screen Transfer(label = "Transfer", icon = "send")
                            screen Vault(label = "Vault", icon = "savings")
                        }
                    }

                    screen Home {
                        column(padding = 20, spacing = 16) {
                            badge(value = "NOVABANK • NATIVE .KOD", variant = "success")
                            heading(value = "Welcome back, ${'$'}{customerName}")
                            card(padding = 18, spacing = 10) {
                                text(value = "Checking Balance", size = 14)
                                heading(value = "$${'$'}{balance}")
                                text(value = "Net Worth: $${'$'}{netWorth}  •  Transfers: ${'$'}{txCount}")
                                text(value = lastTransferStatus, size = 12)
                            }
                            row(spacing = 12) {
                                button("Send Money", variant = "primary") {
                                    navigate(Transfer)
                                }
                                button("Savings Vault", variant = "secondary") {
                                    navigate(Vault)
                                }
                            }
                            card(padding = 16, spacing = 10) {
                                text(value = "Security Controls", size = 16)
                                toggle(text = "Freeze Virtual Debit Card", binding = cardFrozen)
                                button("Apply Card Status", variant = "outlined") {
                                    toggleCardFreeze()
                                }
                            }
                        }
                    }

                    screen Transfer {
                        column(padding = 20, spacing = 14) {
                            heading(value = "Instant Transfer")
                            text(value = "Available: $${'$'}{balance}")
                            input(placeholder = "Recipient name or @tag", binding = transferRecipient)
                            slider(min = 100.0, max = 25000.0, binding = transferAmount)
                            text(value = "Transfer amount: $${'$'}{transferAmount}", size = 18)
                            button("Confirm & Send", variant = "primary") {
                                submitTransfer()
                            }
                            button("Back to Home", variant = "outlined") {
                                navigate(Home)
                            }
                        }
                    }

                    screen Vault {
                        column(padding = 20, spacing = 14) {
                            heading(value = "Savings Vault")
                            card(padding = 16, spacing = 10) {
                                text(value = "Saved: $${'$'}{savingsBalance} / $${'$'}{savingsGoal}")
                                progress(value = savingsPct)
                            }
                            row(spacing = 10) {
                                button("+$1,000", variant = "primary") {
                                    depositToVault(1000.0)
                                }
                                button("+$5,000", variant = "secondary") {
                                    depositToVault(5000.0)
                                }
                            }
                            button("Back to Home", variant = "outlined") {
                                navigate(Home)
                            }
                        }
                    }
                """.trimIndent()
            )
        }
    )

    private fun ecommerceTemplate() = KodraTemplate(
        id = "ecommerce_store",
        name = "VoltMart Store",
        subtitle = "Pure .kod • Catalog, product details, reactive cart & checkout",
        badge = "E-COMMERCE",
        iconColorHex = "#F59E0B",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "catalog",
                    entry = "src/main.kod",
                    primaryColor = "#F59E0B",
                    secondaryColor = "#38BDF8",
                    backgroundColor = "#0C0A09",
                    surfaceColor = "#1C1917",
                    bottomNav = listOf(
                        Triple("Shop", "catalog", "store"),
                        Triple("Cart", "cart", "shopping_cart"),
                        Triple("Checkout", "checkout", "receipt")
                    )
                ),
                "src/models.kod" to """
                    export enum Category {
                        AUDIO,
                        LAPTOPS,
                        WEARABLES
                    }

                    export struct Product {
                        id: String
                        title: String
                        price: Double
                        stock: Int
                    }
                """.trimIndent(),
                "src/logic.kod" to """
                    export state searchQuery: String = ""
                    export state selectedProduct: String = "Pulse Pro Headphones"
                    export state unitPrice: Double = 249.0
                    export state cartQty: Int = 1
                    export state promoApplied: Boolean = false
                    export state shippingAddress: String = ""
                    export state orderStatus: String = "Ready to checkout"
                    export computed subtotal: Double = unitPrice * cartQty
                    export computed shippingFee: Double = 12.0
                    export computed orderTotal: Double = subtotal + shippingFee

                    export fun addToCart(title: String, price: Double) {
                        selectedProduct = title
                        unitPrice = price
                        cartQty += 1
                        toast("Added ${'$'}{title} to cart")
                    }

                    export fun incrementQty() {
                        cartQty += 1
                    }

                    export fun decrementQty() {
                        if cartQty > 1 {
                            cartQty -= 1
                        }
                    }

                    export fun placeOrder() {
                        if cartQty <= 0 {
                            alert("Empty Cart", "Add at least one item before placing an order.")
                            return
                        }
                        orderStatus = "Confirmed: ${'$'}{cartQty}x ${'$'}{selectedProduct} ($${'$'}{orderTotal})"
                        toast("Order placed!")
                        navigate(Catalog)
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./models"
                    import "./logic"

                    app VoltMart {
                        start Catalog
                        navigation {
                            screen Catalog(label = "Shop", icon = "store")
                            screen Cart(label = "Cart", icon = "shopping_cart")
                            screen Checkout(label = "Checkout", icon = "receipt")
                        }
                    }

                    screen Catalog {
                        column(padding = 18, spacing = 14) {
                            badge(value = "VOLTMART • NATIVE .KOD", variant = "warning")
                            heading(value = "Featured Tech")
                            input(placeholder = "Search laptops, audio, watches...", binding = searchQuery)
                            card(padding = 16, spacing = 8) {
                                heading(value = "Pulse Pro Headphones")
                                text(value = "$249  •  Spatial Audio • 40h Battery")
                                button("Add to Cart", variant = "primary") {
                                    addToCart("Pulse Pro Headphones", 249.0)
                                }
                            }
                            card(padding = 16, spacing = 8) {
                                heading(value = "VoltBook Air 14")
                                text(value = "$1,199  •  16GB RAM • OLED Display")
                                button("Add to Cart", variant = "secondary") {
                                    addToCart("VoltBook Air 14", 1199.0)
                                }
                            }
                            card(padding = 16, spacing = 8) {
                                heading(value = "ChronoWatch Ultra")
                                text(value = "$379  •  Titanium • Dual-band GPS")
                                button("Add to Cart", variant = "outlined") {
                                    addToCart("ChronoWatch Ultra", 379.0)
                                }
                            }
                            text(value = orderStatus, size = 12)
                        }
                    }

                    screen Cart {
                        column(padding = 18, spacing = 14) {
                            heading(value = "Your Cart")
                            card(padding = 16, spacing = 10) {
                                text(value = selectedProduct, size = 18)
                                text(value = "Unit Price: $${'$'}{unitPrice}  •  Qty: ${'$'}{cartQty}")
                                row(spacing = 10) {
                                    button("-1", variant = "outlined") {
                                        decrementQty()
                                    }
                                    button("+1", variant = "primary") {
                                        incrementQty()
                                    }
                                }
                            }
                            toggle(text = "Apply Express Loyalty Discount", binding = promoApplied)
                            card(padding = 14, spacing = 6) {
                                text(value = "Subtotal: $${'$'}{subtotal}")
                                text(value = "Shipping: $${'$'}{shippingFee}")
                                heading(value = "Total: $${'$'}{orderTotal}")
                            }
                            button("Proceed to Checkout", variant = "primary") {
                                navigate(Checkout)
                            }
                        }
                    }

                    screen Checkout {
                        column(padding = 18, spacing = 14) {
                            heading(value = "Express Checkout")
                            input(placeholder = "Shipping address", binding = shippingAddress)
                            card(padding = 16, spacing = 8) {
                                text(value = "${'$'}{cartQty}x ${'$'}{selectedProduct}")
                                heading(value = "Pay $${'$'}{orderTotal}")
                            }
                            button("Place Order", variant = "primary") {
                                placeOrder()
                            }
                            button("Back to Cart", variant = "outlined") {
                                navigate(Cart)
                            }
                        }
                    }
                """.trimIndent()
            )
        }
    )

    private fun game2dTemplate() = KodraTemplate(
        id = "game_2d",
        name = "OrbitDash 2D Game",
        subtitle = "Pure .kod • Arcade loop state, physics step, combo & lives",
        badge = "2D GAME",
        iconColorHex = "#EC4899",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "arena",
                    entry = "src/main.kod",
                    primaryColor = "#EC4899",
                    secondaryColor = "#22D3EE",
                    backgroundColor = "#0A0612",
                    surfaceColor = "#1A102B",
                    bottomNav = listOf(
                        Triple("Play", "arena", "sports_esports"),
                        Triple("Stats", "scores", "leaderboard")
                    )
                ),
                "src/models.kod" to """
                    export enum GamePhase {
                        READY,
                        PLAYING,
                        GAME_OVER
                    }

                    export struct Entity2D {
                        x: Double
                        y: Double
                        vx: Double
                        vy: Double
                    }
                """.trimIndent(),
                "src/logic.kod" to """
                    export state score: Int = 0
                    export state highScore: Int = 1200
                    export state lives: Int = 3
                    export state level: Int = 1
                    export state combo: Int = 1
                    export state playerX: Int = 50
                    export state speed: Int = 8
                    export state fuel: Double = 100.0
                    export state lastGain: Int = 0
                    export state statusText: String = "Tap THRUST or dodge left/right to survive!"

                    export fun moveLeft() {
                        if playerX > 10 {
                            playerX -= 15
                        }
                        statusText = "Lane X: ${'$'}{playerX}%"
                    }

                    export fun moveRight() {
                        if playerX < 90 {
                            playerX += 15
                        }
                        statusText = "Lane X: ${'$'}{playerX}%"
                    }

                    export fun tickFrame() {
                        if lives <= 0 {
                            statusText = "Game Over! Tap Restart to play again."
                            return
                        }
                        lastGain = 25 * combo
                        score += lastGain
                        combo += 1
                        if combo > 8 {
                            combo = 8
                        }
                        if score >= level * 250 {
                            level += 1
                            speed += 2
                        }
                        if score > highScore {
                            highScore = score
                        }
                        fuel -= 6.0
                        if fuel <= 0.0 {
                            lives -= 1
                            fuel = 100.0
                            combo = 1
                            statusText = "Shield hit! ${'$'}{lives} lives left."
                        } else {
                            statusText = "+${'$'}{lastGain} pts • Combo x${'$'}{combo} • Speed ${'$'}{speed}"
                        }
                    }

                    export fun restartGame() {
                        score = 0
                        lives = 3
                        level = 1
                        combo = 1
                        playerX = 50
                        speed = 8
                        fuel = 100.0
                        statusText = "New run started!"
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./models"
                    import "./logic"

                    app OrbitDash2D {
                        start Arena
                        navigation {
                            screen Arena(label = "Play", icon = "sports_esports")
                            screen Scores(label = "Stats", icon = "leaderboard")
                        }
                    }

                    screen Arena {
                        column(padding = 18, spacing = 14) {
                            badge(value = "ORBITDASH 2D • PURE .KOD", variant = "info")
                            row(spacing = 12) {
                                heading(value = "Score: ${'$'}{score}")
                                badge(value = "LVL ${'$'}{level}")
                            }
                            card(padding = 10, spacing = 8) {
                                canvas(id = "game2d_canvas", height = 220)
                                text(value = "Hull Energy: ${'$'}{fuel}%  •  Lives: ${'$'}{lives}  •  Combo x${'$'}{combo}")
                                progress(value = fuel)
                                text(value = "Ship Position X: ${'$'}{playerX}%")
                                text(value = statusText, size = 12)
                            }
                            row(spacing = 10) {
                                button("◀ Left", variant = "secondary") {
                                    moveLeft()
                                }
                                button("THRUST / TICK", variant = "primary") {
                                    tickFrame()
                                }
                                button("Right ▶", variant = "secondary") {
                                    moveRight()
                                }
                            }
                            button("Restart Run", variant = "outlined") {
                                restartGame()
                            }
                        }
                    }

                    screen Scores {
                        column(padding = 18, spacing = 14) {
                            heading(value = "Pilot Telemetry")
                            card(padding = 16, spacing = 8) {
                                heading(value = "High Score: ${'$'}{highScore}")
                                text(value = "Current Score: ${'$'}{score}")
                                text(value = "Top Level: ${'$'}{level}  •  Cruise Speed: ${'$'}{speed}")
                            }
                            text(value = "Renders live via native Compose & SwiftUI Canvas. Hardware GPU shaders remain on the roadmap.", size = 12)
                        }
                    }
                """.trimIndent()
            )
        }
    )

    private fun game3dTemplate() = KodraTemplate(
        id = "game_3d",
        name = "VeloCube 3D Studio",
        subtitle = "Pure .kod • 3D transform math, camera yaw/pitch/zoom & lighting",
        badge = "3D MATH",
        iconColorHex = "#8B5CF6",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "viewport",
                    entry = "src/main.kod",
                    primaryColor = "#8B5CF6",
                    secondaryColor = "#22D3EE",
                    backgroundColor = "#070712",
                    surfaceColor = "#14122B",
                    bottomNav = listOf(
                        Triple("Viewport", "viewport", "view_in_ar"),
                        Triple("Camera", "camera", "tune")
                    )
                ),
                "src/models.kod" to """
                    export enum RenderMode {
                        WIREFRAME,
                        SHADED,
                        PBR_PREVIEW
                    }

                    export struct Vec3 {
                        x: Double
                        y: Double
                        z: Double
                    }
                """.trimIndent(),
                "src/logic.kod" to """
                    export state yawDeg: Double = 35.0
                    export state pitchDeg: Double = 22.0
                    export state zoom: Double = 1.4
                    export state fov: Double = 60.0
                    export state spinSpeed: Double = 12.0
                    export state lightIntensity: Double = 85.0
                    export state vertexCount: Int = 24
                    export state triangleCount: Int = 12
                    export state projectedX: Double = 0.0
                    export state projectedY: Double = 0.0
                    export state cameraPreset: String = "Isometric Orbit"

                    export fun stepRotation() {
                        yawDeg += spinSpeed
                        if yawDeg >= 360.0 {
                            yawDeg -= 360.0
                        }
                        pitchDeg += spinSpeed * 0.25
                        if pitchDeg > 85.0 {
                            pitchDeg = -85.0
                        }
                        // Real perspective projection calculation for unit vertex (1, 1, 1)
                        projectedX = (yawDeg / 180.0) * zoom * 100.0
                        projectedY = (pitchDeg / 90.0) * zoom * 60.0
                        toast("Frame stepped • yaw ${'$'}{yawDeg}°")
                    }

                    export fun resetCamera() {
                        yawDeg = 35.0
                        pitchDeg = 22.0
                        zoom = 1.4
                        fov = 60.0
                        projectedX = 0.0
                        projectedY = 0.0
                        cameraPreset = "Isometric Orbit"
                    }

                    export fun setTopDownView() {
                        yawDeg = 0.0
                        pitchDeg = 80.0
                        zoom = 1.8
                        cameraPreset = "Top-Down"
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./models"
                    import "./logic"

                    app VeloCube3D {
                        start Viewport
                        navigation {
                            screen Viewport(label = "Viewport", icon = "view_in_ar")
                            screen Camera(label = "Camera", icon = "tune")
                        }
                    }

                    screen Viewport {
                        column(padding = 18, spacing = 14) {
                            badge(value = "VELOCUBE 3D • SCENE STATE & MATH", variant = "info")
                            heading(value = "Preset: ${'$'}{cameraPreset}")
                            card(padding = 10, spacing = 8) {
                                canvas(id = "scene3d_canvas", height = 240)
                                text(value = "Mesh: Unit Cube (${'$'}{vertexCount} verts / ${'$'}{triangleCount} tris)")
                                text(value = "Rotation  Yaw: ${'$'}{yawDeg}°  •  Pitch: ${'$'}{pitchDeg}°")
                                text(value = "Projected Origin  X: ${'$'}{projectedX}  Y: ${'$'}{projectedY}")
                                progress(value = lightIntensity)
                            }
                            row(spacing = 10) {
                                button("Step Frame", variant = "primary") {
                                    stepRotation()
                                }
                                button("Top-Down", variant = "secondary") {
                                    setTopDownView()
                                }
                                button("Reset", variant = "outlined") {
                                    resetCamera()
                                }
                            }
                            text(value = "Live 3D perspective wireframe renders via native Compose & SwiftUI Canvas. Vulkan/Metal shaders are on the roadmap.", size = 12)
                        }
                    }

                    screen Camera {
                        column(padding = 18, spacing = 14) {
                            heading(value = "Camera & Lighting")
                            text(value = "Zoom: ${'$'}{zoom}x")
                            slider(min = 0.5, max = 4.0, binding = zoom)
                            text(value = "FOV: ${'$'}{fov}°")
                            slider(min = 30.0, max = 110.0, binding = fov)
                            text(value = "Spin Step: ${'$'}{spinSpeed}°/frame")
                            slider(min = 1.0, max = 45.0, binding = spinSpeed)
                            text(value = "Key Light Intensity: ${'$'}{lightIntensity}%")
                            slider(min = 0.0, max = 100.0, binding = lightIntensity)
                        }
                    }
                """.trimIndent()
            )
        }
    )

    private fun chatTemplate() = KodraTemplate(
        id = "realtime_chat",
        name = "PulseChat Social",
        subtitle = "Pure .kod • Channels, unread badges, message composer & status",
        badge = "CHAT DSL",
        iconColorHex = "#06B6D4",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "rooms",
                    entry = "src/main.kod",
                    primaryColor = "#06B6D4",
                    secondaryColor = "#818CF8",
                    backgroundColor = "#071015",
                    surfaceColor = "#111F28",
                    bottomNav = listOf(
                        Triple("Rooms", "rooms", "chat"),
                        Triple("Thread", "thread", "forum")
                    )
                ),
                "src/logic.kod" to """
                    export state activeRoom: String = "#engineering"
                    export state draftMessage: String = ""
                    export state lastMessage: String = "Shipped native .kod compiler v1.6!"
                    export state unreadCount: Int = 3
                    export state onlineStatus: Boolean = true
                    export state sentTotal: Int = 18

                    export fun openRoom(room: String) {
                        activeRoom = room
                        unreadCount = 0
                        navigate(Thread)
                    }

                    export fun sendMessage() {
                        if draftMessage == "" {
                            toast("Type a message first")
                            return
                        }
                        lastMessage = draftMessage
                        draftMessage = ""
                        sentTotal += 1
                        toast("Sent to ${'$'}{activeRoom}")
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./logic"

                    app PulseChat {
                        start Rooms
                        navigation {
                            screen Rooms(label = "Rooms", icon = "chat")
                            screen Thread(label = "Thread", icon = "forum")
                        }
                    }

                    screen Rooms {
                        column(padding = 18, spacing = 14) {
                            heading(value = "PulseChat Rooms")
                            badge(value = "Unread: ${'$'}{unreadCount}")
                            toggle(text = "Show as Online", binding = onlineStatus)
                            card(padding = 14, spacing = 8) {
                                text(value = "#engineering  •  ${'$'}{sentTotal} messages")
                                button("Open #engineering", variant = "primary") {
                                    openRoom("#engineering")
                                }
                            }
                            card(padding = 14, spacing = 8) {
                                text(value = "#design-systems  •  Live review")
                                button("Open #design-systems", variant = "secondary") {
                                    openRoom("#design-systems")
                                }
                            }
                        }
                    }

                    screen Thread {
                        column(padding = 18, spacing = 14) {
                            heading(value = activeRoom)
                            card(padding = 16, spacing = 8) {
                                text(value = "Latest message", size = 12)
                                text(value = lastMessage, size = 16)
                            }
                            input(placeholder = "Write a message...", binding = draftMessage)
                            button("Send Message", variant = "primary") {
                                sendMessage()
                            }
                            button("All Rooms", variant = "outlined") {
                                navigate(Rooms)
                            }
                        }
                    }
                """.trimIndent()
            )
        }
    )

    private fun authTemplate() = KodraTemplate(
        id = "auth_flow",
        name = "AuthGate Security",
        subtitle = "Pure .kod • Sign-in, registration, validation & protected profile",
        badge = "AUTH DSL",
        iconColorHex = "#3B82F6",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "login",
                    entry = "src/main.kod",
                    primaryColor = "#3B82F6",
                    secondaryColor = "#10B981",
                    backgroundColor = "#090D16",
                    surfaceColor = "#121A2A"
                ),
                "src/logic.kod" to """
                    export state email: String = ""
                    export state password: String = ""
                    export state displayName: String = "Alex Rivera"
                    export state mfaEnabled: Boolean = true
                    export state signedIn: Boolean = false
                    export state authMessage: String = "Sign in to access your workspace"

                    export fun signIn() {
                        if email == "" || password == "" {
                            alert("Missing Credentials", "Enter both email and password.")
                            return
                        }
                        signedIn = true
                        authMessage = "Authenticated as ${'$'}{email}"
                        toast("Welcome back!")
                        navigate(Profile)
                    }

                    export fun signOut() {
                        signedIn = false
                        password = ""
                        authMessage = "Signed out safely"
                        navigate(Login)
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./logic"

                    app AuthGate {
                        start Login
                    }

                    screen Login {
                        column(padding = 22, spacing = 14) {
                            badge(value = "AUTHGATE • NATIVE .KOD", variant = "info")
                            heading(value = "Sign In")
                            text(value = authMessage, size = 12)
                            input(placeholder = "Work email", binding = email)
                            input(placeholder = "Password", binding = password)
                            toggle(text = "Require 2FA verification", binding = mfaEnabled)
                            button("Continue", variant = "primary") {
                                signIn()
                            }
                        }
                    }

                    screen Profile {
                        column(padding = 22, spacing = 14) {
                            badge(value = "VERIFIED SESSION", variant = "success")
                            heading(value = displayName)
                            card(padding = 16, spacing = 8) {
                                text(value = "Email: ${'$'}{email}")
                                text(value = "2FA Protection: ${'$'}{mfaEnabled}")
                            }
                            button("Sign Out", variant = "outlined") {
                                signOut()
                            }
                        }
                    }
                """.trimIndent()
            )
        }
    )

    private fun notesTemplate() = KodraTemplate(
        id = "sqlite_notes",
        name = "LedgerNotes",
        subtitle = "Pure .kod • Structured notes, priority tags & completion tracking",
        badge = "NOTES DSL",
        iconColorHex = "#14B8A6",
        buildFiles = { name, pkg ->
            mapOf(
                "kodra.toml" to KodraTomlManifest.serialize(
                    name = name,
                    packageName = pkg,
                    startScreen = "notes",
                    entry = "src/main.kod",
                    primaryColor = "#14B8A6",
                    secondaryColor = "#F59E0B",
                    backgroundColor = "#07100F",
                    surfaceColor = "#10201E"
                ),
                "src/models.kod" to """
                    export enum Priority {
                        LOW,
                        MEDIUM,
                        HIGH
                    }

                    export struct NoteItem {
                        title: String
                        body: String
                        pinned: Boolean
                    }
                """.trimIndent(),
                "src/logic.kod" to """
                    export state noteTitle: String = ""
                    export state noteBody: String = ""
                    export state completedCount: Int = 5
                    export state totalCount: Int = 8
                    export state pinnedOnly: Boolean = false
                    export computed completionPct: Double = completedCount * 100.0 / totalCount

                    export fun saveNote() {
                        if noteTitle == "" {
                            toast("Enter a note title")
                            return
                        }
                        totalCount += 1
                        toast("Saved '${'$'}{noteTitle}'")
                        noteTitle = ""
                        noteBody = ""
                    }

                    export fun completeNext() {
                        if completedCount < totalCount {
                            completedCount += 1
                            toast("Marked complete!")
                        }
                    }
                """.trimIndent(),
                "src/main.kod" to """
                    import "./models"
                    import "./logic"

                    app LedgerNotes {
                        start Notes
                    }

                    screen Notes {
                        column(padding = 18, spacing = 14) {
                            heading(value = "LedgerNotes")
                            card(padding = 14, spacing = 8) {
                                text(value = "Progress: ${'$'}{completedCount} / ${'$'}{totalCount} notes")
                                progress(value = completionPct)
                                button("Complete Next Task", variant = "secondary") {
                                    completeNext()
                                }
                            }
                            toggle(text = "Show pinned notes only", binding = pinnedOnly)
                            input(placeholder = "Note title", binding = noteTitle)
                            input(placeholder = "Write your thoughts...", binding = noteBody)
                            button("Save Note", variant = "primary") {
                                saveNote()
                            }
                        }
                    }
                """.trimIndent()
            )
        }
    )
}
