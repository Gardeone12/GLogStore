package ru.garde.logstore.minecraft

object MinecraftLogPayloads {
    fun incomingChat(
        timestampMillis: Long,
        plainText: String,
        rawTextJson: String? = null,
        readableLine: String? = null,
        serverAddress: String? = null,
        worldName: String? = null,
        senderName: String? = null,
        senderUuid: String? = null,
        bodyPlain: String? = null,
        bodyJson: String? = null,
        rankPrefixPlain: String? = null,
        rankPrefixJson: String? = null,
        hasClickEvents: Boolean = false,
        hasHoverEvents: Boolean = false,
        clickEventKinds: String? = null,
        hoverEventKinds: String? = null,
        sessionId: String? = null,
        serverName: String? = null,
        dimension: String? = null,
        senderDisplayNamePlain: String? = null,
        senderDisplayNameJson: String? = null,
        messagePlain: String? = null,
        messageJson: String? = null,
        language: String? = null,
        channel: String? = null,
    ): MinecraftLogPayload {
        requirePlainText(plainText)
        return MinecraftLogPayload(
            kind = MinecraftLogKinds.CHAT,
            direction = MinecraftLogDirections.INCOMING,
            timestampMillis = timestampMillis,
            server = serverName ?: serverAddress,
            world = worldName,
            player = senderName,
            plainText = plainText,
            rawTextJson = rawTextJson,
            readableLine = readableLine,
            sessionId = sessionId,
            serverAddress = serverAddress,
            serverName = serverName,
            worldName = worldName,
            dimension = dimension,
            senderName = senderName,
            senderUuid = senderUuid,
            senderDisplayNamePlain = senderDisplayNamePlain,
            senderDisplayNameJson = senderDisplayNameJson,
            rankPrefixPlain = rankPrefixPlain,
            rankPrefixJson = rankPrefixJson,
            messagePlain = messagePlain ?: plainText,
            messageJson = messageJson ?: rawTextJson,
            bodyPlain = bodyPlain,
            bodyJson = bodyJson,
            hasClickEvents = hasClickEvents,
            hasHoverEvents = hasHoverEvents,
            clickEventKinds = clickEventKinds,
            hoverEventKinds = hoverEventKinds,
            language = language,
            channel = channel,
        )
    }

    fun outgoingChat(
        timestampMillis: Long,
        plainText: String,
        rawTextJson: String? = null,
        readableLine: String? = null,
        serverAddress: String? = null,
        worldName: String? = null,
        senderName: String? = null,
        bodyPlain: String? = null,
        bodyJson: String? = null,
        sessionId: String? = null,
        channel: String? = null,
    ): MinecraftLogPayload {
        requirePlainText(plainText)
        return MinecraftLogPayload(
            kind = MinecraftLogKinds.CHAT,
            direction = MinecraftLogDirections.OUTGOING,
            timestampMillis = timestampMillis,
            server = serverAddress,
            world = worldName,
            player = senderName,
            plainText = plainText,
            rawTextJson = rawTextJson,
            readableLine = readableLine,
            sessionId = sessionId,
            serverAddress = serverAddress,
            worldName = worldName,
            senderName = senderName,
            messagePlain = plainText,
            messageJson = rawTextJson,
            bodyPlain = bodyPlain ?: plainText,
            bodyJson = bodyJson,
            channel = channel,
        )
    }

    fun outgoingCommand(
        timestampMillis: Long,
        command: String,
        rawTextJson: String? = null,
        readableLine: String? = null,
        serverAddress: String? = null,
        worldName: String? = null,
        senderName: String? = null,
        sessionId: String? = null,
    ): MinecraftLogPayload {
        requirePlainText(command)
        return MinecraftLogPayload(
            kind = MinecraftLogKinds.COMMAND,
            direction = MinecraftLogDirections.OUTGOING,
            timestampMillis = timestampMillis,
            server = serverAddress,
            world = worldName,
            player = senderName,
            plainText = command,
            rawTextJson = rawTextJson,
            readableLine = readableLine,
            sessionId = sessionId,
            serverAddress = serverAddress,
            worldName = worldName,
            senderName = senderName,
            messagePlain = command,
            messageJson = rawTextJson,
            bodyPlain = command,
        )
    }

    fun system(
        timestampMillis: Long,
        plainText: String,
        rawTextJson: String? = null,
        readableLine: String? = null,
        serverAddress: String? = null,
        worldName: String? = null,
        channel: String? = null,
        allowBlankPlainText: Boolean = false,
    ): MinecraftLogPayload {
        requirePlainText(plainText, allowBlank = allowBlankPlainText)
        return MinecraftLogPayload(
            kind = MinecraftLogKinds.SYSTEM,
            direction = MinecraftLogDirections.LOCAL,
            timestampMillis = timestampMillis,
            server = serverAddress,
            world = worldName,
            plainText = plainText,
            rawTextJson = rawTextJson,
            readableLine = readableLine,
            serverAddress = serverAddress,
            worldName = worldName,
            messagePlain = plainText.takeIf { it.isNotBlank() },
            messageJson = rawTextJson,
            channel = channel,
        )
    }

    fun whisperIncoming(
        timestampMillis: Long,
        plainText: String,
        senderName: String? = null,
        senderUuid: String? = null,
        bodyPlain: String? = null,
        rawTextJson: String? = null,
        readableLine: String? = null,
        serverAddress: String? = null,
        worldName: String? = null,
    ): MinecraftLogPayload {
        requirePlainText(plainText)
        return MinecraftLogPayload(
            kind = MinecraftLogKinds.WHISPER,
            direction = MinecraftLogDirections.INCOMING,
            timestampMillis = timestampMillis,
            server = serverAddress,
            world = worldName,
            player = senderName,
            plainText = plainText,
            rawTextJson = rawTextJson,
            readableLine = readableLine,
            serverAddress = serverAddress,
            worldName = worldName,
            senderName = senderName,
            senderUuid = senderUuid,
            messagePlain = plainText,
            messageJson = rawTextJson,
            bodyPlain = bodyPlain,
        )
    }

    fun whisperOutgoing(
        timestampMillis: Long,
        plainText: String,
        recipientName: String? = null,
        bodyPlain: String? = null,
        rawTextJson: String? = null,
        readableLine: String? = null,
        serverAddress: String? = null,
        worldName: String? = null,
    ): MinecraftLogPayload {
        requirePlainText(plainText)
        return MinecraftLogPayload(
            kind = MinecraftLogKinds.WHISPER,
            direction = MinecraftLogDirections.OUTGOING,
            timestampMillis = timestampMillis,
            server = serverAddress,
            world = worldName,
            player = recipientName,
            plainText = plainText,
            rawTextJson = rawTextJson,
            readableLine = readableLine,
            serverAddress = serverAddress,
            worldName = worldName,
            senderName = recipientName,
            messagePlain = plainText,
            messageJson = rawTextJson,
            bodyPlain = bodyPlain,
        )
    }

    private fun requirePlainText(
        plainText: String,
        allowBlank: Boolean = false,
    ) {
        require(allowBlank || plainText.isNotBlank()) { "plainText must not be blank." }
    }
}
