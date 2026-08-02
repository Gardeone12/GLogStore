package ru.garde.logstore.minecraft

/**
 * Minecraft-specific record type ids reserved by the schema helpers.
 *
 * Applications may still define their own custom record types when these
 * constants do not match their storage model.
 */
object MinecraftLogRecordTypes {
    const val CHAT_INCOMING: Int = 100
    const val CHAT_OUTGOING: Int = 101
    const val SYSTEM: Int = 102
    const val COMMAND_OUTGOING: Int = 103
    const val WHISPER_INCOMING: Int = 104
    const val WHISPER_OUTGOING: Int = 105
    const val ACTION_BAR: Int = 106
    const val TITLE: Int = 107
    const val GAME_INFO: Int = 108
}
