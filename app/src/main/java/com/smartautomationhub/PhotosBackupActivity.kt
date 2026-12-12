package com.smartautomationhub

import android.app.Activity
import android.app.AlertDialog
import android.content.ContentValues
import android.content.Intent
import android.net.Uri
import android.os.Bundle
import android.os.Environment
import android.provider.MediaStore
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import com.google.android.gms.auth.api.identity.AuthorizationRequest
import com.google.android.gms.auth.api.identity.Identity
import com.google.android.gms.common.api.Scope
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

/** User-selected Google Photos media backup downloader. It never deletes cloud originals. */
class PhotosBackupActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private var accessToken: String? = null
    private val requestCode = 9283
    private val photosScope = "https://www.googleapis.com/auth/photospicker.mediaitems.readonly"

    private data class PickedMedia(
        val name: String,
        val mimeType: String,
        val baseUrl: String,
        val isVideo: Boolean,
        val videoReady: Boolean
    )

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen()
        text("Google Photos Backup", 23f)
        text("अपने Google Photos बैकअप से फोटो/वीडियो चुनें। चुनी हुई फाइलें फोन की Gallery में सेव होंगी। मूल क्लाउड फोटो अपने-आप डिलीट नहीं होंगी।")
        button("Google Photos से फोटो/वीडियो चुनें") { connectAndPick() }
        button("Google Photos खोलें") {
            safeOpen("https://photos.google.com/")
        }
        button("वापस") { finish() }
    }

    private fun screen() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(20, 20, 20, 20)
            setBackgroundColor(0xFFF5F6FA.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)
    }

    private fun text(value: String, size: Float = 16f) {
        root.addView(TextView(this).apply {
            text = value
            textSize = size
            setTextColor(0xFF263247.toInt())
            setPadding(0, 10, 0, 14)
        }, params())
    }

    private fun button(value: String, action: () -> Unit) {
        root.addView(Button(this).apply {
            text = value
            setOnClickListener { action() }
        }, params())
    }

    private fun params() = LinearLayout.LayoutParams(
        ViewGroup.LayoutParams.MATCH_PARENT,
        ViewGroup.LayoutParams.WRAP_CONTENT
    )

    private fun connectAndPick() {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(photosScope)))
            .build()
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    try {
                        startIntentSenderForResult(result.pendingIntent!!.intentSender, requestCode, null, 0, 0, 0)
                    } catch (e: Exception) {
                        toast("Google Photos अनुमति स्क्रीन नहीं खुली: ${e.message}")
                    }
                } else {
                    accessToken = result.accessToken
                    if (accessToken.isNullOrBlank()) toast("Google Photos की अनुमति नहीं मिली।")
                    else beginPicker(accessToken!!)
                }
            }
            .addOnFailureListener { e -> toast("Google Photos अनुमति विफल: ${e.message}") }
    }

    @Deprecated("Google authorization result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != this.requestCode) return
        if (resultCode != RESULT_OK || data == null) {
            toast("Google Photos अनुमति रद्द हुई।")
            return
        }
        try {
            val result = Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)
            accessToken = result.accessToken
            if (accessToken.isNullOrBlank()) toast("Google Photos की अनुमति नहीं मिली।")
            else beginPicker(accessToken!!)
        } catch (e: Exception) {
            toast("Google Photos अनुमति परिणाम नहीं मिला: ${e.message}")
        }
    }

    private fun beginPicker(token: String) {
        toast("Google Photos चयन तैयार हो रहा है…")
        worker.execute {
            try {
                val session = requestJson("https://photospicker.googleapis.com/v1/sessions", token, "POST", "{}")
                val sessionId = session.getString("id")
                val pickerUri = session.getString("pickerUri")
                runOnUiThread { safeOpen(pickerUri) }

                var ready = false
                var attempts = 0
                while (!ready && attempts < 120) {
                    Thread.sleep(5000)
                    val state = requestJson("https://photospicker.googleapis.com/v1/sessions/" + urlEncode(sessionId), token)
                    ready = state.optBoolean("mediaItemsSet", false)
                    attempts++
                }
                if (!ready) {
                    runOnUiThread { toast("चयन का समय पूरा हो गया। दोबारा कोशिश करें।") }
                    cleanupSession(sessionId, token)
                    return@execute
                }

                val picked = listPickedMedia(sessionId, token)
                runOnUiThread { showPickedItems(picked, token, sessionId) }
            } catch (e: Exception) {
                runOnUiThread {
                    toast("Google Photos से सूची नहीं मिली: ${e.message}")
                    text("अगर API 403/404 दिखे, तो Google Cloud Console में इसी प्रोजेक्ट पर Google Photos Picker API चालू करें और OAuth consent में Photos Picker scope जोड़ें।")
                }
            }
        }
    }

    private fun listPickedMedia(sessionId: String, token: String): List<PickedMedia> {
        val result = mutableListOf<PickedMedia>()
        var pageToken: String? = null
        do {
            var endpoint = "https://photospicker.googleapis.com/v1/mediaItems?sessionId=" + urlEncode(sessionId) + "&pageSize=100"
            if (!pageToken.isNullOrBlank()) endpoint += "&pageToken=" + urlEncode(pageToken!!)
            val json = requestJson(endpoint, token)
            val array = json.optJSONArray("mediaItems")
            if (array != null) {
                for (i in 0 until array.length()) {
                    val mediaFile = array.getJSONObject(i).optJSONObject("mediaFile") ?: continue
                    val mime = mediaFile.optString("mimeType", "application/octet-stream")
                    val video = mime.startsWith("video/")
                    val metadata = mediaFile.optJSONObject("mediaFileMetadata")
                    val videoStatus = metadata?.optJSONObject("videoMetadata")?.optString("processingStatus", "READY") ?: "READY"
                    val filename = mediaFile.optString("filename", if (video) "GooglePhotos_video_$i.mp4" else "GooglePhotos_photo_$i.jpg")
                    val base = mediaFile.optString("baseUrl")
                    if (base.isNotBlank() && (mime.startsWith("image/") || video)) {
                        result.add(PickedMedia(filename, mime, base, video, !video || videoStatus == "READY"))
                    }
                }
            }
            pageToken = json.optString("nextPageToken").takeIf { it.isNotBlank() }
        } while (pageToken != null)
        return result
    }

    private fun showPickedItems(items: List<PickedMedia>, token: String, sessionId: String) {
        if (items.isEmpty()) {
            toast("आपने कोई फोटो या वीडियो नहीं चुना।")
            worker.execute { cleanupSession(sessionId, token) }
            return
        }
        val labels = items.map {
            (if (it.isVideo) "🎬 " else "🖼 ") + it.name + if (!it.videoReady) " (अभी तैयार नहीं)" else ""
        }.toTypedArray()
        val checked = BooleanArray(items.size)
        val dialog = AlertDialog.Builder(this)
            .setTitle("चुनी हुई फाइलें: ${items.size}")
            .setMultiChoiceItems(labels, checked) { _, which, selected -> checked[which] = selected }
            .setNeutralButton("सभी चुनें", null)
            .setPositiveButton("Gallery में डाउनलोड करें", null)
            .setNegativeButton("रद्द", null)
            .create()
        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                for (i in checked.indices) {
                    checked[i] = items[i].videoReady
                    dialog.listView.setItemChecked(i, checked[i])
                }
                toast("डाउनलोड के लिए तैयार फाइलें चुन ली गईं।")
            }
            dialog.getButton(AlertDialog.BUTTON_NEGATIVE).setOnClickListener {\n                dialog.dismiss()\n                worker.execute { cleanupSession(sessionId, token) }\n            }\n            dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener {
                val selected = items.filterIndexed { index, item -> checked[index] && item.videoReady }
                if (selected.isEmpty()) {
                    toast("डाउनलोड के लिए कोई तैयार फाइल नहीं चुनी।")
                } else {
                    dialog.dismiss()
                    downloadSelected(selected, token, sessionId)
                }
            }
        }
        dialog.setOnCancelListener { worker.execute { cleanupSession(sessionId, token) } }
        dialog.show()
    }

    private fun downloadSelected(items: List<PickedMedia>, token: String, sessionId: String) {
        toast("${items.size} फाइलें Gallery में डाउनलोड हो रही हैं…")
        worker.execute {
            var saved = 0
            var failed = 0
            items.forEach { item ->
                try {
                    saveToGallery(item, token)
                    saved++
                } catch (_: Exception) {
                    failed++
                }
                runOnUiThread { /* keep the activity responsive during batch downloads */ }
            }
            cleanupSession(sessionId, token)
            runOnUiThread {
                AlertDialog.Builder(this)
                    .setTitle("डाउनलोड पूरा")
                    .setMessage("Gallery में सेव: $saved\nअसफल: $failed\n\nमूल Google Photos बैकअप सुरक्षित है। जगह खाली करने के लिए Google Photos में जाकर डाउनलोड की जाँच के बाद ही फोटो हटाएँ।")
                    .setPositiveButton("ठीक है", null)
                    .show()
            }
        }
    }

    private fun saveToGallery(item: PickedMedia, token: String) {
        val extension = when {
            item.name.contains(".") -> ""
            item.mimeType == "image/png" -> ".png"
            item.mimeType == "image/webp" -> ".webp"
            item.mimeType == "video/quicktime" -> ".mov"
            item.isVideo -> ".mp4"
            else -> ".jpg"
        }
        val safeName = item.name.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "GooglePhotos_media" } + extension
        val collection = if (item.isVideo) MediaStore.Video.Media.EXTERNAL_CONTENT_URI else MediaStore.Images.Media.EXTERNAL_CONTENT_URI
        val relative = if (item.isVideo) Environment.DIRECTORY_MOVIES + "/Smart Automation Hub" else Environment.DIRECTORY_PICTURES + "/Smart Automation Hub"
        val values = ContentValues().apply {
            put(MediaStore.MediaColumns.DISPLAY_NAME, safeName)
            put(MediaStore.MediaColumns.MIME_TYPE, item.mimeType)
            put(MediaStore.MediaColumns.RELATIVE_PATH, relative)
            put(MediaStore.MediaColumns.IS_PENDING, 1)
        }
        val uri = contentResolver.insert(collection, values) ?: throw IllegalStateException("Gallery file create नहीं हुई")
        try {
            val suffix = if (item.isVideo) "=dv" else "=d"
            val connection = (URL(item.baseUrl + suffix).openConnection() as HttpURLConnection).apply {
                connectTimeout = 30000
                readTimeout = 120000
                setRequestProperty("Authorization", "Bearer $token")
            }
            try {
                val code = connection.responseCode
                if (code !in 200..299) throw IllegalStateException("Download HTTP $code")
                contentResolver.openOutputStream(uri, "w")!!.use { output ->
                    connection.inputStream.use { input -> input.copyTo(output, 64 * 1024) }
                }
            } finally {
                connection.disconnect()
            }
            val ready = ContentValues().apply { put(MediaStore.MediaColumns.IS_PENDING, 0) }
            contentResolver.update(uri, ready, null, null)
        } catch (e: Exception) {
            contentResolver.delete(uri, null, null)
            throw e
        }
    }

    private fun cleanupSession(id: String, token: String) {
        try { requestJson("https://photospicker.googleapis.com/v1/sessions/" + urlEncode(id), token, "DELETE") } catch (_: Exception) { }
    }

    private fun requestJson(endpoint: String, token: String, method: String = "GET", body: String? = null): JSONObject {
        val connection = (URL(endpoint).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 30000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (body != null) {
                doOutput = true
                setRequestProperty("Content-Type", "application/json")
            }
        }
        try {
            if (body != null) connection.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val response = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("HTTP $code: $response")
            return if (response.isBlank()) JSONObject() else JSONObject(response)
        } finally {
            connection.disconnect()
        }
    }

    private fun urlEncode(value: String) = URLEncoder.encode(value, "UTF-8")

    private fun safeOpen(value: String) {
        try { startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(value))) }
        catch (_: Exception) { toast("Google Photos नहीं खुला। Google Photos ऐप खोलकर चयन पूरा करें।") }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        worker.shutdownNow()
        super.onDestroy()
    }
}
