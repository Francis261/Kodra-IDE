package com.kodra.ide.builder.ios

import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.ir.IrApp
import com.kodra.ide.compiler.ir.IrExpr
import com.kodra.ide.compiler.ir.IrInstruction
import com.kodra.ide.compiler.ir.IrScreen
import com.kodra.ide.compiler.ir.IrWidget
import com.kodra.ide.core.IosProjectConfig
import com.kodra.ide.core.KodraNativeTypeConverter
import com.kodra.ide.core.KodraPlatform
import com.kodra.ide.core.NativeExtensionManifest
import com.kodra.ide.core.PlatformCapability
import com.kodra.ide.core.PlatformCapabilityMapper

/**
 * Generates a genuine native Swift 5.9+ / SwiftUI XcodeGen + SwiftPM project from shared Kodra IR.
 * Zero WebView wrapping and zero hardcoded signing credentials.
 */
object IosSwiftUiGenerator {

    fun generateProject(
        ir: IrApp,
        iosConfig: IosProjectConfig = defaultConfigFor(ir),
        extensions: List<NativeExtensionManifest> = emptyList()
    ): Map<String, String> {
        val iosExtensions = extensions.filter { it.platform == KodraPlatform.IOS }
        val extraCaps = iosExtensions.flatMap { it.capabilities }.toSet() + iosConfig.capabilities
        val allCaps = (ir.requiredCapabilities + extraCaps).distinct()
        val iosMeta = PlatformCapabilityMapper.iosMetadataFor(allCaps)
        val mergedEntitlements = linkedMapOf<String, String>().apply {
            putAll(iosMeta.entitlements)
            putAll(iosConfig.entitlements)
        }
        val appStructPrefix = toSwiftIdentifier(iosConfig.displayName).ifBlank { "Kodra" }
        val files = linkedMapOf<String, String>()

        files["Package.swift"] = buildPackageSwift(appStructPrefix, iosConfig)
        files["project.yml"] = buildProjectYml(appStructPrefix, iosConfig, iosMeta.frameworks, mergedEntitlements.isNotEmpty())
        files["Sources/App/${appStructPrefix}App.swift"] = buildAppEntry(appStructPrefix)
        files["Sources/App/Models.swift"] = buildModels(ir)
        files["Sources/App/AppStateStore.swift"] = buildStateStore(ir, iosConfig)
        files["Sources/App/ContentView.swift"] = buildContentView(ir)

        ir.screens.forEach { screen ->
            val viewName = screenViewName(screen.id)
            files["Sources/App/Screens/$viewName.swift"] = buildScreenView(screen, viewName, ir)
        }

        files["Sources/App/Resources/Info.plist"] = buildInfoPlist(iosConfig, iosMeta.infoPlistKeys)
        if (mergedEntitlements.isNotEmpty()) {
            files["Sources/App/Resources/$appStructPrefix.entitlements"] = buildEntitlementsPlist(mergedEntitlements)
        }
        files["Sources/App/Resources/Assets.xcassets/Contents.json"] = """{"info":{"author":"kodra","version":1}}"""
        files["Sources/App/Resources/Assets.xcassets/AppIcon.appiconset/Contents.json"] = """
{
  "images": [
    { "idiom": "universal", "platform": "ios", "size": "1024x1024" }
  ],
  "info": { "author": "kodra", "version": 1 }
}
""".trimIndent()

        files.putAll(IosStdLibGenerator.generate(ir, extraCaps))
        iosExtensions.forEach { ext ->
            val bridgeName = toSwiftIdentifier(ext.name) + "Bridge"
            files["Sources/App/NativeExtensions/$bridgeName.swift"] = buildSwiftExtensionBridge(bridgeName, ext)
        }

        files["README.md"] = buildReadme(iosConfig, appStructPrefix, allCaps)
        return files
    }

    fun defaultConfigFor(ir: IrApp): IosProjectConfig = IosProjectConfig(
        bundleId = ir.packageName,
        displayName = ir.name,
        deploymentTarget = "16.0",
        version = ir.versionName,
        buildNumber = ir.versionCode,
        capabilities = ir.requiredCapabilities.toSet()
    )

    private fun buildPackageSwift(name: String, cfg: IosProjectConfig): String = """
// swift-tools-version: 5.9
import PackageDescription

let package = Package(
    name: "$name",
    platforms: [
        .iOS(.v${cfg.deploymentTarget.substringBefore('.')})
    ],
    products: [
        .library(name: "$name", targets: ["${name}App"])
    ],
    targets: [
        .target(
            name: "${name}App",
            path: "Sources/App",
            exclude: ["Resources"]
        )
    ]
)
""".trimIndent()

    private fun buildProjectYml(
        name: String,
        cfg: IosProjectConfig,
        frameworks: List<String>,
        hasEntitlements: Boolean
    ): String = buildString {
        appendLine("name: $name")
        appendLine("options:")
        appendLine("  bundleIdPrefix: ${cfg.bundleId.substringBeforeLast('.', cfg.bundleId)}")
        appendLine("  deploymentTarget:")
        appendLine("    iOS: \"${cfg.deploymentTarget}\"")
        appendLine("targets:")
        appendLine("  $name:")
        appendLine("    type: application")
        appendLine("    platform: iOS")
        appendLine("    sources:")
        appendLine("      - Sources/App")
        appendLine("    info:")
        appendLine("      path: Sources/App/Resources/Info.plist")
        if (hasEntitlements) {
            appendLine("    entitlements:")
            appendLine("      path: Sources/App/Resources/$name.entitlements")
        }
        appendLine("    settings:")
        appendLine("      PRODUCT_BUNDLE_IDENTIFIER: ${cfg.bundleId}")
        appendLine("      MARKETING_VERSION: \"${cfg.version}\"")
        appendLine("      CURRENT_PROJECT_VERSION: \"${cfg.buildNumber}\"")
        appendLine("      TARGETED_DEVICE_FAMILY: \"${deviceFamilyCode(cfg.deviceFamilies)}\"")
        appendLine("      CODE_SIGN_STYLE: Automatic")
        appendLine("      # Supply signing credentials via macOS Keychain or CI env vars (never commit secrets).")
        if (!cfg.signingTeamId.isNullOrBlank()) {
            appendLine("      DEVELOPMENT_TEAM: \"${cfg.signingTeamId}\"")
        }
        if (frameworks.isNotEmpty()) {
            appendLine("    dependencies:")
            frameworks.forEach { fw ->
                appendLine("      - sdk: $fw.framework")
            }
        }
    }.trimEnd()

    private fun buildAppEntry(prefix: String): String = """
import SwiftUI

@main
struct ${prefix}App: App {
    @StateObject private var store = AppStateStore()

    var body: some Scene {
        WindowGroup {
            ContentView()
                .environmentObject(store)
                .onAppear { store.onAppStart() }
        }
    }
}
""".trimIndent()

    private fun buildModels(ir: IrApp): String = buildString {
        appendLine("import Foundation")
        appendLine()
        ir.enums.forEach { e ->
            appendLine("enum ${toSwiftIdentifier(e.name)}: String, CaseIterable, Codable {")
            e.values.forEach { v ->
                appendLine("    case ${toSwiftCamel(v)} = \"${escapeSwift(v)}\"")
            }
            appendLine("}")
            appendLine()
        }
        ir.models.forEach { m ->
            appendLine("struct ${toSwiftIdentifier(m.name)}: Identifiable, Codable {")
            appendLine("    var id = UUID()")
            m.fields.forEach { f ->
                val t = kodraTypeToSwift(f.type, f.nullable)
                appendLine("    var ${toSwiftCamel(f.name)}: $t")
            }
            appendLine("}")
            appendLine()
        }
        if (ir.enums.isEmpty() && ir.models.isEmpty()) {
            appendLine("// No custom models or enums declared.")
        }
    }.trimEnd()

    private fun buildStateStore(ir: IrApp, cfg: IosProjectConfig): String = buildString {
        appendLine("import Foundation")
        appendLine("import SwiftUI")
        appendLine("import UIKit")
        appendLine()
        appendLine("@MainActor")
        appendLine("final class AppStateStore: ObservableObject {")
        appendLine("    @Published var currentScreen: String = \"${escapeSwift(ir.startScreen)}\"")
        appendLine("    @Published var backStack: [String] = []")
        appendLine("    @Published var alertTitle: String? = nil")
        appendLine("    @Published var alertMessage: String? = nil")
        appendLine("    @Published var toastMessage: String? = nil")
        val mutableSlots = ir.stateSlots.filter { !it.isComputed }
        val computedSlots = ir.stateSlots.filter { it.isComputed }
        val computedNames = computedSlots.map { it.name }.toSet()
        val asyncFnNames = ir.functions.filter { it.isAsync }.map { it.name }.toSet()
        mutableSlots.forEach { slot ->
            val st = kodraTypeToSwift(slot.type, slot.nullable)
            val init = emitSwiftExpr(slot.initial, useSelf = false)
            appendLine("    @Published var ${toSwiftCamel(slot.name)}: $st = $init")
        }
        computedSlots.forEach { slot ->
            val st = kodraTypeToSwift(slot.type, slot.nullable)
            val expr = emitSwiftExpr(slot.initial, useSelf = false)
            appendLine("    var ${toSwiftCamel(slot.name)}: $st { $expr }")
        }
        appendLine()
        appendLine("    func onAppStart() {")
        if (ir.stateSlots.any { it.persist }) {
            ir.stateSlots.filter { it.persist }.forEach { slot ->
                val k = "kodra.${cfg.bundleId}.${slot.name}"
                appendLine("        if let saved = UserDefaults.standard.string(forKey: \"$k\") {")
                if (slot.type == KodraType.STRING) {
                    appendLine("            ${toSwiftCamel(slot.name)} = saved")
                }
                appendLine("        }")
            }
        }
        ir.onAppStart.forEach { emitSwiftInstruction(it, "        ", this, asyncFnNames = asyncFnNames, computedNames = computedNames) }
        appendLine("    }")
        appendLine()
        appendLine("    func navigate(to screenId: String) {")
        appendLine("        if currentScreen != screenId {")
        appendLine("            backStack.append(currentScreen)")
        appendLine("            currentScreen = screenId")
        appendLine("        }")
        appendLine("    }")
        appendLine()
        appendLine("    func goBack() {")
        appendLine("        if let prev = backStack.popLast() { currentScreen = prev }")
        appendLine("    }")
        appendLine()
        appendLine("    func copyToClipboard(_ text: String) {")
        appendLine("        UIPasteboard.general.string = text")
        appendLine("    }")
        appendLine()
        appendLine("    func triggerHaptic(_ style: String) {")
        appendLine("        let feedback = UIImpactFeedbackGenerator(style: style == \"heavy\" ? .heavy : .light)")
        appendLine("        feedback.impactOccurred()")
        appendLine("    }")
        appendLine()
        appendLine("    func shareText(_ text: String) {")
        appendLine("        guard let scene = UIApplication.shared.connectedScenes.first as? UIWindowScene,")
        appendLine("              let root = scene.windows.first?.rootViewController else { return }")
        appendLine("        let vc = UIActivityViewController(activityItems: [text], applicationActivities: nil)")
        appendLine("        root.present(vc, animated: true)")
        appendLine("    }")
        appendLine()
        appendLine("    func storageWrite(key: String, value: String) {")
        appendLine("        UserDefaults.standard.set(value, forKey: \"kodra.kv.\\(key)\")")
        appendLine("    }")
        appendLine()
        appendLine("    func storageRead(key: String, defaultValue: String = \"\") -> String {")
        appendLine("        UserDefaults.standard.string(forKey: \"kodra.kv.\\(key)\") ?? defaultValue")
        appendLine("    }")
        ir.functions.forEach { fn ->
            val params = fn.params.joinToString(", ") { "${toSwiftCamel(it.name)}: ${kodraTypeToSwift(it.type, it.nullable)}" }
            val asyncKw = if (fn.isAsync) " async" else ""
            appendLine()
            appendLine("    func ${toSwiftCamel(fn.name)}($params)$asyncKw {")
            fn.instructions.forEach { emitSwiftInstruction(it, "        ", this, asyncFnNames = asyncFnNames, computedNames = computedNames, inAsync = fn.isAsync) }
            appendLine("    }")
        }
        appendLine("}")
    }.trimEnd()

    private fun buildContentView(ir: IrApp): String = buildString {
        appendLine("import SwiftUI")
        appendLine()
        appendLine("struct ContentView: View {")
        appendLine("    @EnvironmentObject var store: AppStateStore")
        appendLine()
        appendLine("    var body: some View {")
        if (ir.bottomNav.isNotEmpty()) {
            appendLine("        TabView(selection: \$store.currentScreen) {")
            ir.bottomNav.forEach { item ->
                val vName = screenViewName(item.screenId)
                appendLine("            NavigationStack {")
                appendLine("                $vName()")
                appendLine("            }")
                appendLine("            .tabItem {")
                appendLine("                Label(\"${escapeSwift(item.label)}\", systemImage: \"${mapSfSymbol(item.icon)}\")")
                appendLine("            }")
                appendLine("            .tag(\"${escapeSwift(item.screenId)}\")")
            }
            appendLine("        }")
        } else {
            appendLine("        NavigationStack {")
            appendLine("            Group {")
            appendLine("                switch store.currentScreen {")
            ir.screens.forEach { s ->
                appendLine("                case \"${escapeSwift(s.id)}\":")
                appendLine("                    ${screenViewName(s.id)}()")
            }
            val fallback = ir.screens.firstOrNull { it.id == ir.startScreen } ?: ir.screens.firstOrNull()
            appendLine("                default:")
            if (fallback != null) {
                appendLine("                    ${screenViewName(fallback.id)}()")
            } else {
                appendLine("                    Text(\"No screens declared.\")")
            }
            appendLine("                }")
            appendLine("            }")
            appendLine("        }")
        }
        appendLine("        .alert(store.alertTitle ?? \"\", isPresented: Binding(")
        appendLine("            get: { store.alertTitle != nil },")
        appendLine("            set: { if !$0 { store.alertTitle = nil; store.alertMessage = nil } }")
        appendLine("        )) {")
        appendLine("            Button(\"OK\", role: .cancel) {}")
        appendLine("        } message: {")
        appendLine("            Text(store.alertMessage ?? \"\")")
        appendLine("        }")
        appendLine("    }")
        appendLine("}")
    }.trimEnd()

    private fun buildScreenView(screen: IrScreen, viewName: String, ir: IrApp): String = buildString {
        appendLine("import SwiftUI")
        appendLine()
        appendLine("struct $viewName: View {")
        appendLine("    @EnvironmentObject var store: AppStateStore")
        appendLine()
        appendLine("    var body: some View {")
        if (screen.scrollable) {
            appendLine("        ScrollView {")
            appendLine("            VStack(alignment: .leading, spacing: 12) {")
            screen.widgets.forEach { emitSwiftWidget(it, "                ", this, ir) }
            appendLine("            }")
            appendLine("            .padding(${screen.paddingDp})")
            appendLine("            .frame(maxWidth: .infinity, alignment: .leading)")
            appendLine("        }")
        } else {
            appendLine("        VStack(alignment: .leading, spacing: 12) {")
            screen.widgets.forEach { emitSwiftWidget(it, "            ", this, ir) }
            appendLine("        }")
            appendLine("        .padding(${screen.paddingDp})")
            appendLine("        .frame(maxWidth: .infinity, maxHeight: .infinity, alignment: .topLeading)")
        }
        if (screen.title.isNotBlank()) {
            appendLine("        .navigationTitle(\"${escapeSwift(screen.title)}\")")
        }
        val asyncFnNames = ir.functions.filter { it.isAsync }.map { it.name }.toSet()
        val computedNames = ir.stateSlots.filter { it.isComputed }.map { it.name }.toSet()
        if (screen.onScreenEnter.isNotEmpty()) {
            appendLine("        .onAppear {")
            screen.onScreenEnter.forEach { emitSwiftInstruction(it, "            ", this, storePrefix = "store.", asyncFnNames = asyncFnNames, computedNames = computedNames) }
            appendLine("        }")
        }
        if (screen.onScreenExit.isNotEmpty()) {
            appendLine("        .onDisappear {")
            screen.onScreenExit.forEach { emitSwiftInstruction(it, "            ", this, storePrefix = "store.", asyncFnNames = asyncFnNames, computedNames = computedNames) }
            appendLine("        }")
        }
        appendLine("    }")
        appendLine("}")
    }.trimEnd()

    private fun emitSwiftWidget(w: IrWidget, indent: String, sb: StringBuilder, ir: IrApp) {
        val inner = if (w.visibleIf != null) {
            sb.appendLine("${indent}if ${emitSwiftExpr(w.visibleIf, useSelf = false, prefix = "store.")} {")
            "$indent    "
        } else indent

        when (w.kind.lowercase()) {
            "heading" -> {
                val txt = w.text?.let { emitSwiftExpr(it, useSelf = false, prefix = "store.") } ?: "\"\""
                sb.appendLine("${inner}Text(String(describing: $txt)).font(.title2).fontWeight(.bold)")
            }
            "text", "badge", "chip" -> {
                val txt = w.text?.let { emitSwiftExpr(it, useSelf = false, prefix = "store.") } ?: "\"\""
                sb.appendLine("${inner}Text(String(describing: $txt))")
            }
            "button" -> {
                val label = w.text?.let { emitSwiftExpr(it, useSelf = false, prefix = "store.") } ?: "\"Action\""
                val asyncFnNames = ir.functions.filter { it.isAsync }.map { it.name }.toSet()
                val computedNames = ir.stateSlots.filter { it.isComputed }.map { it.name }.toSet()
                sb.appendLine("${inner}Button {")
                w.onClick.forEach { emitSwiftInstruction(it, "$inner    ", sb, storePrefix = "store.", asyncFnNames = asyncFnNames, computedNames = computedNames) }
                sb.appendLine("${inner}} label: {")
                sb.appendLine("${inner}    Text(String(describing: $label))")
                sb.appendLine("${inner}        .frame(maxWidth: .infinity)")
                sb.appendLine("${inner}}")
                sb.appendLine("${inner}.buttonStyle(.borderedProminent)")
            }
            "input" -> {
                val ph = escapeSwift(w.placeholder ?: "")
                val bind = w.binding?.let { "\$store.${toSwiftCamel(it)}" } ?: ".constant(\"\")"
                sb.appendLine("${inner}TextField(\"$ph\", text: $bind).textFieldStyle(.roundedBorder)")
            }
            "toggle", "checkbox" -> {
                val label = w.text?.let { emitSwiftExpr(it, useSelf = false, prefix = "store.") } ?: "\"\""
                val bind = w.binding?.let { "\$store.${toSwiftCamel(it)}" } ?: ".constant(false)"
                sb.appendLine("${inner}Toggle(String(describing: $label), isOn: $bind)")
            }
            "slider" -> {
                val bind = w.binding?.let { "\$store.${toSwiftCamel(it)}" } ?: ".constant(0.0)"
                val minV = w.minValue ?: 0.0
                val maxV = w.maxValue ?: 100.0
                sb.appendLine("${inner}Slider(value: $bind, in: $minV...$maxV)")
            }
            "spacer" -> sb.appendLine("${inner}Spacer().frame(height: ${w.heightDp ?: 12})")
            "divider" -> sb.appendLine("${inner}Divider()")
            "progress" -> sb.appendLine("${inner}ProgressView()")
            "icon" -> sb.appendLine("${inner}Image(systemName: \"${mapSfSymbol(w.icon)}\")")
            "row" -> {
                sb.appendLine("${inner}HStack(spacing: ${w.spacingDp ?: 8}) {")
                w.children.forEach { emitSwiftWidget(it, "$inner    ", sb, ir) }
                sb.appendLine("${inner}}")
            }
            "column", "card" -> {
                sb.appendLine("${inner}VStack(alignment: .leading, spacing: ${w.spacingDp ?: 8}) {")
                w.children.forEach { emitSwiftWidget(it, "$inner    ", sb, ir) }
                sb.appendLine("${inner}}")
                if (w.kind.lowercase() == "card") {
                    sb.appendLine("${inner}.padding(${w.paddingDp ?: 12})")
                    sb.appendLine("${inner}.background(Color(.secondarySystemBackground))")
                    sb.appendLine("${inner}.clipShape(RoundedRectangle(cornerRadius: 12))")
                }
            }
            "image" -> {
                val urlExpr = (w.value ?: w.text)?.let { emitSwiftExpr(it, useSelf = false, prefix = "store.") } ?: "\"\""
                sb.appendLine("${inner}AsyncImage(url: URL(string: String(describing: $urlExpr))) { img in")
                sb.appendLine("${inner}    img.resizable().scaledToFit()")
                sb.appendLine("${inner}} placeholder: {")
                sb.appendLine("${inner}    ProgressView()")
                sb.appendLine("${inner}}")
            }
            "canvas" -> {
                val h = (w.heightDp ?: 220).coerceIn(80, 520)
                when (w.id) {
                    "game2d_canvas" -> {
                        sb.appendLine("${inner}Canvas { context, size in")
                        sb.appendLine("${inner}    let shipX = CGFloat(min(max(Double(store.playerX), 5), 95) / 100.0) * size.width")
                        sb.appendLine("${inner}    let shipY = size.height * 0.76")
                        sb.appendLine("${inner}    for i in 1...2 {")
                        sb.appendLine("${inner}        var lane = Path(); let lx = size.width * CGFloat(i) / 3.0")
                        sb.appendLine("${inner}        lane.move(to: CGPoint(x: lx, y: 0)); lane.addLine(to: CGPoint(x: lx, y: size.height))")
                        sb.appendLine("${inner}        context.stroke(lane, with: .color(.white.opacity(0.2)), lineWidth: 1.2)")
                        sb.appendLine("${inner}    }")
                        sb.appendLine("${inner}    var ship = Path()")
                        sb.appendLine("${inner}    ship.move(to: CGPoint(x: shipX, y: shipY - 24))")
                        sb.appendLine("${inner}    ship.addLine(to: CGPoint(x: shipX - 16, y: shipY + 16))")
                        sb.appendLine("${inner}    ship.addLine(to: CGPoint(x: shipX + 16, y: shipY + 16))")
                        sb.appendLine("${inner}    ship.closeSubpath()")
                        sb.appendLine("${inner}    context.fill(ship, with: .color(.cyan))")
                        sb.appendLine("${inner}    let fuelFrac = CGFloat(min(max(store.fuel / 100.0, 0), 1))")
                        sb.appendLine("${inner}    context.fill(Path(CGRect(x: 12, y: 12, width: (size.width - 24) * fuelFrac, height: 8)), with: .color(.pink))")
                        sb.appendLine("${inner}}")
                        sb.appendLine("${inner}.frame(height: $h)")
                        sb.appendLine("${inner}.background(Color(red: 0.04, green: 0.02, blue: 0.07))")
                        sb.appendLine("${inner}.clipShape(RoundedRectangle(cornerRadius: 12))")
                    }
                    "scene3d_canvas" -> {
                        sb.appendLine("${inner}Canvas { context, size in")
                        sb.appendLine("${inner}    let cx = size.width / 2; let cy = size.height / 2")
                        sb.appendLine("${inner}    let yaw = store.yawDeg * .pi / 180.0; let pitch = store.pitchDeg * .pi / 180.0")
                        sb.appendLine("${inner}    let fovRad = min(max(store.fov, 30), 110) * .pi / 180.0")
                        sb.appendLine("${inner}    let focal = Double(min(size.width, size.height)) * 0.42 / tan(fovRad / 2.0) * min(max(store.zoom, 0.4), 4.0)")
                        sb.appendLine("${inner}    let verts: [(Double, Double, Double)] = [(-1,-1,-1),(1,-1,-1),(1,1,-1),(-1,1,-1),(-1,-1,1),(1,-1,1),(1,1,1),(-1,1,1)]")
                        sb.appendLine("${inner}    let proj = verts.map { v -> CGPoint in")
                        sb.appendLine("${inner}        let x1 = v.0 * cos(yaw) - v.2 * sin(yaw)")
                        sb.appendLine("${inner}        let z1 = v.0 * sin(yaw) + v.2 * cos(yaw)")
                        sb.appendLine("${inner}        let y2 = v.1 * cos(pitch) - z1 * sin(pitch)")
                        sb.appendLine("${inner}        let z2 = v.1 * sin(pitch) + z1 * cos(pitch) + 4.5")
                        sb.appendLine("${inner}        return CGPoint(x: cx + CGFloat(x1 / z2 * focal), y: cy + CGFloat(y2 / z2 * focal))")
                        sb.appendLine("${inner}    }")
                        sb.appendLine("${inner}    let alpha = min(max(0.35 + (store.lightIntensity / 100.0) * 0.65, 0.25), 1.0)")
                        sb.appendLine("${inner}    let edges = [(0,1),(1,2),(2,3),(3,0),(4,5),(5,6),(6,7),(7,4),(0,4),(1,5),(2,6),(3,7)]")
                        sb.appendLine("${inner}    for (a, b) in edges {")
                        sb.appendLine("${inner}        var p = Path(); p.move(to: proj[a]); p.addLine(to: proj[b])")
                        sb.appendLine("${inner}        context.stroke(p, with: .color(.purple.opacity(alpha)), lineWidth: 2.5)")
                        sb.appendLine("${inner}    }")
                        sb.appendLine("${inner}}")
                        sb.appendLine("${inner}.frame(height: $h)")
                        sb.appendLine("${inner}.background(Color(red: 0.03, green: 0.03, blue: 0.07))")
                        sb.appendLine("${inner}.clipShape(RoundedRectangle(cornerRadius: 12))")
                    }
                    else -> {
                        sb.appendLine("${inner}Canvas { context, size in")
                        sb.appendLine("${inner}    let r = min(size.width, size.height) * 0.28")
                        sb.appendLine("${inner}    context.stroke(Path(ellipseIn: CGRect(x: size.width/2 - r, y: size.height/2 - r, width: r*2, height: r*2)), with: .color(.cyan), lineWidth: 2)")
                        sb.appendLine("${inner}}")
                        sb.appendLine("${inner}.frame(height: $h)")
                        sb.appendLine("${inner}.background(Color(.secondarySystemBackground))")
                        sb.appendLine("${inner}.clipShape(RoundedRectangle(cornerRadius: 12))")
                    }
                }
            }
            else -> {
                val txt = w.text?.let { emitSwiftExpr(it, useSelf = false, prefix = "store.") } ?: "\"${escapeSwift(w.kind)}\""
                sb.appendLine("${inner}Text(String(describing: $txt))")
            }
        }
        if (w.visibleIf != null) sb.appendLine("${indent}}")
    }

    private fun emitSwiftInstruction(
        ins: IrInstruction,
        indent: String,
        sb: StringBuilder,
        storePrefix: String = "",
        asyncFnNames: Set<String> = emptySet(),
        computedNames: Set<String> = emptySet(),
        inAsync: Boolean = false
    ) {
        when (ins) {
            is IrInstruction.Navigate -> sb.appendLine("${indent}${storePrefix}navigate(to: \"${escapeSwift(ins.screenId)}\")")
            is IrInstruction.NavigateBack -> sb.appendLine("${indent}${storePrefix}goBack()")
            is IrInstruction.StoreState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.name)} = ${emitSwiftExpr(ins.value, useSelf = false, prefix = storePrefix)}")
            is IrInstruction.AddState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.name)} += ${emitSwiftExpr(ins.delta, useSelf = false, prefix = storePrefix)}")
            is IrInstruction.SubState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.name)} -= ${emitSwiftExpr(ins.delta, useSelf = false, prefix = storePrefix)}")
            is IrInstruction.MulState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.name)} *= ${emitSwiftExpr(ins.factor, useSelf = false, prefix = storePrefix)}")
            is IrInstruction.DivState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.name)} /= ${emitSwiftExpr(ins.divisor, useSelf = false, prefix = storePrefix)}")
            is IrInstruction.ToggleState -> if (ins.name in computedNames) sb.appendLine("${indent}// computed '${ins.name}'") else sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.name)}.toggle()")
            is IrInstruction.Alert -> {
                sb.appendLine("${indent}${storePrefix}alertTitle = \"${escapeSwift(ins.title)}\"")
                sb.appendLine("${indent}${storePrefix}alertMessage = String(describing: ${emitSwiftExpr(ins.message, useSelf = false, prefix = storePrefix)})")
            }
            is IrInstruction.Toast -> sb.appendLine("${indent}${storePrefix}toastMessage = String(describing: ${emitSwiftExpr(ins.message, useSelf = false, prefix = storePrefix)})")
            is IrInstruction.Log -> sb.appendLine("${indent}print(\"[${ins.level}] \\(${emitSwiftExpr(ins.message, useSelf = false, prefix = storePrefix)})\")")
            is IrInstruction.ClipboardCopy -> sb.appendLine("${indent}${storePrefix}copyToClipboard(String(describing: ${emitSwiftExpr(ins.value, useSelf = false, prefix = storePrefix)}))")
            is IrInstruction.Share -> sb.appendLine("${indent}${storePrefix}shareText(String(describing: ${emitSwiftExpr(ins.text, useSelf = false, prefix = storePrefix)}))")
            is IrInstruction.Haptic -> sb.appendLine("${indent}${storePrefix}triggerHaptic(\"${escapeSwift(ins.style)}\")")
            is IrInstruction.StorageWrite -> sb.appendLine("${indent}${storePrefix}storageWrite(key: String(describing: ${emitSwiftExpr(ins.key, useSelf = false, prefix = storePrefix)}), value: String(describing: ${emitSwiftExpr(ins.value, useSelf = false, prefix = storePrefix)}))")
            is IrInstruction.StorageRead -> {
                val def = ins.defaultValue?.let { "String(describing: ${emitSwiftExpr(it, useSelf = false, prefix = storePrefix)})" } ?: "\"\""
                sb.appendLine("${indent}${storePrefix}${toSwiftCamel(ins.targetVar)} = ${storePrefix}storageRead(key: String(describing: ${emitSwiftExpr(ins.key, useSelf = false, prefix = storePrefix)}), defaultValue: $def)")
            }
            is IrInstruction.InvokeFn -> {
                val args = ins.args.joinToString(", ") { emitSwiftExpr(it, useSelf = false, prefix = storePrefix) }
                val callStr = "${storePrefix}${toSwiftCamel(ins.name)}($args)"
                if (ins.name in asyncFnNames && !inAsync) {
                    sb.appendLine("${indent}Task { await $callStr }")
                } else if (ins.name in asyncFnNames) {
                    sb.appendLine("${indent}await $callStr")
                } else {
                    sb.appendLine("${indent}$callStr")
                }
            }
            is IrInstruction.Branch -> {
                sb.appendLine("${indent}if ${emitSwiftExpr(ins.condition, useSelf = false, prefix = storePrefix)} {")
                ins.thenBlock.forEach { emitSwiftInstruction(it, "$indent    ", sb, storePrefix, asyncFnNames, computedNames, inAsync) }
                if (ins.elseBlock.isNotEmpty()) {
                    sb.appendLine("${indent}} else {")
                    ins.elseBlock.forEach { emitSwiftInstruction(it, "$indent    ", sb, storePrefix, asyncFnNames, computedNames, inAsync) }
                }
                sb.appendLine("${indent}}")
            }
            is IrInstruction.NativeCall -> {
                val bridge = toSwiftIdentifier(ins.extension) + "Bridge"
                val fn = toSwiftCamel(ins.method)
                val args = ins.args.joinToString(", ") { emitSwiftExpr(it, useSelf = false, prefix = storePrefix) }
                sb.appendLine("${indent}do {")
                val callExpr = "try $bridge().$fn($args)"
                if (ins.targetVar != null) {
                    sb.appendLine("${indent}    let result = $callExpr")
                    sb.appendLine("${indent}    ${storePrefix}${toSwiftCamel(ins.targetVar)} = String(describing: result)")
                } else {
                    sb.appendLine("${indent}    _ = $callExpr")
                }
                ins.onSuccess.forEach { emitSwiftInstruction(it, "$indent    ", sb, storePrefix) }
                sb.appendLine("${indent}} catch {")
                ins.onError.forEach { emitSwiftInstruction(it, "$indent    ", sb, storePrefix) }
                sb.appendLine("${indent}}")
            }
            else -> sb.appendLine("${indent}// TODO(iOS): lower ${ins::class.simpleName}")
        }
    }

    private fun emitSwiftExpr(expr: IrExpr, useSelf: Boolean, prefix: String = if (useSelf) "self." else ""): String = when (expr) {
        is IrExpr.ConstString -> "\"${escapeSwift(expr.value)}\""
        is IrExpr.ConstNumber -> if (expr.isInt) "${expr.value.toInt()}" else "${expr.value}"
        is IrExpr.ConstBool -> if (expr.value) "true" else "false"
        is IrExpr.ConstNull -> "nil"
        is IrExpr.LoadState -> "$prefix${toSwiftCamel(expr.name)}"
        is IrExpr.Concat -> expr.parts.joinToString(" + ") { "String(describing: ${emitSwiftExpr(it, useSelf, prefix)})" }
        is IrExpr.BinOp -> "(${emitSwiftExpr(expr.left, useSelf, prefix)} ${expr.op} ${emitSwiftExpr(expr.right, useSelf, prefix)})"
        is IrExpr.UnOp -> "${expr.op}(${emitSwiftExpr(expr.operand, useSelf, prefix)})"
        is IrExpr.ListLiteral -> "[${expr.elements.joinToString(", ") { emitSwiftExpr(it, useSelf, prefix) }}]"
        is IrExpr.MapLiteral -> {
            if (expr.entries.isEmpty()) "[:]"
            else "[" + expr.entries.entries.joinToString(", ") { "\"${escapeSwift(it.key)}\": ${emitSwiftExpr(it.value, useSelf, prefix)}" } + "]"
        }
        is IrExpr.IndexGet -> "${emitSwiftExpr(expr.target, useSelf, prefix)}[${emitSwiftExpr(expr.index, useSelf, prefix)}]"
        is IrExpr.MemberGet -> "${emitSwiftExpr(expr.target, useSelf, prefix)}.${toSwiftCamel(expr.member)}"
        is IrExpr.Call -> "${toSwiftCamel(expr.name)}(${expr.args.joinToString(", ") { emitSwiftExpr(it, useSelf, prefix) }})"
        is IrExpr.Ternary -> "(${emitSwiftExpr(expr.condition, useSelf, prefix)} ? ${emitSwiftExpr(expr.thenExpr, useSelf, prefix)} : ${emitSwiftExpr(expr.elseExpr, useSelf, prefix)})"
    }

    private fun buildSwiftExtensionBridge(bridgeName: String, ext: NativeExtensionManifest): String = buildString {
        appendLine("import Foundation")
        appendLine()
        appendLine("/// Generated type-safe Swift bridge for Kodra native extension '${ext.name}' v${ext.version}.")
        appendLine("public final class $bridgeName {")
        appendLine("    public init() {}")
        ext.methods.forEach { m ->
            val params = m.params.joinToString(", ") { p ->
                "_ ${toSwiftCamel(p.name)}: ${KodraNativeTypeConverter.toSwiftType(p.type, p.nullable)}"
            }
            val ret = KodraNativeTypeConverter.toSwiftType(m.returnType, m.returnNullable)
            val throwsKw = if (m.throwsErrors) "throws " else ""
            val asyncKw = if (m.isAsync) "async " else ""
            val tryKw = if (m.throwsErrors) "try " else ""
            val awaitKw = if (m.isAsync) "await " else ""
            val args = m.params.joinToString(", ") { toSwiftCamel(it.name) }
            val retClause = if (ret == "Void") "" else " -> $ret"
            appendLine()
            appendLine("    public func ${toSwiftCamel(m.kodraName)}($params) $asyncKw$throwsKw$retClause {")
            val target = if (m.isStatic) "${ext.entryClass}.${m.nativeMethod}($args)" else "${ext.entryClass}().${m.nativeMethod}($args)"
            if (ret == "Void") {
                appendLine("        $tryKw$awaitKw$target")
            } else {
                appendLine("        return $tryKw$awaitKw$target")
            }
            appendLine("    }")
        }
        appendLine("}")
    }.trimEnd()

    private fun buildInfoPlist(cfg: IosProjectConfig, usageKeys: Map<String, String>): String = buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        appendLine("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">")
        appendLine("<plist version=\"1.0\">")
        appendLine("<dict>")
        appendLine("    <key>CFBundleDisplayName</key>")
        appendLine("    <string>${escapeXml(cfg.displayName)}</string>")
        appendLine("    <key>CFBundleIdentifier</key>")
        appendLine("    <string>${escapeXml(cfg.bundleId)}</string>")
        appendLine("    <key>CFBundleShortVersionString</key>")
        appendLine("    <string>${escapeXml(cfg.version)}</string>")
        appendLine("    <key>CFBundleVersion</key>")
        appendLine("    <string>${cfg.buildNumber}</string>")
        appendLine("    <key>UILaunchScreen</key>")
        appendLine("    <dict/>")
        usageKeys.forEach { (k, v) ->
            appendLine("    <key>${escapeXml(k)}</key>")
            appendLine("    <string>${escapeXml(v)}</string>")
        }
        appendLine("</dict>")
        appendLine("</plist>")
    }.trimEnd()

    private fun buildEntitlementsPlist(entitlements: Map<String, String>): String = buildString {
        appendLine("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
        appendLine("<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">")
        appendLine("<plist version=\"1.0\">")
        appendLine("<dict>")
        entitlements.forEach { (k, v) ->
            appendLine("    <key>${escapeXml(k)}</key>")
            if (v.equals("true", true)) appendLine("    <true/>")
            else if (v.equals("false", true)) appendLine("    <false/>")
            else appendLine("    <string>${escapeXml(v)}</string>")
        }
        appendLine("</dict>")
        appendLine("</plist>")
    }.trimEnd()

    private fun buildReadme(cfg: IosProjectConfig, prefix: String, caps: List<PlatformCapability>): String = """
# ${cfg.displayName} (iOS — Swift / SwiftUI)

Generated by **Kodra IDE** (Phase 4b native Swift/SwiftUI backend).

- **Bundle ID:** `${cfg.bundleId}`
- **Deployment Target:** iOS ${cfg.deploymentTarget}
- **Capabilities:** ${if (caps.isEmpty()) "none" else caps.joinToString { it.id }}

## Building & Signing

Native iOS compilation, framework linking, code signing, and `.ipa` packaging require **macOS with Xcode**.

```bash
xcodegen generate   # generates $prefix.xcodeproj from project.yml
open $prefix.xcodeproj
```

Supply signing identities and provisioning credentials via macOS Keychain or CI environment variables — never commit secrets.
""".trimIndent()

    private fun kodraTypeToSwift(type: KodraType, nullable: Boolean): String {
        val base = when (type) {
            KodraType.STRING, KodraType.CHAR, KodraType.COLOR, KodraType.URL, KodraType.DATE -> "String"
            KodraType.INT, KodraType.LONG -> "Int"
            KodraType.FLOAT, KodraType.NUMBER -> "Double"
            KodraType.BOOLEAN -> "Bool"
            KodraType.ARRAY -> "[Any]"
            KodraType.OBJECT -> "[String: Any]"
            KodraType.FUNCTION -> "() -> Void"
            KodraType.VOID -> "Void"
            KodraType.ANY, KodraType.UNKNOWN -> "Any"
        }
        return if (nullable && base != "Void") "$base?" else base
    }

    private fun deviceFamilyCode(families: Set<String>): String {
        val hasPhone = families.any { it.equals("iphone", true) }
        val hasPad = families.any { it.equals("ipad", true) }
        return when {
            hasPhone && hasPad -> "1,2"
            hasPad -> "2"
            else -> "1"
        }
    }

    private fun screenViewName(id: String): String = toSwiftIdentifier(id).ifBlank { "Home" } + "View"

    private fun toSwiftIdentifier(raw: String): String =
        raw.split(Regex("[^A-Za-z0-9]+"))
            .filter { it.isNotBlank() }
            .joinToString("") { it.replaceFirstChar { c -> c.uppercaseChar() } }
            .ifBlank { "Item" }

    private fun toSwiftCamel(raw: String): String {
        val pascal = toSwiftIdentifier(raw)
        return pascal.replaceFirstChar { it.lowercaseChar() }
    }

    private fun mapSfSymbol(icon: String?): String = when (icon?.lowercase()) {
        "home" -> "house"
        "settings" -> "gearshape"
        "search" -> "magnifyingglass"
        "person", "profile" -> "person"
        "add", "plus" -> "plus"
        "star" -> "star"
        "heart", "favorite" -> "heart"
        "info" -> "info.circle"
        else -> "square.grid.2x2"
    }

    private fun escapeSwift(s: String): String =
        s.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", "\\n")

    private fun escapeXml(s: String): String =
        s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;").replace("\"", "&quot;")
}
