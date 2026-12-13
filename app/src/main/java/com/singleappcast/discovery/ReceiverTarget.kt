package com.singleappcast.discovery

enum class TargetKind {
    /** Our own receiver: a Samsung TV running the Tizen app. */
    SINGLE_APP_CAST,

    /** A Chromecast or Cast-enabled TV. Shown so the list is honest, but it
     *  cannot receive this project's stream. */
    GOOGLECAST
}

data class ReceiverTarget(
    val host: String,
    val port: Int,
    val name: String? = null,
    val roomId: String? = null,
    val kind: TargetKind = TargetKind.SINGLE_APP_CAST,
    val tls: Boolean = false,
    val origin: String = "mdns"
) {
    val id: String get() = "$host:$port"

    val isReceiver: Boolean get() = kind == TargetKind.SINGLE_APP_CAST
}
