package com.smartautomationhub

import android.app.Activity
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.os.Bundle
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.security.KeyStore
import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec

/** Local-only app authentication. No password or token is sent over the network. */
class MainActivity : Activity() {
    private lateinit var root: LinearLayout
    private var sessionToken: String? = null // in-memory session marker; never persisted

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (SecureCredentialStore.hasAccount(this)) showLogin() else showRegister()
    }

    private fun baseScreen(titleText: String): LinearLayout {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(28, 36, 28, 36)
            setBackgroundColor(0xFFF5F6FA.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)
        root.addView(TextView(this).apply {
            text = titleText
            textSize = 25f
            gravity = Gravity.CENTER
            setTextColor(0xFF172554.toInt())
            setPadding(0, 0, 0, 22)
        }, matchWrap())
        return root
    }

    private fun field(hintText: String, password: Boolean = false): EditText = EditText(this).apply {
        hint = hintText
        textSize = 16f
        setSingleLine(true)
        if (password) inputType = android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD
        else inputType = android.text.InputType.TYPE_CLASS_TEXT
        setPadding(14, 8, 14, 8)
        background = getDrawable(android.R.drawable.edit_text)
    }

    private fun showRegister() {
        baseScreen("Smart Automation Hub")
        root.addView(TextView(this).apply {
            text = "पहली बार उपयोग: अपना स्थानीय अकाउंट बनाएँ। यह पासवर्ड इसी फोन पर सुरक्षित रहेगा।"
            textSize = 15f
            setTextColor(0xFF374151.toInt())
            setPadding(0, 0, 0, 16)
        }, matchWrap())
        val user = field("यूज़रनेम")
        val pass = field("पासवर्ड (कम से कम 8 अक्षर)", true)
        val confirm = field("पासवर्ड दोबारा लिखें", true)
        root.addView(user, matchWrap()); root.addView(pass, matchWrap()); root.addView(confirm, matchWrap())
        root.addView(Button(this).apply {
            text = "अकाउंट बनाएँ"
            setOnClickListener {
                val u = user.text.toString().trim()
                val p = pass.text.toString()
                if (u.length < 3) { toast("यूज़रनेम कम से कम 3 अक्षर का रखें"); return@setOnClickListener }
                if (p.length < 8) { toast("पासवर्ड कम से कम 8 अक्षर का रखें"); return@setOnClickListener }
                if (p != confirm.text.toString()) { toast("दोनों पासवर्ड एक जैसे नहीं हैं"); return@setOnClickListener }
                try {
                    SecureCredentialStore.create(this@MainActivity, u, p)
                    sessionToken = UUID.randomUUID().toString()
                    showDashboard()
                } catch (e: Exception) { toast("अकाउंट नहीं बन पाया। दोबारा कोशिश करें।") }
            }
        }, matchWrap())
    }

    private fun showLogin() {
        baseScreen("Smart Automation Hub")
        root.addView(TextView(this).apply {
            text = "लॉगिन करें"
            textSize = 18f
            setTextColor(0xFF374151.toInt())
        }, matchWrap())
        val user = field("यूज़रनेम")
        val pass = field("पासवर्ड", true)
        root.addView(user, matchWrap()); root.addView(pass, matchWrap())
        root.addView(Button(this).apply {
            text = "लॉगिन"
            setOnClickListener {
                try {
                    if (SecureCredentialStore.verify(this@MainActivity, user.text.toString().trim(), pass.text.toString())) {
                        sessionToken = UUID.randomUUID().toString()
                        showDashboard()
                    } else toast("यूज़रनेम या पासवर्ड गलत है")
                } catch (e: Exception) { toast("सुरक्षित लॉगिन में समस्या आई।") }
            }
        }, matchWrap())
        root.addView(TextView(this).apply {
            text = "पासवर्ड भूल गए? सुरक्षा के कारण ऐप में पासवर्ड रिकवरी अभी उपलब्ध नहीं है। ऐप डेटा हटाने पर स्थानीय अकाउंट रीसेट होगा।"
            textSize = 12f
            setTextColor(0xFF92400E.toInt())
            setPadding(0, 18, 0, 0)
        }, matchWrap())
    }

    private fun showDashboard() {
        if (sessionToken == null) { showLogin(); return }
        baseScreen("Smart Automation Hub")
        root.addView(TextView(this).apply {
            text = "आपके फोन के स्मार्ट टूल्स"
            textSize = 16f
            setTextColor(0xFF374151.toInt())
            gravity = Gravity.CENTER
            setPadding(0, 0, 0, 16)
        }, matchWrap())
        val features = listOf(
            "Ad Blocker" to "विज्ञापन कम करने में मदद",
            "Multi-Window Manager" to "एक साथ कई ऐप चलाने में मदद",
            "Gmail Smart Cleaner" to "प्रमोशनल ईमेल अलग करके समीक्षा",
            "Download Manager" to "डाउनलोड कतार, रोकें और फिर शुरू करें",
            "Duplicate File Cleaner" to "डुप्लीकेट फाइल पहचानें; हटाने से पहले पुष्टि",
            "Anti-Theft Protection" to "फोन खोजने और सुरक्षा सेटिंग्स में मदद",
            "Background Audio Recording" to "Android अनुमति और नोटिफिकेशन के साथ ऑडियो रिकॉर्डिंग",
            "Background Video Recording" to "Android अनुमति और नोटिफिकेशन के साथ वीडियो रिकॉर्डिंग"
        )
        features.forEach { item ->
            val card = LinearLayout(this).apply {
                orientation = LinearLayout.VERTICAL
                setPadding(18, 14, 18, 14)
                setBackgroundColor(0xFFFFFFFF.toInt())
                elevation = 3f
                setOnClickListener { openFeature(item.first) }
            }
            card.addView(TextView(this).apply { text = item.first; textSize = 18f; setTextColor(0xFF111827.toInt()) })
            card.addView(TextView(this).apply { text = item.second; textSize = 14f; setTextColor(0xFF4B5563.toInt()); setPadding(0, 6, 0, 0) })
            card.addView(TextView(this).apply { text = "अभी सेटअप बाकी है"; textSize = 12f; setTextColor(0xFF64748B.toInt()); setPadding(0, 8, 0, 0) })
            root.addView(card, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply { bottomMargin = 14 })
        }
        root.addView(Button(this).apply {
            text = "लॉगआउट"
            setOnClickListener { sessionToken = null; showLogin() }
        }, matchWrap())
        root.addView(TextView(this).apply {
            text = "सुरक्षा: पासवर्ड का salted hash Android Keystore से encrypt करके रखा जाता है। यह अभी फोन के अंदर का स्थानीय लॉगिन है; ऑनलाइन अकाउंट/क्लाउड लॉगिन नहीं।"
            textSize = 12f
            setTextColor(0xFF92400E.toInt())
            setPadding(4, 12, 4, 12)
            private fun openFeature(feature: String) {
    android.app.AlertDialog.Builder(this)
        .setTitle(feature)
        .setMessage("इस फीचर का पूरा सेटअप अगले कोड अपडेट में जोड़ा जाएगा।")
        .setPositiveButton("ठीक है", null)
        .show()
            }
        }, matchWrap())
    }
private fun openFeature(feature: String) {
    val message = when (feature) {
        "Ad Blocker" -> "Private DNS से विज्ञापन कम करने में मदद मिलेगी।"
        "Multi-Window Manager" -> "Recent Apps में जाकर Split Screen चुनें।"
        "Gmail Smart Cleaner" -> "Gmail अनुमति मिलने पर प्रमोशनल ईमेल अलग किए जा सकेंगे।"
        "Download Manager" -> "डाउनलोड मैनेजमेंट का सेटअप आगे जोड़ा जाएगा।"
        "Duplicate File Cleaner" -> "फाइल जाँचने के बाद ही डिलीट की जाएगी।"
        "Anti-Theft Protection" -> "फोन खोजने के लिए Google Find Hub खोलें।"
        "Background Audio Recording" -> "रिकॉर्डिंग के लिए माइक्रोफोन अनुमति और नोटिफिकेशन जरूरी हैं।"
        else -> "वीडियो रिकॉर्डिंग के लिए कैमरा अनुमति और नोटिफिकेशन जरूरी हैं।"
    }

    android.app.AlertDialog.Builder(this)
        .setTitle(feature)
        .setMessage(message)
        .setPositiveButton("ठीक है", null)
        .show()
}
    private fun matchWrap() = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun toast(message: String) = Toast.makeText(this, message, Toast.LENGTH_LONG).show()
}

private object SecureCredentialStore {
    private const val PREFS = "secure_local_auth"
    private const val ALIAS = "SmartAutomationHubAuthKey"
    private const val ITERATIONS = 210_000

    fun hasAccount(activity: Activity): Boolean = activity.getSharedPreferences(PREFS, 0).contains("cipher")

    fun create(activity: Activity, username: String, password: String) {
        check(!hasAccount(activity)) { "Account already exists" }
        val salt = ByteArray(16).also { SecureRandom().nextBytes(it) }
        val hash = derive(password, salt)
        val payloadBytes = ByteArrayOutputStream().use { bytes ->
            DataOutputStream(bytes).use { out ->
                out.writeUTF(username)
                out.writeInt(hash.size)
                out.write(hash)
            }
            bytes.toByteArray()
        }
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val encrypted = cipher.doFinal(payloadBytes)
        val prefs = activity.getSharedPreferences(PREFS, 0).edit()
        prefs.putString("salt", Base64.getEncoder().encodeToString(salt))
        prefs.putString("iv", Base64.getEncoder().encodeToString(cipher.iv))
        prefs.putString("cipher", Base64.getEncoder().encodeToString(encrypted))
        check(prefs.commit()) { "Could not save credentials" }
    }

    fun verify(activity: Activity, username: String, password: String): Boolean {
        val prefs = activity.getSharedPreferences(PREFS, 0)
        val salt = prefs.getString("salt", null) ?: return false
        val iv = prefs.getString("iv", null) ?: return false
        val encrypted = prefs.getString("cipher", null) ?: return false
        val cipher = Cipher.getInstance("AES/GCM/NoPadding")
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(128, Base64.getDecoder().decode(iv)))
        val clear = cipher.doFinal(Base64.getDecoder().decode(encrypted))
        val input = DataInputStream(ByteArrayInputStream(clear))
        val savedUsername = input.readUTF()
        val size = input.readInt()
        if (size !in 16..64) return false
        val savedHash = ByteArray(size)
        input.readFully(savedHash)
        val enteredHash = derive(password, Base64.getDecoder().decode(salt))
        return savedUsername == username && MessageDigest.isEqual(savedHash, enteredHash)
    }

    private fun derive(password: String, salt: ByteArray): ByteArray {
        val spec = PBEKeySpec(password.toCharArray(), salt, ITERATIONS, 256)
        return try { SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256").generateSecret(spec).encoded }
        finally { spec.clearPassword() }
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance("AndroidKeyStore").apply { load(null) }
        (keyStore.getKey(ALIAS, null) as? SecretKey)?.let { return it }
        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore")
        generator.init(KeyGenParameterSpec.Builder(ALIAS, KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT)
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .build())
        return generator.generateKey()
    }
}
