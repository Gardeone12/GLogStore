package ru.garde.logstore.tools

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.InvalidLogFormatException
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogStoreException
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.UnsupportedLogVersionException
import ru.garde.logstore.export.GardeLogExporter
import ru.garde.logstore.export.LogExportOptions
import ru.garde.logstore.importer.GardeLogImporter
import ru.garde.logstore.jvm.GardeLogTestVectors
import ru.garde.logstore.viewer.Direction
import ru.garde.logstore.viewer.LogViewerQuery
import ru.garde.logstore.viewer.LogViewerService
import ru.garde.logstore.viewer.Utf8LogTextDecoder
import java.io.PrintStream
import java.nio.file.Files
import java.nio.file.Path
import java.util.Base64
import kotlin.system.exitProcess

object GardeLogStoreCli {
    @JvmStatic
    fun main(args: Array<String>) {
        val exitCode = execute(args, System.out, System.err)
        if (exitCode != 0) exitProcess(exitCode)
    }

    fun execute(
        args: Array<String>,
        out: PrintStream,
        err: PrintStream,
    ): Int {
        val json = args.any { it == "--json" }
        val effectiveArgs = args.filterNot { it == "--json" }.toTypedArray()
        if (effectiveArgs.isEmpty() || effectiveArgs[0] == "--help" || effectiveArgs[0] == "-h") {
            usage(out)
            return 0
        }
        return try {
            when (effectiveArgs[0]) {
                "info" -> info(effectiveArgs, out, json)
                "view", "tail" -> view(effectiveArgs, out, json)
                "export-jsonl" -> export(effectiveArgs, out, json, jsonLines = true)
                "export-txt" -> export(effectiveArgs, out, json, jsonLines = false)
                "import-jsonl" -> importJsonLines(effectiveArgs, out, json)
                "verify" -> verify(effectiveArgs, out, json)
                "repair-index" -> repairIndex(effectiveArgs, out, json)
                "repair-tail" -> repairTail(effectiveArgs, out, json)
                "dump-meta" -> dumpMeta(effectiveArgs, out, json)
                "generate-vectors" -> generateVectors(effectiveArgs, out, json)
                else -> {
                    diagnostic(err, json, "Unknown command: ${effectiveArgs[0]}")
                    if (!json) usage(err)
                    2
                }
            }
        } catch (exception: Exception) {
            diagnostic(err, json, exception.message ?: exception::class.java.simpleName)
            1
        }
    }

    private fun info(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        requireStoreArgs(args, 3)
        val directory = Path.of(args[1])
        val name = args[2]
        openReadOnly(directory, name).use { store ->
            val verification = store.verify()
            val dataBytes = Files.size(directory.resolve("$name.glog"))
            val indexBytes = Files.size(directory.resolve("$name.gidx"))
            if (json) {
                out.println(
                    """{"command":"info","name":${name.json()},"records":${verification.recordCount},""" +
                        """"valid":${verification.isValid},"dataBytes":$dataBytes,"indexBytes":$indexBytes}""",
                )
            } else {
                out.println(
                    "name=$name records=${verification.recordCount} valid=${verification.isValid} " +
                        "dataBytes=$dataBytes indexBytes=$indexBytes",
                )
            }
        }
        return 0
    }

    private fun view(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        require(args.size >= 3) { "Expected <directory> <name> followed by optional view filters." }
        val isTail = args[0] == "tail"
        val options = parseViewOptions(args.drop(3), isTail)
        openReadOnly(Path.of(args[1]), args[2]).use { store ->
            val service = LogViewerService(store)
            val startId = options.fromId ?: defaultStartId(store, isTail, options.direction)
            val query =
                LogViewerQuery(
                    startId = startId,
                    limit = options.limit,
                    direction = options.direction,
                    typeFilter = options.types,
                    textContains = options.contains,
                    maxId = options.maxId,
                    minTimestampMillis = options.fromTime,
                    maxTimestampMillis = options.toTime,
                    requiredFlags = options.requiredFlags,
                    excludedFlags = options.excludedFlags,
                )
            val page = service.page(query)
            if (json) {
                val records = page.records.joinToString(",") { renderRecordJson(it, options.payloadMode) }
                val next = page.nextStartId?.toString() ?: "null"
                out.println(
                    """{"command":${args[0].json()},"records":[$records],"hasMore":${page.hasMore},"nextStartId":$next}""",
                )
            } else {
                page.records.forEach { record -> out.println(renderRecordText(record, options.payloadMode)) }
            }
        }
        return 0
    }

    private fun export(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
        jsonLines: Boolean,
    ): Int {
        requireStoreArgs(args, 4)
        openReadOnly(Path.of(args[1]), args[2]).use { store ->
            val options = LogExportOptions(overwrite = false, createParentDirectories = true)
            val result =
                if (jsonLines) {
                    GardeLogExporter.exportJsonLines(store, Path.of(args[3]), options = options)
                } else {
                    GardeLogExporter.exportText(store, Path.of(args[3]), options = options)
                }
            if (json) {
                out.println(
                    """{"command":${args[0].json()},"recordsExported":${result.recordsExported},""" +
                        """"target":${result.target.toString().json()}}""",
                )
            } else {
                out.println("Exported ${result.recordsExported} records to ${result.target}")
            }
        }
        return 0
    }

    private fun importJsonLines(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        requireStoreArgs(args, 4)
        GardeLogStore.open(Path.of(args[1]), args[2]).use { store ->
            val result = GardeLogImporter.importJsonLines(store, Path.of(args[3]))
            if (json) {
                out.println(
                    """{"command":"import-jsonl","recordsImported":${result.recordsImported},""" +
                        """"malformedLines":${result.malformedLines},"linesRead":${result.linesRead}}""",
                )
            } else {
                out.println(
                    "Imported ${result.recordsImported} records; " +
                        "malformed=${result.malformedLines} lines=${result.linesRead}",
                )
            }
        }
        return 0
    }

    private fun verify(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        requireStoreArgs(args, 3)
        val opened =
            try {
                openReadOnly(Path.of(args[1]), args[2])
            } catch (exception: LogStoreException) {
                val kind =
                    when (exception) {
                        is InvalidLogFormatException -> "INVALID_FORMAT"
                        is UnsupportedLogVersionException -> "UNSUPPORTED_VERSION"
                        is CorruptedRecordException -> "CORRUPTED_RECORD"
                        else -> throw exception
                    }
                val message = exception.message ?: kind
                if (json) {
                    out.println(
                        """{"command":"verify","valid":false,"records":null,"indexEntries":null,""" +
                            """"issues":[{"kind":${kind.json()},"message":${message.json()}}]}""",
                    )
                } else {
                    out.println("valid=false $kind: $message")
                }
                return 3
            }
        opened.use { store ->
            val result = store.verify()
            if (json) {
                val issues =
                    result.issues.joinToString(",") { issue ->
                        """{"kind":${issue.kind.name.json()},"message":${issue.message.json()}}"""
                    }
                out.println(
                    """{"command":"verify","valid":${result.isValid},"records":${result.recordCount},""" +
                        """"indexEntries":${result.indexEntryCount},"issues":[$issues]}""",
                )
            } else {
                out.println("valid=${result.isValid} records=${result.recordCount} indexEntries=${result.indexEntryCount}")
                result.issues.forEach { issue -> out.println("${issue.kind}: ${issue.message}") }
            }
            return if (result.isValid) 0 else 3
        }
    }

    private fun repairIndex(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        requireConfirmedRepair(args)
        GardeLogStore.open(
            Path.of(args[1]),
            args[2],
            LogStoreOptions(verifyOnOpen = false, rebuildIndexIfOutOfSync = false),
        ).use { store ->
            val recovered = store.repairIndex()
            if (json) {
                out.println("""{"command":"repair-index","recovered":$recovered}""")
            } else {
                out.println("Recovered $recovered index entries")
            }
        }
        return 0
    }

    private fun repairTail(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        requireConfirmedRepair(args)
        GardeLogStore.open(
            Path.of(args[1]),
            args[2],
            LogStoreOptions(verifyOnOpen = false, rebuildIndexIfOutOfSync = false),
        ).use { store ->
            val result = store.repairPartialLastRecord(truncate = true)
            if (json) {
                out.println(
                    """{"command":"repair-tail","changed":${result.changed},"recovered":${result.recordsRecovered},""" +
                        """"truncatedBytes":${result.truncatedBytes}}""",
                )
            } else {
                out.println("changed=${result.changed} recovered=${result.recordsRecovered} truncated=${result.truncatedBytes}")
            }
        }
        return 0
    }

    private fun dumpMeta(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        require(args.size in 3..5) { "Expected <directory> <name> [--last <count>]." }
        val last = parseLast(args.drop(3))
        openReadOnly(Path.of(args[1]), args[2]).use { store ->
            val metadata = store.metadataLast(last)
            if (json) {
                val values =
                    metadata.joinToString(",") { meta ->
                        """{"id":${meta.id},"timestampMillis":${meta.timestampMillis},"type":${meta.type},""" +
                            """"flags":${meta.flags},"offset":${meta.offset},"length":${meta.length}}"""
                    }
                out.println("""{"command":"dump-meta","records":[$values]}""")
            } else {
                metadata.forEach { meta ->
                    out.println(
                        "id=${meta.id} timestampMillis=${meta.timestampMillis} type=${meta.type} " +
                            "flags=${meta.flags} offset=${meta.offset} length=${meta.length}",
                    )
                }
            }
        }
        return 0
    }

    private fun generateVectors(
        args: Array<String>,
        out: PrintStream,
        json: Boolean,
    ): Int {
        require(args.size == 3 && args[2] == "--yes") {
            "Generation replaces managed vector sets; repeat with <directory> --yes."
        }
        val target = Path.of(args[1]).toAbsolutePath().normalize()
        GardeLogTestVectors.generate(target)
        GardeLogTestVectors.verify(target)
        if (json) {
            out.println("""{"command":"generate-vectors","directory":${target.toString().json()},"valid":true}""")
        } else {
            out.println("Generated and verified test vectors in $target")
        }
        return 0
    }

    private fun parseViewOptions(
        arguments: List<String>,
        isTail: Boolean,
    ): ViewOptions {
        var options =
            ViewOptions(
                direction = if (isTail) Direction.BACKWARD else Direction.FORWARD,
                limit = 100,
            )
        var index = 0
        while (index < arguments.size) {
            val option = arguments[index]

            fun value(): String {
                require(index + 1 < arguments.size) { "$option requires a value." }
                index += 1
                return arguments[index]
            }
            options =
                when (option) {
                    "--payload" -> options.copy(payloadMode = PayloadMode.parse(value()))
                    "--metadata-only" -> options.copy(payloadMode = PayloadMode.METADATA_ONLY)
                    "--from-id" -> options.copy(fromId = value().positiveLong(option))
                    "--max-id" -> options.copy(maxId = value().positiveLong(option))
                    "--type" -> options.copy(types = options.types + value().split(',').map(String::toInt))
                    "--required-flags" -> options.copy(requiredFlags = value().decodedInt(option))
                    "--excluded-flags" -> options.copy(excludedFlags = value().decodedInt(option))
                    "--from-time" -> options.copy(fromTime = value().toLong())
                    "--to-time" -> options.copy(toTime = value().toLong())
                    "--contains" -> options.copy(contains = value())
                    "--direction" -> options.copy(direction = value().parseDirection())
                    "--limit", "--last" -> options.copy(limit = value().boundedLimit(option))
                    else -> error("Unknown view option: $option")
                }
            index += 1
        }
        require(options.fromTime == null || options.toTime == null || options.fromTime <= options.toTime) {
            "--from-time must not exceed --to-time."
        }
        return options
    }

    private fun defaultStartId(
        store: GardeLogStore,
        isTail: Boolean,
        direction: Direction,
    ): Long {
        if (!isTail || direction == Direction.FORWARD) return 1
        val lastId = store.metadataLast(1).singleOrNull()?.id ?: return 1
        return if (lastId == Long.MAX_VALUE) Long.MAX_VALUE else lastId + 1
    }

    private fun renderRecordText(
        record: LogRecord,
        mode: PayloadMode,
    ): String {
        val metadata =
            "[id=${record.id} timestampMillis=${record.timestampMillis} type=${record.type} " +
                "flags=${record.flags} size=${record.payload.size}]"
        val payload =
            when (mode) {
                PayloadMode.TEXT -> Utf8LogTextDecoder.decode(record)?.oneLine() ?: "<invalid-utf8>"
                PayloadMode.BASE64 -> Base64.getEncoder().encodeToString(record.payload)
                PayloadMode.HEX -> record.payload.toHex()
                PayloadMode.METADATA_ONLY -> null
            }
        return if (payload == null) metadata else "$metadata $payload"
    }

    private fun renderRecordJson(
        record: LogRecord,
        mode: PayloadMode,
    ): String {
        val metadata =
            """"id":${record.id},"timestampMillis":${record.timestampMillis},"type":${record.type},""" +
                """"flags":${record.flags},"payloadSize":${record.payload.size}"""
        val payload =
            when (mode) {
                PayloadMode.TEXT -> {
                    val text = Utf8LogTextDecoder.decode(record)
                    """, "payload":{"encoding":"text","valid":${text != null},"value":${text?.json() ?: "null"}}"""
                }
                PayloadMode.BASE64 ->
                    """, "payload":{"encoding":"base64","value":${Base64.getEncoder().encodeToString(record.payload).json()}}"""
                PayloadMode.HEX -> """, "payload":{"encoding":"hex","value":${record.payload.toHex().json()}}"""
                PayloadMode.METADATA_ONLY -> ""
            }
        return "{$metadata$payload}"
    }

    private fun openReadOnly(
        directory: Path,
        name: String,
    ): GardeLogStore =
        GardeLogStore.open(
            directory,
            name,
            LogStoreOptions(
                createIfMissing = false,
                verifyOnOpen = false,
                rebuildIndexIfMissing = false,
                rebuildIndexIfCorrupt = false,
                rebuildIndexIfOutOfSync = false,
                readOnly = true,
            ),
        )

    private fun requireStoreArgs(
        args: Array<String>,
        size: Int,
    ) {
        require(args.size == size) { "Expected ${size - 1} arguments after the command." }
    }

    private fun requireConfirmedRepair(args: Array<String>) {
        require(args.size == 4 && args[3] == "--yes") {
            "Repair can modify files; repeat with <directory> <name> --yes."
        }
    }

    private fun parseLast(args: List<String>): Int {
        if (args.isEmpty()) return 100
        require(args.size == 2 && args[0] == "--last") { "Expected --last <count>." }
        return args[1].boundedLimit("--last")
    }

    private fun diagnostic(
        output: PrintStream,
        json: Boolean,
        message: String,
    ) {
        if (json) output.println("""{"error":${message.json()}}""") else output.println(message)
    }

    private fun usage(output: PrintStream) {
        output.println(
            """
            Usage: glogstore [--json] <command> [arguments]
              info <directory> <name>
              view|tail <directory> <name> [view filters]
                --payload text|base64|hex | --metadata-only
                --from-id N --max-id N --type N[,N] --required-flags N --excluded-flags N
                --from-time MILLIS --to-time MILLIS --contains TEXT --direction forward|backward --limit N
              export-jsonl|export-txt <directory> <name> <target>
              import-jsonl <directory> <name> <source>
              verify <directory> <name>
              repair-index|repair-tail <directory> <name> --yes
              dump-meta <directory> <name> [--last <count>]
              generate-vectors <directory> --yes
            """.trimIndent(),
        )
    }

    private fun String.positiveLong(option: String): Long {
        return toLong().also { require(it > 0) { "$option must be positive." } }
    }

    private fun String.boundedLimit(option: String): Int =
        toInt().also { require(it in 0..100_000) { "$option must be between 0 and 100000." } }

    private fun String.decodedInt(option: String): Int =
        try {
            Integer.decode(this)
        } catch (exception: NumberFormatException) {
            throw IllegalArgumentException("$option must be a signed decimal or 0x-prefixed integer.", exception)
        }

    private fun String.parseDirection(): Direction =
        when (lowercase()) {
            "forward" -> Direction.FORWARD
            "backward" -> Direction.BACKWARD
            else -> error("--direction must be forward or backward.")
        }

    private fun String.json(): String =
        buildString(length + 2) {
            append('"')
            this@json.forEach { char ->
                when (char) {
                    '"' -> append("\\\"")
                    '\\' -> append("\\\\")
                    '\b' -> append("\\b")
                    '\u000c' -> append("\\f")
                    '\n' -> append("\\n")
                    '\r' -> append("\\r")
                    '\t' -> append("\\t")
                    else -> if (char.code < 0x20) append("\\u%04x".format(char.code)) else append(char)
                }
            }
            append('"')
        }

    private fun String.oneLine(): String {
        return replace("\n", "\\n").replace("\r", "\\r").replace("\t", "\\t")
    }

    private fun ByteArray.toHex(): String = joinToString("") { byte -> "%02x".format(byte) }

    private enum class PayloadMode {
        TEXT,
        BASE64,
        HEX,
        METADATA_ONLY,
        ;

        companion object {
            fun parse(value: String): PayloadMode =
                when (value.lowercase()) {
                    "text" -> TEXT
                    "base64" -> BASE64
                    "hex" -> HEX
                    else -> error("--payload must be text, base64, or hex.")
                }
        }
    }

    private data class ViewOptions(
        val payloadMode: PayloadMode = PayloadMode.TEXT,
        val fromId: Long? = null,
        val maxId: Long? = null,
        val types: Set<Int> = emptySet(),
        val requiredFlags: Int = 0,
        val excludedFlags: Int = 0,
        val fromTime: Long? = null,
        val toTime: Long? = null,
        val contains: String? = null,
        val direction: Direction,
        val limit: Int,
    )
}
