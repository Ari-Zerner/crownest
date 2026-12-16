package com.arizerner.crownest.trail

import android.content.Context
import java.io.IOException
import java.util.zip.GZIPInputStream
import mozilla.telemetry.glean.net.CapablePingUploadRequest
import mozilla.telemetry.glean.net.HttpStatus
import mozilla.telemetry.glean.net.Incapable
import mozilla.telemetry.glean.net.PingUploader
import mozilla.telemetry.glean.net.UploadResult

/**
 * Where Firefox's own usage records (Glean pings: which menus, buttons, screens and features are used) go instead of Mozilla:
 * into Keel's signed sync, for redesigning Seafox around how Ari actually uses it (Ari, #browser 6895: "Eventually I'll ask you
 * to redesign the UI based on how I actually interact with the browser, so make sure you're logging"). Nothing goes to Mozilla:
 * pings that need Mozilla's relay (OHTTP) are refused, and the rest never touch the network here. [UsageFilter] removes
 * anything about private browsing and any free text first.
 */
class UsageUploader(private val context: Context) : PingUploader {
    override fun upload(request: CapablePingUploadRequest): UploadResult {
        val req = request.capable { it.isEmpty() } ?: return Incapable(0)
        val gzip = req.headers.any { (name, value) -> name.equals("Content-Encoding", ignoreCase = true) && "gzip" in value }
        val text =
            try {
                (if (gzip) GZIPInputStream(req.data.inputStream()) else req.data.inputStream()).bufferedReader().use { it.readText() }
            } catch (e: IOException) {
                return HttpStatus(HTTP_BAD)   // unreadable: dropped, never retried
            }
        val clean =
            try {
                UsageFilter.clean(text)
            } catch (e: org.json.JSONException) {
                return HttpStatus(HTTP_BAD)   // not a ping we understand: dropped, never sent
            }
        Trail.get(context).usage(req.url, clean)
        return HttpStatus(HTTP_OK)
    }

    private companion object {
        const val HTTP_OK = 200
        const val HTTP_BAD = 400
    }
}
