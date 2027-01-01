package com.kodra.ide.language

/**
 * Formal versioned Kodra Language Specification v1.0.
 * Single source of truth for parser, semantic checker, autocomplete, and docs.
 */
object KodraSpec {
    const val SPEC_VERSION = "1.0"
    val SUPPORTED_VERSIONS = setOf("1.0", "1.0.0")
    val SUPPORTED_EXTENSIONS = setOf("kodra", "json", "kt", "xml", "kts", "properties")

    data class ComponentSpec(
        val type: String,
        val description: String,
        val requiredProps: List<String>,
        val optionalProps: List<String>,
        val isContainer: Boolean = false,
        val snippet: String
    )

    data class ActionSpec(
        val type: String,
        val description: String,
        val props: List<String>,
        val snippet: String
    )

    data class CompletionItem(
        val label: String,
        val insertText: String,
        val kind: CompletionKind,
        val detail: String
    )

    enum class CompletionKind(val tag: String) {
        COMPONENT("COMP"),
        PROPERTY("PROP"),
        ACTION("ACT"),
        TYPE("TYPE"),
        SCREEN("SCR"),
        STATE("VAR"),
        FUNCTION("FN"),
        KEYWORD("KEY")
    }

    val components: List<ComponentSpec> = listOf(
        ComponentSpec(
            type = "text",
            description = "Displays styled body text or interpolated expressions.",
            requiredProps = listOf("value"),
            optionalProps = listOf("id", "color", "size", "visibleIf"),
            snippet = "{\n  \"type\": \"text\",\n  \"value\": \"Hello Kodra\"\n}"
        ),
        ComponentSpec(
            type = "heading",
            description = "Prominent display title for screen sections.",
            requiredProps = listOf("value"),
            optionalProps = listOf("id", "color", "size", "visibleIf"),
            snippet = "{\n  \"type\": \"heading\",\n  \"value\": \"Section Title\"\n}"
        ),
        ComponentSpec(
            type = "button",
            description = "Interactive Material 3 button that executes an action.",
            requiredProps = listOf("text", "action"),
            optionalProps = listOf("id", "variant", "icon", "visibleIf"),
            snippet = "{\n  \"type\": \"button\",\n  \"text\": \"Continue\",\n  \"variant\": \"primary\",\n  \"action\": { \"type\": \"navigate\", \"screen\": \"home\" }\n}"
        ),
        ComponentSpec(
            type = "input",
            description = "Text field bound directly to a string state variable.",
            requiredProps = listOf("binding"),
            optionalProps = listOf("id", "text", "placeholder", "visibleIf"),
            snippet = "{\n  \"type\": \"input\",\n  \"text\": \"Label\",\n  \"placeholder\": \"Enter value...\",\n  \"binding\": \"userName\"\n}"
        ),
        ComponentSpec(
            type = "toggle",
            description = "Switch control bound to a boolean state variable.",
            requiredProps = listOf("binding"),
            optionalProps = listOf("id", "text", "action", "visibleIf"),
            snippet = "{\n  \"type\": \"toggle\",\n  \"text\": \"Enable option\",\n  \"binding\": \"isEnabled\"\n}"
        ),
        ComponentSpec(
            type = "card",
            description = "Elevated container surface grouping child components.",
            requiredProps = listOf("children"),
            optionalProps = listOf("id", "padding", "spacing", "color", "visibleIf"),
            isContainer = true,
            snippet = "{\n  \"type\": \"card\",\n  \"padding\": 16,\n  \"spacing\": 8,\n  \"children\": []\n}"
        ),
        ComponentSpec(
            type = "column",
            description = "Vertical layout container.",
            requiredProps = listOf("children"),
            optionalProps = listOf("id", "spacing", "padding", "visibleIf"),
            isContainer = true,
            snippet = "{\n  \"type\": \"column\",\n  \"spacing\": 8,\n  \"children\": []\n}"
        ),
        ComponentSpec(
            type = "row",
            description = "Horizontal layout container.",
            requiredProps = listOf("children"),
            optionalProps = listOf("id", "spacing", "padding", "visibleIf"),
            isContainer = true,
            snippet = "{\n  \"type\": \"row\",\n  \"spacing\": 8,\n  \"children\": []\n}"
        ),
        ComponentSpec(
            type = "badge",
            description = "Compact status pill label.",
            requiredProps = listOf("value"),
            optionalProps = listOf("id", "color", "variant", "visibleIf"),
            snippet = "{\n  \"type\": \"badge\",\n  \"value\": \"ACTIVE\",\n  \"variant\": \"success\"\n}"
        ),
        ComponentSpec(
            type = "progress",
            description = "Linear progress indicator driven by a numeric value (0-100).",
            requiredProps = listOf("value"),
            optionalProps = listOf("id", "color", "visibleIf"),
            snippet = "{\n  \"type\": \"progress\",\n  \"value\": 65\n}"
        ),
        ComponentSpec(
            type = "list",
            description = "Displays a styled vertical list of items.",
            requiredProps = listOf("items"),
            optionalProps = listOf("id", "text", "visibleIf"),
            snippet = "{\n  \"type\": \"list\",\n  \"text\": \"Items\",\n  \"items\": [\"First\", \"Second\"]\n}"
        ),
        ComponentSpec(
            type = "divider",
            description = "Subtle horizontal separator line.",
            requiredProps = emptyList(),
            optionalProps = listOf("color", "padding"),
            snippet = "{\n  \"type\": \"divider\"\n}"
        ),
        ComponentSpec(
            type = "spacer",
            description = "Vertical spacing block in dp.",
            requiredProps = listOf("height"),
            optionalProps = emptyList(),
            snippet = "{\n  \"type\": \"spacer\",\n  \"height\": 16\n}"
        )
    )

    val actions: List<ActionSpec> = listOf(
        ActionSpec("navigate", "Navigates to another screen ID.", listOf("screen"), "{ \"type\": \"navigate\", \"screen\": \"profile\" }"),
        ActionSpec("back", "Pops the navigation back stack.", emptyList(), "{ \"type\": \"back\" }"),
        ActionSpec("setState", "Assigns a value or expression to a state variable.", listOf("var", "value"), "{ \"type\": \"setState\", \"var\": \"count\", \"value\": 0 }"),
        ActionSpec("increment", "Adds a numeric delta to a numeric state variable.", listOf("var", "by"), "{ \"type\": \"increment\", \"var\": \"count\", \"by\": 1 }"),
        ActionSpec("decrement", "Subtracts a numeric delta from a numeric state variable.", listOf("var", "by"), "{ \"type\": \"decrement\", \"var\": \"count\", \"by\": 1 }"),
        ActionSpec("toggle", "Inverts a boolean state variable.", listOf("var"), "{ \"type\": \"toggle\", \"var\": \"isEnabled\" }"),
        ActionSpec("showAlert", "Displays a modal alert dialog with title and message.", listOf("title", "message"), "{ \"type\": \"showAlert\", \"title\": \"Notice\", \"message\": \"Saved!\" }"),
        ActionSpec("resetState", "Resets all state variables to their initial values.", emptyList(), "{ \"type\": \"resetState\" }"),
        ActionSpec("call", "Invokes a declared Kodra logic function.", listOf("function"), "{ \"type\": \"call\", \"function\": \"submitForm\" }"),
        ActionSpec("if", "Conditionally runs then/else actions.", listOf("condition", "then", "else"), "{ \"type\": \"if\", \"condition\": \"\${count} > 5\", \"then\": [], \"else\": [] }"),
        ActionSpec("sequence", "Runs a list of actions in order.", listOf("actions"), "{ \"type\": \"sequence\", \"actions\": [] }")
    )

    val componentMap: Map<String, ComponentSpec> = components.associateBy { it.type }
    val actionMap: Map<String, ActionSpec> = actions.associateBy { it.type }
    val validTypes: Set<String> = setOf("string", "number", "int", "boolean", "array", "object", "color", "void")

    val rootProperties: List<String> = listOf(
        "kodra", "app", "theme", "state", "functions", "screens"
    )

    val screenProperties: List<String> = listOf(
        "id", "title", "scrollable", "padding", "components"
    )

    fun buildCompletions(
        prefix: String,
        screenIds: List<String>,
        stateNames: List<String>,
        functionNames: List<String>
    ): List<CompletionItem> {
        val q = prefix.lowercase().trim()
        val all = buildList {
            components.forEach {
                add(CompletionItem(it.type, "\"${it.type}\"", CompletionKind.COMPONENT, it.description))
            }
            actions.forEach {
                add(CompletionItem(it.type, "\"${it.type}\"", CompletionKind.ACTION, it.description))
            }
            (rootProperties + screenProperties + listOf("type", "value", "text", "binding", "variant", "children", "action", "placeholder", "visibleIf", "spacing", "padding", "height", "items")).distinct().forEach {
                add(CompletionItem(it, "\"$it\": ", CompletionKind.PROPERTY, "Kodra property"))
            }
            validTypes.forEach {
                add(CompletionItem(it, "\"$it\"", CompletionKind.TYPE, "Kodra primitive type"))
            }
            screenIds.forEach {
                add(CompletionItem(it, "\"$it\"", CompletionKind.SCREEN, "Project screen"))
            }
            stateNames.forEach {
                add(CompletionItem("\$$it", "\${$it}", CompletionKind.STATE, "State variable"))
            }
            functionNames.forEach {
                add(CompletionItem("$it()", "\"$it\"", CompletionKind.FUNCTION, "Logic function"))
            }
        }
        return if (q.isEmpty()) all.take(18)
        else all.filter { it.label.lowercase().contains(q) }.take(18)
    }
}
