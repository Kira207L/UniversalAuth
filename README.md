# UniversalAuth • Astra

فتح شاشة القفل بكاميرا أندرويد الأمامية باستخدام Xposed أو LSPosed. يعمل التحقق محليًا. لا يوفّر مصادقة للتطبيقات أو المدفوعات، ولا يملك قياس عمق بالأشعة تحت الحمراء. قد تنجح هجمات العرض بالفيديو أو الأقنعة. احتفظ برمز قفل قوي واستخدم قفل النظام للبيانات الحساسة.

## التثبيت والتجربة

1. ثبّت وحدة UniversalAuth ثم FaceUnlock من **نفس البناء والتوقيع**. تتطلب نسخة 1.11 تحديث التطبيقين معًا. لا تستبدل نسخة موقعة بمفتاح آخر دون مراعاة أن إلغاء التثبيت يمسح البيانات المحلية.
2. فعّل الوحدة لـ SystemUI في LSPosed وأعد التشغيل. افتح الجهاز برمز القفل، ثم فعّل خدمة إمكانية الوصول الخاصة بـ FaceUnlock واسمح للتطبيق بالكاميرا. وحدة Xposed لا تحتاج إلى كاميرا.
3. أكّد قفل الجهاز. انظر للأمام لتسجيل مرجع تلقائي ثم اتبع الأقواس الأربعة. انتظر تحوّل كل قوس للأخضر. البيانات المحفوظة قوالب مشفرة بمفتاح Android Keystore. أعد التسجيل للاستفادة من فحوص الزوايا إذا كنت تستخدم إصدارًا أقدم.
4. افتح شاشة اختبار التعرّف، انظر للكاميرا وارمش مرة واحدة ثم افتح عينيك. راجع مرحلة التحقق ونتيجة مكافحة التزييف. أعد التجربة على شاشة القفل.
5. اختر من محاولة إلى خمس محاولات من قسم الأمان والأداء. الافتراضي ثلاث جلسات. عند بلوغ الحد يتوقف المسح حتى يفتح المستخدم الجهاز بالطريقة المعتادة. غياب الوجه وحده لا يستهلك محاولة.

يتبع النتوء موضع القطع الذي يبلّغ عنه النظام. عند غياب هذه البيانات اختر حافة الكاميرا في الوضع الطبيعي للجهاز. يفترض التطبيق أن الكاميرا في منتصف تلك الحافة.

## Building Astra

Use JDK 17, Android SDK 35, build tools 34.0.0 and the Gradle wrapper. The declared minimum is API 29. SystemUI internals vary across ROMs. Check the target ROM on real hardware before relying on this experimental module.

```sh
bash gradlew :faceunlock-backend:prepareModels
python3 tools/validate_models.py faceunlock-backend/build/generated/astraModels
bash gradlew :faceunlock-backend:testDebugUnitTest :faceunlock:testDebugUnitTest :universalauth-xposed:testDebugUnitTest
bash gradlew :faceunlock:assembleDebug :universalauth-xposed:assembleDebug
```

Build outputs are in each application module’s `build/outputs/apk/debug/`. Debug builds are for testing. Protect the signing key and use a dedicated release key for distribution. Fresh CI runners may generate different debug keys.

The first build fetches the pinned npm distribution `face-liveness-recognition@1.2.1`. Gradle checks SHA-256 for the archive and both weights, then extracts only the two model files. The cache is under `GRADLE_USER_HOME/astra`. License notices are bundled in `assets/licenses`. The app has no internet permission.

| Asset | Model | Input | Output |
| --- | --- | --- | --- |
| face_recognition.tflite | MobileFaceNet | RGB float32 NHWC 112×112, (x−127.5)/128 | 192 features |
| minifasnet.tflite | MiniFASNetV2 | BGR float32 NCHW 80×80, 0–255 | Three probabilities, live at index 1 |

A single camera session checks face count, image quality, identity, a bilateral blink, estimated facial geometry and neural presentation attack detection. Matching needs consecutive accepted frames. Missing or invalid models disable verification. The app sends a short-lived, user-bound request protected by a signature permission. SystemUI checks lock state and biometric policy before handling it. An unconfirmed request does not trigger success feedback.

## Device acceptance checks

- Check off-centre cutouts and all four rotations, small screens, large text, low light and interrupted enrollment. Cancelling re-enrollment should retain the previous templates.
- In the diagnostic screen and on the lockscreen, test the enrolled user and a different consenting user. Verify rejection of still prints, screen photos and video replays. Stop using the module if any attack succeeds.
- Test the selected failure limit, screen-off cancellation, reboot, lockdown and normal system unlock. Check both swipe and direct modes.
- Measure cold and warm end-to-end unlock times and false rejection rates on each device. JVM tests cannot validate camera behavior or presentation attack resistance.

## Credits
Thanks to:

- the PixelExperience devs for writing the core UI and face unlock logic code.
- The LsPosed/EdXposed devs and rovo89 for Xposed.
- topjohnwu for Magisk.
- Google for AOSP.
