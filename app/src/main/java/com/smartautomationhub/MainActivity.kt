package com.smartautomationhub

import android.app.Activity
import android.Manifest
import android.content.pm.PackageManager
import android.app.admin.DevicePolicyManager
import android.content.ComponentName
import android.app.AlertDialog
import android.app.DownloadManager
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.database.Cursor
import android.os.Environment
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
        if (prefs.getBoolean("language_chosen", false)) {
            if (prefs.getBoolean("logged_in", false) && SecureCredentialStore.hasAccount(this)) {
                sessionToken = UUID.randomUUID().toString()
                showDashboard()
            } else routeToAuth()
        } else showLanguagePicker()
    }

    private fun t(hi: String, en: String): String = if (language == "hi") hi else en
    private fun routeToAuth() {
        if (SecureCredentialStore.hasAccount(this)) showLogin() else showRegister()
    }
    private fun showLanguagePicker() {
        baseScreen("Smart Automation Hub")
        addText(t("अपनी भाषा चुनें","Choose your language"), 20f)
        addButton("हिंदी") { saveLanguage("hi"); if (sessionToken != null) showDashboard() else routeToAuth() }
        addButton("English") { saveLanguage("en"); if (sessionToken != null) showDashboard() else routeToAuth() }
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
            setPadding(16, 16, 16, 16)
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
            try { SecureCredentialStore.create(this,u,p); sessionToken=UUID.randomUUID().toString(); prefs.edit().putBoolean("logged_in", true).apply(); showDashboard() }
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
                sessionToken=UUID.randomUUID().toString(); prefs.edit().putBoolean("logged_in", true).apply(); showDashboard()
            } else toast(t("यूज़रनेम या पासवर्ड गलत है","Incorrect username or password")) }
            catch(e:Exception){toast(t("सुरक्षित लॉगिन में समस्या आई।","Secure login error."))}
        }
        addText(t("पासवर्ड रिकवरी अभी उपलब्ध नहीं है। ऐप डेटा हटाने पर स्थानीय अकाउंट रीसेट होगा।","Password recovery is not available yet. Clearing app data resets the local account."),12f)
        addButton(t("भाषा बदलें","Change language")) { showLanguagePicker() }
    }
    private data class Feature(val id:String,val hi:String,val en:String,val detailHi:String,val detailEn:String)
    private val features = listOf(
        Feature("gmail","Gmail Cleaner","Gmail Cleaner","Promotions ईमेल चुनें, सभी चुनें और पुष्टि के बाद हमेशा के लिए डिलीट करें।","Select Promotions emails, select all, and permanently delete after confirmation."),
        Feature("multi","Multi-Window","Multi-Window","एक बार Accessibility अनुमति दें, फिर Recent Apps सीधे खोलें।","Enable Accessibility once, then open Recent Apps directly."),
        Feature("ads","Ad Blocker","Ad Blocker","अनुमति लेकर DNS VPN से चुने हुए विज्ञापन और tracker domains ब्लॉक करें।","With your consent, use DNS VPN filtering to block selected ad and tracker domains.")
    )

    private fun showDashboard() {
        if(sessionToken==null){showLogin();return}
        baseScreen("Smart Hub")
        addText(t("आपके 3 जरूरी टूल","Your 3 essential tools"),14f,true)
        addButton(t("भाषा बदलें / Settings","Change language / Settings")) { showLanguagePicker() }
        features.forEach { f ->
            val card=LinearLayout(this).apply {
                orientation=LinearLayout.VERTICAL; setPadding(16,12,16,12); setBackgroundColor(0xFFFFFFFF.toInt()); elevation=2f
                isClickable=true; isFocusable=true; setOnClickListener { openFeature(f) }
            }
            card.addView(TextView(this).apply { text=if(language=="hi") f.hi else f.en; textSize=16f; setTextColor(0xFF111827.toInt()) })
            card.addView(TextView(this).apply { text=t("खोलने के लिए टैप करें","Tap to open"); textSize=12f; setTextColor(0xFF526174.toInt()) })
            root.addView(card,LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT,ViewGroup.LayoutParams.WRAP_CONTENT).apply{bottomMargin=8})
        }
        addButton(t("लॉगआउट","Sign out")) { sessionToken=null; prefs.edit().remove("logged_in").apply(); showLogin() }
        addText(t("यह स्थानीय लॉगिन है; ऑनलाइन/क्लाउड अकाउंट नहीं। जिन फीचर्स के आगे सेटअप बाकी है, उन्हें अभी पूर्ण सुविधा न समझें।","This is local authentication, not a cloud account. Features marked as not ready are not yet fully implemented."),12f)
    }
    private fun openFeature(f: Feature) {
        baseScreen(if(language=="hi") f.hi else f.en)
        addText(if(language=="hi") f.detailHi else f.detailEn)
        when(f.id) {
            "ads" -> {
                addText(t("मजबूत DNS सूची से विज्ञापन और tracker domains ब्लॉक होंगे। VPN notification हमेशा दिखेगा। YouTube/Instagram के सभी विज्ञापन या VPN/DNS bypass करने वाले विज्ञापन पूरी तरह नहीं रुक सकते।","A broader DNS list blocks ad and tracker domains. The VPN notification remains visible. Not all YouTube/Instagram ads or ads using VPN/DNS bypass can be blocked."),14f)
                val allowInput = field(t("Allowlist: जिन domains को चलने देना है","Allowlist: domains you want to allow"))
                val savedAllow = getSharedPreferences("hub_adblock", MODE_PRIVATE).getStringSet("allowlist", emptySet()) ?: emptySet()
                allowInput.setText(savedAllow.joinToString(", "))
                root.addView(allowInput, matchWrap())
                addButton(t("Allowlist सेव करें","Save allowlist")) {
                    val domains = allowInput.text.toString().split(',', '\n', ' ', '\t')
                        .map { it.trim().lowercase().removePrefix("*.").trim('.') }
                        .filter { it.length <= 253 && it.contains(".") && it.all { ch -> ch.isLetterOrDigit() || ch == '.' || ch == '-' } }
                        .toSet()
                    getSharedPreferences("hub_adblock", MODE_PRIVATE).edit().putStringSet("allowlist", domains).apply()
                    toast(t("Allowlist सेव हो गई। लागू करने के लिए Ad Blocker बंद करके दोबारा चालू करें।","Allowlist saved. Turn Ad Blocker off and on to apply it."))
                }
                val blockedCount = getSharedPreferences("hub_adblock_stats", MODE_PRIVATE).getInt("blocked_count", 0)
                addText(t("अब तक ब्लॉक हुए DNS अनुरोध: $blockedCount","DNS requests blocked so far: $blockedCount"),13f)
                addButton(t("DNS Ad Blocker चालू करें","Start DNS Ad Blocker")) { requestAdBlockVpn() }
                addButton(t("Ad Blocker बंद करें","Stop Ad Blocker")) { stopAdBlockVpn() }
                addText(t("ध्यान दें: Android का Private DNS चालू रहने पर कुछ फोन DNS फ़िल्टर को बायपास कर सकते हैं। जाँच के लिए Private DNS को Off करें; इससे DNS क्वेरी की एन्क्रिप्शन सुरक्षा कम हो सकती है। इसे अपनी समझ से ही बदलें। YouTube/Instagram के सभी विज्ञापन DNS से ब्लॉक नहीं हो सकते।","Note: Android Private DNS may bypass local DNS filtering on some phones. For diagnosis, set Private DNS to Off; this reduces DNS-query encryption. Change it only if you accept that trade-off. DNS filtering cannot block every YouTube/Instagram ad."),13f)
                addButton(t("Private DNS की सही सेटिंग खोलें","Open Private DNS settings")) {
                    try {
                        startActivity(Intent("android.settings.PRIVATE_DNS_SETTINGS"))
                    } catch (_: Exception) {
                        safeStart(Intent(Settings.ACTION_WIRELESS_SETTINGS))
                    }
                }
            }
            "multi" -> {
                addText(t("Recent Apps सीधे खोलने के लिए Android की Accessibility अनुमति एक बार चालू करनी होगी। अनुमति चालू होने के बाद नीचे का बटन Recent Apps खोलेगा।","Android Accessibility permission must be enabled once to open Recent Apps directly."),14f)
                addButton(t("Recent Apps खोलें","Open Recent Apps")) { openRecentApps() }
                addButton(t("Accessibility अनुमति सेट करें","Set up Accessibility permission")) {
                    try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
                    catch (_: Exception) { toast(t("Accessibility Settings नहीं खुलीं। फोन की Settings में Accessibility खोलें।","Could not open Accessibility Settings. Open Accessibility in phone Settings.")) }
                }
                addText(t("Recent Apps खुलने के बाद Smart Automation Hub कार्ड के मेन्यू से Split Screen चुनें और दूसरी ऐप चुनें। Split Screen उपलब्ध होना ColorOS और चुनी गई ऐप पर निर्भर है।","After Recent Apps opens, choose Split Screen from the Smart Automation Hub card menu and select the second app. Availability depends on ColorOS and the selected app."),13f)
            }
            "gmail" -> {
                addText(t("Google से Gmail अनुमति लेकर Promotions ईमेल दिखाएँ। चुने हुए संदेश पुष्टि के बाद हमेशा के लिए डिलीट होंगे।","Authorize Gmail access to review Promotions. Selected messages are permanently deleted after confirmation."),14f)
                addButton(t("Gmail से कनेक्ट करें / ईमेल देखें","Connect Gmail / Review emails")) {
                    safeStart(Intent(this, GmailCleanerActivity::class.java))
                }
            }
            "download" -> showDownloadForm()
            "duplicate" -> chooseFilesForDuplicateScan()
            "theft" -> {
                addText(t("Find Hub से अपना फोन खोजें। Device Admin चालू करने पर आप इस ऐप से भी फोन की स्क्रीन लॉक कर सकते हैं। Device Admin अनुमति केवल आपके स्पष्ट चयन के बाद सक्रिय होगी।","Use Find Hub to locate your phone. If you enable Device Admin, this app can also lock the screen. Device Admin is enabled only after your explicit approval."),14f)
                addButton(t("Google Find Hub खोलें","Open Google Find Hub")) { safeStart(Intent(Intent.ACTION_VIEW, Uri.parse("https://android.com/find"))) }
                addButton(t("फोन लॉक करने की अनुमति सेट करें","Set up phone lock permission")) { enableDeviceAdmin() }
                addButton(t("अभी फोन लॉक करें","Lock phone now")) { lockPhoneNow() }
            }
            "audio" -> {
                addText(t("रिकॉर्डिंग शुरू करने पर Android का माइक्रोफोन संकेत और स्थायी notification दिखेगा। फाइल ऐप के निजी Recordings फोल्डर में सेव होगी।","Starting recording shows Android microphone indicator and an ongoing notification. Files are saved in the app private Recordings folder."),14f)
                addButton(t("ऑडियो रिकॉर्डिंग शुरू करें","Start audio recording")) { startAudioRecording() }
                addButton(t("रिकॉर्डिंग बंद करें","Stop recording")) { stopAudioRecording() }
            }
            "video" -> {
                addText(t("रिकॉर्डिंग के दौरान Android कैमरा/माइक्रोफोन संकेत और स्थायी notification दिखेंगे। वीडियो ऐप के निजी Recordings फोल्डर में सेव होगा।","Android camera/microphone indicators and an ongoing notification remain visible while recording. Video is saved in the app private Recordings folder."),14f)
                addButton(t("वीडियो रिकॉर्डिंग शुरू करें","Start video recording")) { startVideoRecording() }
                addButton(t("वीडियो रिकॉर्डिंग बंद करें","Stop video recording")) { stopVideoRecording() }
            }
        }
        addButton(t("वापस","Back")) { showDashboard() }
    }




    private fun adminComponent() = ComponentName(this, HubDeviceAdminReceiver::class.java)

    private fun enableDeviceAdmin() {
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (manager.isAdminActive(adminComponent())) {
            toast(t("Device Admin पहले से चालू है।","Device Admin is already enabled.")); return
        }
        val intent = Intent(DevicePolicyManager.ACTION_ADD_DEVICE_ADMIN).apply {
            putExtra(DevicePolicyManager.EXTRA_DEVICE_ADMIN, adminComponent())
            putExtra(DevicePolicyManager.EXTRA_ADD_EXPLANATION, t("इस अनुमति से ऐप आपके अनुरोध पर फोन लॉक कर सकेगा।","This permission lets the app lock the phone when you request it."))
        }
        safeStart(intent)
    }

    private fun lockPhoneNow() {
        val manager = getSystemService(DEVICE_POLICY_SERVICE) as DevicePolicyManager
        if (!manager.isAdminActive(adminComponent())) {
            toast(t("पहले Device Admin अनुमति चालू करें।","Enable Device Admin permission first.")); return
        }
        try { manager.lockNow() }
        catch (_: Exception) { toast(t("फोन लॉक नहीं हो सका।","Could not lock the phone.")) }
    }


    private val VPN_PERMISSION_REQUEST = 7415

    private fun requestAdBlockVpn() {
        val consent = android.net.VpnService.prepare(this)
        if (consent != null) {
            @Suppress("DEPRECATION")
            startActivityForResult(consent, VPN_PERMISSION_REQUEST)
        } else startAdBlockVpnService()
    }

    private fun startAdBlockVpnService() {
        try {
            val intent = Intent(this, AdBlockVpnService::class.java).setAction(AdBlockVpnService.ACTION_START)
            if (android.os.Build.VERSION.SDK_INT >= 26) startForegroundService(intent) else startService(intent)
            toast(t("DNS Ad Blocker चालू हो रहा है।","Starting DNS Ad Blocker."))
        } catch (_: Exception) {
            toast(t("VPN शुरू नहीं हुआ। अनुमति और नेटवर्क जाँचें।","Could not start VPN. Check permission and network."))
        }
    }

    private fun stopAdBlockVpn() {
        try {
            startService(Intent(this, AdBlockVpnService::class.java).setAction(AdBlockVpnService.ACTION_STOP))
            toast(t("Ad Blocker बंद करने का अनुरोध भेजा।","Sent request to stop Ad Blocker."))
        } catch (_: Exception) {
            toast(t("Ad Blocker बंद नहीं हो सका।","Could not stop Ad Blocker."))
        }
    }

    private val VIDEO_PERMISSION_REQUEST = 7414
    private val NOTIFICATION_PERMISSION_REQUEST = 7416
    private var pendingRecordingAction: String? = null

    private fun ensureRecordingNotificationPermission(action: String): Boolean {
        if (android.os.Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            pendingRecordingAction = action
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), NOTIFICATION_PERMISSION_REQUEST)
            return false
        }
        return true
    }

    private fun startVideoRecording() {
        if (!ensureRecordingNotificationPermission("video")) return
        val needed = arrayOf(Manifest.permission.CAMERA, Manifest.permission.RECORD_AUDIO)
        val missing = needed.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) {
            requestPermissions(missing.toTypedArray(), VIDEO_PERMISSION_REQUEST)
            return
        }
        try {
            val intent = Intent(this, VideoRecordingService::class.java).setAction(VideoRecordingService.ACTION_START)
            startForegroundService(intent)
            toast(t("वीडियो रिकॉर्डिंग शुरू की जा रही है।","Starting video recording."))
        } catch (_: Exception) {
            toast(t("वीडियो शुरू नहीं हुआ। कैमरा/माइक्रोफोन अनुमति जाँचें।","Could not start video. Check camera/microphone permission."))
        }
    }

    private fun stopVideoRecording() {
        try {
            startService(Intent(this, VideoRecordingService::class.java).setAction(VideoRecordingService.ACTION_STOP))
            toast(t("वीडियो रिकॉर्डिंग बंद करने का अनुरोध भेजा।","Sent request to stop video recording."))
        } catch (_: Exception) {
            toast(t("वीडियो रिकॉर्डिंग बंद नहीं हो सकी।","Could not stop video recording."))
        }
    }

    private val AUDIO_PERMISSION_REQUEST = 7413

    private fun startAudioRecording() {
        if (!ensureRecordingNotificationPermission("audio")) return
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), AUDIO_PERMISSION_REQUEST)
            return
        }
        try {
            val intent = Intent(this, AudioRecordingService::class.java).setAction(AudioRecordingService.ACTION_START)
            startForegroundService(intent)
            toast(t("ऑडियो रिकॉर्डिंग शुरू की जा रही है।","Starting audio recording."))
        } catch (_: Exception) {
            toast(t("रिकॉर्डिंग शुरू नहीं हुई। अनुमति और notification सेटिंग जाँचें।","Could not start recording. Check permission and notification settings."))
        }
    }

    private fun stopAudioRecording() {
        try {
            val intent = Intent(this, AudioRecordingService::class.java).setAction(AudioRecordingService.ACTION_STOP)
            startService(intent)
            toast(t("रिकॉर्डिंग बंद करने का अनुरोध भेजा।","Sent request to stop recording."))
        } catch (_: Exception) {
            toast(t("रिकॉर्डिंग बंद नहीं हो सकी।","Could not stop recording."))
        }
    }

    @Deprecated("Permission callback")
    override fun onRequestPermissionsResult(requestCode: Int, permissions: Array<out String>, grantResults: IntArray) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == NOTIFICATION_PERMISSION_REQUEST) {
            val action = pendingRecordingAction
            pendingRecordingAction = null
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) {
                when (action) {
                    "audio" -> startAudioRecording()
                    "video" -> startVideoRecording()
                }
            } else {
                toast(t("रिकॉर्डिंग notification दिखाने के लिए अनुमति जरूरी है।","Notification permission is required to show the recording notification."))
            }
        } else if (requestCode == AUDIO_PERMISSION_REQUEST) {
            if (grantResults.isNotEmpty() && grantResults[0] == PackageManager.PERMISSION_GRANTED) startAudioRecording()
            else toast(t("माइक्रोफोन अनुमति के बिना रिकॉर्डिंग नहीं होगी।","Recording requires microphone permission."))
        } else if (requestCode == VIDEO_PERMISSION_REQUEST) {
            if (grantResults.isNotEmpty() && grantResults.all { it == PackageManager.PERMISSION_GRANTED }) startVideoRecording()
            else toast(t("कैमरा और माइक्रोफोन अनुमति के बिना वीडियो रिकॉर्डिंग नहीं होगी।","Video recording requires camera and microphone permissions."))
        }
    }

    private val PICK_DUPLICATES = 7412

    private fun showDownloadForm() {
        baseScreen(t("Movie Download Manager + Download Protection","Movie Download Manager + Download Protection"))
        addText(t("सीधा media/movie URL डालें। DRM/लॉगिन-सुरक्षित स्ट्रीम समर्थित नहीं हैं। केवल वही सामग्री डाउनलोड करें जिसे डाउनलोड करने का अधिकार आपके पास है।","Enter a direct media/movie URL. DRM/login-protected streams are not supported. Download only content you have the right to download."))
        val urlField = field(t("https://... डाउनलोड URL","https://... download URL"))
        root.addView(urlField, matchWrap())
        addButton(t("डाउनलोड शुरू करें","Start download")) {
            val raw = urlField.text.toString().trim()
            val uri = try { Uri.parse(raw) } catch (_: Exception) { null }
            if (uri == null || (uri.scheme != "https" && uri.scheme != "http") || uri.host.isNullOrBlank()) {
                toast(t("सही http/https URL डालें","Enter a valid http/https URL")); return@addButton
            }
            val rawName = uri.lastPathSegment ?: "hub_download"
            val safeName = rawName.replace(Regex("[^A-Za-z0-9._-]"), "_").take(120).ifBlank { "hub_download" }
            val extension = safeName.substringAfterLast('.', "").lowercase()
            val blockedExtensions = setOf("apk", "apks", "xapk", "exe", "msi", "bat", "cmd", "sh", "js", "jar", "dex")
            if (extension in blockedExtensions) {
                toast(t("सुरक्षा के लिए app/executable फाइल डाउनलोड रोक दी गई।","Download blocked for safety: app/executable files are not allowed."))
                return@addButton
            }
            val warning = if (uri.scheme == "http") t("यह लिंक encrypted नहीं है। फिर भी डाउनलोड जारी रखें?","This link is not encrypted. Continue anyway?") else t("फाइल: $safeName\\nडाउनलोड शुरू करें?","File: $safeName\\nStart download?")
            AlertDialog.Builder(this)
                .setTitle(t("Download Protection","Download Protection"))
                .setMessage(warning)
                .setNegativeButton(t("रद्द करें","Cancel"), null)
                .setPositiveButton(t("डाउनलोड करें","Download")) { _, _ ->
                    try {
                        val request = DownloadManager.Request(uri)
                            .setTitle(safeName)
                            .setDescription(t("Smart Automation Hub सुरक्षित डाउनलोड","Smart Automation Hub protected download"))
                            .setNotificationVisibility(DownloadManager.Request.VISIBILITY_VISIBLE_NOTIFY_COMPLETED)
                            .setAllowedOverMetered(true)
                            .setAllowedOverRoaming(false)
                            .setDestinationInExternalPublicDir(Environment.DIRECTORY_DOWNLOADS, safeName)
                        (getSystemService(DOWNLOAD_SERVICE) as DownloadManager).enqueue(request)
                        toast(t("डाउनलोड कतार में जोड़ दिया गया। Notification देखें।","Added to download queue. Check notifications."))
                    } catch (_: Exception) {
                        toast(t("डाउनलोड शुरू नहीं हुआ। URL और नेटवर्क जाँचें।","Download could not start. Check URL and network."))
                    }
                }.show()
        }
        addButton(t("वापस","Back")) { showDashboard() }
    }

    private fun chooseFilesForDuplicateScan() {
        val intent = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
            type = "*/*"
            addCategory(Intent.CATEGORY_OPENABLE)
            putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
        }
        try { startActivityForResult(intent, PICK_DUPLICATES) }
        catch (_: Exception) { toast(t("फाइल पिकर उपलब्ध नहीं है।","File picker is unavailable.")) }
    }

    @Deprecated("Legacy result callback for Android compatibility")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        if (requestCode == VPN_PERMISSION_REQUEST) {
            if (resultCode == RESULT_OK) startAdBlockVpnService()
            else toast(t("VPN अनुमति नहीं मिली। Ad Blocker चालू नहीं हुआ।","VPN permission was denied. Ad Blocker was not started."))
            return
        }
        if (requestCode != PICK_DUPLICATES || resultCode != RESULT_OK || data == null) return
        val uris = mutableListOf<Uri>()
        data.clipData?.let { clip -> for (i in 0 until clip.itemCount) uris.add(clip.getItemAt(i).uri) }
        if (uris.isEmpty()) data.data?.let { uris.add(it) }
        if (uris.size < 2) { toast(t("कम से कम 2 फाइलें चुनें।","Select at least 2 files.")); return }
        val groups = linkedMapOf<String, MutableList<Pair<Uri, String>>>()
        for (uri in uris) {
            try {
                val digest = MessageDigest.getInstance("SHA-256")
                contentResolver.openInputStream(uri)?.use { input ->
                    val buffer = ByteArray(65536)
                    while (true) {
                        val count = input.read(buffer)
                        if (count < 0) break
                        digest.update(buffer, 0, count)
                    }
                } ?: continue
                val hash = digest.digest().joinToString("") { "%02x".format(it) }
                groups.getOrPut(hash) { mutableListOf() }.add(uri to displayName(uri))
            } catch (_: Exception) { }
        }
        // Keep one original file in each matching group.
        val duplicates = groups.values.filter { it.size > 1 }.flatMap { it.drop(1) }
        if (duplicates.isEmpty()) {
            toast(t("चुनी गई फाइलों में डुप्लीकेट नहीं मिलीं।","No duplicates found in selected files.")); return
        }
        val checked = BooleanArray(duplicates.size)
        val labels = duplicates.map { it.second }.toTypedArray()
        AlertDialog.Builder(this)
            .setTitle(t("डुप्लीकेट फाइलें मिलीं","Duplicate files found"))
            .setMultiChoiceItems(labels, checked) { _, which, selected -> checked[which] = selected }
            .setPositiveButton(t("चुनी फाइलें हटाएँ","Delete selected")) { _, _ ->
                val selected = duplicates.filterIndexed { index, _ -> checked[index] }
                if (selected.isEmpty()) { toast(t("कोई फाइल नहीं चुनी।","No files selected.")); return@setPositiveButton }
                AlertDialog.Builder(this)
                    .setMessage(t(selected.size.toString() + " फाइलें हटाएँ? यह वापस नहीं हो सकता।","Delete " + selected.size + " files? This cannot be undone."))
                    .setNegativeButton(t("रद्द","Cancel"), null)
                    .setPositiveButton(t("हटाएँ","Delete")) { _, _ ->
                        var deleted = 0
                        selected.forEach { item ->
                            try { if (DocumentsContract.deleteDocument(contentResolver, item.first)) deleted++ } catch (_: Exception) { }
                        }
                        toast(t(deleted.toString() + " फाइलें हटाई गईं।","Deleted " + deleted + " files."))
                    }.show()
            }
            .setNegativeButton(t("रद्द","Cancel"), null)
            .show()
    }

    private fun displayName(uri: Uri): String {
        var name = uri.lastPathSegment ?: "File"
        var cursor: Cursor? = null
        try {
            cursor = contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
            if (cursor != null && cursor.moveToFirst()) name = cursor.getString(0) ?: name
        } catch (_: Exception) {
        } finally { cursor?.close() }
        return name
    }

    private fun openRecentApps() {
        val expected = ComponentName(this, RecentAppsAccessibilityService::class.java).flattenToString()
        val enabled = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?.split(':')?.any { it.equals(expected, ignoreCase = true) } == true
        if (!enabled) {
            toast(t("पहले Accessibility अनुमति चालू करें। फिर Recent Apps बटन सीधे काम करेगा।","Enable Accessibility permission first. Then the Recent Apps button works directly."))
            try { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            catch (_: Exception) { toast(t("फोन की Settings में Accessibility खोलें।","Open Accessibility in phone Settings.")) }
            return
        }
        val service = RecentAppsAccessibilityService.instance
        if (service?.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_RECENTS) != true) {
            toast(t("Recent Apps नहीं खुलीं। Accessibility सेवा को Settings में बंद करके फिर चालू करें।","Could not open Recent Apps. Toggle the Accessibility service off and on in Settings."))
        }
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
