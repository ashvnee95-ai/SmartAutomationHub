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
    private var sessionToken: String? = null
    private var language = "hi"
    private val prefs by lazy { getSharedPreferences("hub_settings", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        language = prefs.getString("language", "hi") ?: "hi"
        if (prefs.getBoolean("language_chosen", false)) routeToAuth() else showLanguagePicker()
    }

    private fun t(hi: String, en: String): String = if (language == "hi") hi else en
    private fun routeToAuth() {
        if (SecureCredentialStore.hasAccount(this)) showLogin() else showRegister()
    }
    private fun showLanguagePicker() {
        baseScreen("Smart Automation Hub")
        addText(t("अपनी भाषा चुनें","Choose your language"), 20f)
        addButton("हिंदी") { saveLanguage("hi"); routeToAuth() }
        addButton("English") { saveLanguage("en"); routeToAuth() }
    }
    private fun saveLanguage(value: String) {
        language = value
        prefs.edit().putString("language", value).putBoolean("language_chosen", true).apply()
    }
    private fun baseScreen(titleText: String): LinearLayout {
        val scroll = ScrollView(this)
        root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(24, 28, 24, 28)
            setBackgroundColor(0xFFF5F6FA.toInt())
        }
        scroll.addView(root)
        setContentView(scroll)
        addText(titleText, 25f, true)
        return root
    }
    private fun addText(value: String, size: Float = 16f, centered: Boolean = false) {
        root.addView(TextView(this).apply {
            text = value; textSize = size; setTextColor(0xFF263247.toInt())
            if (centered) gravity = Gravity.CENTER
            setPadding(0, 8, 0, 12)
        }, matchWrap())
    }
    private fun addButton(value: String, action: () -> Unit) {
        root.addView(Button(this).apply { text = value; setOnClickListener { action() } }, matchWrap())
    }
    private fun field(hintText: String, password: Boolean = false): EditText = EditText(this).apply {
        hint = hintText; textSize = 16f; setSingleLine(true)
        inputType = if (password) android.text.InputType.TYPE_CLASS_TEXT or android.text.InputType.TYPE_TEXT_VARIATION_PASSWORD else android.text.InputType.TYPE_CLASS_TEXT
        setPadding(14, 8, 14, 8); background = getDrawable(android.R.drawable.edit_text)
    }
    private fun showRegister() {
        baseScreen("Smart Automation Hub")
        addText(t("पहली बार उपयोग: अपना स्थानीय अकाउंट बनाएँ। पासवर्ड इसी फोन पर सुरक्षित रहेगा।","First use: create a local account. Your password stays securely on this phone."))
        val user = field(t("यूज़रनेम","Username")); val pass = field(t("पासवर्ड (कम से कम 8 अक्षर)","Password (at least 8 characters)"), true)
        val confirm = field(t("पासवर्ड दोबारा लिखें","Confirm password"), true)
        root.addView(user, matchWrap()); root.addView(pass, matchWrap()); root.addView(confirm, matchWrap())
        addButton(t("अकाउंट बनाएँ","Create account")) {
            val u=user.text.toString().trim(); val p=pass.text.toString()
            if(u.length<3){toast(t("यूज़रनेम कम से कम 3 अक्षर का रखें","Username must be at least 3 characters"));return@addButton}
            if(p.length<8){toast(t("पासवर्ड कम से कम 8 अक्षर का रखें","Password must be at least 8 characters"));return@addButton}
            if(p!=confirm.text.toString()){toast(t("दोनों पासवर्ड एक जैसे नहीं हैं","Passwords do not match"));return@addButton}
            try { SecureCredentialStore.create(this,u,p); sessionToken=UUID.randomUUID().toString(); showDashboard() }
            catch(e:Exception){toast(t("अकाउंट नहीं बन पाया। दोबारा कोशिश करें।","Could not create account. Please try again."))}
        }
        addButton(t("भाषा बदलें","Change language")) { showLanguagePicker() }
    }
    private fun showLogin() {
        baseScreen("Smart Automation Hub"); addText(t("लॉगिन करें","Sign in"),18f)
        val user=field(t("यूज़रनेम","Username")); val pass=field(t("पासवर्ड","Password"),true)
        root.addView(user,matchWrap()); root.addView(pass,matchWrap())
        addButton(t("लॉगिन","Sign in")) {
            try { if(SecureCredentialStore.verify(this,user.text.toString().trim(),pass.text.toString())) {
                sessionToken=UUID.randomUUID().toString(); showDashboard()
            } else toast(t("यूज़रनेम या पासवर्ड गलत है","Incorrect username or password")) }
            catch(e:Exception){toast(t("सुरक्षित लॉगिन में समस्या आई।","Secure login error."))}
        }
        addText(t("पासवर्ड रिकवरी अभी उपलब्ध नहीं है। ऐप डेटा हटाने पर स्थानीय अकाउंट रीसेट होगा।","Password recovery is not available yet. Clearing app data resets the local account."),12f)
        addButton(t("भाषा बदलें","Change language")) { showLanguagePicker() }
    }
    private data class Feature(val id:String,val hi:String,val en:String,val detailHi:String,val detailEn:String)
    private val features = listOf(
        Feature("ads","Ad Blocker","Ad Blocker","Private DNS सेटिंग खोलें। यह फोन पर विज्ञापन कम करने में मदद कर सकता है; हर ऐप/विज्ञापन ब्लॉक होने की गारंटी नहीं।","Open Private DNS settings. This may reduce ads; it cannot guarantee blocking every ad or app."),
        Feature("multi","Multi-Window Manager","Multi-Window Manager","Recent Apps में ऐप आइकन पर टैप करके Split screen चुनें (फोन/ऐप समर्थन पर निर्भर)।","Use the app menu in Recent Apps and choose Split screen (device/app support required)."),
        Feature("gmail","Gmail Smart Cleaner","Gmail Smart Cleaner","Gmail खोलें। ईमेल अलग लेबल में भेजने और हटाने से पहले आपकी समीक्षा की सुविधा आगे जोड़ी जाएगी।","Open Gmail. Review-before-move and bulk review workflows still need implementation."),
        Feature("download","Download Manager","Download Manager","डाउनलोड चुनने के लिए फाइल पिकर खोलें। यह अभी डाउनलोड कतार/पॉज़-रिज़्यूम सेवा नहीं है।","Choose a file with the picker. This is not yet a download queue or pause/resume service."),
        Feature("duplicate","Duplicate File Cleaner","Duplicate File Cleaner","फाइल चुनें। अभी केवल चयन उपलब्ध है; डुप्लीकेट स्कैन/डिलीट सुविधा आगे जोड़ी जाएगी।","Select files. Duplicate scanning and deletion are not implemented yet."),
        Feature("theft","Anti-Theft Protection","Anti-Theft Protection","Google Find Hub खोलें। फोन खोजने के लिए आपके Google खाते और पहले से चालू सेटिंग्स की जरूरत होगी।","Open Google Find Hub. Finding a device requires your Google account and previously enabled settings."),
        Feature("audio","Background Audio Recording","Background Audio Recording","ऑडियो रिकॉर्डिंग इंजन अभी उपलब्ध नहीं है। इसे माइक्रोफोन अनुमति, स्पष्ट Start/Stop और स्थायी notification के साथ जोड़ा जाएगा।","Recording engine is not ready. It will require microphone permission, clear Start/Stop and an ongoing notification."),
        Feature("video","Background Video Recording","Background Video Recording","वीडियो रिकॉर्डिंग इंजन अभी उपलब्ध नहीं है। इसे कैमरा/माइक्रोफोन अनुमति, स्पष्ट Start/Stop और स्थायी notification के साथ जोड़ा जाएगा।","Recording engine is not ready. It will require camera/microphone permission, clear Start/Stop and an ongoing notification.")
    )
    private fun showDashboard() {
        if(sessionToken==null){showLogin();return}
        baseScreen("Smart Automation Hub")
        addText(t("आपके फोन के स्मार्ट टूल्स","Smart tools for your phone"),16f,true)
        addButton(t("भाषा बदलें / Settings","Change language / Settings")) { showLanguagePicker() }
        features.forEach { f ->
            val card=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL; setPadding(16,12,16,12); setBackgroundColor(0xFFFFFFFF.toInt()); elevation=2f
                isClickable=true; isFocusable=true; setOnClickListener { openFeature(f) }
            }
            card.addView(TextView(this).apply { text=if(language=="hi") f.hi else f.en; textSize=18f; setTextColor(0xFF111827.toInt()) })
            card.addView(TextView(this).apply { text=t("खोलने के लिए टैप करें","Tap to open"); textSize=13f; setTextColor(0xFF526174.toInt()) })
            root.addView(card,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT).apply{bottomMargin=12})
        }
        addButton(t("लॉगआउट","Sign out")) { sessionToken=null; showLogin() }
        addText(t("यह स्थानीय लॉगिन है; ऑनलाइन/क्लाउड अकाउंट नहीं। जिन फीचर्स के आगे सेटअप बाकी है, उन्हें अभी पूर्ण सुविधा न समझें।","This is local authentication, not a cloud account. Features marked as not ready are not yet fully implemented."),12f)
    }
    private fun openFeature(f: Feature) {
        baseScreen(if(language=="hi") f.hi else f.en)
        addText(if(language=="hi") f.detailHi else f.detailEn)
        when(f.id) {
            "ads" -> addButton(t("Private DNS सेटिंग खोलें","Open Private DNS settings")) { safeStart(Intent(Settings.ACTION_WIRELESS_SETTINGS)) }
            "multi" -> addButton(t("Recent Apps खोलें","Open Recent Apps")) { toast(t("नीचे से ऊपर स्वाइप करके रुकें, फिर ऐप आइकन से Split screen चुनें।","Swipe up and hold, then choose Split screen from an app icon.")) }
            "gmail" -> addButton(t("Gmail खोलें","Open Gmail")) { openPackageOrMarket("com.google.android.gm") }
            "download","duplicate" -> addButton(t("फाइल चुनें","Choose file")) {
                val i=Intent(Intent.ACTION_OPEN_DOCUMENT).apply{type="*/*";addCategory(Intent.CATEGORY_OPENABLE)}
                safeStart(i)
            }
            "theft" -> addButton(t("Google Find Hub खोलें","Open Google Find Hub")) {
                safeStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://android.com/find")))
            }
            "audio","video" -> addText(t("इस बिल्ड में रिकॉर्डिंग अभी चालू नहीं है। आपकी अनुमति और Android privacy notification के बिना रिकॉर्डिंग नहीं होगी।","Recording is not active in this build. No recording will occur without your permission and Android privacy notification."),14f)
        }
        addButton(t("वापस","Back")) { showDashboard() }
    }
    private fun openPackageOrMarket(pkg:String) {
        val launch=packageManager.getLaunchIntentForPackage(pkg)
        if(launch!=null) safeStart(launch) else safeStart(Intent(Intent.ACTION_VIEW,Uri.parse("market://details?id=$pkg")))
    }
    private fun safeStart(intent:Intent) {
        try { startActivity(intent) } catch(e:Exception) { toast(t("यह विकल्प इस फोन पर उपलब्ध नहीं है।","This option is not available on this phone.")) }
    }
    private fun matchWrap()=LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT)
    private fun toast(message:String)=Toast.makeText(this,message,Toast.LENGTH_LONG).show()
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
