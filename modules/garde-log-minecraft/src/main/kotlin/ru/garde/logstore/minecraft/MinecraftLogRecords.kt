package ru.garde.logstore.minecraft

import ru.garde.logstore.GardeLogStore
import ru.garde.logstore.core.LogRecord

object MinecraftLogRecords {
    fun toRecord(
        payload: MinecraftLogPayload,
        type: Int = typeFor(payload),
        id: Long = 0L,
        flags: Int = 0,
    ): LogRecord =
        LogRecord(
            id = id,
            timestampMillis = payload.timestampMillis,
            type = type,
            flags = flags,
            payload = payloadBytes(payload),
        )

    fun fromRecord(record: LogRecord): MinecraftLogPayload? = MinecraftLogPayloadCodec.decode(record.payload)

    fun payloadBytes(payload: MinecraftLogPayload): ByteArray = MinecraftLogPayloadCodec.encode(payload)

    fun appendTo(
        store: GardeLogStore,
        payload: MinecraftLogPayload,
        flags: Int = 0,
    ): Long =
        store.append(
            type = typeFor(payload),
            payload = payloadBytes(payload),
            timestampMillis = payload.timestampMillis,
            flags = flags,
        )

    fun typeFor(payload: MinecraftLogPayload): Int =
        when (payload.kind) {
            MinecraftLogKinds.CHAT ->
                when (payload.direction.normalizedDirection()) {
                    MinecraftLogDirections.OUTGOING -> MinecraftLogRecordTypes.CHAT_OUTGOING
                    else -> MinecraftLogRecordTypes.CHAT_INCOMING
                }
            MinecraftLogKinds.COMMAND -> MinecraftLogRecordTypes.COMMAND_OUTGOING
            MinecraftLogKinds.WHISPER ->
                when (payload.direction.normalizedDirection()) {
                    MinecraftLogDirections.OUTGOING -> MinecraftLogRecordTypes.WHISPER_OUTGOING
                    else -> MinecraftLogRecordTypes.WHISPER_INCOMING
                }
            MinecraftLogKinds.ACTION_BAR -> MinecraftLogRecordTypes.ACTION_BAR
            MinecraftLogKinds.TITLE -> MinecraftLogRecordTypes.TITLE
            MinecraftLogKinds.GAME_INFO -> MinecraftLogRecordTypes.GAME_INFO
            MinecraftLogKinds.SYSTEM -> MinecraftLogRecordTypes.SYSTEM
            else -> MinecraftLogRecordTypes.SYSTEM
        }

    private fun String.normalizedDirection(): String =
        when (this) {
            MinecraftLogDirections.INCOMING, "server-to-client" -> MinecraftLogDirections.INCOMING
            MinecraftLogDirections.OUTGOING, "client-to-server" -> MinecraftLogDirections.OUTGOING
            else -> this
        }
}
