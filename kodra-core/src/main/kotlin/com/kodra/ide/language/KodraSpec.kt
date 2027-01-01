package com.kodra.ide.language

/**
 * Formal versioned Kodra Language Specification v1.4.
 * Single source of truth for parser, semantic checker, autocomplete, and docs.
 */
object KodraSpec {
    const val SPEC_VERSION = "1.4"
    val SUPPORTED_VERSIONS = setOf("1.0", "1.0.0", "1.1", "1.1.0", "1.2", "1.2.0", "1.3", "1.3.0", "1.4", "1.4.0")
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
            description = "Displays static items or a live array binding with optional itemTemplate & onItemClick.",
            requiredProps = listOf("items"),
            optionalProps = listOf("id", "text", "binding", "itemTemplate", "action", "visibleIf"),
            snippet = "{\n  \"type\": \"list\",\n  \"text\": \"Tasks\",\n  \"binding\": \"tasks\",\n  \"itemTemplate\": \"\${item.title} — \${item.status}\"\n}"
        ),
        ComponentSpec(
            type = "image",
            description = "Displays an image card from a URL or labeled visual placeholder.",
            requiredProps = listOf("value"),
            optionalProps = listOf("id", "text", "height", "color", "visibleIf"),
            snippet = "{\n  \"type\": \"image\",\n  \"value\": \"https://example.com/banner.png\",\n  \"text\": \"Hero Banner\",\n  \"height\": 160\n}"
        ),
        ComponentSpec(
            type = "slider",
            description = "Numeric range slider bound to an int/float/number state variable.",
            requiredProps = listOf("binding"),
            optionalProps = listOf("id", "text", "min", "max", "step", "onChange", "visibleIf"),
            snippet = "{\n  \"type\": \"slider\",\n  \"text\": \"Volume\",\n  \"binding\": \"volume\",\n  \"min\": 0,\n  \"max\": 100,\n  \"step\": 5\n}"
        ),
        ComponentSpec(
            type = "checkbox",
            description = "Material 3 checkbox bound to a boolean state variable.",
            requiredProps = listOf("binding"),
            optionalProps = listOf("id", "text", "onChange", "visibleIf"),
            snippet = "{\n  \"type\": \"checkbox\",\n  \"text\": \"Accept terms\",\n  \"binding\": \"accepted\"\n}"
        ),
        ComponentSpec(
            type = "radio",
            description = "Radio button group selecting one option into a string state variable.",
            requiredProps = listOf("binding", "items"),
            optionalProps = listOf("id", "text", "onChange", "visibleIf"),
            snippet = "{\n  \"type\": \"radio\",\n  \"text\": \"Plan\",\n  \"binding\": \"plan\",\n  \"items\": [\"Free\", \"Pro\", \"Team\"]\n}"
        ),
        ComponentSpec(
            type = "dropdown",
            description = "Exposed dropdown selector bound to a string state variable.",
            requiredProps = listOf("binding", "items"),
            optionalProps = listOf("id", "text", "placeholder", "onChange", "visibleIf"),
            snippet = "{\n  \"type\": \"dropdown\",\n  \"text\": \"Country\",\n  \"binding\": \"country\",\n  \"items\": [\"Kenya\", \"USA\", \"UK\"]\n}"
        ),
        ComponentSpec(
            type = "tabs",
            description = "Horizontal segmented tab strip updating a string state variable.",
            requiredProps = listOf("binding", "items"),
            optionalProps = listOf("id", "onChange", "visibleIf"),
            snippet = "{\n  \"type\": \"tabs\",\n  \"binding\": \"activeTab\",\n  \"items\": [\"Overview\", \"Activity\", \"Settings\"]\n}"
        ),
        ComponentSpec(
            type = "fab",
            description = "Floating action button triggering a primary screen action.",
            requiredProps = listOf("text", "action"),
            optionalProps = listOf("id", "icon", "color", "visibleIf"),
            snippet = "{\n  \"type\": \"fab\",\n  \"text\": \"New\",\n  \"icon\": \"add\",\n  \"action\": { \"type\": \"toast\", \"message\": \"Create item\" }\n}"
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
        ),
        ComponentSpec(
            type = "chip",
            description = "Selectable Material 3 filter or assist chip.",
            requiredProps = listOf("text"),
            optionalProps = listOf("id", "binding", "variant", "color", "action", "visibleIf"),
            snippet = "{\n  \"type\": \"chip\",\n  \"text\": \"Active\",\n  \"binding\": \"filterMode\",\n  \"action\": { \"type\": \"setState\", \"var\": \"filterMode\", \"value\": \"Active\" }\n}"
        ),
        ComponentSpec(
            type = "snackbar",
            description = "Inline non-blocking feedback banner with optional action button.",
            requiredProps = listOf("value"),
            optionalProps = listOf("id", "text", "color", "action", "visibleIf"),
            snippet = "{\n  \"type\": \"snackbar\",\n  \"value\": \"Changes saved\",\n  \"text\": \"Undo\",\n  \"visibleIf\": \"\${showSnack}\",\n  \"action\": { \"type\": \"setState\", \"var\": \"showSnack\", \"value\": false }\n}"
        ),
        ComponentSpec(
            type = "grid",
            description = "Multi-column adaptive grid layout container.",
            requiredProps = listOf("children"),
            optionalProps = listOf("id", "columns", "spacing", "padding", "visibleIf"),
            isContainer = true,
            snippet = "{\n  \"type\": \"grid\",\n  \"columns\": 2,\n  \"spacing\": 8,\n  \"children\": []\n}"
        ),
        ComponentSpec(
            type = "modal",
            description = "Dismissible modal dialog overlay controlled by visibleIf.",
            requiredProps = listOf("text", "children"),
            optionalProps = listOf("id", "visibleIf", "action", "padding"),
            isContainer = true,
            snippet = "{\n  \"type\": \"modal\",\n  \"text\": \"Confirm Action\",\n  \"visibleIf\": \"\${showModal}\",\n  \"action\": { \"type\": \"setState\", \"var\": \"showModal\", \"value\": false },\n  \"children\": []\n}"
        ),
        ComponentSpec(
            type = "bottomSheet",
            description = "Bottom-anchored sheet container with title and dismiss action.",
            requiredProps = listOf("text", "children"),
            optionalProps = listOf("id", "visibleIf", "action", "padding", "spacing"),
            isContainer = true,
            snippet = "{\n  \"type\": \"bottomSheet\",\n  \"text\": \"Options\",\n  \"visibleIf\": \"\${showSheet}\",\n  \"action\": { \"type\": \"setState\", \"var\": \"showSheet\", \"value\": false },\n  \"children\": []\n}"
        )
    )

    val actions: List<ActionSpec> = listOf(
        ActionSpec("navigate", "Navigates to another screen ID.", listOf("screen"), "{ \"type\": \"navigate\", \"screen\": \"profile\" }"),
        ActionSpec("back", "Pops the navigation back stack.", emptyList(), "{ \"type\": \"back\" }"),
        ActionSpec("setState", "Assigns a value or expression to a state variable.", listOf("var", "value"), "{ \"type\": \"setState\", \"var\": \"count\", \"value\": 0 }"),
        ActionSpec("increment", "Adds a numeric delta to a numeric state variable.", listOf("var", "by"), "{ \"type\": \"increment\", \"var\": \"count\", \"by\": 1 }"),
        ActionSpec("decrement", "Subtracts a numeric delta from a numeric state variable.", listOf("var", "by"), "{ \"type\": \"decrement\", \"var\": \"count\", \"by\": 1 }"),
        ActionSpec("multiply", "Multiplies a numeric state variable by a factor.", listOf("var", "by"), "{ \"type\": \"multiply\", \"var\": \"score\", \"by\": 2 }"),
        ActionSpec("divide", "Divides a numeric state variable by a divisor (safe on zero).", listOf("var", "by"), "{ \"type\": \"divide\", \"var\": \"total\", \"by\": 2 }"),
        ActionSpec("modulo", "Computes remainder of a numeric state variable.", listOf("var", "by"), "{ \"type\": \"modulo\", \"var\": \"index\", \"by\": 3 }"),
        ActionSpec("toggle", "Inverts a boolean state variable.", listOf("var"), "{ \"type\": \"toggle\", \"var\": \"isEnabled\" }"),
        ActionSpec("arrayPush", "Appends a value or expression to an array state variable.", listOf("var", "value"), "{ \"type\": \"arrayPush\", \"var\": \"items\", \"value\": \"New Item\" }"),
        ActionSpec("arrayRemoveAt", "Removes an element at an integer index from an array state variable.", listOf("var", "index"), "{ \"type\": \"arrayRemoveAt\", \"var\": \"items\", \"index\": 0 }"),
        ActionSpec("arrayClear", "Removes all elements from an array state variable.", listOf("var"), "{ \"type\": \"arrayClear\", \"var\": \"items\" }"),
        ActionSpec("mapSet", "Sets a key/value entry inside an object/map state variable.", listOf("var", "key", "value"), "{ \"type\": \"mapSet\", \"var\": \"user\", \"key\": \"name\", \"value\": \"Ada\" }"),
        ActionSpec("mapRemove", "Removes a key from an object/map state variable.", listOf("var", "key"), "{ \"type\": \"mapRemove\", \"var\": \"user\", \"key\": \"temp\" }"),
        ActionSpec("showAlert", "Displays a modal alert dialog with title and message.", listOf("title", "message"), "{ \"type\": \"showAlert\", \"title\": \"Notice\", \"message\": \"Saved!\" }"),
        ActionSpec("toast", "Displays a brief non-blocking toast notification.", listOf("message"), "{ \"type\": \"toast\", \"message\": \"Saved!\" }"),
        ActionSpec("log", "Writes a diagnostic message to the runtime log.", listOf("message", "level"), "{ \"type\": \"log\", \"level\": \"info\", \"message\": \"Step reached\" }"),
        ActionSpec("resetState", "Resets all state variables to their initial values.", emptyList(), "{ \"type\": \"resetState\" }"),
        ActionSpec("call", "Invokes a declared Kodra logic function with optional args.", listOf("function", "args"), "{ \"type\": \"call\", \"function\": \"submitForm\", \"args\": [] }"),
        ActionSpec("if", "Conditionally runs then/else actions.", listOf("condition", "then", "else"), "{ \"type\": \"if\", \"condition\": \"\${count} > 5\", \"then\": [], \"else\": [] }"),
        ActionSpec("switch", "Matches a value against case branches with optional default.", listOf("value", "cases", "default"), "{ \"type\": \"switch\", \"value\": \"\${status}\", \"cases\": [], \"default\": [] }"),
        ActionSpec("forEach", "Iterates over an array binding each element to itemVar.", listOf("in", "itemVar", "body"), "{ \"type\": \"forEach\", \"in\": \"\${items}\", \"itemVar\": \"item\", \"body\": [] }"),
        ActionSpec("repeat", "Repeats body actions N times binding indexVar (bounded).", listOf("count", "indexVar", "body"), "{ \"type\": \"repeat\", \"count\": 3, \"indexVar\": \"i\", \"body\": [] }"),
        ActionSpec("while", "Repeats body actions while condition holds (bounded).", listOf("condition", "maxIterations", "body"), "{ \"type\": \"while\", \"condition\": \"\${count} < 5\", \"maxIterations\": 100, \"body\": [] }"),
        ActionSpec("try", "Runs body actions and handles runtime errors in onError.", listOf("body", "onError", "errorVar"), "{ \"type\": \"try\", \"body\": [], \"errorVar\": \"err\", \"onError\": [] }"),
        ActionSpec("break", "Exits the innermost forEach, repeat, or while loop immediately.", emptyList(), "{ \"type\": \"break\" }"),
        ActionSpec("continue", "Skips to the next iteration of the innermost loop.", emptyList(), "{ \"type\": \"continue\" }"),
        ActionSpec("return", "Exits the current function early, optionally returning a typed value.", listOf("value"), "{ \"type\": \"return\", \"value\": 0 }"),
        ActionSpec("clipboardCopy", "Copies text or an expression to the system clipboard.", listOf("value"), "{ \"type\": \"clipboardCopy\", \"value\": \"\${summary}\" }"),
        ActionSpec("share", "Opens the native Android share sheet with text content.", listOf("text", "title"), "{ \"type\": \"share\", \"title\": \"Share\", \"text\": \"\${summary}\" }"),
        ActionSpec("httpGet", "Performs an async HTTP GET request and stores the response body.", listOf("url", "targetVar", "errorVar", "onSuccess", "onError"), "{ \"type\": \"httpGet\", \"url\": \"https://api.example.com/status\", \"targetVar\": \"response\", \"onSuccess\": [], \"onError\": [] }"),
        ActionSpec("httpPost", "Performs an async HTTP POST request with a JSON/text body.", listOf("url", "body", "targetVar", "errorVar", "onSuccess", "onError"), "{ \"type\": \"httpPost\", \"url\": \"https://api.example.com/items\", \"body\": \"{}\", \"targetVar\": \"response\", \"onSuccess\": [], \"onError\": [] }"),
        ActionSpec("delay", "Delays execution of nested actions by a duration in milliseconds.", listOf("ms", "actions"), "{ \"type\": \"delay\", \"ms\": 500, \"actions\": [{ \"type\": \"toast\", \"message\": \"Done!\" }] }"),
        ActionSpec("haptic", "Triggers subtle native Android haptic feedback.", listOf("style"), "{ \"type\": \"haptic\", \"style\": \"light\" }"),
        ActionSpec("pickMedia", "Opens the zero-permission Android Photo Picker and stores the URI.", listOf("targetVar", "mediaType", "onSuccess"), "{ \"type\": \"pickMedia\", \"targetVar\": \"photoUri\", \"mediaType\": \"image\" }"),
        ActionSpec("storageWrite", "Writes a key/value entry to local app SharedPreferences.", listOf("key", "value"), "{ \"type\": \"storageWrite\", \"key\": \"draft\", \"value\": \"\${note}\" }"),
        ActionSpec("storageRead", "Reads a persisted key from SharedPreferences into targetVar.", listOf("key", "targetVar", "default"), "{ \"type\": \"storageRead\", \"key\": \"draft\", \"targetVar\": \"note\", \"default\": \"\" }"),
        ActionSpec("nativeCall", "Calls a method declared in a validated .kbind native extension.", listOf("extension", "method", "args", "targetVar", "errorVar", "onSuccess", "onError"), "{ \"type\": \"nativeCall\", \"extension\": \"biometrics\", \"method\": \"authenticate\", \"args\": [\"Unlock\"], \"targetVar\": \"ok\" }"),
        ActionSpec("sequence", "Runs a list of actions in order.", listOf("actions"), "{ \"type\": \"sequence\", \"actions\": [] }")
    )

    val builtinFunctions: Map<String, String> = mapOf(
        "abs" to "Math: absolute value abs(x)",
        "min" to "Math: smaller of two numbers min(a, b)",
        "max" to "Math: larger of two numbers max(a, b)",
        "round" to "Math: rounds number to nearest int round(x)",
        "floor" to "Math: rounds down floor(x)",
        "ceil" to "Math: rounds up ceil(x)",
        "sqrt" to "Math: square root sqrt(x)",
        "pow" to "Math: exponentiation pow(base, exp)",
        "clamp" to "Math: clamps value clamp(x, min, max)",
        "len" to "Size of string, array, or object len(x)",
        "isEmpty" to "True if string/array/object is empty isEmpty(x)",
        "upper" to "String: uppercase upper(s)",
        "lower" to "String: lowercase lower(s)",
        "trim" to "String: trims whitespace trim(s)",
        "contains" to "Checks substring or array element contains(target, item)",
        "startsWith" to "String prefix check startsWith(s, prefix)",
        "endsWith" to "String suffix check endsWith(s, suffix)",
        "replace" to "String replace all replace(s, from, to)",
        "split" to "Splits string into array split(s, delim)",
        "join" to "Joins array elements into string join(arr, sep)",
        "first" to "First element of array first(arr)",
        "last" to "Last element of array last(arr)",
        "containsKey" to "True if object has key containsKey(map, key)",
        "toInt" to "Converts value to int toInt(x)",
        "toNumber" to "Converts value to number/double toNumber(x)",
        "toString" to "Converts value to string toString(x)",
        "toBool" to "Converts value to boolean toBool(x)",
        "map" to "Array transform: extracts field from each object map(arr, field)",
        "filter" to "Array transform: keeps items matching field == value filter(arr, field, value)",
        "find" to "Array transform: first item matching field == value find(arr, field, value)",
        "sortBy" to "Array transform: sorts array ascending by field sortBy(arr, field)",
        "reduce" to "Array transform: sums numbers or object field reduce(arr, field)",
        "distinct" to "Array transform: removes duplicate items distinct(arr)",
        "reverse" to "Array transform: reverses array order reverse(arr)",
        "slice" to "Array transform: sub-range slice(arr, start, end)"
    )

    val builtinSignatures: Map<String, String> = mapOf(
        "abs" to "abs(x: number) -> number",
        "min" to "min(a: number, b: number) -> number",
        "max" to "max(a: number, b: number) -> number",
        "round" to "round(x: number) -> int",
        "floor" to "floor(x: number) -> number",
        "ceil" to "ceil(x: number) -> number",
        "sqrt" to "sqrt(x: number) -> number",
        "pow" to "pow(base: number, exp: number) -> number",
        "clamp" to "clamp(x: number, min: number, max: number) -> number",
        "len" to "len(x: string|array|object) -> int",
        "isEmpty" to "isEmpty(x: string|array|object) -> boolean",
        "upper" to "upper(s: string) -> string",
        "lower" to "lower(s: string) -> string",
        "trim" to "trim(s: string) -> string",
        "contains" to "contains(target: string|array, item: any) -> boolean",
        "startsWith" to "startsWith(s: string, prefix: string) -> boolean",
        "endsWith" to "endsWith(s: string, suffix: string) -> boolean",
        "replace" to "replace(s: string, from: string, to: string) -> string",
        "split" to "split(s: string, delim: string) -> array",
        "join" to "join(arr: array, sep: string) -> string",
        "first" to "first(arr: array) -> any",
        "last" to "last(arr: array) -> any",
        "containsKey" to "containsKey(map: object, key: string) -> boolean",
        "toInt" to "toInt(x: any) -> int",
        "toNumber" to "toNumber(x: any) -> number",
        "toString" to "toString(x: any) -> string",
        "toBool" to "toBool(x: any) -> boolean",
        "map" to "map(arr: array, field: string) -> array",
        "filter" to "filter(arr: array, field: string, value: any) -> array",
        "find" to "find(arr: array, field: string, value: any) -> any",
        "sortBy" to "sortBy(arr: array, field: string) -> array",
        "reduce" to "reduce(arr: array, field: string) -> number",
        "distinct" to "distinct(arr: array) -> array",
        "reverse" to "reverse(arr: array) -> array",
        "slice" to "slice(arr: array, start: int, end: int) -> array"
    )

    val componentMap: Map<String, ComponentSpec> = components.associateBy { it.type }
    val actionMap: Map<String, ActionSpec> = actions.associateBy { it.type }
    val validTypes: Set<String> = setOf(
        "string", "number", "double", "float", "int", "long", "char",
        "boolean", "array", "object", "color", "url", "date", "any", "void"
    )

    val rootProperties: List<String> = listOf(
        "kodra", "app", "theme", "state", "models", "enums", "functions", "screens", "bottomNav", "onAppStart"
    )

    val screenProperties: List<String> = listOf(
        "id", "title", "scrollable", "padding", "backgroundColor", "components", "onScreenEnter", "onScreenExit"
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
            (rootProperties + screenProperties + listOf(
                "type", "value", "text", "binding", "variant", "children", "action",
                "onChange", "placeholder", "visibleIf", "spacing", "padding", "height",
                "items", "itemTemplate", "min", "max", "step", "persist", "returns", "params",
                "columns", "style", "key", "default", "targetVar", "mediaType", "fields", "values"
            )).distinct().forEach {
                add(CompletionItem(it, "\"$it\": ", CompletionKind.PROPERTY, "Kodra property"))
            }
            validTypes.forEach {
                add(CompletionItem(it, "\"$it\"", CompletionKind.TYPE, "Kodra type"))
            }
            builtinFunctions.forEach { (fn, desc) ->
                val sig = builtinSignatures[fn] ?: "$fn()"
                add(CompletionItem("$fn()", "$fn()", CompletionKind.FUNCTION, "$sig — $desc"))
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
        return if (q.isEmpty()) all.take(28)
        else all.filter { it.label.lowercase().contains(q) }.take(28)
    }
}
