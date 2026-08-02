package ru.garde.logstore.jvm

import ru.garde.logstore.core.CorruptedRecordException
import ru.garde.logstore.core.InvalidLogFormatException
import ru.garde.logstore.core.LogRecord
import ru.garde.logstore.core.LogRecordMeta
import ru.garde.logstore.core.LogStoreOptions
import ru.garde.logstore.core.PartialRecordException
import ru.garde.logstore.core.UnsupportedLogVersionException
import ru.garde.logstore.format.BinaryLogFormat
import java.io.RandomAccessFile
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.security.MessageDigest
import java.util.Base64
import java.util.zip.CRC32

/** Deterministic generator and verifier for cross-language format-v1 fixtures. */
object GardeLogTestVectors {
    private const val STORE_NAME = "store"
    private val validSets =
        setOf(
            "empty",
            "basic",
            "indexed",
            "sparse-ids",
            "unicode",
            "max-values",
            "minecraft",
            "unknown-type-flags",
        )
    private val invalidSets =
        setOf(
            "corrupted",
            "partial-tail",
            "invalid-crc",
            "invalid-length",
            "invalid-index",
            "unsupported-version",
            "zero-id",
            "duplicate-id",
            "non-monotonic-id",
            "trailing-glog-bytes",
            "trailing-gidx-bytes",
            "index-offset-outside-log",
            "index-length-mismatch",
            "index-overlap",
            "index-longer-than-log",
            "log-longer-than-index",
            "orphan-valid-record",
            "partial-length",
            "partial-header",
            "partial-payload",
            "partial-crc",
        )

    @JvmStatic
    fun main(args: Array<String>) {
        require(args.size in 2..3) {
            "Usage: <generate|verify> <test-vectors-directory> | compare <generated-directory> <committed-directory>"
        }
        val directory = Path.of(args[1]).toAbsolutePath().normalize()
        when (args[0]) {
            "generate" -> {
                require(args.size == 2) { "generate expects one directory." }
                generate(directory)
            }
            "verify" -> {
                require(args.size == 2) { "verify expects one directory." }
                verify(directory)
            }
            "compare" -> {
                require(args.size == 3) { "compare expects generated and committed directories." }
                compare(directory, Path.of(args[2]).toAbsolutePath().normalize())
            }
            else -> error("Unknown vector operation: ${args[0]}")
        }
    }

    fun generate(root: Path) {
        Files.createDirectories(root)
        generateValid(root, "empty", emptyList(), "Empty format-v1 store.")
        generateValid(
            root,
            "basic",
            listOf(
                VectorRecord(1, 1_700_000_000_000, 1, 0, "hello".encodeToByteArray()),
                VectorRecord(2, 1_700_000_000_001, 2, 7, byteArrayOf(0, 1, 2, -1)),
            ),
            "Two ordinary records with text and binary payloads.",
        )
        generateValid(
            root,
            "indexed",
            (1L..5L).map { id -> VectorRecord(id, 1000 + id, id.toInt(), id.toInt() - 1, byteArrayOf(id.toByte())) },
            "Five records used for index lookup and range tests.",
        )
        generateValid(
            root,
            "sparse-ids",
            listOf(
                VectorRecord(1, 10, 1, 0, byteArrayOf(1)),
                VectorRecord(10, 20, 2, 0, byteArrayOf(10)),
                VectorRecord(1_000, 30, 3, 0, byteArrayOf(3)),
            ),
            "Strictly increasing but intentionally sparse record ids.",
        )
        generateValid(
            root,
            "unicode",
            listOf(VectorRecord(1, 42, 8, 0, "Привет, мир 👋".encodeToByteArray())),
            "UTF-8 Russian and emoji payload; payload bytes remain opaque to the format.",
        )
        generateValid(
            root,
            "max-values",
            listOf(VectorRecord(Long.MAX_VALUE, Long.MAX_VALUE, Int.MAX_VALUE, Int.MIN_VALUE, byteArrayOf())),
            "Maximum signed format fields. No automatic id can be appended after this record.",
        )
        generateValid(
            root,
            "minecraft",
            listOf(
                VectorRecord(
                    1,
                    1_700_000_000_100,
                    100,
                    0,
                    (
                        "{\"schema\":2,\"kind\":\"chat\",\"direction\":\"incoming\"," +
                            "\"timestampMillis\":1700000000100,\"plainText\":\"[Игрок] Привет 👋\"," +
                            "\"source\":\"minecraft\"}"
                    ).encodeToByteArray(),
                ),
            ),
            "Minecraft schema-2 JSON payload without any Minecraft runtime dependency.",
        )
        generateValid(
            root,
            "unknown-type-flags",
            listOf(VectorRecord(1, -42, Int.MIN_VALUE, 0xa5a55a5a.toInt(), byteArrayOf(0, -1, 127))),
            "Unknown record type and flag bits are preserved as opaque signed format fields.",
        )
        generateCorruptions(root)
        writeManifest(root)
    }

    fun verify(root: Path) {
        val manifest = readManifest(root.resolve("manifest.tsv"))
        val expectedNames = manifest.keys
        val generatedNames = validSets + invalidSets
        check(expectedNames == generatedNames) {
            "Manifest/generator mismatch: missing=${generatedNames - expectedNames}, unexpected=${expectedNames - generatedNames}"
        }
        val actualNames =
            Files.list(root).use { children ->
                children
                    .filter { Files.isDirectory(it) && Files.exists(it.resolve("expected.json")) }
                    .map { it.fileName.toString() }
                    .toList()
                    .toSet()
            }
        check(actualNames == expectedNames) {
            "Vector set mismatch: missing=${expectedNames - actualNames}, unexpected=${actualNames - expectedNames}"
        }

        expectedNames.sorted().forEach { name ->
            val directory = root.resolve(name)
            verifyChecksums(directory)
            val expected = readExpected(directory.resolve("expected.json"))
            val manifestEntry = manifest.getValue(name)
            check(expected.valid == manifestEntry.valid && expected.expectedError == manifestEntry.expectedError) {
                "Vector $name metadata does not match manifest.tsv."
            }
            val inspection = inspectFiles(directory)
            check(inspection.error == expected.expectedError) {
                "Vector $name error mismatch: expected=${expected.expectedError} actual=${inspection.error}"
            }
            if (expected.valid) {
                compareRecords(name, "sequential GLOG", expected.records, inspection.logRecords)
                compareMetadata(name, expected.records, inspection.indexEntries)
                val indexedRecords =
                    JvmGardeLogStore.open(directory, STORE_NAME, readOnlyOptions()).use { store ->
                        val result = store.verify()
                        check(result.isValid) { "Vector $name failed JVM verification: ${result.issues}" }
                        store.records().toList()
                    }
                compareRecords(name, "GIDX lookup", expected.records, indexedRecords)
            }
        }
    }

    fun compare(
        generatedRoot: Path,
        committedRoot: Path,
    ) {
        verify(generatedRoot)

        fun inventory(root: Path): Map<String, Path> {
            val files = ArrayList<Path>()
            files.add(root.resolve("manifest.tsv"))
            readManifest(root.resolve("manifest.tsv")).keys.forEach { name ->
                Files.walk(root.resolve(name)).use { paths ->
                    files.addAll(paths.filter { Files.isRegularFile(it) }.toList())
                }
            }
            return files.associateBy { root.relativize(it).toString().replace('\\', '/') }
        }

        val generated = inventory(generatedRoot)
        val committed = inventory(committedRoot)
        check(generated.keys == committed.keys) {
            "Generated vector tree differs: missing=${committed.keys - generated.keys}, unexpected=${generated.keys - committed.keys}"
        }
        generated.forEach { (relative, generatedFile) ->
            check(Files.mismatch(generatedFile, committed.getValue(relative)) == -1L) {
                "Generated vector file differs from committed content: $relative"
            }
        }
    }

    private fun generateValid(
        root: Path,
        name: String,
        records: List<VectorRecord>,
        description: String,
    ) {
        val directory = prepareDirectory(root.resolve(name))
        JvmGardeLogStore.open(directory, STORE_NAME, LogStoreOptions()).use { store ->
            records.forEach { record ->
                store.append(LogRecord(record.id, record.timestampMillis, record.type, record.flags, record.payload))
            }
        }
        Files.deleteIfExists(directory.resolve("$STORE_NAME.lock"))
        writeMetadata(directory, valid = true, expectedError = null, description, records)
    }

    private fun generateCorruptions(root: Path) {
        fun copyVector(
            source: String,
            name: String,
            expectedError: String,
            description: String,
            mutate: (Path, Path) -> Unit,
        ) {
            val directory = prepareDirectory(root.resolve(name))
            val data = directory.resolve("$STORE_NAME.glog")
            val index = directory.resolve("$STORE_NAME.gidx")
            Files.copy(root.resolve("$source/$STORE_NAME.glog"), data, StandardCopyOption.REPLACE_EXISTING)
            Files.copy(root.resolve("$source/$STORE_NAME.gidx"), index, StandardCopyOption.REPLACE_EXISTING)
            mutate(data, index)
            writeMetadata(directory, valid = false, expectedError, description, emptyList())
        }

        fun copyBasic(
            name: String,
            expectedError: String,
            description: String,
            mutate: (Path, Path) -> Unit,
        ) = copyVector("basic", name, expectedError, description, mutate)

        copyBasic("corrupted", "INVALID_MAGIC", "Invalid GLOG magic.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { it.write("BAD!".encodeToByteArray()) }
        }
        copyBasic("partial-tail", "PARTIAL_LAST_RECORD", "The final CRC is truncated by two bytes.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { it.setLength(it.length() - 2) }
        }
        copyBasic("invalid-crc", "CRC_MISMATCH", "The final record CRC32 contains a flipped bit.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { file ->
                file.seek(file.length() - 1)
                val value = file.readUnsignedByte()
                file.seek(file.length() - 1)
                file.writeByte(value xor 1)
            }
        }
        copyBasic("invalid-length", "INVALID_LENGTH", "The first stored record length is negative.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { file ->
                file.seek(8)
                file.writeInt(-1)
            }
        }
        copyBasic("invalid-index", "INDEX_CORRUPT", "The first index entry points into the GLOG header.") { _, index ->
            patchIndexLong(index, ordinal = 0, fieldOffset = 24, value = 1)
        }
        copyBasic("unsupported-version", "UNSUPPORTED_VERSION", "The GLOG header declares format version 2.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { file ->
                file.seek(4)
                file.writeInt(2)
            }
        }
        copyBasic("zero-id", "INVALID_ID", "The first GLOG record has the forbidden id zero.") { data, _ ->
            patchRecordId(data, 8, 0)
        }
        copyBasic("duplicate-id", "DUPLICATE_ID", "The second GLOG record repeats id 1.") { data, index ->
            val secondOffset = readLogMetadata(data)[1].offset
            patchRecordId(data, secondOffset, 1)
            patchIndexLong(index, ordinal = 1, fieldOffset = 0, value = 1)
        }
        copyVector(
            "indexed",
            "non-monotonic-id",
            "NON_MONOTONIC_ID",
            "The third GLOG record goes backwards from id 2 to id 1.",
        ) { data, index ->
            val thirdOffset = readLogMetadata(data)[2].offset
            patchRecordId(data, thirdOffset, 1)
            patchIndexLong(index, ordinal = 2, fieldOffset = 0, value = 1)
        }
        copyBasic("trailing-glog-bytes", "PARTIAL_LAST_RECORD", "One trailing byte follows the final GLOG record.") { data, _ ->
            Files.write(data, byteArrayOf(0x7f), StandardOpenOption.APPEND)
        }
        copyBasic("trailing-gidx-bytes", "INDEX_CORRUPT", "One trailing byte follows the final GIDX entry.") { _, index ->
            Files.write(index, byteArrayOf(0x7f), StandardOpenOption.APPEND)
        }
        copyBasic(
            "index-offset-outside-log",
            "INDEX_CORRUPT",
            "The first index offset lies beyond the end of GLOG.",
        ) { data, index ->
            patchIndexLong(index, ordinal = 0, fieldOffset = 24, value = Files.size(data) + 100)
        }
        copyBasic("index-length-mismatch", "INDEX_CORRUPT", "The first index length is one byte too large.") { _, index ->
            val firstLength = readLogMetadata(root.resolve("basic/$STORE_NAME.glog"))[0].length
            patchIndexInt(index, ordinal = 0, fieldOffset = 32, value = firstLength + 1)
        }
        copyBasic("index-overlap", "INDEX_CORRUPT", "The second index range overlaps the first by one byte.") { _, index ->
            val first = readLogMetadata(root.resolve("basic/$STORE_NAME.glog"))[0]
            patchIndexLong(index, ordinal = 1, fieldOffset = 24, value = first.offset + first.length - 1)
        }
        copyVector(
            "indexed",
            "index-longer-than-log",
            "INDEX_OUT_OF_SYNC",
            "GIDX has five entries while GLOG contains only its first two records.",
        ) { data, _ ->
            val metas = readLogMetadata(data)
            RandomAccessFile(data.toFile(), "rw").use { it.setLength(metas[1].offset + metas[1].length) }
        }
        copyVector(
            "indexed",
            "log-longer-than-index",
            "INDEX_OUT_OF_SYNC",
            "GLOG has five records while GIDX contains only its first two entries.",
        ) { _, index ->
            RandomAccessFile(index.toFile(), "rw").use {
                it.setLength((BinaryLogFormat.INDEX_HEADER_BYTES + 2 * BinaryLogFormat.INDEX_ENTRY_BYTES).toLong())
            }
        }
        copyBasic(
            "orphan-valid-record",
            "INDEX_OUT_OF_SYNC",
            "A complete third GLOG record is not represented in GIDX.",
        ) { data, _ ->
            val indexedData = root.resolve("indexed/$STORE_NAME.glog")
            val third = readLogMetadata(indexedData)[2]
            val allBytes = Files.readAllBytes(indexedData)
            val bytes = allBytes.copyOfRange(third.offset.toInt(), (third.offset + third.length).toInt())
            Files.write(data, bytes, StandardOpenOption.APPEND)
        }
        copyBasic("partial-length", "PARTIAL_LAST_RECORD", "Only two bytes of a record length follow the GLOG header.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { it.setLength(10) }
        }
        copyBasic("partial-header", "INVALID_MAGIC", "The GLOG header is truncated before the version is complete.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { it.setLength(6) }
        }
        copyBasic("partial-payload", "PARTIAL_LAST_RECORD", "The first record is truncated in its payload.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { it.setLength(42) }
        }
        copyBasic("partial-crc", "PARTIAL_LAST_RECORD", "The first record is truncated in its CRC32 field.") { data, _ ->
            RandomAccessFile(data.toFile(), "rw").use { it.setLength(47) }
        }
    }

    private fun prepareDirectory(directory: Path): Path {
        Files.createDirectories(directory)
        Files.list(directory).use { children -> children.forEach { child -> Files.delete(child) } }
        return directory
    }

    private fun writeMetadata(
        directory: Path,
        valid: Boolean,
        expectedError: String?,
        description: String,
        records: List<VectorRecord>,
    ) {
        Files.writeString(directory.resolve("README.md"), "# ${directory.fileName}\n\n$description\n")
        val recordJson =
            records.joinToString(",") { record ->
                val payload = Base64.getEncoder().encodeToString(record.payload)
                """{"id":${record.id},"timestampMillis":${record.timestampMillis},"type":${record.type},""" +
                    """"flags":${record.flags},"payloadBase64":"$payload"}"""
            }
        val errorJson = expectedError?.let { "\"$it\"" } ?: "null"
        Files.writeString(
            directory.resolve("expected.json"),
            """{"valid":$valid,"expectedError":$errorJson,"records":[$recordJson]}""" + "\n",
        )
        writeChecksums(directory)
    }

    private fun writeManifest(root: Path) {
        val header =
            """# GardeLogStore shared format-v1 fixture manifest.
# Columns are TAB-separated: directory, valid, expectedError.
# directory must match [a-z0-9][a-z0-9-]* and is relative to this directory.
# valid is exactly true or false.
# expectedError is - for valid fixtures; invalid fixtures use [A-Z][A-Z0-9_]*.
# Directories without expected.json are planning placeholders, not fixtures.
"""
        val entries =
            (validSets + invalidSets).sorted().joinToString("\n", postfix = "\n") { name ->
                val expected = readExpected(root.resolve(name).resolve("expected.json"))
                "$name\t${expected.valid}\t${expected.expectedError ?: "-"}"
            }
        Files.writeString(root.resolve("manifest.tsv"), header + entries)
    }

    private fun readManifest(file: Path): Map<String, ManifestVector> {
        val entries = LinkedHashMap<String, ManifestVector>()
        Files.readAllLines(file).forEachIndexed { index, line ->
            if (line.isBlank() || line.startsWith('#')) return@forEachIndexed
            val columns = line.split('\t')
            check(columns.size == 3) { "Malformed manifest line ${index + 1} in $file" }
            val name = columns[0]
            check(Regex("[a-z0-9][a-z0-9-]*").matches(name)) { "Unsafe vector name '$name' in $file" }
            val valid = columns[1].toBooleanStrictOrNull() ?: error("Invalid boolean on manifest line ${index + 1}")
            val expectedError = columns[2].takeUnless { it == "-" }
            check((valid && expectedError == null) || (!valid && expectedError?.matches(Regex("[A-Z][A-Z0-9_]*")) == true)) {
                "Invalid expected error on manifest line ${index + 1}"
            }
            check(entries.put(name, ManifestVector(valid, expectedError)) == null) { "Duplicate vector '$name' in $file" }
        }
        check(entries.isNotEmpty()) { "Vector manifest is empty: $file" }
        return entries
    }

    private fun readExpected(file: Path): ExpectedVector {
        val json = Files.readString(file).trim()
        val valid =
            Regex(""""valid":(true|false)""").find(json)?.groupValues?.get(1)?.toBooleanStrict()
                ?: error("Missing valid in $file")
        val errorToken =
            Regex(""""expectedError":(null|"[A-Z_]+")""").find(json)?.groupValues?.get(1)
                ?: error("Missing expectedError in $file")
        val expectedError = if (errorToken == "null") null else errorToken.removeSurrounding("\"")
        val recordPattern =
            Regex(
                """\{"id":(-?\d+),"timestampMillis":(-?\d+),"type":(-?\d+),"flags":(-?\d+),"payloadBase64":"([A-Za-z0-9+/]*={0,2})"}""",
            )
        val records =
            recordPattern.findAll(json).map { match ->
                VectorRecord(
                    id = match.groupValues[1].toLong(),
                    timestampMillis = match.groupValues[2].toLong(),
                    type = match.groupValues[3].toInt(),
                    flags = match.groupValues[4].toInt(),
                    payload = Base64.getDecoder().decode(match.groupValues[5]),
                )
            }.toList()
        val recordsBody = json.substringAfter("\"records\":[", missingDelimiterValue = "").substringBeforeLast(']')
        check(records.isNotEmpty() || recordsBody.isEmpty()) { "Malformed records array in $file" }
        return ExpectedVector(valid, expectedError, records)
    }

    private fun inspectFiles(directory: Path): VectorInspection {
        val data = directory.resolve("$STORE_NAME.glog")
        val index = directory.resolve("$STORE_NAME.gidx")
        val records = ArrayList<LogRecord>()
        val metadata = ArrayList<LogRecordMeta>()
        try {
            FileChannel.open(data, StandardOpenOption.READ).use { channel ->
                BinaryLogFormat.scanLogRecords(channel, data, BinaryLogFormat.MAX_PAYLOAD_BYTES) { decoded ->
                    records += decoded.record
                    metadata += decoded.meta
                }
            }
        } catch (exception: Exception) {
            return VectorInspection(classifyLogError(exception), records, emptyList())
        }

        records.zipWithNext().forEach { (previous, current) ->
            if (current.id == previous.id) return VectorInspection("DUPLICATE_ID", records, emptyList())
            if (current.id < previous.id) return VectorInspection("NON_MONOTONIC_ID", records, emptyList())
        }

        val indexEntries =
            try {
                FileChannel.open(index, StandardOpenOption.READ).use { channel ->
                    BinaryLogFormat.readIndexEntries(channel, index)
                }
            } catch (_: Exception) {
                return VectorInspection("INDEX_CORRUPT", records, emptyList())
            }
        val error = if (metadata == indexEntries) null else "INDEX_OUT_OF_SYNC"
        return VectorInspection(error, records, indexEntries)
    }

    private fun classifyLogError(exception: Exception): String =
        when (exception) {
            is UnsupportedLogVersionException -> "UNSUPPORTED_VERSION"
            is PartialRecordException -> "PARTIAL_LAST_RECORD"
            is CorruptedRecordException ->
                when {
                    exception.message.orEmpty().contains("record id", ignoreCase = true) -> "INVALID_ID"
                    exception.message.orEmpty().contains("CRC32", ignoreCase = true) -> "CRC_MISMATCH"
                    else -> "INVALID_LENGTH"
                }
            is InvalidLogFormatException -> "INVALID_MAGIC"
            else -> throw exception
        }

    private fun compareRecords(
        vector: String,
        source: String,
        expected: List<VectorRecord>,
        actual: List<LogRecord>,
    ) {
        check(actual.size == expected.size) { "$vector $source count: expected=${expected.size} actual=${actual.size}" }
        expected.zip(actual).forEachIndexed { ordinal, (wanted, found) ->
            check(
                wanted.id == found.id &&
                    wanted.timestampMillis == found.timestampMillis &&
                    wanted.type == found.type &&
                    wanted.flags == found.flags &&
                    wanted.payload.contentEquals(found.payload),
            ) { "$vector $source record mismatch at ordinal $ordinal" }
        }
    }

    private fun compareMetadata(
        vector: String,
        expected: List<VectorRecord>,
        actual: List<LogRecordMeta>,
    ) {
        check(actual.size == expected.size) { "$vector GIDX count: expected=${expected.size} actual=${actual.size}" }
        expected.zip(actual).forEachIndexed { ordinal, (wanted, found) ->
            check(
                wanted.id == found.id &&
                    wanted.timestampMillis == found.timestampMillis &&
                    wanted.type == found.type &&
                    wanted.flags == found.flags,
            ) { "$vector GIDX metadata mismatch at ordinal $ordinal" }
        }
    }

    private fun readOnlyOptions() =
        LogStoreOptions(
            createIfMissing = false,
            verifyOnOpen = false,
            rebuildIndexIfMissing = false,
            rebuildIndexIfCorrupt = false,
            rebuildIndexIfOutOfSync = false,
            readOnly = true,
        )

    private fun readLogMetadata(data: Path): List<LogRecordMeta> {
        val result = ArrayList<LogRecordMeta>()
        FileChannel.open(data, StandardOpenOption.READ).use { channel ->
            BinaryLogFormat.scanLogRecords(channel, data, BinaryLogFormat.MAX_PAYLOAD_BYTES) { result += it.meta }
        }
        return result
    }

    private fun patchRecordId(
        data: Path,
        offset: Long,
        id: Long,
    ) {
        RandomAccessFile(data.toFile(), "rw").use { file ->
            file.seek(offset + Int.SIZE_BYTES)
            file.writeLong(id)
            file.seek(offset)
            val storedLength = file.readInt()
            val bodyWithoutCrc = ByteArray(storedLength - Int.SIZE_BYTES)
            file.readFully(bodyWithoutCrc)
            val crc = CRC32().apply { update(bodyWithoutCrc) }.value.toInt()
            file.seek(offset + Int.SIZE_BYTES + storedLength - Int.SIZE_BYTES)
            file.writeInt(crc)
        }
    }

    private fun patchIndexLong(
        index: Path,
        ordinal: Int,
        fieldOffset: Int,
        value: Long,
    ) {
        RandomAccessFile(index.toFile(), "rw").use { file ->
            val position = BinaryLogFormat.INDEX_HEADER_BYTES + ordinal * BinaryLogFormat.INDEX_ENTRY_BYTES + fieldOffset
            file.seek(position.toLong())
            file.writeLong(value)
        }
    }

    private fun patchIndexInt(
        index: Path,
        ordinal: Int,
        fieldOffset: Int,
        value: Int,
    ) {
        RandomAccessFile(index.toFile(), "rw").use { file ->
            val position = BinaryLogFormat.INDEX_HEADER_BYTES + ordinal * BinaryLogFormat.INDEX_ENTRY_BYTES + fieldOffset
            file.seek(position.toLong())
            file.writeInt(value)
        }
    }

    private fun writeChecksums(directory: Path) {
        val files = listOf("$STORE_NAME.glog", "$STORE_NAME.gidx", "expected.json")
        val lines =
            files.joinToString("\n", postfix = "\n") { fileName ->
                "${sha256(directory.resolve(fileName))}  $fileName"
            }
        Files.writeString(directory.resolve("sha256sums.txt"), lines)
    }

    private fun verifyChecksums(directory: Path) {
        Files.readAllLines(directory.resolve("sha256sums.txt"))
            .filter { it.isNotBlank() }
            .forEach { line ->
                val parts = line.split("  ", limit = 2)
                require(parts.size == 2) { "Invalid checksum line in $directory: $line" }
                check(sha256(directory.resolve(parts[1])) == parts[0]) { "Checksum mismatch for ${parts[1]}" }
            }
    }

    private fun sha256(file: Path): String =
        MessageDigest.getInstance("SHA-256")
            .digest(Files.readAllBytes(file))
            .joinToString("") { byte -> "%02x".format(byte) }

    private data class VectorRecord(
        val id: Long,
        val timestampMillis: Long,
        val type: Int,
        val flags: Int,
        val payload: ByteArray,
    )

    private data class ExpectedVector(
        val valid: Boolean,
        val expectedError: String?,
        val records: List<VectorRecord>,
    )

    private data class ManifestVector(
        val valid: Boolean,
        val expectedError: String?,
    )

    private data class VectorInspection(
        val error: String?,
        val logRecords: List<LogRecord>,
        val indexEntries: List<LogRecordMeta>,
    )
}
