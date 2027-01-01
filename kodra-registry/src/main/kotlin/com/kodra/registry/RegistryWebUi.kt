package com.kodra.registry

import com.kodra.ide.packages.SemVer
import java.net.URLEncoder
import java.nio.charset.StandardCharsets

/**
 * Server-rendered HTML views for the Kodra Package Registry discovery website.
 * Every dynamic value is strictly HTML-escaped to prevent script/markup injection.
 */
object RegistryWebUi {

    fun escapeHtml(raw: String): String = buildString(raw.length + 8) {
        for (ch in raw) {
            when (ch) {
                '&' -> append("&amp;")
                '<' -> append("&lt;")
                '>' -> append("&gt;")
                '"' -> append("&quot;")
                '\'' -> append("&#39;")
                else -> append(ch)
            }
        }
    }

    private fun urlEncode(raw: String): String =
        URLEncoder.encode(raw, StandardCharsets.UTF_8.name()).replace("+", "%20")

    private fun layout(title: String, publicUrl: String, body: String): String = """<!doctype html>
<html lang="en">
<head>
<meta charset="utf-8">
<meta name="viewport" content="width=device-width,initial-scale=1">
<title>${escapeHtml(title)} — Kodra Registry</title>
<style>
  :root { --bg:#0d1117; --card:#161b22; --border:#30363d; --text:#e6edf3; --muted:#8b949e; --accent:#58a6ff; --warn:#d29922; --danger:#f85149; --ok:#3fb950; }
  * { box-sizing: border-box; }
  body { margin:0; font-family:system-ui,-apple-system,Segoe UI,Roboto,sans-serif; background:var(--bg); color:var(--text); line-height:1.5; }
  header { border-bottom:1px solid var(--border); background:var(--card); padding:14px 24px; display:flex; align-items:center; justify-content:space-between; gap:16px; flex-wrap:wrap; }
  header a { color:var(--text); text-decoration:none; font-weight:700; letter-spacing:0.2px; }
  nav a { color:var(--muted); margin-left:18px; font-weight:500; }
  nav a:hover { color:var(--accent); }
  main { max-width:980px; margin:0 auto; padding:28px 20px 60px; }
  .search-bar { display:flex; gap:10px; margin:18px 0 24px; flex-wrap:wrap; }
  input, select, button { background:var(--card); color:var(--text); border:1px solid var(--border); border-radius:8px; padding:10px 14px; font-size:15px; }
  input { flex:1; min-width:220px; }
  button { background:var(--accent); color:#0d1117; font-weight:600; border:none; cursor:pointer; }
  .card { background:var(--card); border:1px solid var(--border); border-radius:10px; padding:18px; margin-bottom:14px; }
  .card h2, .card h3 { margin:0 0 6px; }
  .card a { color:var(--accent); text-decoration:none; }
  .meta { color:var(--muted); font-size:13px; display:flex; flex-wrap:wrap; gap:12px; margin-top:8px; }
  .badge { display:inline-block; padding:2px 8px; border-radius:999px; font-size:12px; border:1px solid var(--border); color:var(--muted); }
  .badge-ok { color:var(--ok); border-color:var(--ok); }
  .badge-warn { color:var(--warn); border-color:var(--warn); }
  .badge-danger { color:var(--danger); border-color:var(--danger); }
  pre { background:#090d13; border:1px solid var(--border); border-radius:8px; padding:14px; overflow-x:auto; font-size:13px; }
  table { width:100%; border-collapse:collapse; margin-top:10px; }
  th, td { text-align:left; padding:8px 10px; border-bottom:1px solid var(--border); font-size:14px; }
  th { color:var(--muted); font-weight:600; }
  .empty { color:var(--muted); text-align:center; padding:40px 20px; border:1px dashed var(--border); border-radius:10px; }
</style>
</head>
<body>
<header>
  <a href="/">Kodra Package Registry</a>
  <nav>
    <a href="/">Packages</a>
    <a href="/docs/api">API Docs</a>
    <a href="/api/v1/categories">Categories JSON</a>
  </nav>
</header>
<main>
$body
</main>
</body>
</html>"""

    fun renderHome(
        query: String,
        category: String,
        platform: String,
        packages: List<RegistryPackageRecord>,
        publicUrl: String
    ): String {
        val catOptions = buildString {
            append("""<option value="">All categories</option>""")
            RegistryCategories.ALLOWED.sorted().forEach { c ->
                val sel = if (c == category) " selected" else ""
                append("""<option value="${escapeHtml(c)}"$sel>${escapeHtml(c)}</option>""")
            }
        }
        val listHtml = if (packages.isEmpty()) {
            """<div class="empty">No packages published yet matching this filter. Publish with <code>kodra publish</code> using a publisher API token.</div>"""
        } else {
            packages.joinToString("\n") { p ->
                val latest = p.versions.keys.maxByOrNull { SemVer.parse(it) ?: SemVer(0, 0, 0) } ?: "—"
                val verBadge = if (p.publisherVerified) """<span class="badge badge-ok">verified</span>""" else ""
                val depBadge = if (!p.deprecatedNotice.isNullOrBlank()) """<span class="badge badge-warn">deprecated</span>""" else ""
                val secBadge = if (!p.securityNotice.isNullOrBlank()) """<span class="badge badge-danger">security notice</span>""" else ""
                val platforms = p.versions[latest]?.platforms.orEmpty().joinToString(", ")
                """<article class="card">
  <h3><a href="/packages/${urlEncode(p.name)}">${escapeHtml(p.name)}</a> <span class="badge">v${escapeHtml(latest)}</span> $verBadge $depBadge $secBadge</h3>
  <p>${escapeHtml(p.description.ifBlank { "No description provided." })}</p>
  <div class="meta">
    <span>Category: ${escapeHtml(p.category)}</span>
    <span>Publisher: ${escapeHtml(p.owners.firstOrNull().orEmpty())}</span>
    <span>Platforms: ${escapeHtml(platforms.ifBlank { "android" })}</span>
    <span>Downloads: ${p.totalDownloads}</span>
  </div>
</article>"""
            }
        }

        val body = """<h1>Discover Kodra Packages</h1>
<p class="meta">Target registry: ${escapeHtml(publicUrl)} · Pure native Android &amp; iOS packages with SHA-256 integrity verification.</p>
<form class="search-bar" method="get" action="/">
  <input type="search" name="q" placeholder="Search packages..." value="${escapeHtml(query)}">
  <select name="category">$catOptions</select>
  <select name="platform">
    <option value="">All platforms</option>
    <option value="android"${if (platform == "android") " selected" else ""}>android</option>
    <option value="ios"${if (platform == "ios") " selected" else ""}>ios</option>
  </select>
  <button type="submit">Search</button>
</form>
$listHtml"""
        return layout("Packages", publicUrl, body)
    }

    fun renderPackageDetail(pkg: RegistryPackageRecord, publicUrl: String): String {
        val sortedVers = pkg.versions.values.sortedByDescending { SemVer.parse(it.version) ?: SemVer(0, 0, 0) }
        val latest = sortedVers.firstOrNull()
        val notices = buildString {
            if (!pkg.deprecatedNotice.isNullOrBlank()) {
                append("""<div class="card" style="border-color:var(--warn)"><strong>Deprecated:</strong> ${escapeHtml(pkg.deprecatedNotice)}</div>""")
            }
            if (!pkg.securityNotice.isNullOrBlank()) {
                append("""<div class="card" style="border-color:var(--danger)"><strong>Security Notice:</strong> ${escapeHtml(pkg.securityNotice)}</div>""")
            }
        }
        val rows = sortedVers.joinToString("\n") { v ->
            """<tr>
  <td>${escapeHtml(v.version)}</td>
  <td>${escapeHtml(v.license)}</td>
  <td>${escapeHtml(v.kodraEngine)}</td>
  <td>${escapeHtml(v.platforms.joinToString(", "))}</td>
  <td>${v.downloads}</td>
  <td><a href="/api/v1/packages/${urlEncode(pkg.name)}/versions/${urlEncode(v.version)}/download">Download .kpkg</a></td>
</tr>"""
        }
        val depsHtml = if (latest == null || latest.dependencies.isEmpty()) {
            "<p class=\"meta\">No dependencies.</p>"
        } else {
            "<ul>" + latest.dependencies.entries.sortedBy { it.key }.joinToString("") { (k, v) ->
                "<li>${escapeHtml(k)}: <code>${escapeHtml(v)}</code></li>"
            } + "</ul>"
        }
        val capsHtml = latest?.capabilities?.takeIf { it.isNotEmpty() }?.joinToString(" ") {
            """<span class="badge">${escapeHtml(it)}</span>"""
        } ?: "<span class=\"meta\">Zero native capabilities required.</span>"

        val body = """<p><a href="/" style="color:var(--accent)">← Back to packages</a></p>
<h1>${escapeHtml(pkg.name)} ${if (latest != null) """<span class="badge">v${escapeHtml(latest.version)}</span>""" else ""}</h1>
<p>${escapeHtml(pkg.description.ifBlank { "No description provided." })}</p>
<div class="meta">
  <span>Category: ${escapeHtml(pkg.category)}</span>
  <span>Owners: ${escapeHtml(pkg.owners.joinToString(", "))}</span>
  <span>Total Downloads: ${pkg.totalDownloads}</span>
  ${if (pkg.publisherVerified) """<span class="badge badge-ok">Verified Publisher</span>""" else """<span class="badge">Unverified</span>"""}
</div>
$notices
<div class="card">
  <h3>Install</h3>
  <pre>kodra pkg add ${escapeHtml(pkg.name)}</pre>
</div>
<div class="card">
  <h3>Capabilities</h3>
  <p>$capsHtml</p>
  <h3>Dependencies (latest)</h3>
  $depsHtml
</div>
<div class="card">
  <h3>Documentation</h3>
  <pre>${escapeHtml(pkg.readmeMarkdown.ifBlank { "No README supplied for this package." })}</pre>
</div>
<div class="card">
  <h3>Versions</h3>
  <table>
    <thead><tr><th>Version</th><th>License</th><th>Engine</th><th>Platforms</th><th>Downloads</th><th>Archive</th></tr></thead>
    <tbody>$rows</tbody>
  </table>
</div>"""
        return layout(pkg.name, publicUrl, body)
    }

    fun renderNotFound(message: String, publicUrl: String): String =
        layout("Not Found", publicUrl, """<div class="card"><h1>404 Not Found</h1><p>${escapeHtml(message)}</p><p><a href="/" style="color:var(--accent)">Back to home</a></p></div>""")

    fun renderApiDocs(publicUrl: String): String = layout(
        "API Docs",
        publicUrl,
        """<h1>Registry HTTP API v1</h1>
<div class="card">
<pre>GET    /api/v1/health
GET    /api/v1/categories
GET    /api/v1/packages?q=&amp;category=&amp;platform=&amp;limit=&amp;offset=
GET    /api/v1/packages/{name}
GET    /api/v1/packages/{name}/compatibility?engine=1.4.0&amp;platform=android
GET    /api/v1/packages/{name}/versions/{version}/download
GET    /api/v1/publishers/{username}
POST   /api/v1/packages                      (Bearer token, immutable versions)
PATCH|PUT /api/v1/packages/{name}            (Bearer token, owner only)
POST   /api/v1/packages/{name}/owners        (Bearer token, owner only)
DELETE /api/v1/packages/{name}/owners/{user} (Bearer token, owner only)
POST   /api/v1/packages/{name}/report
POST   /api/v1/auth/register
POST   /api/v1/auth/tokens                   (issues kdr_* token once; stores SHA-256 only)
GET    /api/v1/auth/tokens                   (Bearer token)
DELETE /api/v1/auth/tokens/{id}              (Bearer token)
POST   /api/v1/auth/recover                  (one-time hashed recovery code)</pre>
</div>"""
    )
}
