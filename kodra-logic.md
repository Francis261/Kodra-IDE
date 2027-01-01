# Kodra Language Logic Reference (v1.4)

This guide covers all types, generics, models, enums, expressions, 35 built-in functions, lifecycle hooks, real-app & device actions, control flow, 25 widgets, `bottomNav`, and value-returning functions supported by the **Kodra v1.4** compiler, Live Preview, Kotlin Code Generator, and On-Device APK Builder.

## 1. Types & Nullability

| Kodra Type | Kotlin Type | Example Initial | Notes |
| --- | --- | --- | --- |
| `string` | `String` | `"Hello"` | Text value |
| `int` | `Int` | `0` | 32-bit integer |
| `long` | `Long` | `1000` | 64-bit integer (widens from `int`) |
| `float` | `Float` | `1.5` | 32-bit float (widens from `int`/`long`) |
| `number` / `double` | `Double` | `3.14` | 64-bit floating point (widens from all numerics) |
| `char` | `Char` | `"A"` | Single character |
| `boolean` | `Boolean` | `false` | `true` or `false` |
| `array` | `List<Any?>` | `["a", "b"]` | Ordered list |
| `object` | `Map<String, Any?>` | `{ "k": "v" }` | String-keyed dictionary |
| `color` | `String` | `"#22D3EE"` | Hex color subtype of `string` |
| `url` | `String` | `"https://..."` | URL subtype of `string` |
| `date` | `String` | `"2026-12-31"` | Date subtype of `string` |
| `any` | `Any?` | `null` | Dynamic type |
| `void` | `Unit` | — | Function return type only |

Append `?` to make any state variable or parameter nullable (e.g., `"type": "string?"`). Assigning `null` to a non-nullable variable produces error **`KDR3002`**.

```json
"state": {
  "count": { "type": "int", "initial": 0 },
  "note": { "type": "string?", "initial": null },
  "items": { "type": "array", "initial": ["Alpha", "Beta"] },
  "profile": { "type": "object", "initial": { "name": "Ada", "tier": "pro" } }
}
```

### Generics, Models & Enums (v1.4)
- **Generic collections:** `"type": "array<int>"` (`KDR3003` on element mismatch) and `"type": "object<string, int>"` (`KDR3004` on key/value mismatch).
- **Models (structs):** root `"models"` array compiled to Kotlin `data class` definitions (`KDR1024`/`KDR1025`, duplicate check `KDR2032`).
- **Enums:** root `"enums"` array compiled to Kotlin `enum class` definitions (`KDR1026`/`KDR1027`, invalid initial value `KDR3005`).

```json
"models": [
  { "name": "Task", "fields": [{ "name": "title", "type": "string" }, { "name": "done", "type": "boolean" }] }
],
"enums": [
  { "name": "Priority", "values": ["LOW", "MEDIUM", "HIGH"] }
]
```

## 2. Expressions & Operator Precedence

Expressions work inside component `value`/`text`/`visibleIf`, action fields, and string interpolation `${...}`.

Precedence (lowest → highest):
1. Ternary: `cond ? thenExpr : elseExpr`
2. Logical OR: `||`
3. Logical AND: `&&`
4. Equality: `==`, `!=`
5. Comparison: `<`, `<=`, `>`, `>=`
6. Additive: `+`, `-`
7. Multiplicative: `*`, `/`, `%`
8. Unary: `!`, `-`
9. Postfix: `target[index]`, `target.member`, `fn(arg1, arg2)`
10. Primary: literals (`"str"`, `42`, `3.14`, `true`, `false`, `null`), identifiers, `[a, b]`, `(expr)`

Supported member properties:
- `.length` / `.size` → `int` (string, array, or object)
- `.isEmpty` → `boolean`
- `.key` on an `object` → lookup key value

String interpolation:
- `"Total: ${count * 2 + 1}"`
- `"User: ${upper(profile.name)}"`
- `"Status: ${count >= 10 ? \"High\" : \"Low\"}"`

## 3. Built-in Functions (35)

### Math
- `abs(x)` → `number`
- `min(a, b)` → `number`
- `max(a, b)` → `number`
- `round(x)` → `int`
- `floor(x)` → `number`
- `ceil(x)` → `number`
- `sqrt(x)` → `number` (negative input returns `0.0`)
- `pow(base, exp)` → `number`
- `clamp(x, min, max)` → `number`

### String
- `upper(s)` → `string`
- `lower(s)` → `string`
- `trim(s)` → `string`
- `contains(target, item)` → `boolean` (works on strings and arrays)
- `startsWith(s, prefix)` → `boolean`
- `endsWith(s, suffix)` → `boolean`
- `replace(s, from, to)` → `string`
- `split(s, delim)` → `array`
- `join(arr, sep)` → `string`

### Collection & Object
- `len(x)` → `int`
- `isEmpty(x)` → `boolean`
- `first(arr)` → `any`
- `last(arr)` → `any`
- `containsKey(map, key)` → `boolean`

### Higher-Order Collection Transforms (v1.4)
- `map(arr, fieldOrExpr)` → `array`
- `filter(arr, predicate)` → `array`
- `find(arr, predicate)` → `any`
- `sortBy(arr, fieldOrOrder)` → `array`
- `reduce(arr, op, initial)` → `number` (e.g., `"sum"`, `"prod"`, `"min"`, `"max"`)
- `distinct(arr)` → `array` (folded on literals by `IrOptimizer`)
- `reverse(arr)` → `array` (folded on literals by `IrOptimizer`)
- `slice(arr, start, end)` → `array` (folded on literals by `IrOptimizer`)

### Conversion
- `toInt(x)` → `int`
- `toNumber(x)` → `number`
- `toString(x)` → `string`
- `toBool(x)` → `boolean`

## 4. Actions Reference

### Navigation & Feedback
- `{ "type": "navigate", "screen": "details" }`
- `{ "type": "back" }`
- `{ "type": "showAlert", "title": "Info", "message": "Done!" }`
- `{ "type": "toast", "message": "Saved ${name}" }`
- `{ "type": "log", "level": "info", "message": "count=${count}" }` (`debug`, `info`, `warn`, `error`)

### State & Compound Math
- `{ "type": "setState", "var": "x", "value": "${clamp(x + 1, 0, 100)}" }`
- `{ "type": "increment", "var": "count", "by": 1 }`
- `{ "type": "decrement", "var": "count", "by": 1 }`
- `{ "type": "multiply", "var": "score", "by": 2 }`
- `{ "type": "divide", "var": "score", "by": 2 }` (safe on zero)
- `{ "type": "modulo", "var": "idx", "by": 3 }` (safe on zero)
- `{ "type": "toggle", "var": "enabled" }`
- `{ "type": "resetState" }`

### Array & Object Mutations
- `{ "type": "arrayPush", "var": "items", "value": "New item" }`
- `{ "type": "arrayRemoveAt", "var": "items", "index": 0 }`
- `{ "type": "arrayClear", "var": "items" }`
- `{ "type": "mapSet", "var": "profile", "key": "tier", "value": "gold" }`
- `{ "type": "mapRemove", "var": "profile", "key": "temp" }`

### Control Flow & Error Handling
- **If / Else**
  ```json
  {
    "type": "if",
    "condition": "${count} >= 10",
    "then": [{ "type": "toast", "message": "Goal reached!" }],
    "else": [{ "type": "increment", "var": "count", "by": 1 }]
  }
  ```
- **Switch**
  ```json
  {
    "type": "switch",
    "value": "${tier}",
    "cases": [
      { "match": "pro", "actions": [{ "type": "toast", "message": "Pro plan" }] },
      { "match": "free", "actions": [{ "type": "toast", "message": "Free plan" }] }
    ],
    "default": [{ "type": "toast", "message": "Unknown tier" }]
  }
  ```
- **ForEach**
  ```json
  {
    "type": "forEach",
    "in": "${items}",
    "itemVar": "entry",
    "body": [{ "type": "log", "level": "debug", "message": "${entry}" }]
  }
  ```
- **Repeat** (bounded `0..10000`)
  ```json
  {
    "type": "repeat",
    "count": 3,
    "indexVar": "i",
    "body": [{ "type": "arrayPush", "var": "items", "value": "Item ${i}" }]
  }
  ```
- **While** (bounded by `maxIterations`, default `1000`, max `10000`)
  ```json
  {
    "type": "while",
    "condition": "${count} < 5",
    "maxIterations": 50,
    "body": [{ "type": "increment", "var": "count", "by": 1 }]
  }
  ```
- **Try / Catch**
  ```json
  {
    "type": "try",
    "errorVar": "err",
    "body": [{ "type": "divide", "var": "score", "by": 2 }],
    "onError": [{ "type": "toast", "message": "Error: ${err}" }]
  }
  ```
- **Break & Continue (v1.2)**
  - `{ "type": "break" }` — exits the innermost `forEach`, `repeat`, or `while` loop immediately.
  - `{ "type": "continue" }` — skips the remainder of the current iteration and continues to the next.
  - Using `break` or `continue` outside a loop reports compile-time error **`KDR2070`**.
  ```json
  {
    "type": "repeat",
    "count": 10,
    "indexVar": "i",
    "body": [
      { "type": "if", "condition": "${i % 2 == 0}", "then": [{ "type": "continue" }] },
      { "type": "if", "condition": "${i >= 7}", "then": [{ "type": "break" }] },
      { "type": "arrayPush", "var": "items", "value": "Odd ${i}" }
    ]
  }
  ```
- **Sequence & Return**
  - `{ "type": "sequence", "actions": [ ... ] }`
  - `{ "type": "return" }` (exits the current function early; instructions immediately after `return`, `break`, or `continue` in the same block are eliminated by the optimizer)

## 5. Parameterized Functions

```json
"functions": [
  {
    "name": "addPoints",
    "params": [
      { "name": "amount", "type": "int" },
      { "name": "reason", "type": "string?" }
    ],
    "returns": "void",
    "actions": [
      { "type": "if", "condition": "${amount} <= 0", "then": [{ "type": "return" }] },
      { "type": "increment", "var": "score", "by": "${amount}" },
      { "type": "toast", "message": "+${amount} pts (${reason})" }
    ]
  }
]
```

Call from any button or action:
```json
{ "type": "call", "function": "addPoints", "args": [10, "Bonus"] }
```

The type checker validates argument count (`KDR3040`), argument types (`KDR3041`), and return expression types (`KDR3043`).

### Value-Returning Functions in Expressions (v1.3)
Functions with a non-`void` `returns` type can be called directly inside expressions:
```json
{
  "name": "doubleScore",
  "params": [{ "name": "n", "type": "int" }],
  "returns": "int",
  "actions": [{ "type": "return", "value": "${n * 2}" }]
}
```
Use `"value": "Doubled: ${doubleScore(score)}"`. Unreferenced functions are removed automatically by `IrOptimizer` dead-function elimination.

### Lifecycle Hooks & Input Events (v1.3)
- `onAppStart` (root): executes once when the app launches.
- `onScreenEnter` (screen): executes when navigating into a screen.
- `onScreenExit` (screen): executes when leaving a screen.
- `onChange` (input/toggle/checkbox/slider/radio/dropdown/tabs): runs with local `value`.
- `list` `action` / `onItemClick`: runs with locals `item` and `index`.

### Persistent State (v1.3)
Add `"persist": true` to a state slot to save/restore its value across app restarts via `SharedPreferences`.

### Real App Actions (v1.3)
- `{ "type": "clipboardCopy", "value": "${summary}" }`
- `{ "type": "share", "title": "Share", "text": "${summary}" }`
- `{ "type": "httpGet", "url": "https://api.example.com/status", "targetVar": "response", "errorVar": "err", "onSuccess": [], "onError": [] }`
- `{ "type": "httpPost", "url": "https://api.example.com/items", "body": "{}", "targetVar": "response", "errorVar": "err", "onSuccess": [], "onError": [] }`
- `{ "type": "delay", "ms": 500, "actions": [{ "type": "toast", "message": "Done!" }] }`

### UI Widgets Added in v1.3 & v1.4 (25 Total)
- **v1.3:** `image`, `slider` (`KDR3013` numeric check), `checkbox` (`KDR3012` boolean check), `radio`, `dropdown`, `tabs`, `fab`, plus `list.itemTemplate`.
- **v1.4:** `chip`, `snackbar`, `grid` (with `columns`), `modal`, `bottomSheet`, root `bottomNav` (`NavigationBar`), and per-screen `backgroundColor`.

### Device Actions (v1.4 — 38 Actions Total)
- `{ "type": "haptic", "style": "light" }`
- `{ "type": "pickMedia", "targetVar": "photoUri", "mediaType": "image" }` (zero-permission `PickVisualMedia`)
- `{ "type": "storageWrite", "key": "draft", "value": "${note}" }`
- `{ "type": "storageRead", "key": "draft", "targetVar": "note", "default": "" }`

## 6. Complete Kodra v1.4 Example

```json
{
  "kodra": { "version": "1.2" },
  "app": {
    "name": "Task Counter",
    "package": "com.example.taskcounter",
    "startScreen": "home"
  },
  "state": {
    "score": { "type": "int", "initial": 0 },
    "tasks": { "type": "array", "initial": ["Design", "Compile"] },
    "meta": { "type": "object", "initial": { "owner": "ada" } },
    "draft": { "type": "string", "initial": "" },
    "note": { "type": "string?", "initial": null }
  },
  "functions": [
    {
      "name": "addTask",
      "params": [{ "name": "title", "type": "string" }],
      "actions": [
        { "type": "if", "condition": "isEmpty(trim(title))", "then": [{ "type": "toast", "message": "Enter a task" }, { "type": "return" }] },
        { "type": "arrayPush", "var": "tasks", "value": "${trim(title)}" },
        { "type": "setState", "var": "draft", "value": "" },
        { "type": "increment", "var": "score", "by": 10 },
        { "type": "toast", "message": "Added! Total: ${len(tasks)}" }
      ]
    }
  ],
  "screens": [
    {
      "id": "home",
      "title": "Tasks",
      "components": [
        { "type": "heading", "value": "${upper(meta.owner)} — Score: ${score}" },
        { "type": "progress", "value": "${clamp(score, 0, 100)}" },
        { "type": "input", "text": "New Task", "binding": "draft" },
        {
          "type": "button",
          "text": "Add Task",
          "action": { "type": "call", "function": "addTask", "args": ["${draft}"] }
        },
        {
          "type": "button",
          "text": "Double Score",
          "variant": "outlined",
          "action": { "type": "multiply", "var": "score", "by": 2 }
        },
        { "type": "list", "text": "Queue (${tasks.size})", "binding": "tasks" }
      ]
    }
  ]
}
```
