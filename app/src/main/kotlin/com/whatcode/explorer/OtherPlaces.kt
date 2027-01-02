package com.whatcode.explorer

import android.app.Activity
import com.whatcode.R
import com.whatcode.remote.RemoteConnection
import com.whatcode.remote.remoteStore
import com.whatcode.terminal.TerminalHub
import com.whatcode.tools.Tool
import com.whatcode.tools.Tools

/**
 * The other file screens, for the list under a folder's name, so that what was copied on one can be pasted on another.
 * A screen passes null for the kind it is itself. Tools that are removed or off are left out.
 */
internal fun otherPlaces(
    activity: Activity,
    phone: ((String) -> Unit)?,
    termux: (() -> Unit)?,
    server: ((RemoteConnection) -> Unit)?,
    current: String? = null,
): List<PlacesPopup.Place> {
    val places = ArrayList<PlacesPopup.Place>()
    if (phone != null && Tools.on(Tool.EXPLORER)) {
        for (r in StorageRoots.list(activity)) places.add(PlacesPopup.Place(r.label, r.path, storage = true) { phone(r.path) })
    }
    if (termux != null && Tools.on(Tool.TERMUX) && TerminalHub.settings.enabled) {
        places.add(PlacesPopup.Place(activity.getString(R.string.termux_title), "~", go = termux))
    }
    if (server != null && Tools.on(Tool.REMOTE)) {
        for (c in remoteStore(activity).connections()) {
            if (c.id != current) places.add(PlacesPopup.Place(c.name, RemoteConnection.summary(c)) { server(c) })
        }
    }
    return places
}
