# UniversalAuth • Astra

فتح شاشة القفل بكاميرا أندرويد الأمامية باستخدام Xposed أو LSPosed. يعمل التحقق محليًا. لا يوفّر مصادقة للتطبيقات أو المدفوعات، ولا يملك قياس عمق بالأشعة تحت الحمراء. قد تنجح هجمات العرض بالفيديو أو الأقنعة. احتفظ برمز قفل قوي واستخدم قفل النظام للبيانات الحساسة.

## التثبيت والتجربة

1. حدّث وحدة UniversalAuth وFaceUnlock معًا إلى **1.13.0** من نفس البناء والتوقيع. اختر ملفًا واحدًا من حزم FaceUnlock. يمكن تثبيت كل ملف APK مباشرة. إلغاء تثبيت التطبيق يحذف بياناته المحلية.
2. فعّل الوحدة لـ SystemUI في LSPosed وأعد التشغيل. افتح الجهاز برمز القفل، ثم فعّل خدمة إمكانية الوصول الخاصة بـ FaceUnlock واسمح للتطبيق بالكاميرا. لا تحتاج الوحدة إلى إذن الكاميرا.
3. أكّد قفل الجهاز وأمسك التابلت في وضعك المعتاد. ينشئ التطبيق مرجعًا أماميًا تلقائيًا ثم يسجّل أربع زوايا. حرّك رأسك قليلًا في أيٍّ من الاتجاهات الأربعة وثبّت الوضع لحظة. كل قوس أخضر يعني قبول لقطة. عند انتهاء المهلة، أعد المحاولة من نفس الشاشة. يبقى التسجيل القديم حتى اكتمال الحفظ المشفّر الجديد.
4. جرّب «اختبار التعرّف» في الإعدادات. تظل مطابقة الهوية وفتح العينين وكشف التزييف والتحقق عبر عدة إطارات مطلوبة. **اشتراط الرمش متوقف افتراضيًا**. فعّله لإضافة حماية من الصور الثابتة. لا يتعلّم التطبيق عينات إضافية إلا مع الرمش وتفعيل التعلّم التكيّفي، ويتوقف التعلّم في مستوى الأمان الأقصى.
5. اختر من محاولة إلى خمس محاولات ومن ٣ أو ٥ أو ٨ ثوانٍ للمحاولة. الافتراضي ثلاث محاولات وخمس ثوانٍ. غياب الوجه وحده لا يستهلك محاولة. عند بلوغ الحد يتوقف المسح حتى فتح الجهاز بالطريقة المعتادة.
6. أوقف «الدخول مباشرة بعد التعرّف» لو أردت التأكيد بالسحب. عند التعرّف تتوقف الكاميرا ويظهر شريط «تم التعرّف • اسحب لأعلى» أسفل الشاشة. **ابدأ السحب من الشريط نفسه خلال خمس ثوانٍ**. يظل الجهاز مقفلًا إلى أن تسحب. السحب من أي مكان آخر يخضع لواجهة الروم وقد يُظهر لوحة إدخال الرمز. إطفاء الشاشة أو انتهاء المهلة يلغي التأكيد.
7. بعد كل إعادة تشغيل، افتح الجهاز أول مرة برمز النظام. يتوقف المسح أيضًا عند مرور ٤٥ دقيقة منذ آخر فتح مسجّل للجهاز إلى أن تفتحه بالطريقة المعتادة. تغيير الساعة أو إغلاق الخدمة لا يمدّد المهلة. إذا لم ترصد الخدمة أول فتح، فقد تحتاج إلى إدخال الرمز مرة إضافية.

يتبع المؤشر موضع القطع في الشاشة. عند غياب القطع يعتمد على طراز الجهاز. في Tab A7 يفترض منتصف الحافة الطويلة اليمنى في الوضع الرأسي الطبيعي أو العلوية في الوضع الأفقي الطبيعي. إذا اختلفت بيانات الروم، اختر حافة العدسة كما تراها الآن وسيُحفظ الاختيار مع الدوران.

## ما تغيّر في 1.13

- كان مسار السحب يقبل ردّ النظام حتى عندما تظل شاشة القفل مغلقة. الآن يستخدم التأكيد بالسحب نفس طلب الدخول المباشر، مع فحص جديد لحالة القفل وسياسة النظام وصلاحية الطلب. لا يصدر صوت النجاح ولا يتحرك القفل للفتح حتى يؤكد أندرويد زوال القفل.
- قد يبقى وجهك مستقيمًا بينما الشاشة مثبتة على اتجاه آخر. يبدأ الكاشف بآخر اتجاه ناجح في الجلسة، ويجرّب اتجاهًا ثانيًا فقط إذا غاب الوجه أو بدا مائلًا بشدة. يختبر الاتجاهات الأربعة عبر الإطارات ويصحّح الميل داخل الصورة. تغيير الاتجاه يقطع سلسلة المطابقة السابقة. لا يعاد تدوير صورة مرفوضة للبحث عن درجة هوية أعلى.
- أثناء استقرار التعريض، يحدّد المحرّك اتجاه الوجه ويتفادى بعض تحويلات الألوان المكلفة. تُجهّز مدخلات النموذج دفعة واحدة. يقيس صف السرعة الوقت من بدء تشغيل الكاميرا إلى قرار المطابقة، دون مهلة السحب أو استجابة النظام.
- يرفض المحرّك تكرار نفس توقيت الالتقاط. يقارن كل إطار مقبول بالأول والسابق. إذا اقتربت درجة الهوية أو الحيوية من الحد الأدنى أثناء المطابقة بدون رمش، يطلب إطارًا إضافيًا حتى أربعة إطارات. عند غياب أي نموذج يتوقف التحقّق.
- لا تكفي قراءة صفر من حسّاس الضوء لتشغيل الإضاءة. يتطلب المسار السريع قراءتين داكنتين متقاربتين من الكاميرا. في الحالات الأخرى يستخدم المحرّك وسيط ثلاث قراءات بعد استقرار التعريض، ويتحقق من سطوع الوجه عندما يتوفر.
- يتقدم وسط القوس من الحافة أولًا ثم يتبعه الجانبان. عند الانكماش يرجع الجانبان أولًا. تُحسب الحركة بالزمن مع خطوات صغيرة بين الإطارات. يبقى معدل العرض الفعلي محدودًا بالشاشة.

## ما الذي تعنيه Class 3؟

تؤكد [Google لجهازي Pixel 8 وPixel 8 Pro](https://blog.google/products/pixel/google-pixel-8-pro/) حصول فتح القفل بالوجه على أعلى تصنيف أندرويد. لا يثبت هذا الإعلان استخدام تقدير العمق من بيانات Dual Pixel أو قياس النبض من الفيديو. لا يفترض التطبيق توافر أيٍّ منهما على التابلت.

تتطلب [وثيقة توافق Android 16، الفقرة 7.3.10](https://source.android.com/docs/compatibility/16/android-16-cdd) حماية مسار الكاميرا من التلاعب وعزل المطابقة ودعمًا عتاديًا لمخزن المفاتيح. تفرّق [اختبارات أندرويد](https://source.android.com/docs/security/features/biometric/measure) بين القبول الخاطئ لشخص عشوائي وقبول هجمات التزييف. رقم ١ من ٥٠ ألفًا يخص الأول فقط. يتطلب التصنيف أيضًا قياس قبول هجمات العرض بأنواعها وفق بروتوكول اختبار محدد.

يولّد Astra المفاتيح الجديدة داخل Android Keystore ويحتفظ بمفاتيح النسخ السابقة. تظل إطارات الكاميرا والمطابقة داخل عملية التطبيق، ويمكن لبرامج ذات صلاحيات مرتفعة التأثير فيها. لا يتحقق هنا [العزل المطلوب لفتح الوجه في أندرويد](https://source.android.com/docs/security/features/biometric/face-authentication). حدّ النموذج من دون رمش هو 0.70 على الأقل، وهو درجة تجريبية لا تعطي احتمالًا لنجاح هجوم. لا نملك قياسات مقاومة التزييف على SM-T505N أو اعتماد Class 3.

للتفاصيل التقنية راجع [دوران إطارات CameraX](https://developer.android.com/media/camera/camerax/orientation-rotation) و[محاور الوجه وحدود تصنيف العينين في ML Kit](https://developers.google.com/ml-kit/vision/face-detection/face-detection-concepts).

## Building Astra

Use JDK 17, Android SDK 35, build tools 34.0.0 and the Gradle wrapper. The declared minimum is API 29. SystemUI internals vary across ROMs. Check the target ROM on real hardware before relying on this experimental module.

```sh
bash gradlew :faceunlock-backend:prepareModels
python3 tools/validate_models.py faceunlock-backend/build/generated/astraModels
bash gradlew :faceunlock-backend:testDebugUnitTest :faceunlock:testDebugUnitTest :universalauth-xposed:testDebugUnitTest
bash gradlew :faceunlock:assembleDebug :universalauth-xposed:assembleDebug
# Optional standalone ARM APKs, one for each ABI
bash gradlew -PastraArm :faceunlock:assembleRelease :universalauth-xposed:assembleRelease
```

Build outputs are in each application module’s `build/outputs/apk/debug/`. The release task writes unsigned APKs under `build/outputs/apk/release/`. Sign both apps with the same key. Debug builds are for testing. Protect the signing key and use a dedicated release key for distribution. Fresh CI runners may generate different debug keys.

The first build fetches the pinned npm distribution `face-liveness-recognition@1.2.1`. Gradle checks SHA-256 for the archive and both weights, then extracts only the two model files. The cache is under `GRADLE_USER_HOME/astra`. License notices are bundled in `assets/licenses`. The app has no internet permission.

| Asset | Model | Input | Output |
| --- | --- | --- | --- |
| face_recognition.tflite | MobileFaceNet | RGB float32 NHWC 112×112, (x−127.5)/128 | 192 features |
| minifasnet.tflite | MiniFASNetV2 | BGR float32 NCHW 80×80, 0–255 | Three probabilities, live at index 1 |

A single camera session checks face count, image quality, identity, both eyes open, an optional bilateral blink, estimated facial geometry and neural presentation attack detection. Matching needs consecutive accepted frames. Missing or invalid models disable verification. The app sends a short-lived, user-bound request protected by a signature permission. SystemUI checks lock state and biometric policy before handling it. An unconfirmed request does not trigger success feedback.

## Motion preview

The desktop renderer uses the same paths and spring model as the overlay. The animation is an approximation of two outcomes with simulated timings.

```sh
bash tools/preview/render.sh /tmp/astra-preview
java -Djava.awt.headless=true -cp /tmp/astra-preview/classes MotionPreview | ffmpeg -f rawvideo -pix_fmt bgr24 -s 1080x480 -r 60 -i - -c:v libx264 -pix_fmt yuv420p /tmp/astra-preview/motion.mp4
```

## Device acceptance checks

- Check off-centre cutouts and all four rotations, small screens, large text, low light and interrupted enrollment. Cancelling re-enrollment should retain the previous templates.
- In the diagnostic screen and on the lockscreen, test the enrolled user and a different consenting user. Verify rejection of still prints, screen photos and video replays. Stop using the module if any attack succeeds.
- After a reboot, check that no scan starts until primary unlock. Repeat after 45 minutes since the last unlock, including a service restart. Check lockdown, the selected failure limit and normal system unlock.
- In swipe mode, check expiry, a tap, a horizontal drag, screen-off and a swipe starting on the prompt. Only the last should request dismissal. Verify that no success feedback plays if SystemUI keeps the device locked. Repeat in direct mode.
- Lock display rotation in each of the four orientations and rotate the tablet relative to the face. Check the diagnostic correction and acceptance separately. Also try a covered light sensor in a bright room, followed by a dark room.
- Measure cold and warm end-to-end unlock times and false rejection rates on each device. JVM tests cannot validate camera behavior or presentation attack resistance.

## Credits
Thanks to:

- the PixelExperience devs for writing the core UI and face unlock logic code.
- The LsPosed/EdXposed devs and rovo89 for Xposed.
- topjohnwu for Magisk.
- Google for AOSP.
