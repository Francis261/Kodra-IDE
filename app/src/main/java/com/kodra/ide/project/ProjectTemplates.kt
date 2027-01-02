package com.kodra.ide.project

data class KodraTemplate(
    val id: String,
    val name: String,
    val subtitle: String,
    val badge: String,
    val iconColorHex: String,
    val buildFiles: (appName: String, packageName: String) -> Map<String, String>
)

object ProjectTemplates {

    val all: List<KodraTemplate> = NativeDslTemplates.all + listOf(
        KodraTemplate(
            id = "pulse_counter",
            name = "Multi-Screen Counter",
            subtitle = "State, expressions, conditionals, navigation & functions",
            badge = "RECOMMENDED",
            iconColorHex = "#22D3EE",
            buildFiles = { name, pkg ->
                mapOf(
                    "kodra.json" to """
{
  "kodra": {
    "version": "1.0"
  },
  "app": {
    "name": "$name",
    "package": "$pkg",
    "versionName": "1.0.0",
    "versionCode": 1,
    "minSdk": 24,
    "startScreen": "home"
  },
  "theme": {
    "primary": "#22D3EE",
    "secondary": "#818CF8",
    "background": "#0B0F14",
    "surface": "#151C26",
    "darkMode": true
  },
  "state": {
    "count": { "type": "int", "initial": 0 },
    "step": { "type": "int", "initial": 1 },
    "userName": { "type": "string", "initial": "Developer" },
    "proMode": { "type": "boolean", "initial": false }
  }
}
""".trimIndent(),
                    "src/main/home.kod" to """
{
  "id": "home",
  "title": "Dashboard",
  "scrollable": true,
  "padding": 16,
  "components": [
    {
      "type": "badge",
      "value": "KODRA NATIVE v1.0",
      "variant": "info"
    },
    {
      "type": "heading",
      "value": "Hello, ${'$'}{userName}"
    },
    {
      "type": "card",
      "padding": 16,
      "spacing": 10,
      "children": [
        {
          "type": "text",
          "value": "Current Count: ${'$'}{count}",
          "size": 22
        },
        {
          "type": "progress",
          "value": "${'$'}{count} * 5"
        },
        {
          "type": "row",
          "spacing": 10,
          "children": [
            {
              "type": "button",
              "text": "- Subtract",
              "variant": "secondary",
              "action": { "type": "decrement", "var": "count", "by": 1 }
            },
            {
              "type": "button",
              "text": "+ Increment",
              "variant": "primary",
              "action": { "type": "increment", "var": "count", "by": 1 }
            }
          ]
        },
        {
          "type": "button",
          "text": "Run Milestone Check",
          "variant": "outlined",
          "action": { "type": "call", "function": "checkMilestone" }
        }
      ]
    },
    {
      "type": "toggle",
      "text": "Enable Pro Controls",
      "binding": "proMode"
    },
    {
      "type": "button",
      "text": "Reset Counter",
      "variant": "secondary",
      "visibleIf": "${'$'}{proMode}",
      "action": { "type": "setState", "var": "count", "value": 0 }
    },
    {
      "type": "button",
      "text": "Open Profile Screen",
      "variant": "primary",
      "action": { "type": "navigate", "screen": "profile" }
    }
  ]
}
""".trimIndent(),
                    "src/main/profile.kod" to """
{
  "id": "profile",
  "title": "Profile",
  "scrollable": true,
  "padding": 16,
  "components": [
    {
      "type": "heading",
      "value": "Developer Profile"
    },
    {
      "type": "input",
      "text": "Display Name",
      "placeholder": "Enter your name...",
      "binding": "userName"
    },
    {
      "type": "card",
      "padding": 16,
      "spacing": 8,
      "children": [
        {
          "type": "text",
          "value": "Total Recorded Count: ${'$'}{count}"
        },
        {
          "type": "text",
          "value": "Pro Mode Active: ${'$'}{proMode}"
        }
      ]
    },
    {
      "type": "button",
      "text": "Save & Notify",
      "variant": "primary",
      "action": {
        "type": "showAlert",
        "title": "Profile Saved",
        "message": "Updated name to ${'$'}{userName}"
      }
    },
    {
      "type": "button",
      "text": "Back to Home",
      "variant": "outlined",
      "action": { "type": "back" }
    }
  ]
}
""".trimIndent(),
                    "src/main/app_logic.kod" to """
{
  "functions": [
    {
      "name": "checkMilestone",
      "returns": "void",
      "actions": [
        {
          "type": "if",
          "condition": "${'$'}{count} >= 10",
          "then": [
            {
              "type": "showAlert",
              "title": "Milestone Reached",
              "message": "Awesome! Count hit ${'$'}{count}."
            }
          ],
          "else": [
            {
              "type": "showAlert",
              "title": "Keep Going",
              "message": "Current count is ${'$'}{count}. Reach 10!"
            }
          ]
        }
      ]
    }
  ]
}
""".trimIndent(),
                    "build.kodra.json" to """
{
  "compiler": {
    "target": "android-compose",
    "optimize": true,
    "kotlinVersion": "2.1.0",
    "compileSdk": 35
  },
  "build": {
    "minifyRelease": false,
    "outputFormat": "gradle-project"
  }
}
""".trimIndent()
                )
            }
        ),
        KodraTemplate(
            id = "task_tracker",
            name = "Field Notes App",
            subtitle = "Forms, cards, lists & multi-screen review flow",
            badge = "STARTER",
            iconColorHex = "#34D399",
            buildFiles = { name, pkg ->
                mapOf(
                    "kodra.json" to """
{
  "kodra": { "version": "1.0" },
  "app": {
    "name": "$name",
    "package": "$pkg",
    "startScreen": "home"
  },
  "theme": {
    "primary": "#34D399",
    "secondary": "#22D3EE",
    "background": "#0B0F14",
    "surface": "#151C26",
    "darkMode": true
  },
  "state": {
    "noteTitle": { "type": "string", "initial": "Ship Kodra v1" },
    "urgent": { "type": "boolean", "initial": false },
    "savedCount": { "type": "int", "initial": 2 }
  }
}
""".trimIndent(),
                    "src/main/home.kod" to """
{
  "id": "home",
  "title": "Notes",
  "components": [
    { "type": "heading", "value": "$name" },
    { "type": "input", "text": "New Note", "placeholder": "Write a quick note...", "binding": "noteTitle" },
    { "type": "toggle", "text": "Mark as Urgent", "binding": "urgent" },
    {
      "type": "button",
      "text": "Log Note",
      "variant": "primary",
      "action": {
        "type": "sequence",
        "actions": [
          { "type": "increment", "var": "savedCount", "by": 1 },
          { "type": "showAlert", "title": "Logged", "message": "Saved note: ${'$'}{noteTitle}" }
        ]
      }
    },
    {
      "type": "list",
      "text": "Quick Checklist (${'$'}{savedCount})",
      "items": [
        "Validate JSON AST",
        "Run IR optimizer pass",
        "Inspect generated Kotlin"
      ]
    },
    {
      "type": "button",
      "text": "View Summary",
      "variant": "outlined",
      "action": { "type": "navigate", "screen": "summary" }
    }
  ]
}
""".trimIndent(),
                    "src/main/summary.kod" to """
{
  "id": "summary",
  "title": "Summary",
  "components": [
    { "type": "heading", "value": "Session Summary" },
    {
      "type": "card",
      "padding": 16,
      "spacing": 8,
      "children": [
        { "type": "text", "value": "Active Draft: ${'$'}{noteTitle}" },
        { "type": "text", "value": "Urgent Flag: ${'$'}{urgent}" },
        { "type": "text", "value": "Total Logged: ${'$'}{savedCount}" }
      ]
    },
    { "type": "button", "text": "Back", "variant": "secondary", "action": { "type": "back" } }
  ]
}
""".trimIndent(),
                    "build.kodra.json" to """
{
  "compiler": { "target": "android-compose", "optimize": true }
}
""".trimIndent()
                )
            }
        ),
        KodraTemplate(
            id = "blank_app",
            name = "Blank Kodra App",
            subtitle = "Clean minimal manifest with a single home screen",
            badge = "MINIMAL",
            iconColorHex = "#818CF8",
            buildFiles = { name, pkg ->
                mapOf(
                    "kodra.json" to """
{
  "kodra": { "version": "1.0" },
  "app": {
    "name": "$name",
    "package": "$pkg",
    "startScreen": "home"
  },
  "theme": {
    "primary": "#818CF8",
    "secondary": "#22D3EE",
    "background": "#0B0F14",
    "surface": "#151C26",
    "darkMode": true
  },
  "state": {}
}
""".trimIndent(),
                    "src/main/home.kod" to """
{
  "id": "home",
  "title": "Home",
  "components": [
    { "type": "heading", "value": "Welcome to $name" },
    { "type": "text", "value": "Edit src/main/home.kod to build your native Android UI." }
  ]
}
""".trimIndent(),
                    "build.kodra.json" to """
{
  "compiler": { "target": "android-compose", "optimize": true }
}
""".trimIndent()
                )
            }
        ),
        KodraTemplate(
            id = "optimizer_lab",
            name = "Compiler Lab",
            subtitle = "Demonstrates constant folding & dead branch elimination",
            badge = "DEMO",
            iconColorHex = "#FBBF24",
            buildFiles = { name, pkg ->
                mapOf(
                    "kodra.json" to """
{
  "kodra": { "version": "1.0" },
  "app": {
    "name": "$name",
    "package": "$pkg",
    "startScreen": "lab"
  },
  "theme": {
    "primary": "#FBBF24",
    "secondary": "#22D3EE",
    "background": "#0B0F14",
    "surface": "#151C26",
    "darkMode": true
  },
  "state": {
    "score": { "type": "int", "initial": 10 }
  }
}
""".trimIndent(),
                    "src/main/lab.kod" to """
{
  "id": "lab",
  "title": "Optimizer Lab",
  "components": [
    { "type": "heading", "value": "IR Optimizer Showcase" },
    { "type": "text", "value": "Open the Inspector tab to compare Raw IR vs Optimized IR." },
    {
      "type": "text",
      "value": "Dead widget stripped by optimizer",
      "visibleIf": false
    },
    {
      "type": "text",
      "value": "Current Score: ${'$'}{score}"
    },
    {
      "type": "button",
      "text": "Run Folded Branch",
      "variant": "primary",
      "action": {
        "type": "if",
        "condition": true,
        "then": [
          { "type": "increment", "var": "score", "by": 5 }
        ],
        "else": [
          { "type": "decrement", "var": "score", "by": 99 }
        ]
      }
    }
  ]
}
""".trimIndent(),
                    "build.kodra.json" to """
{
  "compiler": { "target": "android-compose", "optimize": true }
}
""".trimIndent()
                )
            }
        ),
        KodraTemplate(
            id = "v14_showcase",
            name = "Task Hub v1.4",
            subtitle = "Models, enums, generics, bottomNav, grid, chip, haptic & KV storage",
            badge = "NEW v1.4",
            iconColorHex = "#38BDF8",
            buildFiles = { name, pkg ->
                mapOf(
                    "kodra.json" to """
{
  "kodra": { "version": "1.4" },
  "app": {
    "name": "$name",
    "package": "$pkg",
    "startScreen": "tasks"
  },
  "theme": {
    "primary": "#38BDF8",
    "secondary": "#A78BFA",
    "background": "#0B0F14",
    "surface": "#151C26",
    "darkMode": true
  },
  "models": [
    {
      "name": "Task",
      "fields": [
        { "name": "title", "type": "string" },
        { "name": "priority", "type": "string" }
      ]
    }
  ],
  "enums": [
    { "name": "Priority", "values": ["LOW", "MEDIUM", "HIGH"] }
  ],
  "bottomNav": [
    { "label": "Tasks", "screen": "tasks", "icon": "home" },
    { "label": "Stats", "screen": "stats", "icon": "chart" },
    { "label": "Prefs", "screen": "prefs", "icon": "settings" }
  ],
  "state": {
    "tasks": { "type": "array<string>", "initial": ["Ship v1.4", "Write docs", "Test APK"] },
    "newTask": { "type": "string", "initial": "" },
    "priorities": { "type": "array<Priority>", "initial": ["HIGH", "MEDIUM", "LOW"] },
    "photoUri": { "type": "string", "initial": "" },
    "savedNote": { "type": "string", "initial": "Default note" },
    "scores": { "type": "array<int>", "initial": [10, 25, 15, 40] }
  }
}
""".trimIndent(),
                    "src/main/tasks.kod" to """
{
  "id": "tasks",
  "title": "Task Hub",
  "backgroundColor": "#0B0F14",
  "components": [
    { "type": "heading", "value": "$name" },
    { "type": "chip", "text": "Total: ${'$'}{len(tasks)} | Sum: ${'$'}{reduce(scores, 0, 'sum')}", "action": { "type": "haptic", "style": "light" } },
    { "type": "input", "text": "New Task", "placeholder": "Enter a task...", "binding": "newTask" },
    {
      "type": "grid",
      "columns": 2,
      "spacing": 8,
      "children": [
        {
          "type": "button",
          "text": "Add Task",
          "variant": "primary",
          "action": {
            "type": "sequence",
            "actions": [
              { "type": "arrayPush", "var": "tasks", "value": "${'$'}{newTask}" },
              { "type": "haptic", "style": "light" },
              { "type": "setState", "var": "newTask", "value": "" }
            ]
          }
        },
        {
          "type": "button",
          "text": "Pick Photo",
          "variant": "outlined",
          "action": { "type": "pickMedia", "targetVar": "photoUri", "mediaType": "image" }
        }
      ]
    },
    { "type": "list", "text": "Active Tasks", "binding": "tasks", "itemTemplate": "#${'$'}{index}: ${'$'}{item}" },
    { "type": "snackbar", "text": "Photo: ${'$'}{photoUri}", "visibleIf": "${'$'}{len(photoUri) > 0}" }
  ]
}
""".trimIndent(),
                    "src/main/stats.kod" to """
{
  "id": "stats",
  "title": "Analytics",
  "components": [
    { "type": "heading", "value": "Collection Pipelines" },
    {
      "type": "card",
      "padding": 14,
      "spacing": 8,
      "children": [
        { "type": "text", "value": "Sorted: ${'$'}{join(sortBy(tasks, 'asc'), ', ')}" },
        { "type": "text", "value": "Priorities: ${'$'}{join(priorities, ' | ')}" },
        { "type": "text", "value": "Top Scores (>15): ${'$'}{join(filter(scores, '>15'), ', ')}" },
        { "type": "text", "value": "Reversed: ${'$'}{join(reverse(slice(scores, 0, 3)), ', ')}" }
      ]
    }
  ]
}
""".trimIndent(),
                    "src/main/prefs.kod" to """
{
  "id": "prefs",
  "title": "Storage",
  "components": [
    { "type": "heading", "value": "Local KV Storage" },
    { "type": "input", "text": "Note Value", "binding": "savedNote" },
    {
      "type": "row",
      "spacing": 8,
      "children": [
        {
          "type": "button",
          "text": "Save KV",
          "variant": "primary",
          "action": {
            "type": "sequence",
            "actions": [
              { "type": "storageWrite", "key": "task_hub_note", "value": "${'$'}{savedNote}" },
              { "type": "toast", "message": "Saved to device KV" }
            ]
          }
        },
        {
          "type": "button",
          "text": "Load KV",
          "variant": "outlined",
          "action": { "type": "storageRead", "key": "task_hub_note", "targetVar": "savedNote", "default": "Empty" }
        }
      ]
    },
    {
      "type": "bottomSheet",
      "text": "Quick Tip",
      "children": [
        { "type": "text", "value": "Data persists locally via Android SharedPreferences." }
      ]
    }
  ]
}
""".trimIndent(),
                    "build.kodra.json" to """
{
  "compiler": { "target": "android-compose", "optimize": true }
}
""".trimIndent()
                )
            }
        ),
        KodraTemplate(
            id = "api_client",
            name = "REST API Explorer",
            subtitle = "HTTP GET/POST client with bottomNav, response viewer & clipboard copy",
            badge = "NEW v1.4",
            iconColorHex = "#34D399",
            buildFiles = { name, pkg ->
                mapOf(
                    "kodra.json" to """
{
  "kodra": { "version": "1.4" },
  "app": {
    "name": "$name",
    "package": "$pkg",
    "startScreen": "request"
  },
  "theme": {
    "primary": "#34D399",
    "secondary": "#22D3EE",
    "background": "#0B0F14",
    "surface": "#151C26",
    "darkMode": true
  },
  "bottomNav": [
    { "label": "Request", "screen": "request", "icon": "cloud" },
    { "label": "History", "screen": "history", "icon": "history" }
  ],
  "state": {
    "endpoint": { "type": "string", "initial": "https://jsonplaceholder.typicode.com/todos/1" },
    "responseBody": { "type": "string", "initial": "Tap Send GET to fetch..." },
    "statusLabel": { "type": "string", "initial": "READY" },
    "historyList": { "type": "array<string>", "initial": [] }
  }
}
""".trimIndent(),
                    "src/main/request.kod" to """
{
  "id": "request",
  "title": "API Explorer",
  "components": [
    { "type": "chip", "text": "Status: ${'$'}{statusLabel}" },
    { "type": "input", "text": "Endpoint URL", "placeholder": "https://...", "binding": "endpoint" },
    {
      "type": "row",
      "spacing": 8,
      "children": [
        {
          "type": "button",
          "text": "Send GET",
          "variant": "primary",
          "action": {
            "type": "httpGet",
            "url": "${'$'}{endpoint}",
            "targetVar": "responseBody",
            "onSuccess": [
              { "type": "setState", "var": "statusLabel", "value": "200 OK" },
              { "type": "arrayPush", "var": "historyList", "value": "GET ${'$'}{endpoint}" },
              { "type": "haptic", "style": "light" }
            ],
            "onError": [
              { "type": "setState", "var": "statusLabel", "value": "ERROR" },
              { "type": "log", "level": "error", "message": "${'$'}{error}" }
            ]
          }
        },
        {
          "type": "button",
          "text": "Copy Body",
          "variant": "outlined",
          "action": { "type": "clipboardCopy", "value": "${'$'}{responseBody}" }
        }
      ]
    },
    {
      "type": "card",
      "padding": 14,
      "children": [
        { "type": "text", "value": "${'$'}{responseBody}" }
      ]
    }
  ]
}
""".trimIndent(),
                    "src/main/history.kod" to """
{
  "id": "history",
  "title": "Request History",
  "components": [
    { "type": "heading", "value": "Recent Calls" },
    { "type": "list", "binding": "historyList", "itemTemplate": "${'$'}{item}" },
    {
      "type": "button",
      "text": "Clear History",
      "variant": "outlined",
      "action": { "type": "arrayClear", "var": "historyList" }
    }
  ]
}
""".trimIndent(),
                    "build.kodra.json" to """
{
  "compiler": { "target": "android-compose", "optimize": true }
}
""".trimIndent()
                )
            }
        )
    )

    fun byId(id: String): KodraTemplate = all.firstOrNull { it.id == id } ?: all.first()
}
