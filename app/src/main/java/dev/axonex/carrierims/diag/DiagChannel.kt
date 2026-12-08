package dev.axonex.carrierims.diag

/**
 * Wire format of the one-way broadcast the injected processes use to reach this app.
 *
 * The phone process cannot write our ContentProvider (its uid does not own the authority) and
 * the framework remote preferences are read only on the injected side, so a plain broadcast is
 * the only channel left. It only needs to work while the settings UI is alive, which is exactly
 * when the viewer exists.
 */
object DiagChannel {

    const val ACTION = "dev.axonex.carrierims.DIAG"

    const val EXTRA_TYPE = "type"

    const val TYPE_STATUS = "status"

    const val TYPE_EVENT = "event"

    /** `slot:state;slot:state` for [TYPE_STATUS]. */
    const val EXTRA_STATE = "state"

    const val EXTRA_TIME = "time"

    const val EXTRA_EVENT = "event"

    const val EXTRA_DETAIL = "detail"

    const val EXTRA_PROCESS = "process"

    const val EXTRA_PID = "pid"
}
