# خطة إعادة بناء UniversalAuth - فرع Opus

## المرحلة 1: الإصلاحات الحرجة (الآن)
- ✅ تضمين face_recognition.tflite (24MB)
- ⚠️ minifasnet.tflite مفقود → بناء نظام PAD محسّن متعدد الطبقات:
  * 3D depth validation (Dual-pixel simulation via Face Mesh)
  * Skin texture sharpness + chroma std (محسّن)
  * Multi-frame consistency check
  * Micro-motion detection بين الإطارات
  * rPPG-inspired color variation (pulse detection simulation)
- توحيد نظام الإعدادات (PrefKeys + Prefs + XML)
- إصلاح منطق احتساب الوضعيات في التسجيل
- إصلاح الشاشة السوداء بعد فشل التسجيل

## المرحلة 2: التسجيل والسرعة
- 4 وضعيات فقط (يمين، يسار، فوق، تحت)
- معاينة أكبر وأوضح
- تحسين سرعة الاكتشاف
- الرمش كخيار اختياري

## المرحلة 3: الكبسولة والواجهة
- موضع الكبسولة عند الكاميرا الفعلية
- حركة spring physics (شد وارتداد)
- رمز القفل المتحرك
- Material Design 3

## المرحلة 4: البناء والاختبار
- Commit → Push → GitHub Actions → APK
- التثبيت والاختبار على SM-T505N

## ملاحظة عن الأمان
النظام بدون minifasnet **ليس Class 3 كامل** حسب معايير Android،
لكنه سيكون أقوى بكثير من face unlock العادي عبر التحقق متعدد الطبقات.
للوصول لـ Class 3 الكامل: يلزم العثور على نموذج anti-spoofing صحيح لاحقاً.
