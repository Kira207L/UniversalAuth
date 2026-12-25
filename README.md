# UniversalAuth • Astra

فتح شاشة القفل بكاميرا أندرويد الأمامية باستخدام Xposed أو LSPosed. يعمل التحقق محليًا. لا يوفّر مصادقة للتطبيقات أو المدفوعات، ولا يملك قياس عمق بالأشعة تحت الحمراء. قد تنجح هجمات العرض بالفيديو أو الأقنعة. احتفظ برمز قفل قوي واستخدم قفل النظام للبيانات الحساسة.

## التثبيت والتجربة

1. حدّث وحدة UniversalAuth وFaceUnlock معًا إلى **1.20.0** من نفس البناء والتوقيع. اختر ملفًا واحدًا من حزم FaceUnlock. يمكن تثبيت كل ملف APK مباشرة. إلغاء تثبيت التطبيق يحذف بياناته المحلية.
2. فعّل الوحدة لـ SystemUI في LSPosed وأعد التشغيل. افتح الجهاز برمز القفل، ثم فعّل خدمة إمكانية الوصول الخاصة بـ FaceUnlock واسمح للتطبيق بالكاميرا. لا تحتاج الوحدة إلى إذن الكاميرا.
3. أكّد قفل الجهاز وأمسك التابلت في وضعك المعتاد. ينشئ التطبيق مرجعًا أماميًا تلقائيًا ثم يسجّل أربع زوايا. حرّك رأسك قليلًا في أيٍّ من الاتجاهات الأربعة وثبّت الوضع لحظة. كل قوس أخضر يعني قبول لقطة. عند انتهاء المهلة، أعد المحاولة من نفس الشاشة. يبقى التسجيل القديم حتى اكتمال الحفظ المشفّر الجديد.
4. جرّب «اختبار التعرّف» في الإعدادات. تظل مطابقة الهوية وفتح العينين وكشف التزييف والتحقق عبر عدة إطارات مطلوبة. **اشتراط الرمش متوقف افتراضيًا**. فعّله لإضافة حماية من الصور الثابتة. لا يتعلّم التطبيق عينات إضافية إلا مع الرمش وتفعيل التعلّم التكيّفي، ويتوقف التعلّم في مستوى الأمان الأقصى.
5. اختر من محاولة إلى خمس محاولات ومن ٣ أو ٥ أو ٨ ثوانٍ للمحاولة. الافتراضي ثلاث محاولات وخمس ثوانٍ. غياب الوجه وحده لا يستهلك محاولة. عند بلوغ الحد يتوقف المسح حتى فتح الجهاز بالطريقة المعتادة.
6. فعّل «الدخول مباشرة بعد التعرّف» للفتح التلقائي. عند إيقافه تبقى شاشة القفل لقراءة الإشعارات. بعد قبول المطابقة تنتهي حركة الكبسولة وتختفي. اسحب الشاشة لأعلى كالمعتاد خلال خمس ثوانٍ من المطابقة. إذا تعذّر رصد سحبة النظام وكان «زر السحب بعد التعرّف» مفعّلًا، يظهر الزر مع حلقة بيضاء بالوقت المتبقي. ابدأ السحبة من الزر وارفع إصبعك. ينتهي الطلب عند إطفاء الشاشة أو انقضاء المهلة.
7. «طلب رمز القفل بعد إعادة التشغيل» مفعّل افتراضيًا. ينتظر التطبيق رصد فتح الجهاز في دورة التشغيل الحالية. لا يلغي إيقاف الخيار حماية أندرويد بعد إعادة التشغيل. يبدأ حدّ ٤٥ دقيقة عند قفل الجهاز، ويشمل السكون ولا يشمل الوقت الذي تقضيه والجهاز مفتوح. إضاءة الشاشة وحدها لا تصفّر المدّة. كل فتح مؤكد قبل انتهائها ينهي الفترة، ويبدأ الحساب من جديد عند القفل التالي. بعد انتهاء المدّة افتح الجهاز برمز القفل أو النمط أو كلمة المرور.
8. اضغط على «زمن التعرّف» لقراءة تفاصيل آخر إيقاظ. يعرض التقرير دقة الصور وعدد الإطارات المحللة وتصحيح الدوران وطلب ضبط التعريض إن حدث وآخر مرحلة وصل إليها المسح عند الإخفاق. يقيس أيضًا زمن أول صورة والمطابقة واستجابة النظام وأول رسم لحركة الفتح وأطول فاصل بين تحديثات الحركة. تقرير آخر إيقاظ في الذاكرة فقط. توقيت الرسم لا يقيس وقت عرض الإطار فعليًا.

9. اضغط على «مصادقة النظام • Class 3» لمعرفة توافر وسيلة بيومترية قوية واختبارها في نافذة النظام على أندرويد 11 والأحدث. قد تكون الوسيلة بصمة إصبع. اختبار النظام مستقل عن فتح الوجه في Astra.

يتبع المؤشر موضع القطع في الشاشة. عند غياب القطع يعتمد على طراز الجهاز. في Tab A7 يفترض منتصف الحافة الطويلة اليمنى في الوضع الرأسي الطبيعي أو العلوية في الوضع الأفقي الطبيعي. إذا اختلفت بيانات الروم، اختر حافة العدسة كما تراها الآن وسيُحفظ الاختيار مع الدوران.

## ما تغيّر في 1.20

- يطلب وضع السحب الانتظار صراحةً، ويغادر مسار الانتظار قبل تنفيذ الدخول المباشر. يُلغى الطلب عند إطفاء الشاشة أو فتح الجهاز. تُصفّر أيضًا حالة الإيقاظ السابقة. لا تُكتب أي حالة ثقة في النظام ولا يُرسل نجاح مصادقة نيابةً عنه.
- تبحث الوحدة عن مؤشّر السحب في الحقول الموروثة وخصائص Java وKotlin. على Android 14 والأحدث يشارك التطبيق هوية المرسل مع SystemUI عبر [BroadcastOptions](https://developer.android.com/reference/android/app/BroadcastOptions#setShareIdentityEnabled(boolean)). إذا تعذّر العثور على الحزمة يجب أن يؤكد أندرويد الاسم ومعرّف المستخدم للتطبيق معًا. يظل إذن التوقيع والتحقّق من هوية مرسل الإيماءة مطلوبين. يُرفض أي تعارض.
- تظهر الحلقة البيضاء مع زر السحب الاحتياطي فقط. إذا تعذّر رصد السحب وعرض الزر معًا تنتهي المحاولة ولا تستبدل رسالة انتهاء المهلة سبب الفشل. يميّز التقرير بين تعطيل الزر، وغياب إثبات الهوية، وتعارضها، وغياب دعم الإصدار الجديد في الوحدة المحمّلة.

## سلوك التطبيق والحماية

- يتابع التطبيق والوحدة فترة القفل بساعة أندرويد الرتيبة. يحفظ التطبيق بداية القفل ورقم دورة التشغيل. يراقب الانتقال الفعلي عبر [DeviceLockedStateListener](https://developer.android.com/reference/android/app/KeyguardManager.DeviceLockedStateListener) عندما يمنح أندرويد الإذن للمضيف. عند غياب الإشعار أثناء السكون يستخدم أول إطفاء للشاشة كحدّ احتياطي عند تأكيد القفل. قد يسبق ذلك القفل الفعلي بمقدار تأخير القفل المحدد في الروم. إغلاق الخدمة لا يُعامل كقفل جديد.
- بعد انتهاء المهلة على Android 15 والأحدث يشترط التطبيق فتحًا فعليًا ووقتًا حديثًا للرمز من [getLastAuthenticationTime](https://developer.android.com/reference/android/hardware/biometrics/BiometricManager#getLastAuthenticationTime(int)) مع DEVICE_CREDENTIAL. إذا لم يُبلّغ الروم عن وقت الرمز يبقى المسح متوقفًا. بعد فتح الجهاز، افتح «زمن التعرّف» واضغط «تأكيد رمز الجهاز» لاستخدام نافذة أندرويد الرسمية. لا يقبل هذا الإجراء بصمةً ولا يطلب فتح شاشة القفل. في الأنظمة الأقدم يتأكد التطبيق من فتح الجهاز ولا يستطيع تمييز طريقة الفتح بالواجهة نفسها.
- في «حركة القفل في الكبسولة» اختر كلاسيكية 1.14 أو نبضة 1.15. تعرض المعاينة نفس الكبسولة داخل الإعدادات دون تشغيل الكاميرا أو طلب الفتح. عند توافر سحبة النظام، يشير فتح القفل في الكبسولة إلى قبول المطابقة وانتظار السحب. في الدخول المباشر وعند استخدام الزر الاحتياطي يبدأ الفتح في الكبسولة عند قبول الانتقال من واجهة النظام. يبقى الصوت والاهتزاز بعد تأكيد أندرويد الفتح. إعداد «انتقال شاشة القفل» مستقل عن رسم الكبسولة.
- ترصد الوحدة إشارة السحب من واجهة النظام عند توفرها. تتحقق أيضًا من تقدم الحركة المعلن أثناء المهلة على الرومات التي لا ترسل استدعاء التحديث. يظل مؤشر الكاميرا غير قابل للمس. عند غياب إشارة النظام وتفعيل زر السحب تظهر نافذة صغيرة بحجم الزر بعد موافقة الوحدة، وتُقبل سحبة واحدة لأعلى تبدأ عليه بإصبع واحد. لا يُلتقط أي لمس خارجه. تتصل النافذة بالوحدة عبر قناة Messenger تخص هذه المطابقة. تعيد الوحدة فحص هوية المرسل والمستخدم وصلاحية المطابقة وسياسة القفل. لا يُقبل طلب تأكيد منفرد أو متأخر.
- إذا فتح أندرويد الجهاز بالفعل وظلت شاشة القفل ظاهرة، ينتهي طلب التطبيق ويختفي أي زر أو عدّاد. تظل السحبة وإعادة القفل تحت تحكّم أندرويد. لا تعيد Astra قفل جهاز فتحه النظام بوسيلة أخرى. تنتهي نتيجة Astra مرة واحدة ولا تنتقل إلى الإيقاظ التالي. لا تُقرأ لمسات المستخدم أو إدخال الرمز.
- لا يتيح [requestDismissKeyguard](https://developer.android.com/reference/android/app/KeyguardManager#requestDismissKeyguard(android.app.Activity,%20android.app.KeyguardManager.KeyguardDismissCallback)) منح ثقة نظام مؤقتة مع إبقاء الشاشة للسحب. تُقيّد [وثيقة توافق Android 17، الفقرة 9.11.1](https://source.android.com/docs/compatibility/17/android-17-cdd) استخدام وكلاء الثقة على الأجهزة الشخصية. لذلك تظل المطابقة صالحة للسحب خمس ثوانٍ، وقد يظل رمز قفل النظام مغلقًا خلالها.
- يستعمل المسح آخر اتجاه نجح مؤخرًا كأولوية للبحث لمدة دقيقتين، ثم يفحص الاتجاهات الأخرى عند الحاجة. لا يعيد استخدام أيّ مطابقة. يحفظ التسجيل الجديد زاويتي الرأس الطبيعيتين مع إحصاءات القالب المشفّر، ويستخدم الفرق عنهما لاختيار مرجع الزاوية. التسجيلات السابقة تظل صالحة بقيمها القديمة. توضح [وثائق ML Kit](https://developers.google.com/ml-kit/vision/face-detection/face-detection-concepts) أن تقدير فتح العينين موثوق في وضع أمامي محدود، لذلك لا يُتجاهل هذا الفحص مع الزوايا الصعبة.
- يطلب التطبيق ضبط التعريض على منطقة الوجه المعتمة عندما تدعمها الكاميرا، ويستعين بإضاءة الشاشة عند تأكيد ضعف الإضاءة عبر عينتين وحساس الضوء. يُجرى تقدير هندسة الوجه بالتوازي مع مطابقة الهوية على إطارات ملائمة. تبقى صور الكاميرا الأصلية وفحوص الهوية والحيوية وتعدد الإطارات أساس القرار.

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

A single camera session checks face count, image quality, identity, both eyes open, an optional bilateral blink, estimated facial geometry and neural presentation attack detection. Matching needs consecutive accepted frames. Missing or invalid models disable verification. The app sends a short-lived, user-bound request protected by a signature permission. SystemUI checks lock state and biometric policy before handling it. The animation starts when SystemUI accepts the transition. Sound and vibration wait for actual device unlock.

## Motion preview

The desktop renderer uses the same geometry, springs and UnlockMotion timeline as the overlay. These are simulated outcomes. Use MotionPreview side, MotionPreview side 15 or MotionPreview swipe with a 480x1080 frame size for the two right-edge styles or the five-second ring. The desktop simulation shows the moving capsule only.

```sh
bash tools/preview/render.sh /tmp/astra-preview
java -Djava.awt.headless=true -cp /tmp/astra-preview/classes MotionPreview | ffmpeg -f rawvideo -pix_fmt bgr24 -s 1080x480 -r 60 -i - -c:v libx264 -pix_fmt yuv420p /tmp/astra-preview/motion.mp4
```

## Device acceptance checks

- Check off-centre cutouts and all four rotations, small screens, large text, low light and interrupted enrollment. Cancelling re-enrollment should retain the previous templates.
- In the diagnostic screen and on the lockscreen, test the enrolled user and a different consenting user. Verify rejection of still prints, screen photos and video replays. Stop using the module if any attack succeeds.
- After reboot check the first credential requirement. Use the device unlocked for more than 45 minutes, lock briefly and confirm scanning still works. Repeat after a successful face unlock. Then keep the device locked for 45 minutes, waking it without unlocking, including a service restart. Confirm a primary credential is required to resume. Check the ROM's delayed lock behavior, lockdown and the failure limit.
- Disable direct entry. On a compatible ROM, check that the capsule opens once and retracts after approval, with notifications still visible and no button or countdown. Swipe during the animation and again on a separate wake after the capsule disappears. Each should submit a single request within five seconds of matching. Without a swipe, Keyguard must stay visible.
- On a ROM without a native swipe signal, check that the optional button and white ring appear only after approval. Swipe up from the button and release. Repeat with a tap, horizontal drag, cancelled gesture, screen-off, user change and expired timer. None of those should submit a dismissal. A stale channel or a different sender UID must never confirm. Compare the gesture source in the timing report. Disable the button and verify the report retains the refusal reason. The system may still require credentials.
- If Android itself unlocks while Keyguard is still showing, verify the control and ring are gone and Astra sends no dismissal. A second lock must require a fresh match. Run SwipeCallbackTest on Android to verify the callback can be read with the framework class loader.
- Re-enable direct entry. Verify a denied request never opens the glyph. Compare the first opening frame, actual unlock confirmation and home transition on high-speed video. Check that sound and haptics require confirmation.
- Lock display rotation in each of the four orientations and rotate the tablet relative to the face. Check the diagnostic correction and acceptance separately. Also try a covered light sensor in a bright room, followed by a dark room.
- On SM-T505N, repeat rapid screen-off/on cycles, including during a scan and a success animation. Test both early wake settings. Check for duplicate scans, stale results and loss of the indicator. In the timing row compare camera startup, matching, system response, first opening draw after transition acceptance and animation callback gaps in bright and dark rooms.
- Measure cold and warm end-to-end unlock times and false rejection rates on each device. JVM tests cannot validate camera behavior or presentation attack resistance.

## Credits
Thanks to:

- the PixelExperience devs for writing the core UI and face unlock logic code.
- The LsPosed/EdXposed devs and rovo89 for Xposed.
- topjohnwu for Magisk.
- Google for AOSP.
