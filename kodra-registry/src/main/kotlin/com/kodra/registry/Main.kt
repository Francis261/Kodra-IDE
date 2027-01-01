package com.kodra.registry

import java.io.File

fun main() {
    val host = System.getenv("KODRA_REGISTRY_HOST")?.takeIf { it.isNotBlank() } ?: "127.0.0.1"
    val port = System.getenv("KODRA_REGISTRY_PORT")?.toIntOrNull() ?: 8080
    val dataDir = File(System.getenv("KODRA_REGISTRY_DATA_DIR")?.takeIf { it.isNotBlank() } ?: "./registry-data")

    val store = FileRegistryMetadataStore(File(dataDir, "metadata.json"))
    val storage = LocalArtifactStorage(File(dataDir, "artifacts"))
    val config = RegistryConfig(host = host, port = port)

    val server = RegistryServer(store, storage, config)
    val bound = server.start()
    println("Kodra Package Registry API v1 listening on http://$host:$bound (data: ${dataDir.canonicalPath})")

    Runtime.getRuntime().addShutdownHook(Thread {
        server.stop(1)
    })
}
