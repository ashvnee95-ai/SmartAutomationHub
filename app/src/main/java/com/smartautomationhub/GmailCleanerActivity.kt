package com.smartautomationhub

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.os.Bundle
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
import org.json.JSONArray
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.concurrent.Executors

class GmailCleanerActivity : Activity() {
    private val worker = Executors.newSingleThreadExecutor()
    private lateinit var root: LinearLayout
    private var accessToken: String? = null
    private val requestCode = 9182
    private val scope = "https://mail.google.com/"

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        screen()
        text("Gmail Smart Cleaner", 23f)
        text("Google की Gmail अनुमति लेकर Promotions ईमेल दिखाएँ। चुने हुए ईमेल आपकी पुष्टि के बाद हमेशा के लिए डिलीट होंगे। इसके लिए Gmail की स्थायी-डिलीट अनुमति आवश्यक है।")
        button("Google खाते से कनेक्ट करें") { connectGmail() }
        button("Google Photos बैकअप → Gallery में डाउनलोड") {
            safeStartPhotosBackup()
        }
        button("Promotions ईमेल रीफ्रेश करें") {
            val token = accessToken
            if (token == null) toast("पहले Google खाते से कनेक्ट करें।") else loadPromotions(token)
        }
        button("वापस") { finish() }
    }

    private fun safeStartPhotosBackup() {
        try { startActivity(Intent(this, PhotosBackupActivity::class.java)) }
        catch (e: Exception) { toast("Google Photos Backup नहीं खुला: ${e.message}") }
    }

    private fun screen() {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 24, 24, 24)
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

    private fun connectGmail() {
        val request = AuthorizationRequest.builder()
            .setRequestedScopes(listOf(Scope(scope)))
            .build()
        Identity.getAuthorizationClient(this).authorize(request)
            .addOnSuccessListener { result ->
                if (result.hasResolution()) {
                    try {
                        startIntentSenderForResult(result.pendingIntent!!.intentSender, requestCode, null, 0, 0, 0)
                    } catch (e: Exception) {
                        toast("Google अनुमति स्क्रीन नहीं खुली: ${e.message}")
                    }
                } else {
                    accessToken = result.accessToken
                    toast("Gmail अनुमति मिल गई।")
                    accessToken?.let { loadPromotions(it) }
                }
            }
            .addOnFailureListener { e -> toast("Google अनुमति विफल: ${e.message}") }
    }

    @Deprecated("Google authorization result")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode != this.requestCode) return
        // Google may return RESULT_CANCELED with diagnostic data; attempt to
        // parse the authorization response before treating it as a cancellation.
        if (data == null) {
            toast("Google अनुमति का जवाब खाली मिला (resultCode=$resultCode)। कृपया दोबारा प्रयास करें।")
            return
        }
        try {
            val result = Identity.getAuthorizationClient(this).getAuthorizationResultFromIntent(data)
            val token = result.accessToken
            if (token.isNullOrBlank()) {
                toast("Google से अनुमति मिली, लेकिन Access Token खाली है (resultCode=$resultCode)।")
                return
            }
            accessToken = token
            toast("Gmail अनुमति मिल गई।")
            loadPromotions(token)
        } catch (e: Exception) {
            val detail = e.message?.take(180) ?: e.javaClass.simpleName
            toast("Google अनुमति परिणाम पढ़ने में समस्या (resultCode=$resultCode): $detail")
        }
    }

    private fun loadPromotions(token: String) {
        toast("Promotions ईमेल लोड हो रहे हैं…")
        worker.execute {
            try {
                val list = requestJson(
                    "https://gmail.googleapis.com/gmail/v1/users/me/messages?q=" +
                        URLEncoder.encode("category:promotions", "UTF-8") + "&maxResults=50",
                    token
                )
                val ids = list.optJSONArray("messages")
                val items = mutableListOf<Pair<String, String>>()
                if (ids != null) {
                    for (i in 0 until ids.length()) {
                        val id = ids.getJSONObject(i).getString("id")
                        val meta = requestJson(
                            "https://gmail.googleapis.com/gmail/v1/users/me/messages/$id?format=metadata&metadataHeaders=Subject&metadataHeaders=From",
                            token
                        )
                        val headers = meta.optJSONObject("payload")?.optJSONArray("headers")
                        var subject = "(बिना विषय)"
                        var from = ""
                        if (headers != null) for (j in 0 until headers.length()) {
                            val h = headers.getJSONObject(j)
                            when (h.optString("name").lowercase()) {
                                "subject" -> subject = h.optString("value", subject)
                                "from" -> from = h.optString("value")
                            }
                        }
                        items.add(id to (subject + if (from.isNotBlank()) "\n$from" else ""))
                    }
                }
                runOnUiThread { showMessages(items, token) }
            } catch (e: Exception) {
                runOnUiThread { toast("ईमेल लोड नहीं हुए: ${e.message}") }
            }
        }
    }

    private fun showMessages(items: List<Pair<String, String>>, token: String) {
        if (items.isEmpty()) {
            text("Promotions में कोई ईमेल नहीं मिला।")
            return
        }
        val labels = items.map { it.second }.toTypedArray()
        val checked = BooleanArray(items.size)
        val dialog = AlertDialog.Builder(this)
            .setTitle("Promotions: ${items.size} ईमेल")
            .setMultiChoiceItems(labels, checked) { _, which, selected -> checked[which] = selected }
            .setNeutralButton("सभी चुनें", null)
            .setPositiveButton("चुने हुए Permanent Delete करें") { _, _ ->
                val selected = items.filterIndexed { index, _ -> checked[index] }
                if (selected.isEmpty()) {
                    toast("कोई ईमेल नहीं चुना।")
                } else {
                    AlertDialog.Builder(this)
                        .setMessage("चेतावनी: ${selected.size} ईमेल हमेशा के लिए डिलीट होंगे। इन्हें Trash से भी वापस नहीं पाया जा सकेगा। क्या आप जारी रखना चाहते हैं?")
                        .setNegativeButton("रद्द", null)
                        .setPositiveButton("हाँ, हमेशा के लिए डिलीट करें") { _, _ -> permanentlyDeleteSelected(selected.map { it.first }, token) }
                        .show()
                }
            }
            .setNegativeButton("बंद", null)
            .create()

        dialog.setOnShowListener {
            dialog.getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener {
                for (index in checked.indices) {
                    checked[index] = true
                    dialog.listView.setItemChecked(index, true)
                }
                toast("सभी ${items.size} ईमेल चुन लिए गए।")
            }
        }
        dialog.show()
    }

    private fun permanentlyDeleteSelected(ids: List<String>, token: String) {
        worker.execute {
            try {
                // Gmail's batchDelete endpoint accepts the exact immutable message IDs
                // returned by messages.list and permanently deletes them in one request.
                val body = JSONObject().put("ids", JSONArray(ids))
                requestJson(
                    "https://gmail.googleapis.com/gmail/v1/users/me/messages/batchDelete",
                    token,
                    "POST",
                    body
                )
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("Gmail डिलीट पूरा हुआ")
                        .setMessage("${ids.size} चुने हुए ईमेल स्थायी रूप से डिलीट करने का अनुरोध सफल रहा।")
                        .setPositiveButton("ठीक है", null)
                        .show()
                }
            } catch (e: Exception) {
                val detail = e.message?.take(900) ?: e.javaClass.simpleName
                runOnUiThread {
                    AlertDialog.Builder(this)
                        .setTitle("Gmail डिलीट में समस्या")
                        .setMessage("डिलीट अनुरोध सफल नहीं हुआ। कोई सफलता मानकर नहीं चल रहे हैं।\\n\\nत्रुटि:\\n$detail")
                        .setPositiveButton("ठीक है", null)
                        .show()
                }
            }
        }
    }

    private fun requestJson(url: String, token: String, method: String = "GET", body: JSONObject? = null): JSONObject {
        val connection = (URL(url).openConnection() as HttpURLConnection).apply {
            requestMethod = method
            connectTimeout = 20000
            readTimeout = 20000
            setRequestProperty("Authorization", "Bearer $token")
            setRequestProperty("Accept", "application/json")
            if (method == "POST") {
                doOutput = true
                setRequestProperty("Content-Type", "application/json; charset=UTF-8")
            }
        }
        try {
            if (method == "POST" && body != null) {
                connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
            }
            val code = connection.responseCode
            val stream = if (code in 200..299) connection.inputStream else connection.errorStream
            val responseBody = stream?.bufferedReader()?.use { it.readText() } ?: ""
            if (code !in 200..299) throw IllegalStateException("Gmail API HTTP $code: $responseBody")
            return if (responseBody.isBlank()) JSONObject() else JSONObject(responseBody)
        } finally {
            connection.disconnect()
        }
    }

    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()

    override fun onDestroy() {
        worker.shutdown()
        super.onDestroy()
    }
}
