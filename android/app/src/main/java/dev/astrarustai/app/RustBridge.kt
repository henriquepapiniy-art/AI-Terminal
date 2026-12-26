package dev.astrarustai.app

internal object RustBridge {
    init { System.loadLibrary("astra_core") }

    external fun nativeChat(
        baseUrl: String,
        model: String,
        apiKey: String,
        messagesJson: String
    ): String
}
