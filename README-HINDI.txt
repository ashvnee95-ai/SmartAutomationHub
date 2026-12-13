Smart Automation Hub - Development Build 0.5

इस अपडेट में हिंदी/English चयन, Android Keystore से सुरक्षित स्थानीय लॉगिन और Ad Blocker मुख्य डैशबोर्ड फीचर है।

Ad Blocker:
- उपयोगकर्ता की अनुमति से Android Local VPN के जरिए DNS ad/tracker filtering।
- Screen ON और Screen OFF दोनों स्थितियों में filtering जारी रहती है।
- Screen OFF पर अनावश्यक CPU/नेटवर्क काम घटाने के लिए 60 सेकंड DNS response cache, 24 घंटे का remote blocklist refresh interval और throttled statistics writes।
- कोई polling loop या अतिरिक्त wake lock नहीं रखा गया है; packet reader incoming DNS traffic के इंतजार में block रहता है।
- यह कुछ ad/tracker domains ब्लॉक करता है; DoH/DoT, hard-coded IP और सभी YouTube/Instagram विज्ञापन ब्लॉक नहीं कर सकता।
- VPN notification Android की जरूरत के अनुसार दिखाई देती है।

इस संस्करण से Gmail Smart Cleaner और Multi-Window/Recent Apps feature हटाए गए हैं। उनके dashboard entries, Android manifest registrations, source files और accessibility XML हटा दिए गए हैं।

अन्य ऐप क्षमताएँ/स्रोत:
- Movie Download Manager + Download Protection: सीधे HTTP/HTTPS media URL को Android DownloadManager में भेजता है; executable extensions पर रोक और डाउनलोड से पहले पुष्टि।
- Duplicate File Cleaner: उपयोगकर्ता द्वारा चुनी गई फाइलों का SHA-256 मिलान; हटाने से पहले पुष्टि।
- Audio/Video Recording: स्पष्ट Start/Stop, आवश्यक permissions, foreground service/notification और Android privacy indicators।
- Anti-Theft: Google Find Hub shortcut और user-approved Device Admin से फोन लॉक करने का विकल्प।

महत्वपूर्ण सीमाएँ / टेस्ट:
- GitHub Actions build सफल होना फोन पर runtime test के बराबर नहीं है।
- Ad Blocker का वास्तविक battery/network व्यवहार Oppo K13 Turbo पर मापकर जाँचना बाकी है।
- DNS filtering browser/app के सभी प्रकार के विज्ञापन रोकने की गारंटी नहीं देती।
- फोन बंद हो या network उपलब्ध न हो तो Find Hub tracking संभव नहीं।
- Recording के दौरान Android camera/microphone privacy indicators और foreground notifications दिखाई देंगे।
