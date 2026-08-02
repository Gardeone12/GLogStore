package ru.garde.logstore.minecraft

object MinecraftLogPayloadView {
    fun displayLine(payload: MinecraftLogPayload): String {
        payload.readableLine?.takeIf { it.isNotBlank() }?.let { return it }

        val body =
            payload.bodyPlain?.takeIf { it.isNotBlank() }
                ?: payload.messagePlain?.takeIf { it.isNotBlank() }
        val sender =
            payload.senderDisplayNamePlain?.takeIf { it.isNotBlank() }
                ?: payload.senderName?.takeIf { it.isNotBlank() }
        val prefix = payload.rankPrefixPlain?.takeIf { it.isNotBlank() }

        if (body != null && sender != null) {
            val displayName = listOfNotNull(prefix, sender).joinToString(" ")
            return "$displayName: $body"
        }
        if (body != null) {
            return body
        }
        return payload.plainText
    }

    fun searchableText(payload: MinecraftLogPayload): String {
        val plainFields =
            listOfNotNull(
                payload.plainText.takeIf { it.isNotBlank() },
                payload.senderName?.takeIf { it.isNotBlank() },
                payload.senderDisplayNamePlain?.takeIf { it.isNotBlank() },
                payload.rankPrefixPlain?.takeIf { it.isNotBlank() },
                payload.messagePlain?.takeIf { it.isNotBlank() },
                payload.bodyPlain?.takeIf { it.isNotBlank() },
                payload.serverAddress?.takeIf { it.isNotBlank() },
                payload.worldName?.takeIf { it.isNotBlank() },
                payload.dimension?.takeIf { it.isNotBlank() },
            ).distinct()

        val fields =
            plainFields.ifEmpty {
                listOfNotNull(
                    payload.rawTextJson?.takeIf { it.isNotBlank() },
                    payload.messageJson?.takeIf { it.isNotBlank() },
                    payload.bodyJson?.takeIf { it.isNotBlank() },
                ).distinct()
            }

        return fields.joinToString("\n")
    }
}
