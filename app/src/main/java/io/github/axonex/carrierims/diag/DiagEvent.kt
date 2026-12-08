package io.github.axonex.carrierims.diag

/**
 * One diagnostic record written by the injected processes and shown on the home screen.
 *
 * The carrier config hooks run inside `com.android.phone` and NetworkStack, where the module
 * cannot write files of this app, cannot write the framework remote preferences (read only)
 * and - on some builds - cannot be observed through logcat. Those processes send a broadcast
 * instead ([DiagChannel]), which needs neither a shared uid nor a ContentProvider.
 */
data class DiagEvent(
    val time: Long,
    val event: String,
    val detail: String,
    val process: String,
    val pid: Int,
)
