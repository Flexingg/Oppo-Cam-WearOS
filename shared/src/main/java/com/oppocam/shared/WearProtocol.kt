package com.oppocam.shared

/**
 * Shared Wearable Data Layer paths and capability identifiers used by both
 * the Pixel Watch (`:wear`) and Oppo Find X9 Pro (`:mobile`) modules.
 */
object WearProtocol {
    const val CAPABILITY_PHONE_CAMERA = "oppo_cam_phone_host"
    const val CAPABILITY_WATCH_REMOTE = "oppo_cam_watch_remote"

    /** Watch -> Phone JSON-encoded [RemoteCommand] */
    const val PATH_COMMAND = "/oppocam/command"

    /** Phone -> Watch JSON-encoded [CameraState] */
    const val PATH_STATE = "/oppocam/state"

    /** Phone -> Watch JPEG bytes of the most recently captured photo */
    const val PATH_LAST_PHOTO = "/oppocam/last_photo"

    /** Phone -> Watch ChannelClient stream of length-prefixed JPEG viewfinder frames */
    const val PATH_VIEWFINDER_STREAM = "/oppocam/viewfinder_stream"

    /** DataMap key for persisted state */
    const val KEY_STATE_JSON = "state_json"
}
