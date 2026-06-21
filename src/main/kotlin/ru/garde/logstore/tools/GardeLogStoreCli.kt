package ru.garde.logstore.tools

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.export.GardeLogExporter
import ru.garde.logstore.export.LogExportOptions
import java.nio.file.Path
import kotlin.system.exitProcess

object GardeLogStoreCli {
    @JvmStatic
    fun main(args: Array<String>) {
        try {
            run(args)
        } catch (exception: Exception) {
            System.err.println(exception.message ?: exception::class.java.simpleName)
            exitProcess(1)
        }
    }

    private fun run(args: Array<String>) {
        when (args.firstOrNull()) {
            "view" -> view(args)
            "export-jsonl" -> exportJsonLines(args)
            "export-txt" -> exportText(args)
            "verify" -> verify(args)
            else -> usage()
        }
    }

    private fun view(args: Array<String>) {
        if (args.size !in 3..5) {
            usage()
            return
        }
        val last = parseLast(args.drop(3))
        GardeLogStore.open(Path.of(args[1]), args[2]).use { store ->
            store.readLast(last).forEach { record ->
                println(
                    "[id=${record.id} timestampMillis=${record.timestampMillis} type=${record.type} " +
                        "flags=${record.flags} size=${record.payload.size}] ${record.payloadAsString().oneLine()}",
                )
            }
        }
    }

    private fun exportJsonLines(args: Array<String>) {
        if (args.size != 4) {
            usage()
            return
        }
        GardeLogStore.open(Path.of(args[1]), args[2]).use { store ->
            val result = GardeLogExporter.exportJsonLines(
                store = store,
                target = Path.of(args[3]),
                options = LogExportOptions(overwrite = true),
            )
            println("Exported ${result.recordsExported} records to ${result.target}")
        }
    }

    private fun exportText(args: Array<String>) {
        if (args.size != 4) {
            usage()
            return
        }
        GardeLogStore.open(Path.of(args[1]), args[2]).use { store ->
            val result = GardeLogExporter.exportText(
                store = store,
                target = Path.of(args[3]),
                options = LogExportOptions(overwrite = true),
            )
            println("Exported ${result.recordsExported} records to ${result.target}")
        }
    }

    private fun verify(args: Array<String>) {
        if (args.size != 3) {
            usage()
            return
        }
        GardeLogStore.open(Path.of(args[1]), args[2]).use { store ->
            val result = store.verify()
            println("valid=${result.isValid} records=${result.recordCount} indexEntries=${result.indexEntryCount}")
            result.issues.forEach { issue ->
                println("${issue.kind}: ${issue.message}")
            }
        }
    }

    private fun parseLast(args: List<String>): Int {
        if (args.isEmpty()) {
            return 100
        }
        require(args.size == 2 && args[0] == "--last") { "Expected --last <count>." }
        return args[1].toInt().also {
            require(it >= 0) { "--last must not be negative." }
        }
    }

    private fun usage() {
        System.err.println(
            """
            Usage:
              view <directory> <name> --last 100
              export-jsonl <directory> <name> <target>
              export-txt <directory> <name> <target>
              verify <directory> <name>
            """.trimIndent(),
        )
    }

    private fun String.oneLine(): String = buildString(length) {
        this@oneLine.forEach { char ->
            when (char) {
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> if (char.code < 0x20) append(' ') else append(char)
            }
        }
    }
}