Smart Automation Hub - Development Build 0.3

इस शाखा में हिंदी/English चयन, स्थानीय सुरक्षित लॉगिन और 8 फीचर्स का डैशबोर्ड है।

जुड़ी हुई सुविधाएँ:
1. Download Manager: सीधे HTTP/HTTPS URL को Android DownloadManager में भेजता है। DRM या लॉगिन-सुरक्षित वीडियो डाउनलोड नहीं करता।
2. Duplicate File Cleaner: उपयोगकर्ता द्वारा चुनी गई फाइलों का SHA-256 मिलान; डिलीट से पहले दो बार पुष्टि।
3. Audio Recording: स्पष्ट Start/Stop, RECORD_AUDIO अनुमति, foreground service/notification और ऐप के निजी Recordings फोल्डर में सेव।
4. Video Recording: Camera2 + MediaRecorder, कैमरा/माइक्रोफोन अनुमति, foreground camera/microphone service/notification और ऐप के निजी Recordings फोल्डर में सेव।
5. Anti-Theft: Google Find Hub shortcut और user-approved Device Admin के जरिए फोन को तुरंत लॉक करने का विकल्प।
6. Ad Blocker: उपयोगकर्ता की VPN अनुमति से स्थानीय DNS filtering VPN चालू करता है; कुछ चुने हुए ad/tracker domains पर NXDOMAIN देता है। यह केवल IPv4 UDP DNS को filter करता है; DoH/DoT, hard-coded IP, in-app first-party ads और YouTube/Instagram के सभी विज्ञापन इससे block नहीं होते।
7. Multi-Window: Android के Recents/Split-screen फीचर का उपयोग; OEM और ऐप समर्थन पर निर्भर।
8. Gmail Smart Cleaner: Gmail Promotions review link उपलब्ध है। Gmail API OAuth integration के लिए Google Cloud OAuth Android client ID, package/signing SHA-1 और user consent अभी configure करना बाकी है; अभी app Gmail messages list/move/delete API calls नहीं करता।

जरूरी सीमाएँ और टेस्ट:
- YouTube/Instagram के सभी विज्ञापन हटाने की गारंटी नहीं।
- Gmail API के लिए Google Cloud OAuth Android client ID, app package/signing SHA-1 और उपयोगकर्ता की अनुमति चाहिए।
- फोन पूरी तरह बंद हो और Find Hub/ऑफलाइन नेटवर्क उपलब्ध न हो तो tracking संभव नहीं।
- रिकॉर्डिंग में Android के camera/microphone privacy indicators और foreground notification अपेक्षित हैं।
- Duplicate Cleaner केवल उपयोगकर्ता द्वारा चुनी गई फाइलों को स्कैन करता है और हटाने से पहले पुष्टि लेता है।
- GitHub Actions build सफल होना runtime/device test के बराबर नहीं है। Oppo K13 Turbo पर वास्तविक परीक्षण अभी बाकी है।
