package com.kodra.ide.compiler.parser

import com.kodra.ide.compiler.ast.KodraAction
import com.kodra.ide.compiler.ast.KodraAppConfig
import com.kodra.ide.compiler.ast.KodraComponent
import com.kodra.ide.compiler.ast.KodraEnumDecl
import com.kodra.ide.compiler.ast.KodraExpr
import com.kodra.ide.compiler.ast.KodraFunctionDecl
import com.kodra.ide.compiler.ast.KodraModelDecl
import com.kodra.ide.compiler.ast.KodraModelField
import com.kodra.ide.compiler.ast.KodraNavItem
import com.kodra.ide.compiler.ast.KodraParam
import com.kodra.ide.compiler.ast.KodraProgram
import com.kodra.ide.compiler.ast.KodraScreen
import com.kodra.ide.compiler.ast.KodraStateDecl
import com.kodra.ide.compiler.ast.KodraSwitchCase
import com.kodra.ide.compiler.ast.KodraThemeConfig
import com.kodra.ide.compiler.ast.KodraType
import com.kodra.ide.compiler.diagnostics.CompilerStage
import com.kodra.ide.compiler.diagnostics.DiagnosticBag
import com.kodra.ide.compiler.diagnostics.SourceSpan
import com.kodra.ide.compiler.lang.KodraLangFile
import com.kodra.ide.compiler.lang.KodraLangLowering
import com.kodra.ide.compiler.lang.KodraLangParser
import com.kodra.ide.compiler.lang.KodraLangSemanticAnalyzer
import com.kodra.ide.compiler.lexer.KodraSourceFormat
import com.kodra.ide.core.ImportKind
import com.kodra.ide.core.KodraFileFormats
import com.kodra.ide.core.KodraFormatValidator
import com.kodra.ide.core.KodraSourceDiscovery
import com.kodra.ide.core.KodraTomlManifest
import com.kodra.ide.core.LockfileInfo
import com.kodra.ide.core.ModuleManifestInfo
import com.kodra.ide.language.KodraSpec

/**
 * Parses either a single Kodra file or a multi-file project map (relativePath -> content)
 * into a formal KodraProgram AST while preserving exact source spans.
 */
object KodraParser {

    fun parseProject(
        files: Map<String, String>,
        diagnostics: DiagnosticBag
    ): KodraProgram? {
        val normalizedFiles = linkedMapOf<String, String>()
        files.forEach { (k, v) -> normalizedFiles[KodraFileFormats.normalizePath(k)] = v }
        val discovered = KodraSourceDiscovery.discover(normalizedFiles, diagnostics)

        // Validate module manifests (.kmod) and lockfiles (kodra.lock / *.klock)
        val parsedModules = linkedMapOf<String, ModuleManifestInfo>()
        discovered.moduleManifests.forEach { modPath ->
            val info = KodraFormatValidator.validateModuleManifest(
                path = modPath,
                content = normalizedFiles[modPath].orEmpty(),
                diagnostics = diagnostics,
                projectFiles = normalizedFiles.keys
            )
            if (info != null && info.name.isNotBlank()) {
                parsedModules[info.name] = info
            }
        }
        var activeLockfile: LockfileInfo? = null
        discovered.lockfiles.forEach { lockPath ->
            val lock = KodraFormatValidator.validateLockfile(
                path = lockPath,
                content = normalizedFiles[lockPath].orEmpty(),
                diagnostics = diagnostics
            )
            if (activeLockfile == null && lock != null) activeLockfile = lock
        }

        val manifestEntry = discovered.manifestPath?.let { path ->
            normalizedFiles.entries.firstOrNull { it.key == path }
        } ?: normalizedFiles.entries.firstOrNull { it.key in discovered.sourceFiles }
          ?: normalizedFiles.entries.firstOrNull { it.key in discovered.legacySourceFiles }
          ?: normalizedFiles.entries.firstOrNull { it.key in discovered.workspaceFiles }

        if (manifestEntry == null) {
            diagnostics.error(
                code = "KDR1001",
                stage = CompilerStage.PARSER,
                message = "No 'kodra.toml', 'kodra.json', or '.kod' source file found in project.",
                span = SourceSpan.unknown(KodraFileFormats.TOML_MANIFEST_FILE),
                hint = "Create a kodra.toml manifest and src/main.kod at the project root."
            )
            return null
        }

        // Guard against passing a .kpkg archive as the manifest/source entry
        if (!KodraFormatValidator.validateNotArchiveAsSource(manifestEntry.key, diagnostics)) {
            return null
        }

        val isTomlManifest = manifestEntry.key.lowercase().endsWith(KodraFileFormats.TOML_MANIFEST_FILE)
        val isStandaloneKod = manifestEntry.key.lowercase().endsWith(KodraFileFormats.SOURCE_EXT) &&
            KodraSourceFormat.detect(manifestEntry.value) == KodraSourceFormat.KODRA_LANG
        if (isTomlManifest || isStandaloneKod) {
            return parseNativeProject(
                manifestKey = manifestEntry.key,
                manifestContent = manifestEntry.value,
                isTomlManifest = isTomlManifest,
                normalizedFiles = normalizedFiles,
                discovered = discovered,
                parsedModules = parsedModules,
                activeLockfile = activeLockfile,
                diagnostics = diagnostics
            )
        }

        val manifestNode = JsonParser(manifestEntry.key, manifestEntry.value, diagnostics).parse()
        val manifestObj = manifestNode as? JsonObject
        if (manifestObj == null) {
            if (manifestNode != null) {
                diagnostics.error(
                    code = "KDR1002",
                    stage = CompilerStage.PARSER,
                    message = "Root of '${manifestEntry.key}' must be a JSON object.",
                    span = manifestNode.span
                )
            }
            return null
        }

        val kodraObj = manifestObj.obj("kodra")
        val specVersion = kodraObj?.string("version") ?: KodraSpec.SPEC_VERSION
        if (kodraObj == null) {
            diagnostics.warning(
                code = "KDR1003",
                stage = CompilerStage.PARSER,
                message = "Missing 'kodra.version' header; defaulting to ${KodraSpec.SPEC_VERSION}.",
                span = manifestObj.span,
                hint = "Add \"kodra\": { \"version\": \"1.0\" } at the top of kodra.json."
            )
        } else if (specVersion !in KodraSpec.SUPPORTED_VERSIONS) {
            diagnostics.warning(
                code = "KDR1004",
                stage = CompilerStage.PARSER,
                message = "Kodra spec version '$specVersion' may not match compiler v${KodraSpec.SPEC_VERSION}.",
                span = kodraObj.span
            )
        }
        KodraFormatValidator.validateProjectManifestExtensions(manifestEntry.key, manifestObj, diagnostics)

        val appObj = manifestObj.obj("app")
        if (appObj == null) {
            diagnostics.error(
                code = "KDR1005",
                stage = CompilerStage.PARSER,
                message = "Missing required 'app' configuration object.",
                span = manifestObj.span,
                hint = "Add \"app\": { \"name\": \"My App\", \"package\": \"com.example.myapp\" }."
            )
        }
        val appConfig = KodraAppConfig(
            name = appObj?.string("name") ?: "Untitled Kodra App",
            packageName = appObj?.string("package") ?: "com.example.kodraapp",
            versionName = appObj?.string("versionName") ?: "1.0.0",
            versionCode = appObj?.int("versionCode") ?: 1,
            minSdk = appObj?.int("minSdk") ?: 24,
            startScreen = appObj?.string("startScreen") ?: "home",
            span = appObj?.span ?: manifestObj.span
        )

        val themeObj = manifestObj.obj("theme")
        val theme = KodraThemeConfig(
            primaryColor = themeObj?.string("primary") ?: "#22D3EE",
            secondaryColor = themeObj?.string("secondary") ?: "#818CF8",
            backgroundColor = themeObj?.string("background") ?: "#0B0F14",
            surfaceColor = themeObj?.string("surface") ?: "#151C26",
            darkMode = themeObj?.boolean("darkMode") ?: true,
            span = themeObj?.span ?: manifestObj.span
        )

        val stateList = mutableListOf<KodraStateDecl>()
        val functionsList = mutableListOf<KodraFunctionDecl>()
        val screensList = mutableListOf<KodraScreen>()
        val modelsList = mutableListOf<KodraModelDecl>()
        val enumsList = mutableListOf<KodraEnumDecl>()
        val bottomNavList = mutableListOf<KodraNavItem>()

        fun parseBottomNav(arr: JsonArray?) {
            arr?.elements?.forEach { elem ->
                val obj = elem as? JsonObject ?: return@forEach
                val screenId = obj.string("screen") ?: return@forEach
                val label = obj.string("label") ?: screenId.replaceFirstChar { it.uppercase() }
                val icon = obj.string("icon") ?: "home"
                bottomNavList.add(KodraNavItem(label, screenId, icon, obj.span))
            }
        }

        // Inline state, models, enums, functions, screens, bottomNav in manifest
        parseModels(manifestObj.arr("models"), modelsList, diagnostics)
        parseEnums(manifestObj.arr("enums"), enumsList, diagnostics)
        parseStateBlock(manifestObj.obj("state"), stateList, diagnostics)
        parseStateArray(manifestObj.arr("state"), stateList, diagnostics)
        parseFunctions(manifestObj.arr("functions"), functionsList, diagnostics)
        parseBottomNav(manifestObj.arr("bottomNav"))
        manifestObj.arr("screens")?.elements?.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj != null) {
                parseScreen(obj, diagnostics)?.let { screensList.add(it) }
            } else {
                diagnostics.error("KDR1010", CompilerStage.PARSER, "Each entry in 'screens' must be an object.", elem.span)
            }
        }

        // Additional multi-file .kod sources (and deprecated .kodra / screens/*.json sources)
        val dependencyGraph = linkedMapOf<String, MutableList<String>>()
        val parsedLangFiles = mutableListOf<KodraLangFile>()
        val candidateSourcePaths = (discovered.sourceFiles + discovered.legacySourceFiles)
            .distinct()
            .filter { it != manifestEntry.key }
            .sorted()

        candidateSourcePaths.forEach { path ->
            val content = normalizedFiles[path] ?: return@forEach
            val format = KodraSourceFormat.detect(content)
            if (format == KodraSourceFormat.KODRA_LANG) {
                val langFile = KodraLangParser.parse(path, content, diagnostics)
                parsedLangFiles.add(langFile)
                langFile.imports.forEach { imp ->
                    val resolved = KodraSourceDiscovery.resolveImport(
                        specifier = imp.source,
                        fromFile = path,
                        projectFiles = normalizedFiles.keys,
                        modules = parsedModules,
                        lockfile = activeLockfile
                    )
                    if (resolved.kind == ImportKind.UNRESOLVED) {
                        diagnostics.error(
                            code = "KDR1094",
                            stage = CompilerStage.PARSER,
                            message = "Unresolved import '${imp.source}' in '$path'.",
                            span = imp.span
                        )
                    } else if (resolved.targetPath != null && KodraFileFormats.isSourceFile(resolved.targetPath)) {
                        dependencyGraph.getOrPut(path) { mutableListOf() }.add(resolved.targetPath)
                    }
                }
                return@forEach
            }

            val node = JsonParser(path, content, diagnostics).parse()
            val obj = node as? JsonObject ?: return@forEach

            // Resolve optional JSON "imports": ["./other", "kodra:ui", ...] declarations
            obj.arr("imports")?.elements?.forEach { elem ->
                val spec = (elem as? JsonString)?.value ?: return@forEach
                val resolved = KodraSourceDiscovery.resolveImport(
                    specifier = spec,
                    fromFile = path,
                    projectFiles = normalizedFiles.keys,
                    modules = parsedModules,
                    lockfile = activeLockfile
                )
                if (resolved.kind == ImportKind.UNRESOLVED) {
                    diagnostics.error(
                        code = "KDR1094",
                        stage = CompilerStage.PARSER,
                        message = "Unresolved import '$spec' in '$path'.",
                        span = elem.span
                    )
                } else if (resolved.targetPath != null && KodraFileFormats.isSourceFile(resolved.targetPath)) {
                    dependencyGraph.getOrPut(path) { mutableListOf() }.add(resolved.targetPath)
                }
            }

            parseModels(obj.arr("models"), modelsList, diagnostics)
            parseEnums(obj.arr("enums"), enumsList, diagnostics)
            parseBottomNav(obj.arr("bottomNav"))
            when {
                path.startsWith("screens/") || obj.get("components") != null -> {
                    if (obj.arr("screens") != null) {
                        obj.arr("screens")?.elements?.forEach { elem ->
                            (elem as? JsonObject)?.let { sObj ->
                                parseScreen(sObj, diagnostics)?.let { screensList.add(it) }
                            }
                        }
                    } else {
                        parseScreen(obj, diagnostics)?.let { screensList.add(it) }
                    }
                }
                path.startsWith("logic/") || obj.get("functions") != null || obj.get("state") != null -> {
                    parseStateBlock(obj.obj("state"), stateList, diagnostics)
                    parseStateArray(obj.arr("state"), stateList, diagnostics)
                    parseFunctions(obj.arr("functions"), functionsList, diagnostics)
                }
                else -> {
                    // Parse any screen/state/function blocks inside standalone .kod / .kodra files
                    parseStateBlock(obj.obj("state"), stateList, diagnostics)
                    parseStateArray(obj.arr("state"), stateList, diagnostics)
                    parseFunctions(obj.arr("functions"), functionsList, diagnostics)
                    obj.arr("screens")?.elements?.forEach { elem ->
                        (elem as? JsonObject)?.let { sObj ->
                            parseScreen(sObj, diagnostics)?.let { screensList.add(it) }
                        }
                    }
                }
            }
        }

        if (dependencyGraph.isNotEmpty()) {
            KodraSourceDiscovery.detectCircularImports(dependencyGraph, diagnostics)
        }

        if (parsedLangFiles.isNotEmpty()) {
            KodraLangSemanticAnalyzer.analyze(
                langFiles = parsedLangFiles,
                diagnostics = diagnostics,
                projectFiles = normalizedFiles.keys,
                modules = parsedModules,
                lockfile = activeLockfile
            )
            val lowered = KodraLangLowering.lower(parsedLangFiles, diagnostics)
            modelsList.addAll(lowered.models)
            enumsList.addAll(lowered.enums)
            stateList.addAll(lowered.state)
            functionsList.addAll(lowered.functions)
            screensList.addAll(lowered.screens)
            if (bottomNavList.isEmpty() && lowered.navItems.isNotEmpty()) {
                bottomNavList.addAll(lowered.navItems)
            }
        }

        // Also validate build.kodra.json if present for syntax errors
        normalizedFiles[KodraFileFormats.LEGACY_BUILD_CONFIG]?.let { buildJson ->
            val node = JsonParser(KodraFileFormats.LEGACY_BUILD_CONFIG, buildJson, diagnostics).parse()
            if (node != null && node !is JsonObject) {
                diagnostics.error("KDR1015", CompilerStage.PARSER, "build.kodra.json must contain a root JSON object.", node.span)
            }
        }

        val resolvedApp = if (appObj?.string("startScreen") == null && screensList.isNotEmpty() && screensList.none { it.id == "home" }) {
            appConfig.copy(startScreen = screensList.first().id)
        } else {
            appConfig
        }

        val onAppStart = manifestObj.arr("onAppStart")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList()

        return KodraProgram(
            specVersion = specVersion,
            app = resolvedApp,
            theme = theme,
            state = stateList,
            functions = functionsList,
            screens = screensList,
            span = manifestObj.span,
            onAppStart = onAppStart,
            models = modelsList,
            enums = enumsList,
            bottomNav = bottomNavList,
            langFiles = parsedLangFiles
        )
    }

    private fun parseNativeProject(
        manifestKey: String,
        manifestContent: String,
        isTomlManifest: Boolean,
        normalizedFiles: Map<String, String>,
        discovered: com.kodra.ide.core.DiscoveredProjectFiles,
        parsedModules: Map<String, ModuleManifestInfo>,
        activeLockfile: LockfileInfo?,
        diagnostics: DiagnosticBag
    ): KodraProgram? {
        val tomlConfig = if (isTomlManifest) {
            KodraTomlManifest.parse(manifestKey, manifestContent, diagnostics)
        } else null

        val dependencyGraph = linkedMapOf<String, MutableList<String>>()
        val parsedLangFiles = mutableListOf<KodraLangFile>()

        val kodSourcePaths = (discovered.sourceFiles + discovered.legacySourceFiles)
            .distinct()
            .filter { path ->
                val content = normalizedFiles[path].orEmpty()
                KodraSourceFormat.detect(content) == KodraSourceFormat.KODRA_LANG
            }
            .sorted()

        kodSourcePaths.forEach { path ->
            val content = normalizedFiles[path] ?: return@forEach
            val langFile = KodraLangParser.parse(path, content, diagnostics)
            parsedLangFiles.add(langFile)
            langFile.imports.forEach { imp ->
                val resolved = KodraSourceDiscovery.resolveImport(
                    specifier = imp.source,
                    fromFile = path,
                    projectFiles = normalizedFiles.keys,
                    modules = parsedModules,
                    lockfile = activeLockfile
                )
                if (resolved.kind == ImportKind.UNRESOLVED) {
                    diagnostics.error(
                        code = "KDR1094",
                        stage = CompilerStage.PARSER,
                        message = "Unresolved import '${imp.source}' in '$path'.",
                        span = imp.span
                    )
                } else if (resolved.targetPath != null && KodraFileFormats.isSourceFile(resolved.targetPath)) {
                    dependencyGraph.getOrPut(path) { mutableListOf() }.add(resolved.targetPath)
                }
            }
        }

        if (dependencyGraph.isNotEmpty()) {
            KodraSourceDiscovery.detectCircularImports(dependencyGraph, diagnostics)
        }

        if (parsedLangFiles.isEmpty()) {
            diagnostics.error(
                code = "KDR1001",
                stage = CompilerStage.PARSER,
                message = "No '.kod' source files found alongside '$manifestKey'.",
                span = SourceSpan.unknown(manifestKey),
                hint = "Create src/main.kod with your app(), state, and screen declarations."
            )
            return null
        }

        KodraLangSemanticAnalyzer.analyze(
            langFiles = parsedLangFiles,
            diagnostics = diagnostics,
            projectFiles = normalizedFiles.keys,
            modules = parsedModules,
            lockfile = activeLockfile
        )
        val lowered = KodraLangLowering.lower(parsedLangFiles, diagnostics)

        val rootSpan = tomlConfig?.span ?: parsedLangFiles.first().span
        val appName = tomlConfig?.app?.name ?: lowered.appName ?: "Kodra App"
        val defaultPkg = "com.kodra.${appName.lowercase().filter { it.isLetterOrDigit() }.ifEmpty { "app" }}"
        val baseApp = tomlConfig?.app ?: KodraAppConfig(
            name = appName,
            packageName = defaultPkg,
            versionName = "1.0.0",
            versionCode = 1,
            minSdk = 24,
            startScreen = lowered.startScreen ?: lowered.screens.firstOrNull()?.id ?: "home",
            span = rootSpan
        )
        val resolvedStart = when {
            lowered.startScreen != null && lowered.screens.any { it.id == lowered.startScreen } -> lowered.startScreen
            lowered.screens.any { it.id == baseApp.startScreen } -> baseApp.startScreen
            lowered.screens.isNotEmpty() -> lowered.screens.first().id
            else -> baseApp.startScreen
        }
        val resolvedApp = baseApp.copy(startScreen = resolvedStart)
        val theme = tomlConfig?.theme ?: KodraThemeConfig(span = rootSpan)
        val bottomNav = tomlConfig?.bottomNav?.takeIf { it.isNotEmpty() } ?: lowered.navItems

        return KodraProgram(
            specVersion = tomlConfig?.specVersion ?: KodraSpec.SPEC_VERSION,
            app = resolvedApp,
            theme = theme,
            state = lowered.state,
            functions = lowered.functions,
            screens = lowered.screens,
            span = rootSpan,
            onAppStart = emptyList(),
            models = lowered.models,
            enums = lowered.enums,
            bottomNav = bottomNav,
            langFiles = parsedLangFiles
        )
    }

    private fun parseModels(
        arr: JsonArray?,
        out: MutableList<KodraModelDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (arr == null) return
        arr.elements.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj == null) {
                diagnostics.error("KDR1024", CompilerStage.PARSER, "Model declaration must be an object.", elem.span)
                return@forEach
            }
            val name = obj.string("name")
            if (name.isNullOrBlank()) {
                diagnostics.error("KDR1025", CompilerStage.PARSER, "Model declaration is missing 'name'.", obj.span)
                return@forEach
            }
            val fields = obj.arr("fields")?.elements?.mapNotNull { f ->
                val fObj = f as? JsonObject ?: return@mapNotNull null
                val fName = fObj.string("name") ?: return@mapNotNull null
                val fRawType = fObj.string("type")
                KodraModelField(
                    name = fName,
                    type = KodraType.fromSpec(fRawType),
                    nullable = KodraType.isNullableSpec(fRawType),
                    span = fObj.span
                )
            } ?: emptyList()
            out.add(KodraModelDecl(name, fields, obj.span))
        }
    }

    private fun parseEnums(
        arr: JsonArray?,
        out: MutableList<KodraEnumDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (arr == null) return
        arr.elements.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj == null) {
                diagnostics.error("KDR1026", CompilerStage.PARSER, "Enum declaration must be an object.", elem.span)
                return@forEach
            }
            val name = obj.string("name")
            if (name.isNullOrBlank()) {
                diagnostics.error("KDR1027", CompilerStage.PARSER, "Enum declaration is missing 'name'.", obj.span)
                return@forEach
            }
            val values = obj.arr("values")?.elements?.mapNotNull { (it as? JsonString)?.value } ?: emptyList()
            out.add(KodraEnumDecl(name, values, obj.span))
        }
    }

    private fun parseStateBlock(
        obj: JsonObject?,
        out: MutableList<KodraStateDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (obj == null) return
        obj.properties.forEach { prop ->
            when (val value = prop.value) {
                is JsonObject -> {
                    val rawType = value.string("type")
                    val explicitType = KodraType.fromSpec(rawType)
                    val nullable = KodraType.isNullableSpec(rawType)
                    val genericArg = KodraType.extractGenericArg(rawType)
                    val initNode = value["initial"] ?: value["value"] ?: value["default"]
                    val initExpr = if (initNode != null) parseExprNode(initNode) else defaultExprFor(explicitType, value.span)
                    val resolvedType = if (explicitType != KodraType.UNKNOWN) explicitType else inferNodeType(initNode)
                    val persist = value.boolean("persist") ?: false
                    out.add(KodraStateDecl(prop.key, resolvedType, initExpr, prop.keySpan, nullable = nullable, persist = persist, genericArg = genericArg, rawType = rawType?.trim()?.removeSuffix("?")?.substringBefore('<')?.trim()))
                }
                else -> {
                    val expr = parseExprNode(value)
                    out.add(KodraStateDecl(prop.key, inferNodeType(value), expr, prop.keySpan))
                }
            }
        }
    }

    private fun parseStateArray(
        arr: JsonArray?,
        out: MutableList<KodraStateDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (arr == null) return
        arr.elements.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj == null) {
                diagnostics.error("KDR1020", CompilerStage.PARSER, "State declaration must be an object.", elem.span)
                return@forEach
            }
            val name = obj.string("name")
            if (name.isNullOrBlank()) {
                diagnostics.error("KDR1021", CompilerStage.PARSER, "State declaration is missing 'name'.", obj.span)
                return@forEach
            }
            val rawType = obj.string("type")
            val explicitType = KodraType.fromSpec(rawType)
            val nullable = KodraType.isNullableSpec(rawType)
            val genericArg = KodraType.extractGenericArg(rawType)
            val persist = obj.boolean("persist") ?: false
            val initNode = obj["initial"] ?: obj["value"] ?: obj["default"]
            val initExpr = if (initNode != null) parseExprNode(initNode) else defaultExprFor(explicitType, obj.span)
            val type = if (explicitType != KodraType.UNKNOWN) explicitType else inferNodeType(initNode)
            out.add(KodraStateDecl(name, type, initExpr, obj.span, nullable = nullable, persist = persist, genericArg = genericArg, rawType = rawType?.trim()?.removeSuffix("?")?.substringBefore('<')?.trim()))
        }
    }

    private fun parseFunctions(
        arr: JsonArray?,
        out: MutableList<KodraFunctionDecl>,
        diagnostics: DiagnosticBag
    ) {
        if (arr == null) return
        arr.elements.forEach { elem ->
            val obj = elem as? JsonObject
            if (obj == null) {
                diagnostics.error("KDR1022", CompilerStage.PARSER, "Function declaration must be an object.", elem.span)
                return@forEach
            }
            val name = obj.string("name")
            if (name.isNullOrBlank()) {
                diagnostics.error("KDR1023", CompilerStage.PARSER, "Function declaration is missing 'name'.", obj.span)
                return@forEach
            }
            val params = obj.arr("params")?.elements?.mapNotNull { p ->
                val pObj = p as? JsonObject ?: return@mapNotNull null
                val pName = pObj.string("name") ?: return@mapNotNull null
                val pRawType = pObj.string("type")
                KodraParam(
                    name = pName,
                    type = KodraType.fromSpec(pRawType),
                    span = pObj.span,
                    nullable = KodraType.isNullableSpec(pRawType),
                    genericArg = KodraType.extractGenericArg(pRawType)
                )
            } ?: emptyList()
            val returnType = KodraType.fromSpec(obj.string("returns") ?: "void")
            val actions = obj.arr("actions")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList()
            out.add(KodraFunctionDecl(name, params, returnType, actions, obj.span))
        }
    }

    private fun parseScreen(obj: JsonObject, diagnostics: DiagnosticBag): KodraScreen? {
        val id = obj.string("id")
        if (id.isNullOrBlank()) {
            diagnostics.error(
                code = "KDR1030",
                stage = CompilerStage.PARSER,
                message = "Screen object is missing required string property 'id'.",
                span = obj.span,
                hint = "Add \"id\": \"home\"."
            )
            return null
        }
        val title = obj.string("title") ?: id.replaceFirstChar { it.uppercase() }
        val scrollable = obj.boolean("scrollable") ?: true
        val padding = obj.int("padding") ?: 16
        val compArr = obj.arr("components")
        if (compArr == null) {
            diagnostics.warning(
                code = "KDR1031",
                stage = CompilerStage.PARSER,
                message = "Screen '$id' has no 'components' array.",
                span = obj.span
            )
        }
        val components = compArr?.elements?.mapNotNull { elem ->
            val cObj = elem as? JsonObject
            if (cObj == null) {
                diagnostics.error("KDR1032", CompilerStage.PARSER, "Component must be a JSON object.", elem.span)
                null
            } else {
                parseComponent(cObj, diagnostics)
            }
        } ?: emptyList()
        val onScreenEnter = obj.arr("onScreenEnter")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList()
        val onScreenExit = obj.arr("onScreenExit")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList()
        val backgroundColor = obj.string("backgroundColor")
        return KodraScreen(id, title, scrollable, padding, components, obj.span, onScreenEnter, onScreenExit, backgroundColor)
    }

    private fun parseComponent(obj: JsonObject, diagnostics: DiagnosticBag): KodraComponent {
        val type = obj.string("type") ?: run {
            diagnostics.error(
                code = "KDR1040",
                stage = CompilerStage.PARSER,
                message = "Component is missing required 'type' property.",
                span = obj.span,
                hint = "Valid types: ${KodraSpec.components.joinToString { it.type }}."
            )
            "unknown"
        }
        val actionNode = obj["action"] ?: obj["onClick"] ?: obj["onItemClick"]
        val onChangeActions = when (val ch = obj["onChange"]) {
            is JsonArray -> ch.elements.map { parseAction(it, diagnostics) }
            is JsonObject -> listOf(parseAction(ch, diagnostics))
            else -> emptyList()
        }
        val children = obj.arr("children")?.elements?.mapNotNull { child ->
            (child as? JsonObject)?.let { parseComponent(it, diagnostics) }
        } ?: emptyList()
        val items = (obj.arr("items") ?: obj.arr("options"))?.elements?.map { parseExprNode(it) } ?: emptyList()

        return KodraComponent(
            type = type,
            id = obj.string("id"),
            text = obj["text"]?.let { parseExprNode(it) },
            value = obj["value"]?.let { parseExprNode(it) },
            placeholder = obj.string("placeholder"),
            binding = obj.string("binding") ?: obj.string("bind"),
            variant = obj.string("variant"),
            color = obj.string("color"),
            icon = obj.string("icon"),
            sizeSp = obj.int("size"),
            spacingDp = obj.int("spacing"),
            paddingDp = obj.int("padding"),
            heightDp = obj.int("height"),
            minValue = (obj["min"] as? JsonNumber)?.value,
            maxValue = (obj["max"] as? JsonNumber)?.value,
            stepValue = (obj["step"] as? JsonNumber)?.value,
            itemTemplate = obj.string("itemTemplate"),
            columns = obj.int("columns"),
            visibleIf = obj["visibleIf"]?.let { parseExprNode(it) },
            items = items,
            action = actionNode?.let { parseAction(it, diagnostics) },
            onChange = onChangeActions,
            children = children,
            span = obj.span
        )
    }

    private fun parseAction(node: JsonNode, diagnostics: DiagnosticBag): KodraAction {
        if (node is JsonArray) {
            return KodraAction.Sequence(node.elements.map { parseAction(it, diagnostics) }, node.span)
        }
        val obj = node as? JsonObject
        if (obj == null) {
            diagnostics.error("KDR1050", CompilerStage.PARSER, "Action must be an object or array of actions.", node.span)
            return KodraAction.NoOp(node.span)
        }
        val type = obj.string("type")
        if (type == null) {
            diagnostics.error("KDR1051", CompilerStage.PARSER, "Action object is missing 'type'.", obj.span)
            return KodraAction.NoOp(obj.span)
        }
        return when (type) {
            "navigate" -> KodraAction.Navigate(
                targetScreen = obj.string("screen") ?: obj.string("target") ?: "",
                span = obj.span
            )
            "back" -> KodraAction.Back(obj.span)
            "setState" -> KodraAction.SetState(
                variable = obj.string("var") ?: obj.string("variable") ?: obj.string("name") ?: "",
                value = obj["value"]?.let { parseExprNode(it) } ?: KodraExpr.NullLit(obj.span),
                span = obj.span
            )
            "increment" -> KodraAction.Increment(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "decrement" -> KodraAction.Decrement(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "multiply" -> KodraAction.Multiply(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "divide" -> KodraAction.Divide(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "modulo" -> KodraAction.Modulo(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                by = obj["by"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(1.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "toggle" -> KodraAction.Toggle(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                span = obj.span
            )
            "arrayPush" -> KodraAction.ArrayPush(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                value = obj["value"]?.let { parseExprNode(it) } ?: KodraExpr.NullLit(obj.span),
                span = obj.span
            )
            "arrayRemoveAt" -> KodraAction.ArrayRemoveAt(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                index = obj["index"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(0.0, isInt = true, span = obj.span),
                span = obj.span
            )
            "arrayClear" -> KodraAction.ArrayClear(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                span = obj.span
            )
            "mapSet" -> KodraAction.MapSet(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                key = obj["key"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                value = obj["value"]?.let { parseExprNode(it) } ?: KodraExpr.NullLit(obj.span),
                span = obj.span
            )
            "mapRemove" -> KodraAction.MapRemove(
                variable = obj.string("var") ?: obj.string("variable") ?: "",
                key = obj["key"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "showAlert" -> KodraAction.ShowAlert(
                title = obj.string("title") ?: "Alert",
                message = obj["message"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "toast" -> KodraAction.Toast(
                message = obj["message"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "log" -> KodraAction.Log(
                level = obj.string("level") ?: "info",
                message = obj["message"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "resetState" -> KodraAction.ResetState(obj.span)
            "call" -> KodraAction.CallFunction(
                name = obj.string("function") ?: obj.string("name") ?: "",
                args = obj.arr("args")?.elements?.map { parseExprNode(it) } ?: emptyList(),
                span = obj.span
            )
            "if" -> KodraAction.Conditional(
                condition = obj["condition"]?.let { parseExprNode(it) } ?: KodraExpr.BoolLit(false, obj.span),
                thenActions = obj.arr("then")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                elseActions = obj.arr("else")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "switch" -> {
                val cases = obj.arr("cases")?.elements?.mapNotNull { elem ->
                    val cObj = elem as? JsonObject ?: return@mapNotNull null
                    val matchNode = cObj["match"] ?: cObj["value"] ?: return@mapNotNull null
                    val acts = cObj.arr("actions")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList()
                    KodraSwitchCase(parseExprNode(matchNode), acts, cObj.span)
                } ?: emptyList()
                KodraAction.Switch(
                    value = obj["value"]?.let { parseExprNode(it) } ?: KodraExpr.NullLit(obj.span),
                    cases = cases,
                    defaultActions = obj.arr("default")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                    span = obj.span
                )
            }
            "forEach" -> KodraAction.ForEach(
                collection = (obj["in"] ?: obj["collection"] ?: obj["items"])?.let { parseExprNode(it) } ?: KodraExpr.ArrayLit(emptyList(), obj.span),
                itemVar = obj.string("itemVar") ?: obj.string("as") ?: "item",
                body = obj.arr("body")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "repeat" -> KodraAction.Repeat(
                count = obj["count"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(0.0, isInt = true, span = obj.span),
                indexVar = obj.string("indexVar") ?: "i",
                body = obj.arr("body")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "while" -> KodraAction.WhileLoop(
                condition = obj["condition"]?.let { parseExprNode(it) } ?: KodraExpr.BoolLit(false, obj.span),
                maxIterations = (obj.int("maxIterations") ?: 1000).coerceIn(1, 10_000),
                body = obj.arr("body")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "try" -> KodraAction.TryCatch(
                body = obj.arr("body")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                errorVar = obj.string("errorVar") ?: "error",
                onError = obj.arr("onError")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "break" -> KodraAction.Break(obj.span)
            "continue" -> KodraAction.Continue(obj.span)
            "return" -> KodraAction.Return(
                value = obj["value"]?.let { parseExprNode(it) },
                span = obj.span
            )
            "clipboardCopy" -> KodraAction.ClipboardCopy(
                value = (obj["value"] ?: obj["text"])?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "share" -> KodraAction.Share(
                text = (obj["text"] ?: obj["value"])?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                title = obj.string("title") ?: "Share",
                span = obj.span
            )
            "httpGet" -> KodraAction.HttpRequest(
                method = "GET",
                url = obj["url"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                body = null,
                targetVar = obj.string("targetVar") ?: obj.string("var"),
                errorVar = obj.string("errorVar") ?: "error",
                onSuccess = obj.arr("onSuccess")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                onError = obj.arr("onError")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "httpPost" -> KodraAction.HttpRequest(
                method = "POST",
                url = obj["url"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                body = obj["body"]?.let { parseExprNode(it) },
                targetVar = obj.string("targetVar") ?: obj.string("var"),
                errorVar = obj.string("errorVar") ?: "error",
                onSuccess = obj.arr("onSuccess")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                onError = obj.arr("onError")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "delay" -> KodraAction.Delay(
                ms = obj["ms"]?.let { parseExprNode(it) } ?: KodraExpr.NumberLit(500.0, isInt = true, span = obj.span),
                actions = obj.arr("actions")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "haptic" -> KodraAction.Haptic(
                style = obj.string("style") ?: "light",
                span = obj.span
            )
            "pickMedia" -> KodraAction.PickMedia(
                targetVar = obj.string("targetVar") ?: obj.string("var") ?: "",
                mediaType = obj.string("mediaType") ?: "image",
                onSuccess = obj.arr("onSuccess")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "storageWrite" -> KodraAction.StorageWrite(
                key = obj["key"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                value = obj["value"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                span = obj.span
            )
            "storageRead" -> KodraAction.StorageRead(
                key = obj["key"]?.let { parseExprNode(it) } ?: KodraExpr.StringLit("", obj.span),
                targetVar = obj.string("targetVar") ?: obj.string("var") ?: "",
                defaultValue = obj["default"]?.let { parseExprNode(it) },
                span = obj.span
            )
            "nativeCall" -> KodraAction.NativeCall(
                extension = obj.string("extension")?.trim().orEmpty(),
                method = obj.string("method")?.trim().orEmpty(),
                args = obj.arr("args")?.elements?.map { parseExprNode(it) } ?: emptyList(),
                targetVar = obj.string("targetVar") ?: obj.string("var"),
                errorVar = obj.string("errorVar")?.trim().orEmpty().ifEmpty { "error" },
                onSuccess = obj.arr("onSuccess")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                onError = obj.arr("onError")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            "sequence" -> KodraAction.Sequence(
                actions = obj.arr("actions")?.elements?.map { parseAction(it, diagnostics) } ?: emptyList(),
                span = obj.span
            )
            else -> {
                diagnostics.error(
                    code = "KDR1052",
                    stage = CompilerStage.PARSER,
                    message = "Unknown action type '$type'.",
                    span = obj.span,
                    hint = "Valid actions: ${KodraSpec.actions.joinToString { it.type }}."
                )
                KodraAction.NoOp(obj.span)
            }
        }
    }

    fun parseExprNode(node: JsonNode): KodraExpr = when (node) {
        is JsonString -> parseStringOrExpr(node.value, node.span)
        is JsonNumber -> KodraExpr.NumberLit(node.value, node.isInteger, node.span)
        is JsonBoolean -> KodraExpr.BoolLit(node.value, node.span)
        is JsonNull -> KodraExpr.NullLit(node.span)
        is JsonArray -> KodraExpr.ArrayLit(node.elements.map { parseExprNode(it) }, node.span)
        is JsonObject -> {
            val op = node.string("op")
            val left = node["left"]
            val right = node["right"]
            val ref = node.string("ref")
            val call = node.string("call")
            when {
                ref != null -> KodraExpr.StateRef(ref, node.span)
                call != null -> KodraExpr.Call(
                    call,
                    node.arr("args")?.elements?.map { parseExprNode(it) } ?: emptyList(),
                    node.span
                )
                op != null && left != null && right != null ->
                    KodraExpr.Binary(op, parseExprNode(left), parseExprNode(right), node.span)
                op != null && left != null ->
                    KodraExpr.Unary(op, parseExprNode(left), node.span)
                else -> KodraExpr.ObjectLit(
                    node.properties.associate { it.key to parseExprNode(it.value) },
                    node.span
                )
            }
        }
    }

    /**
     * Parses template strings ("Hello ${name}") and standalone expressions ("${count} * 2 + 1").
     */
    private fun parseStringOrExpr(raw: String, span: SourceSpan): KodraExpr {
        // Standalone recursive-descent expression (with precedence, ternary, calls, indexing)
        val standalone = ExpressionParser.parseStandalone(raw, span)
        if (standalone != null) return standalone

        if (!raw.contains("\${")) return KodraExpr.StringLit(raw, span)

        // Otherwise string template interpolation with nested expression support
        val parts = mutableListOf<KodraExpr>()
        var idx = 0
        while (idx < raw.length) {
            val start = raw.indexOf("\${", idx)
            if (start < 0) {
                parts.add(KodraExpr.StringLit(raw.substring(idx), span))
                break
            }
            if (start > idx) {
                parts.add(KodraExpr.StringLit(raw.substring(idx, start), span))
            }
            var depth = 1
            var end = start + 2
            while (end < raw.length && depth > 0) {
                when (raw[end]) {
                    '{' -> depth++
                    '}' -> depth--
                }
                if (depth > 0) end++
            }
            if (depth != 0) {
                parts.add(KodraExpr.StringLit(raw.substring(start), span))
                break
            }
            val exprText = raw.substring(start + 2, end).trim()
            parts.add(ExpressionParser.parseTemplateSegment(exprText, span))
            idx = end + 1
        }
        return if (parts.size == 1) parts.first() else KodraExpr.Template(raw, parts, span)
    }

    private fun inferNodeType(node: JsonNode?): KodraType = when (node) {
        is JsonString -> KodraType.STRING
        is JsonNumber -> if (node.isInteger) KodraType.INT else KodraType.NUMBER
        is JsonBoolean -> KodraType.BOOLEAN
        is JsonArray -> KodraType.ARRAY
        is JsonObject -> KodraType.OBJECT
        else -> KodraType.UNKNOWN
    }

    private fun defaultExprFor(type: KodraType, span: SourceSpan): KodraExpr = when (type) {
        KodraType.STRING, KodraType.COLOR -> KodraExpr.StringLit("", span)
        KodraType.INT -> KodraExpr.NumberLit(0.0, true, span)
        KodraType.NUMBER -> KodraExpr.NumberLit(0.0, false, span)
        KodraType.BOOLEAN -> KodraExpr.BoolLit(false, span)
        KodraType.ARRAY -> KodraExpr.ArrayLit(emptyList(), span)
        else -> KodraExpr.NullLit(span)
    }
}
