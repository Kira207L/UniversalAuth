# UniversalAuth • Astra

فتح شاشة القفل بكاميرا أندرويد الأمامية باستخدام Xposed أو LSPosed. يعمل التحقق محليًا. لا يوفّر مصادقة للتطبيقات أو المدفوعات، ولا يملك قياس عمق بالأشعة تحت الحمراء. قد تنجح هجمات العرض بالفيديو أو الأقنعة. احتفظ برمز قفل قوي واستخدم قفل النظام للبيانات الحساسة.

## التثبيت والتجربة

1. حدّث وحدة UniversalAuth وFaceUnlock معًا إلى **1.12.0** من نفس البناء والتوقيع. اختر ملفًا واحدًا من حزم FaceUnlock. يمكن تثبيت كل ملف APK مباشرة. إلغاء تثبيت التطبيق يحذف بياناته المحلية.
2. فعّل الوحدة لـ SystemUI في LSPosed وأعد التشغيل. افتح الجهاز برمز القفل، ثم فعّل خدمة إمكانية الوصول الخاصة بـ FaceUnlock واسمح للتطبيق بالكاميرا. لا تحتاج الوحدة إلى إذن الكاميرا.
3. أكّد قفل الجهاز وأمسك التابلت في وضعك المعتاد. ينشئ التطبيق مرجعًا أماميًا تلقائيًا ثم يسجّل أربع زوايا. حرّك رأسك قليلًا في أيٍّ من الاتجاهات الأربعة وثبّت الوضع لحظة. كل قوس أخضر يعني قبول لقطة. عند انتهاء المهلة، أعد المحاولة من نفس الشاشة. يبقى التسجيل القديم حتى اكتمال الحفظ المشفّر الجديد.
4. جرّب «اختبار التعرّف» في الإعدادات. تظل مطابقة الهوية وفتح العينين وكشف التزييف والتحقق عبر عدة إطارات مطلوبة. **اشتراط الرمش متوقف افتراضيًا**. فعّله لإضافة حماية من الصور الثابتة. لا يتعلّم التطبيق عينات إضافية إلا مع الرمش وتفعيل التعلّم التكيّفي، ويتوقف التعلّم في مستوى الأمان الأقصى.
5. اختر من محاولة إلى خمس محاولات ومن ٣ أو ٥ أو ٨ ثوانٍ للمحاولة. الافتراضي ثلاث محاولات وخمس ثوانٍ. غياب الوجه وحده لا يستهلك محاولة. عند بلوغ الحد يتوقف المسح حتى فتح الجهاز بالطريقة المعتادة.
6. أوقف «الدخول مباشرة بعد التعرّف» لانتظار السحب على شاشة القفل. يحتاج هذا الوضع إلى دعم SystemUI للتحقق بالوجه. إذا تعذّر استخدامه يبقى القفل ولا يتحوّل التطبيق تلقائيًا إلى الدخول المباشر.

يتبع المؤشر موضع القطع في الشاشة. عند غياب القطع يعتمد على طراز الجهاز. في Tab A7 يفترض منتصف الحافة الطويلة اليمنى في الوضع الرأسي الطبيعي أو العلوية في الوضع الأفقي الطبيعي. إذا اختلفت بيانات الروم، اختر حافة العدسة كما تراها الآن وسيُحفظ الاختيار مع الدوران.

## What 1.12 changes

CameraX binds the preview and analysis to one active scan. The analyzer takes the latest frame, respects row and pixel strides, and applies CameraX rotation once. If frames or the visible preview stall, the controller retries once before offering a manual retry. The recognition engine stays warm between scans. The geometry estimator processes a face-centred 256-pixel crop. The speed row includes camera start time and stops at the recognition decision, before the SystemUI response.

The neural live-score floor is at least 0.70 without a blink. This is an experimental operating point. It has no measured attack acceptance rate on the SM-T505N. Monocular landmark geometry is an estimate, and video replay, prints or masks can still succeed. Google documents [Pixel 8's biometric capabilities](https://blog.google/products/pixel/google-pixel-8-pro/). Android defines [biometric security measurement](https://source.android.com/docs/security/features/biometric/measure), including spoof testing and secure processing. This project has no Class 3 certification. For the orientation and frontal-eye limitations see [ML Kit face detection concepts](https://developers.google.com/ml-kit/vision/face-detection/face-detection-concepts).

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
- Test the selected failure limit, screen-off cancellation, reboot, lockdown and normal system unlock. Check both swipe and direct modes.
- Measure cold and warm end-to-end unlock times and false rejection rates on each device. JVM tests cannot validate camera behavior or presentation attack resistance.

## Credits
Thanks to:

- the PixelExperience devs for writing the core UI and face unlock logic code.
- The LsPosed/EdXposed devs and rovo89 for Xposed.
- topjohnwu for Magisk.
- Google for AOSP.
