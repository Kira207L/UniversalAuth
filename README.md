# UniversalAuth • Astra

فتح شاشة القفل بكاميرا أندرويد الأمامية باستخدام Xposed أو LSPosed. يعمل التحقق محليًا. لا يوفّر مصادقة للتطبيقات أو المدفوعات، ولا يملك قياس عمق بالأشعة تحت الحمراء. قد تنجح هجمات العرض بالفيديو أو الأقنعة. احتفظ برمز قفل قوي واستخدم قفل النظام للبيانات الحساسة.

## التثبيت والتجربة

1. حدّث وحدة UniversalAuth وFaceUnlock معًا إلى **1.15.0** من نفس البناء والتوقيع. اختر ملفًا واحدًا من حزم FaceUnlock. يمكن تثبيت كل ملف APK مباشرة. إلغاء تثبيت التطبيق يحذف بياناته المحلية.
2. فعّل الوحدة لـ SystemUI في LSPosed وأعد التشغيل. افتح الجهاز برمز القفل، ثم فعّل خدمة إمكانية الوصول الخاصة بـ FaceUnlock واسمح للتطبيق بالكاميرا. لا تحتاج الوحدة إلى إذن الكاميرا.
3. أكّد قفل الجهاز وأمسك التابلت في وضعك المعتاد. ينشئ التطبيق مرجعًا أماميًا تلقائيًا ثم يسجّل أربع زوايا. حرّك رأسك قليلًا في أيٍّ من الاتجاهات الأربعة وثبّت الوضع لحظة. كل قوس أخضر يعني قبول لقطة. عند انتهاء المهلة، أعد المحاولة من نفس الشاشة. يبقى التسجيل القديم حتى اكتمال الحفظ المشفّر الجديد.
4. جرّب «اختبار التعرّف» في الإعدادات. تظل مطابقة الهوية وفتح العينين وكشف التزييف والتحقق عبر عدة إطارات مطلوبة. **اشتراط الرمش متوقف افتراضيًا**. فعّله لإضافة حماية من الصور الثابتة. لا يتعلّم التطبيق عينات إضافية إلا مع الرمش وتفعيل التعلّم التكيّفي، ويتوقف التعلّم في مستوى الأمان الأقصى.
5. اختر من محاولة إلى خمس محاولات ومن ٣ أو ٥ أو ٨ ثوانٍ للمحاولة. الافتراضي ثلاث محاولات وخمس ثوانٍ. غياب الوجه وحده لا يستهلك محاولة. عند بلوغ الحد يتوقف المسح حتى فتح الجهاز بالطريقة المعتادة.
6. أوقف «الدخول مباشرة بعد التعرّف» للتأكيد بالسحب. بعد المطابقة تتوقف الكاميرا ويتناقص قوس حول القفل في الكبسولة. اسحب لأعلى من اللمعة فوق شريط التنقّل خلال خمس ثوانٍ. تنتهي صلاحية المطابقة عند انقضاء المهلة أو إطفاء الشاشة. يبقى الجهاز مقفلًا حتى السحب وتأكيد أندرويد. تظل إيماءات النظام وأيقونة قفله تحت تحكّم أندرويد. إذا فتحت الجهاز بطريقة أخرى، يتراجع التطبيق ويترك السحب للنظام.
7. خيار «طلب رمز القفل بعد إعادة التشغيل» مفعّل افتراضيًا. ينتظر التطبيق رصد فتح الجهاز في دورة التشغيل الحالية. إيقافه يسمح بالاعتماد على أن أندرويد فتح حساب المستخدم بالفعل إذا لم ترصد الخدمة الفتح الأول، ويحسب المهلة حينئذ من بدء التشغيل. تظل قواعد أندرويد سارية في الحالتين. بعد ٤٥ دقيقة من آخر فتح مسجّل يتوقف المسح إلى أن تفتح الجهاز بالطريقة المعتادة.
8. اضغط على «زمن التعرّف» لمعرفة دقة الصورة الواردة وآخر توقيت لوصولها والمطابقة واستجابة النظام وأول رسم لحركة الفتح وأطول فاصل بين تحديثات الحركة. تعرض الصفحة الفترات المتاحة فقط. القياسات في الذاكرة لآخر إيقاظ، والفاصل يقيس توقيت استدعاء الرسم. قد تعرض الشاشة إطارًا في وقت لاحق.
9. اضغط على «مصادقة النظام • Class 3» لمعرفة توافر وسيلة بيومترية قوية واختبارها في نافذة النظام على أندرويد 11 والأحدث. قد تكون الوسيلة بصمة إصبع. اختبار النظام مستقل عن فتح الوجه في Astra.

يتبع المؤشر موضع القطع في الشاشة. عند غياب القطع يعتمد على طراز الجهاز. في Tab A7 يفترض منتصف الحافة الطويلة اليمنى في الوضع الرأسي الطبيعي أو العلوية في الوضع الأفقي الطبيعي. إذا اختلفت بيانات الروم، اختر حافة العدسة كما تراها الآن وسيُحفظ الاختيار مع الدوران.

## ما تغيّر في 1.15

- يبدأ طلب الفتح فور اكتمال المطابقة في وضع الدخول المباشر، قبل إنهاء اتصال الكاميرا. ينتظر التطبيق قبول الطلب وتغيّر [حالة قفل الجهاز](https://developer.android.com/reference/android/app/KeyguardManager#isDeviceLocked())، ويبدأ تحريك ذراع القفل دون انتظار اختفاء واجهة النظام أو مؤقّت إضافي. يُلغى الطلب المعلّق في التطبيق إذا لم يصل التأكيد خلال ثانيتين.
- في وضع التأكيد بالسحب تظهر حركة تنفّس وقوس يتناقص على مدار خمس ثوانٍ دون سهم. لا تُمنح ثقة مؤقتة للنظام. تقيّد [وثيقة أندرويد 17، الفقرة 9.11.1](https://source.android.com/docs/compatibility/17/android-17-cdd) صلاحيات وكلاء الثقة على الأجهزة الشخصية، وتفرض شروطًا خاصة لوجود جهاز ثانٍ قريب عند استخدام الثقة القابلة للتجديد.
- يقرأ التطبيق [خصائص الكاميرا الأمامية](https://developer.android.com/reference/android/hardware/camera2/CameraCharacteristics) من الروم. يختار دقّة تحليل تصل إلى 800×600 للمسح و1280×960 للتسجيل وفق أزمنة الإطارات المعلنة، مع ضبط تلقائي مستمر للبؤرة إن دعمته العدسة. يطلب 640×480 عند غياب بيانات مناسبة أو إعادة المحاولة. قد يختار CameraX دقّة أخرى حسب تيارات الصور المدعومة. يستبعد التطبيق الإطارات المكرّرة، ويتحقق من عمر الصورة عند استلامها إذا كان توقيت الكاميرا قابلًا للمقارنة بساعة النظام.
- يُحسب لون كل مجموعة بكسلات تشترك في بيانات اللون معًا. بعد اجتياز إطار سابق للفحوص، يمكن حساب هندسة الوجه بالتوازي مع مطابقة الإطار التالي. لا يغيّر التطبيق ملامح الوجه أو يضيف تفاصيل اصطناعية إلى مدخلات كشف التزييف.

### فحوص التزييف وحدودها

- أثناء المسح يتحقق المحرّك من المسافة النسبية لطرف الأنف عن مستوى الخدين والجبهة والذقن، ويقارن بروز الأنف بقالب التسجيل الأصلي الأقرب. يفحص تكرار خطوط لونية دقيقة بالاتجاه والدورية نفسيهما على الخدّين كإشارة محتملة لتصوير شاشة. هذه فحوص رفض إضافية، وتظل مطابقة الهوية والتحقق من العينين والنموذج العصبي وفحص عدة إطارات مطلوبة.
- يستنتج [ML Kit](https://developers.google.com/ml-kit/vision/face-mesh-detection/concepts) إحداثيات العمق النسبي من صورة مسطحة. قد يستنتج شكلًا مقنعًا من صورة مطبوعة وقد لا تُظهر بعض الشاشات خطوطًا ملونة. لا تمثل اختبارات الأنماط الاصطناعية قياسًا لمقاومة هجمات العرض الحقيقية.

### التوافق مع جهاز SM-T505N

يسرد [دليل LineageOS لجهاز gta4l](https://wiki.lineageos.org/devices/gta4l/) طراز SM-T505N ضمن أجهزة Galaxy Tab A7 10.4 LTE المدعومة على LineageOS 24.0 وAndroid 17. يسجّل الدليل معالج Snapdragon 662 ومعمارية ARM64 وذاكرة 3 جيجابايت وشاشة 2000 × 1200 وكاميرا أمامية 5 ميجابكسل. راجع أيضًا [دعم سامسونج لعائلة الجهاز](https://www.samsung.com/uk/support/model/SM-T505NZAAEUA/) و[شرح أندرويد لحالة القفل](https://developer.android.com/reference/android/app/KeyguardManager) و[توقيت رسم الإطارات](https://developer.android.com/topic/performance/issues/render). يحتاج تكامل SystemUI والرسم إلى تجربة على الروم الفعلي.

## ما الذي تعنيه Class 3؟

تؤكد [Google لجهازي Pixel 8 وPixel 8 Pro](https://blog.google/products/pixel/google-pixel-8-pro/) حصول فتح القفل بالوجه على أعلى تصنيف أندرويد. لا يثبت هذا الإعلان استخدام تقدير العمق من بيانات Dual Pixel أو قياس النبض من الفيديو. لا يفترض التطبيق توافر أيٍّ منهما على التابلت.

تتطلب [وثيقة توافق Android 17، الفقرة 7.3.10](https://source.android.com/docs/compatibility/17/android-17-cdd) حماية مسار الكاميرا من التلاعب وعزل المطابقة ودعمًا عتاديًا لمخزن المفاتيح. تفرّق [اختبارات أندرويد](https://source.android.com/docs/security/features/biometric/measure) بين القبول الخاطئ لشخص عشوائي وقبول هجمات التزييف. رقم ١ من ٥٠ ألفًا يخص الأول فقط. يتطلب التصنيف أيضًا قياس قبول هجمات العرض بأنواعها وفق بروتوكول اختبار محدد.

يولّد Astra المفاتيح الجديدة داخل Android Keystore ويحتفظ بمفاتيح النسخ السابقة. تظل إطارات الكاميرا والمطابقة داخل عملية التطبيق، ويمكن لبرامج ذات صلاحيات مرتفعة التأثير فيها. لا يتحقق هنا [العزل المطلوب لفتح الوجه في أندرويد](https://source.android.com/docs/security/features/biometric/face-authentication). حدّ النموذج من دون رمش هو 0.70 على الأقل، وهو درجة تجريبية لا تعطي احتمالًا لنجاح هجوم. لا نملك قياسات مقاومة التزييف على SM-T505N أو اعتماد Class 3.

يعرض التطبيق نتيجة [BiometricManager](https://developer.android.com/reference/android/hardware/biometrics/BiometricManager) لطلب BIOMETRIC_STRONG فقط. لا تستطيع وحدة Magisk توفير العزل العتادي المطلوب بمجرد تغيير التصنيف المعلن.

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
- In swipe mode, check expiry, a tap, a horizontal drag, screen-off and an upward swipe from the highlight above the navigation bar within five seconds. Only the last should request dismissal. Verify that no success feedback plays if SystemUI keeps the device locked. Repeat in direct mode. Verify the app yields if another system authenticator unlocks while awaiting a swipe.
- Lock display rotation in each of the four orientations and rotate the tablet relative to the face. Check the diagnostic correction and acceptance separately. Also try a covered light sensor in a bright room, followed by a dark room.
- On SM-T505N, repeat rapid screen-off/on cycles, including during a swipe and a success animation. Test both early wake settings. Check for duplicate scans, stale results and loss of the indicator. In the timing row compare camera startup, matching, system response, first lock draw after system confirmation and animation callback gaps in bright and dark rooms.
- Measure cold and warm end-to-end unlock times and false rejection rates on each device. JVM tests cannot validate camera behavior or presentation attack resistance.

## Credits
Thanks to:

- the PixelExperience devs for writing the core UI and face unlock logic code.
- The LsPosed/EdXposed devs and rovo89 for Xposed.
- topjohnwu for Magisk.
- Google for AOSP.
