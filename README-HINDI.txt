Smart Automation Hub - Development Build 0.4

इस branch में हिंदी/English चयन, Android Keystore से सुरक्षित स्थानीय लॉगिन (लॉगिन सत्र फोन पर याद रखा जाता है) और 8 फीचर्स का डैशबोर्ड है।

फीचर्स और उनकी वास्तविक स्थिति:
1. Movie Download Manager + Download Protection: सीधे HTTP/HTTPS media URL को Android DownloadManager में भेजता है; URL/filename validation, APK/EXE जैसे executable extensions पर रोक, HTTP लिंक पर चेतावनी और डाउनलोड से पहले पुष्टि। DRM या लॉगिन-सुरक्षित वीडियो डाउनलोड नहीं करता।
2. Duplicate File Cleaner: उपयोगकर्ता द्वारा चुनी गई फाइलों का SHA-256 मिलान; हटाने से पहले पुष्टि जरूरी है।
3. Audio Recording: स्पष्ट Start/Stop, माइक्रोफोन अनुमति, foreground service/notification और ऐप के निजी Recordings फोल्डर में सेव।
4. Video Recording: Camera2 + MediaRecorder, कैमरा/माइक्रोफोन अनुमति, foreground service/notification और ऐप के निजी Recordings फोल्डर में सेव।
5. Anti-Theft: Google Find Hub shortcut और user-approved Device Admin के जरिए फोन को लॉक करने का विकल्प। फोन ऑफलाइन/बंद होने पर खोज की गारंटी नहीं।
6. Ad Blocker: उपयोगकर्ता की VPN अनुमति से स्थानीय DNS filtering VPN चालू करता है। यह कुछ ad/tracker domains ब्लॉक करता है; DoH/DoT, hard-coded IP और सभी YouTube/Instagram विज्ञापन ब्लॉक नहीं कर सकता।
7. Multi-Window: Android के Recents/Split-screen फीचर का उपयोग; OEM और ऐप समर्थन पर निर्भर।
8. Gmail Smart Cleaner: Gmail API integration code मौजूद है। Google खाते से gmail.modify अनुमति लेकर Promotions category के अधिकतम 50 संदेश दिखाता है। उपयोगकर्ता संदेश चुनता है और दूसरी पुष्टि के बाद ही चुने संदेश Trash में भेजे जाते हैं; स्थायी deletion नहीं किया जाता।

Gmail setup:
- Gmail API Google Cloud project में enabled होना चाहिए।
- OAuth Android client का package name com.smartautomationhub और SHA-1 installed APK ke signing certificate से match होना चाहिए।
- Google OAuth consent screen में उपयोगकर्ता का Google account Test User के रूप में होना चाहिए जब app Testing mode में हो।
- GitHub Actions के हर ephemeral debug build में debug signing certificate बदल सकता है। नया APK बनाते समय SHA-1 बदलने की समस्या से बचने के लिए persistent release keystore configure करना बाकी है। Keystore/password को repository में commit न करें; GitHub Actions secrets इस्तेमाल करें।
- Android OAuth client ID app में hard-code नहीं की जाती; Android authorization package name + signing certificate से client पहचानता है।

महत्वपूर्ण सीमाएँ / टेस्ट:
- GitHub Actions build सफल होना फोन पर runtime test के बराबर नहीं है।
- Gmail login, Gmail API listing/trash, recording, VPN, duplicate-file delete, download और Oppo K13 Turbo पर सभी फीचर्स का एक साथ वास्तविक device test बाकी है।
- Gmail scope gmail.modify संवेदनशील अनुमति है; Google account की अनुमति के बिना ईमेल नहीं पढ़े/बदले जाएंगे।
- फोन बंद हो या network उपलब्ध न हो तो Find Hub tracking संभव नहीं।
- Android camera/microphone privacy indicators और foreground notifications recording के दौरान दिखेंगे।
