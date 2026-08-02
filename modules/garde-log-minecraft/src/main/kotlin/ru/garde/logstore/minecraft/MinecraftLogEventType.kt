package ru.garde.logstore.minecraft

enum class MinecraftLogEventType(val wireName: String) {
    CHAT("chat"),
    COMMAND("command"),
    JOIN("join"),
    LEAVE("leave"),
    DEATH("death"),
    SERVER_START("server-start"),
    SERVER_STOP("server-stop"),
    MOD_EVENT("mod-event"),
    PLUGIN_EVENT("plugin-event"),
    CUSTOM("custom"),
}
