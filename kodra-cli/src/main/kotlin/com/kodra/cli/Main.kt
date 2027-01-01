package com.kodra.cli

import java.io.File
import kotlin.system.exitProcess

fun main(args: Array<String>) {
    val cli = KodraCli(
        workingDir = File(System.getProperty("user.dir")).canonicalFile
    )
    val code = cli.run(args.toList())
    exitProcess(code)
}
