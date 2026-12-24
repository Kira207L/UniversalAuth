package ax.nd.faceunlock

import android.content.Context
import android.content.Intent
import android.content.SharedPreferences
import android.content.pm.PackageManager
import android.content.res.ColorStateList
import android.hardware.biometrics.BiometricManager
import android.hardware.biometrics.BiometricPrompt
import android.os.CancellationSignal
import android.content.res.Configuration
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.provider.Settings
import android.view.ContextThemeWrapper
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import ax.nd.faceunlock.overlay.FaceUnlockOverlayView
import ax.nd.faceunlock.overlay.UnlockMotion
import ax.nd.faceunlock.overlay.SwipeControl
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.ContextCompat
import androidx.core.widget.NestedScrollView
import ax.nd.faceunlock.backend.SmartFaceEngine
import ax.nd.faceunlock.backend.core.SecurityProfile
import ax.nd.faceunlock.overlay.ChimePlayer
import ax.nd.faceunlock.overlay.CapsuleGeometry
import ax.nd.faceunlock.pref.Prefs
import ax.nd.faceunlock.service.LockscreenFaceAuthService
import ax.nd.faceunlock.service.FaceRuntime
import ax.nd.faceunlock.util.Util
import ax.nd.universalauth.xposed.common.XposedConstants
import com.google.android.material.switchmaterial.SwitchMaterial
import java.util.Locale

class MainActivity : AppCompatActivity() {
    private lateinit var smartPrefs: SharedPreferences
    private lateinit var sysPrefs: Prefs
    private lateinit var themedCtx: Context

    private lateinit var statusDot: View
    private lateinit var statusTitle: TextView
    private lateinit var statusSubtitle: TextView
    private lateinit var accessRowText: TextView
    private lateinit var enrollRowText: TextView
    private lateinit var testRowText: TextView
    private lateinit var removeRowText: TextView
    private lateinit var chimeValueText: TextView
    private lateinit var animValueText: TextView
    private lateinit var modelRowText: TextView
    private lateinit var securityValueText: TextView
    private lateinit var platformValue: TextView
    private var platformCheck: CancellationSignal? = null
    private lateinit var edgeValueText: TextView
    private lateinit var fillValueText: TextView
    private lateinit var perfValueText: TextView

    private var isDarkTheme = false
    private var appleBlue = 0
    private var appleRed = 0
    private var appleGreen = 0
    private var textPrimary = 0
    private var textSecondary = 0
    private var dividerColor = 0
    private var cardBgColor = 0
    private var pageBgColor = 0

    override fun onCreate(savedInstanceState: Bundle?) {
        isDarkTheme = (resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) == Configuration.UI_MODE_NIGHT_YES
        val baseTheme = if (isDarkTheme) {
            com.google.android.material.R.style.Theme_MaterialComponents_NoActionBar
        } else {
            com.google.android.material.R.style.Theme_MaterialComponents_Light_NoActionBar
        }
        theme.applyStyle(baseTheme, true)
        super.onCreate(savedInstanceState)

        themedCtx = ContextThemeWrapper(this, baseTheme)
        smartPrefs = getSharedPreferences(SmartFaceEngine.PREFS_NAME, Context.MODE_PRIVATE)
        sysPrefs = FaceApplication.getApp().prefs

        initApplePalette()
        window.statusBarColor = pageBgColor
        window.navigationBarColor = pageBgColor
        if (!isDarkTheme) {
            window.decorView.systemUiVisibility = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR
        }

        buildAppleSettingsScreen()
        checkAndAskForPermissions()
    }

    private fun initApplePalette() {
        if (isDarkTheme) {
            pageBgColor = Color.parseColor("#000000")
            cardBgColor = Color.parseColor("#1C1C1E")
            dividerColor = Color.parseColor("#2C2C2E")
            textPrimary = Color.parseColor("#FFFFFF")
            textSecondary = Color.parseColor("#8E8E93")
            appleBlue = Color.parseColor("#0A84FF")
            appleRed = Color.parseColor("#FF453A")
            appleGreen = Color.parseColor("#30D158")
        } else {
            pageBgColor = Color.parseColor("#F2F2F7")
            cardBgColor = Color.parseColor("#FFFFFF")
            dividerColor = Color.parseColor("#E5E5EA")
            textPrimary = Color.parseColor("#000000")
            textSecondary = Color.parseColor("#8E8E93")
            appleBlue = Color.parseColor("#007AFF")
            appleRed = Color.parseColor("#FF3B30")
            appleGreen = Color.parseColor("#34C759")
        }
    }

    private fun buildAppleSettingsScreen() {
        val scroll = NestedScrollView(themedCtx).apply {
            setBackgroundColor(pageBgColor)
            isFillViewport = true
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val root = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(24), dp(16), dp(40))
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        val headerBox = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(16), dp(6), dp(16), dp(22))
        }
        val glyphView = FaceIdEmblemView(themedCtx, appleBlue).apply {
            layoutParams = LinearLayout.LayoutParams(dp(56), dp(56))
        }
        headerBox.addView(glyphView)
        headerBox.addView(TextView(themedCtx).apply {
            text = "التعرّف على الوجه"
            textSize = 26f
            typeface = Typeface.create("sans-serif-medium", Typeface.BOLD)
            setTextColor(textPrimary)
            gravity = Gravity.CENTER
            setPadding(0, dp(12), 0, dp(4))
        })
        headerBox.addView(TextView(themedCtx).apply {
            text = "تحقّق محلي بالوجه"
            textSize = 14f
            setTextColor(textSecondary)
            gravity = Gravity.CENTER
        })
        root.addView(headerBox)

        val statusGroup = createInsetGroup()
        val statusRow = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }

        statusDot = View(themedCtx).apply {
            layoutParams = LinearLayout.LayoutParams(dp(10), dp(10)).apply { marginEnd = dp(12) }
        }

        val statusTexts = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        statusTitle = TextView(themedCtx).apply {
            textSize = 16f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(textPrimary)
        }
        statusSubtitle = TextView(themedCtx).apply {
            textSize = 13f
            setTextColor(textSecondary)
            setPadding(0, dp(2), 0, 0)
        }
        statusTexts.addView(statusTitle)
        statusTexts.addView(statusSubtitle)
        statusRow.addView(statusDot)
        statusRow.addView(statusTexts)
        statusGroup.addView(statusRow)
        statusGroup.addView(createHairlineDivider())

        val accessRow = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
            }
        }
        accessRowText = TextView(themedCtx).apply {
            textSize = 15.5f
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }
        val chevron = TextView(themedCtx).apply {
            text = "‹"
            textSize = 20f
            setTextColor(textSecondary)
        }
        accessRow.addView(accessRowText)
        accessRow.addView(chevron)
        statusGroup.addView(accessRow)
        statusGroup.addView(createHairlineDivider())

        modelRowText = TextView(themedCtx).apply {
            textSize = 14f
            setPadding(dp(16), dp(12), dp(16), dp(12))
            setOnClickListener { showModelDetails() }
        }
        statusGroup.addView(modelRowText)
        statusGroup.addView(createHairlineDivider())
        platformValue = TextView(themedCtx)
        statusGroup.addView(createValueRow("مصادقة النظام • Class 3", platformValue) { showPlatformStatus() })
        root.addView(statusGroup)

        val faceActionsGroup = createInsetGroup()

        enrollRowText = TextView(themedCtx).apply {
            text = "إعداد التعرّف على الوجه"
            textSize = 16f
            setTextColor(appleBlue)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                confirmChange()
            }
        }
        faceActionsGroup.addView(enrollRowText)
        faceActionsGroup.addView(createHairlineDivider())

        testRowText = TextView(themedCtx).apply {
            text = "اختبار التعرّف على الوجه"
            textSize = 16f
            setTextColor(appleBlue)
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener {
                startActivity(Intent(this@MainActivity, FaceAuthActivity::class.java))
            }
        }
        faceActionsGroup.addView(testRowText)
        faceActionsGroup.addView(createHairlineDivider())

        removeRowText = TextView(themedCtx).apply {
            text = "إعادة تعيين بيانات الوجه"
            textSize = 16f
            setTextColor(appleRed)
            setPadding(dp(16), dp(14), dp(16), dp(14))
        }
        faceActionsGroup.addView(removeRowText)
        root.addView(faceActionsGroup)

        root.addView(createSectionLabel("الأمان والأداء"))
        val securityGroup = createInsetGroup()

        securityValueText = TextView(themedCtx)
        securityGroup.addView(createValueRow("مستوى الأمان", securityValueText) { showSecurityPicker() })
        securityGroup.addView(createHairlineDivider())

        val limit = TextView(themedCtx)
        fun currentLimit() = smartPrefs.getInt(SmartFaceEngine.KEY_MAX_FAILURES, 3).coerceIn(1, 5)
        limit.text = currentLimit().toString()
        securityGroup.addView(createValueRow("المحاولات قبل إيقاف المسح", limit) {
            AlertDialog.Builder(themedCtx)
                .setTitle("المحاولات الفاشلة المسموح بها")
                .setSingleChoiceItems(Array(5) { (it + 1).toString() }, currentLimit() - 1) { dialog, index ->
                    smartPrefs.edit().putInt(SmartFaceEngine.KEY_MAX_FAILURES, index + 1).apply()
                    limit.text = currentLimit().toString()
                    dialog.dismiss()
                }.setNegativeButton("إلغاء", null).show()
        })
        securityGroup.addView(createHairlineDivider())

        val duration = TextView(themedCtx)
        val choices = intArrayOf(3, 5, 8)
        fun seconds() = (SmartFaceEngine.scanDurationMs(this) / 1000).toInt()
        duration.text = "${seconds()} ث"
        securityGroup.addView(createValueRow("مهلة كل محاولة", duration) {
            AlertDialog.Builder(themedCtx)
                .setTitle("مهلة المسح قبل إغلاق الكاميرا")
                .setSingleChoiceItems(choices.map { "$it ثوانٍ" }.toTypedArray(), choices.indexOf(seconds())) { dialog, index ->
                    smartPrefs.edit().putInt(SmartFaceEngine.KEY_SCAN_SECONDS, choices[index]).apply()
                    duration.text = "${seconds()} ث"
                    dialog.dismiss()
                }.setNegativeButton("إلغاء", null).show()
        })
        securityGroup.addView(createHairlineDivider())
        perfValueText = TextView(themedCtx)
        securityGroup.addView(createValueRow("زمن التعرّف", perfValueText) {
            val dialog = AlertDialog.Builder(themedCtx)
                .setTitle("تفاصيل آخر إيقاظ")
                .setMessage(ax.nd.faceunlock.service.WakeReport.describe())
                .setPositiveButton("حسنًا", null)
            val service = LockscreenFaceAuthService.awaitingCredential()
            if (android.os.Build.VERSION.SDK_INT >= 35 && service != null) {
                dialog.setNeutralButton("تأكيد رمز الجهاز") { _, _ ->
                    service.confirmCredential(this) { resumed ->
                        updateDashboardState()
                        Toast.makeText(this, if (resumed) "تم تأكيد الرمز" else "لم يكتمل التأكيد", Toast.LENGTH_SHORT).show()
                    }
                }
            }
            dialog.show()
        })
        root.addView(securityGroup)

        root.addView(createSectionLabel("الانتباه والتفاعل الحي"))
        val smartGroup = createInsetGroup()

        smartGroup.addView(createSmartToggleRow(
            title = "اشتراط رمشة عند الفتح",
            subtitle = "حماية إضافية من الصور المطبوعة. فحص العينين وكشف التزييف يعملان دائمًا",
            key = SmartFaceEngine.KEY_REQUIRE_BLINK,
            defaultVal = false
        ))
        smartGroup.addView(createHairlineDivider())

        smartGroup.addView(createSmartToggleRow(
            title = "التعلّم التكيفي المستمر",
            subtitle = "يضيف عيّنات بعد مطابقة قوية مع تفعيل الرمش فقط",
            key = SmartFaceEngine.KEY_ADAPTIVE,
            defaultVal = false
        ))
        smartGroup.addView(createHairlineDivider())

        smartGroup.addView(createSmartToggleRow(
            title = "مؤشر الكاميرا",
            subtitle = "نتوء أسود بجوار العدسة يتفاعل مع الرمش ونتيجة المسح",
            key = SmartFaceEngine.KEY_CAPSULE_ANIM,
            defaultVal = true
        ))
        smartGroup.addView(createHairlineDivider())

        smartGroup.addView(createSmartToggleRow(
            title = "لوحة الإضاءة البيضاء في الظلام",
            subtitle = "تعمل بثبات في الظلام لإضاءة الوجه تلقائياً",
            key = SmartFaceEngine.KEY_NIGHT_LIGHT,
            defaultVal = true
        ))
        smartGroup.addView(createHairlineDivider())

        fillValueText = TextView(themedCtx)
        smartGroup.addView(createValueRow("شدة إضاءة الظلام", fillValueText) { showFillPicker() })
        smartGroup.addView(createHairlineDivider())

        smartGroup.addView(createSmartToggleRow(
            title = "اهتزاز خفيف عند الفتح",
            subtitle = "نقرة لمسية تؤكد نجاح التعرّف",
            key = SmartFaceEngine.KEY_HAPTICS,
            defaultVal = true
        ))
        smartGroup.addView(createHairlineDivider())

        edgeValueText = TextView(themedCtx)
        smartGroup.addView(createValueRow("أين العدسة في وضع الشاشة الحالي؟", edgeValueText) { showEdgePicker() })
        smartGroup.addView(createHairlineDivider())

        val chimeRow = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { showChimePicker() }
        }
        chimeRow.addView(TextView(themedCtx).apply {
            text = "نغمة تأكيد الفتح"
            textSize = 15.5f
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        chimeValueText = TextView(themedCtx).apply {
            text = getChimeLabel(smartPrefs.getString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, "apple_glass"))
            textSize = 14.5f
            setTextColor(textSecondary)
            setPadding(0, 0, dp(6), 0)
        }
        chimeRow.addView(chimeValueText)
        chimeRow.addView(TextView(themedCtx).apply {
            text = "‹"
            textSize = 20f
            setTextColor(textSecondary)
        })
        smartGroup.addView(chimeRow)
        root.addView(smartGroup)

        root.addView(createSectionLabel("سلوك شاشة القفل"))
        val lockBehaviorGroup = createInsetGroup()

        lockBehaviorGroup.addView(createSysToggleRow(
            title = "الدخول مباشرة بعد التعرّف",
            subtitle = "عند إيقافه اسحب لأعلى خلال ٥ ثوانٍ من التعرّف. الحلقة الكهرمانية تعني تعذّر التأكيد. قد يطلب النظام الرمز",
            initialVal = sysPrefs.bypassKeyguard,
            onChanged = {
                sysPrefs.bypassKeyguard = it
                updateDashboardState()
            }
        ))
        lockBehaviorGroup.addView(createHairlineDivider())

        lockBehaviorGroup.addView(createSmartToggleRow(
            title = "زر السحب بعد التعرّف",
            subtitle = "يظهر فقط عند تعطيل الدخول المباشر. ابدأ السحبة من الزر إذا كانت سحبة الشاشة العادية تطلب الرمز",
            key = SwipeControl.KEY_ENABLED,
            defaultVal = true
        ))
        lockBehaviorGroup.addView(createHairlineDivider())

        lockBehaviorGroup.addView(createSysToggleRow(
            title = "طلب رمز القفل بعد إعادة التشغيل",
            subtitle = "أوقف المسح حتى يرصد التطبيق أول فتح بعد التشغيل. إيقاف الخيار يبقي متطلبات أندرويد سارية",
            initialVal = sysPrefs.requireFirstUnlock,
            onChanged = { sysPrefs.requireFirstUnlock = it }
        ))
        lockBehaviorGroup.addView(createHairlineDivider())

        lockBehaviorGroup.addView(createSysToggleRow(
            title = "التعرّف السريع عند إيقاظ الشاشة",
            subtitle = "بدء المسح فور الضغط على زر التشغيل قبل ظهور القفل",
            initialVal = sysPrefs.earlyUnlockHook,
            onChanged = { sysPrefs.earlyUnlockHook = it }
        ))
        lockBehaviorGroup.addView(createHairlineDivider())

        val motionValue = TextView(themedCtx)
        motionValue.text = motionLabel(smartPrefs.getInt(UnlockMotion.KEY_STYLE, UnlockMotion.CLASSIC))
        lockBehaviorGroup.addView(createValueRow("حركة القفل في الكبسولة", motionValue) {
            showMotionPicker(motionValue)
        })
        lockBehaviorGroup.addView(createHairlineDivider())

        val animRow = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            setOnClickListener { showUnlockAnimationPicker() }
        }
        animRow.addView(TextView(themedCtx).apply {
            text = "انتقال شاشة القفل"
            textSize = 15.5f
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        animValueText = TextView(themedCtx).apply {
            text = getAnimLabel(sysPrefs.unlockAnimation)
            textSize = 14.5f
            setTextColor(textSecondary)
            setPadding(0, 0, dp(6), 0)
        }
        animRow.addView(animValueText)
        animRow.addView(TextView(themedCtx).apply {
            text = "‹"
            textSize = 20f
            setTextColor(textSecondary)
        })
        lockBehaviorGroup.addView(animRow)
        root.addView(lockBehaviorGroup)
        root.addView(createSectionFootnote(
            "يتوقف فتح الوجه بعد ٤٥ دقيقة متواصلة والجهاز مقفل. افتحه بالرمز لاستئناف التعرّف. وقت استخدام الجهاز مفتوحًا لا يُحتسب."
        ))

        root.addView(createSectionFootnote(
            "يحتاج الفتح إلى مطابقة الوجه وفحص الحيوية في عدة إطارات. قد تُخدع الكاميرا العادية بصورة أو فيديو، خصوصًا دون رمش. " +
                "بعد بلوغ حد المحاولات افتح الجهاز بالطريقة المعتادة لاستئناف المسح."
        ))

        scroll.addView(root)
        setContentView(scroll)
    }

    private fun getChimeLabel(key: String?): String {
        return when (key) {
            "none" -> "صامت"
            "crystal" -> "نبضة كريستال (Taptic)"
            "silk" -> "همسة الحرير"
            "titanium" -> "تأكيد معدني عميق"
            else -> "رنين آبل الزجاجي"
        }
    }

    private fun showChimePicker() {
        val labels = arrayOf(
            "رنين آبل الزجاجي (Apple Glass)",
            "نبضة كريستال (Crystal Taptic)",
            "همسة الحرير (Silk Aura)",
            "تأكيد معدني عميق (Titanium Lock)",
            "صامت (بدون صوت)"
        )
        val values = arrayOf("apple_glass", "crystal", "silk", "titanium", "none")
        val current = smartPrefs.getString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, "apple_glass")
        val currentIdx = values.indexOf(current).coerceAtLeast(0)

        AlertDialog.Builder(themedCtx)
            .setTitle("نغمة تأكيد الفتح")
            .setSingleChoiceItems(labels, currentIdx) { _, which ->
                val chosen = values[which]
                smartPrefs.edit().putString(SmartFaceEngine.KEY_UNLOCK_CHIME_TYPE, chosen).apply()
                chimeValueText.text = getChimeLabel(chosen)
                if (chosen != "none") {
                    ChimePlayer.play(chosen)
                }
            }
            .setPositiveButton("تم", null)
            .show()
    }

    private fun getAnimLabel(mode: String?): String {
        return when (mode) {
            "mode_wake_and_unlock" -> "إيقاظ وفتح فوري"
            "mode_wake_and_unlock_pulsing" -> "إيقاظ مع نبض"
            else -> "تلاشي ناعم"
        }
    }

    private fun motionLabel(style: Int) =
        if (style == UnlockMotion.PULSE) "نبضة 1.15" else "كلاسيكية 1.14"

    // A fresh instance of the real view, inside settings only. No camera,
    // service calls, keyguard requests, sound or vibration in the preview.
    private fun showMotionPicker(value: TextView) {
        val styles = intArrayOf(UnlockMotion.CLASSIC, UnlockMotion.PULSE)
        var selected = smartPrefs.getInt(UnlockMotion.KEY_STYLE, UnlockMotion.CLASSIC)
        val container = FrameLayout(themedCtx).apply {
            background = GradientDrawable().apply {
                cornerRadius = dp(18).toFloat()
                colors = intArrayOf(0xff485776.toInt(), 0xff1c2944.toInt())
                orientation = GradientDrawable.Orientation.TL_BR
            }
            clipToOutline = true
            contentDescription = "إعادة عرض حركة القفل"
        }
        val panel = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(12), dp(20), 0)
            addView(container, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(116)))
        }
        val rotation = window.decorView.display?.rotation ?: 0
        val dm = resources.displayMetrics
        val natural = CapsuleGeometry.naturalEdge(android.os.Build.MODEL, android.os.Build.DEVICE,
            dm.widthPixels, dm.heightPixels, rotation)
        val edge = CapsuleGeometry.rotatedEdge(CapsuleGeometry.parseEdge(
            smartPrefs.getString(SmartFaceEngine.KEY_CAMERA_EDGE, "auto"), natural), rotation)
        val handler = android.os.Handler(android.os.Looper.getMainLooper())
        fun replay() {
            handler.removeCallbacksAndMessages(null)
            container.removeAllViews()
            val view = FaceUnlockOverlayView(themedCtx, selected)
            container.addView(view, FrameLayout.LayoutParams(-1, -1))
            view.configure("auto", true, rotation, 1f, edge)
            view.show()
            handler.postDelayed({ view.prepareLock() }, 780)
            handler.postDelayed({ view.playOpening({}, {}) }, 945)
        }
        container.setOnClickListener { replay() }
        val options = android.widget.RadioGroup(themedCtx)
        for (style in styles) {
            options.addView(android.widget.RadioButton(themedCtx).apply {
                id = View.generateViewId()
                text = motionLabel(style)
                setTextColor(textPrimary)
                minHeight = dp(48)
                isChecked = selected == style
                setOnClickListener { selected = style; replay() }
            })
        }
        panel.addView(options)
        AlertDialog.Builder(themedCtx)
            .setTitle("حركة القفل في الكبسولة")
            .setView(panel)
            .setPositiveButton("حفظ") { _, _ ->
                smartPrefs.edit().putInt(UnlockMotion.KEY_STYLE, selected).apply()
                value.text = motionLabel(selected)
            }
            .setNegativeButton("إلغاء", null)
            .setNeutralButton("إعادة العرض", null)
            .create().apply {
                setOnShowListener {
                    getButton(AlertDialog.BUTTON_NEUTRAL).setOnClickListener { replay() }
                    replay()
                }
                setOnDismissListener {
                    handler.removeCallbacksAndMessages(null)
                    container.removeAllViews()
                }
                show()
            }
    }

    private fun showUnlockAnimationPicker() {
        val labels = arrayOf("تلاشي ناعم", "إيقاظ وفتح فوري", "إيقاظ مع نبض")
        val values = arrayOf("mode_unlock_fading", "mode_wake_and_unlock", "mode_wake_and_unlock_pulsing")
        val currentIdx = values.indexOf(sysPrefs.unlockAnimation).coerceAtLeast(0)

        AlertDialog.Builder(themedCtx)
            .setTitle("حركة فتح القفل")
            .setSingleChoiceItems(labels, currentIdx) { dialog, which ->
                sysPrefs.unlockAnimation = values[which]
                animValueText.text = labels[which]
                dialog.dismiss()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun createInsetGroup(): LinearLayout {
        val bg = GradientDrawable().apply {
            setColor(cardBgColor)
            cornerRadius = dp(14).toFloat()
            setStroke(1, dividerColor)
        }
        return LinearLayout(themedCtx).apply {
            orientation = LinearLayout.VERTICAL
            background = bg
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { bottomMargin = dp(18) }
        }
    }

    private fun createHairlineDivider(): View {
        return View(themedCtx).apply {
            setBackgroundColor(dividerColor)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                1
            ).apply { marginStart = dp(16) }
        }
    }

    private fun createSectionLabel(text: String): TextView {
        return TextView(themedCtx).apply {
            this.text = text
            textSize = 13f
            typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
            setTextColor(textSecondary)
            setPadding(dp(14), dp(2), dp(14), dp(8))
        }
    }

    private fun createSectionFootnote(text: String): TextView {
        return TextView(themedCtx).apply {
            this.text = text
            textSize = 12f
            setTextColor(textSecondary)
            setPadding(dp(14), 0, dp(14), dp(18))
        }
    }

    private fun createSmartToggleRow(
        title: String,
        subtitle: String,
        key: String,
        defaultVal: Boolean
    ): LinearLayout {
        return buildToggleRowView(title, subtitle, smartPrefs.getBoolean(key, defaultVal)) { isChecked ->
            smartPrefs.edit().putBoolean(key, isChecked).apply()
        }
    }

    private fun createSysToggleRow(
        title: String,
        subtitle: String,
        initialVal: Boolean,
        onChanged: (Boolean) -> Unit
    ): LinearLayout {
        return buildToggleRowView(title, subtitle, initialVal, onChanged)
    }

    private fun buildToggleRowView(
        title: String,
        subtitle: String,
        checked: Boolean,
        onChanged: (Boolean) -> Unit
    ): LinearLayout {
        val row = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(12), dp(16), dp(12))
        }

        val textCol = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.VERTICAL
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = dp(12)
            }
        }
        textCol.addView(TextView(themedCtx).apply {
            text = title
            textSize = 15.5f
            setTextColor(textPrimary)
        })
        textCol.addView(TextView(themedCtx).apply {
            text = subtitle
            textSize = 12.5f
            setTextColor(textSecondary)
            setPadding(0, dp(2), 0, 0)
        })

        val trackStates = ColorStateList(
            arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
            intArrayOf(appleGreen, if (isDarkTheme) Color.parseColor("#39393D") else Color.parseColor("#E9E9EA"))
        )
        val thumbStates = ColorStateList.valueOf(Color.WHITE)

        val switchView = SwitchMaterial(themedCtx).apply {
            isChecked = checked
            trackTintList = trackStates
            thumbTintList = thumbStates
            setOnCheckedChangeListener { _, isChecked -> onChanged(isChecked) }
        }

        row.addView(textCol)
        row.addView(switchView)
        return row
    }

    private fun dp(value: Int): Int = (value * resources.displayMetrics.density).toInt()

    fun checkAndAskForPermissions() {
        if (ContextCompat.checkSelfPermission(this, XposedConstants.PERMISSION_UNLOCK_DEVICE) != PackageManager.PERMISSION_GRANTED) {
            Toast.makeText(this, "ثبّت وحدة UniversalAuth المطابقة والموقعة بالمفتاح نفسه", Toast.LENGTH_LONG).show()
        }
    }

    override fun onResume() {
        super.onResume()
        updateDashboardState()
        FaceRuntime.worker.execute {
            runCatching { FaceRuntime.engine(applicationContext) }
            runOnUiThread {
                if (!isFinishing && !isDestroyed) updateModelStatusRow()
            }
        }
    }

    override fun onStop() {
        platformCheck?.cancel()
        platformCheck = null
        super.onStop()
    }

    private fun platformStatus(): Int {
        if (android.os.Build.VERSION.SDK_INT < 30) return -1
        return runCatching {
            getSystemService(BiometricManager::class.java)
                .canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG)
        }.getOrDefault(-1)
    }

    private fun platformLabel(status: Int): String = when (status) {
        BiometricManager.BIOMETRIC_SUCCESS -> "متاحة للاختبار"
        BiometricManager.BIOMETRIC_ERROR_NONE_ENROLLED -> "غير مسجّلة"
        BiometricManager.BIOMETRIC_ERROR_NO_HARDWARE -> "غير مدعومة"
        BiometricManager.BIOMETRIC_ERROR_HW_UNAVAILABLE -> "متوقفة مؤقتًا"
        BiometricManager.BIOMETRIC_ERROR_SECURITY_UPDATE_REQUIRED -> "يلزم تحديث أمني"
        else -> "غير مؤكدة"
    }

    private fun showPlatformStatus() {
        val status = platformStatus()
        val dialog = AlertDialog.Builder(themedCtx)
            .setTitle("مصادقة أندرويد القوية")
            .setMessage("حالة Class 3 في النظام • ${platformLabel(status)}\n\n" +
                "قد تكون الوسيلة المتاحة بصمة إصبع أو وجهًا يدعمه النظام. يستخدم الاختبار نافذة أندرويد للقياسات الحيوية القوية فقط. " +
                "لا يختبر هذا الخيار كاميرا Astra ولا يمنحها اعتمادًا مصرفيًا.")
            .setNegativeButton("إغلاق", null)
        if (android.os.Build.VERSION.SDK_INT >= 30 && status == BiometricManager.BIOMETRIC_SUCCESS) {
            dialog.setPositiveButton("اختبار النظام") { _, _ -> checkPlatformBiometric() }
        }
        dialog.show()
    }

    @androidx.annotation.RequiresApi(30)
    private fun checkPlatformBiometric() {
        // A diagnostic only. This prompt has no connection to SystemUI dismissal
        // or face enrollment, and never falls back to a PIN or weak authenticator.
        if (platformCheck != null) return
        val signal = CancellationSignal()
        platformCheck = signal
        fun finishTest(message: String) {
            if (platformCheck !== signal) return
            platformCheck = null
            if (!isFinishing && !isDestroyed && !signal.isCanceled) {
                AlertDialog.Builder(themedCtx).setTitle("اختبار النظام")
                    .setMessage(message).setPositiveButton("حسنًا", null).show()
            }
        }
        try {
            val prompt = BiometricPrompt.Builder(this)
                .setTitle("اختبار مصادقة أندرويد القوية")
                .setAllowedAuthenticators(BiometricManager.Authenticators.BIOMETRIC_STRONG)
                .setNegativeButton("إلغاء", mainExecutor) { _, _ -> platformCheck = null }
                .build()
            prompt.authenticate(signal, mainExecutor, object : BiometricPrompt.AuthenticationCallback() {
                override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
                    finishTest("نجح تحقق النظام بوسيلة قوية. لا ينطبق هذا التصنيف على وجه Astra.")
                }
                override fun onAuthenticationError(code: Int, message: CharSequence) {
                    finishTest(message.toString())
                }
            })
        } catch (_: RuntimeException) {
            finishTest("تعذر تشغيل مصادقة النظام على هذا الجهاز.")
        }
    }

    private fun updateDashboardState() {
        platformValue.text = platformLabel(platformStatus())
        val isEnrolled = Util.isFaceUnlockEnrolled(this)
        val dotDrawable = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (isEnrolled) appleGreen else textSecondary)
        }
        statusDot.background = dotDrawable

        if (isEnrolled) {
            statusTitle.text = "التعرّف على الوجه مُفعّل"
            statusSubtitle.text = if (sysPrefs.bypassKeyguard) "دخول مباشر بعد التعرّف"
                else "اسحب للفتح خلال ٥ ثوانٍ من التعرّف"
            if (LockscreenFaceAuthService.awaitingCredential() != null) {
                statusTitle.text = "فتح الوجه متوقف مؤقتًا"
                statusSubtitle.text = "أكّد رمز الجهاز من «زمن التعرّف» لاستئناف المسح"
                dotDrawable.setColor(textSecondary)
            }
            enrollRowText.text = "إعادة إعداد مظهر الوجه"

            testRowText.alpha = 1.0f
            testRowText.isEnabled = true
            testRowText.setOnClickListener {
                startActivity(Intent(this@MainActivity, FaceAuthActivity::class.java))
            }

            removeRowText.alpha = 1.0f
            removeRowText.isEnabled = true
            removeRowText.setOnClickListener {
                AlertDialog.Builder(themedCtx)
                    .setTitle("إعادة تعيين بيانات الوجه")
                    .setMessage("هل تريد حذف بصمة الوجه المسجلة؟")
                    .setPositiveButton("حذف") { _, _ -> confirmChange(remove = true) }
                    .setNegativeButton("إلغاء", null)
                    .show()
            }
        } else {
            statusTitle.text = "لم يتم إعداد الوجه بعد"
            statusSubtitle.text = "سجّل وجهك من أربع زوايا لتفعيل فتح القفل"
            enrollRowText.text = "إعداد التعرّف على الوجه"

            testRowText.alpha = 0.4f
            testRowText.isEnabled = false
            testRowText.setOnClickListener(null)

            removeRowText.alpha = 0.4f
            removeRowText.isEnabled = false
            removeRowText.setOnClickListener(null)
        }

        val accessOk = isAccessServiceEnabled(this, LockscreenFaceAuthService::class.java)
        if (accessOk) {
            accessRowText.text = "خدمة شاشة القفل نشطة"
            accessRowText.setTextColor(appleGreen)
        } else {
            accessRowText.text = "تفعيل خدمة شاشة القفل (مطلوب)"
            accessRowText.setTextColor(appleRed)
        }

        refreshValueTexts()
        updateModelStatusRow()
        updatePerformanceText()
    }

    // ───────────── الأمان والإعدادات الجديدة ─────────────

    private fun createValueRow(
        title: String,
        valueView: TextView,
        onClick: () -> Unit
    ): LinearLayout = createValueRow(title, valueView, true, onClick)

    private fun createValueRow(
        title: String,
        valueView: TextView,
        showChevron: Boolean = true,
        onClick: () -> Unit
    ): LinearLayout {
        val row = LinearLayout(themedCtx).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(16), dp(14), dp(16), dp(14))
            if (showChevron) setOnClickListener { onClick() }
        }
        row.addView(TextView(themedCtx).apply {
            text = title
            textSize = 15.5f
            setTextColor(textPrimary)
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        })
        valueView.apply {
            textSize = 14.5f
            setTextColor(textSecondary)
            setPadding(0, 0, dp(6), 0)
        }
        row.addView(valueView)
        if (showChevron) {
            row.addView(TextView(themedCtx).apply {
                text = "‹"
                textSize = 20f
                setTextColor(textSecondary)
            })
        }
        return row
    }

    private fun securityLabel(level: Int): String = when {
        level == SecurityProfile.LEVEL_STRICT -> "صارم"
        level == SecurityProfile.LEVEL_MAXIMUM -> "أقصى"
        else -> "متوازن"
    }

    private fun edgeLabel(mode: String?): String {
        val natural = CapsuleGeometry.parseEdge(mode, -1)
        if (natural < 0) return "تلقائي"
        return currentEdgeLabel(CapsuleGeometry.rotatedEdge(natural, window.decorView.display?.rotation ?: 0))
    }

    private fun currentEdgeLabel(index: Int): String = when (index) {
        0 -> "أعلى الشاشة"
        1 -> "يمين الشاشة"
        2 -> "أسفل الشاشة"
        3 -> "يسار الشاشة"
        else -> "تلقائي"
    }

    private fun refreshValueTexts() {
        securityValueText.text = securityLabel(
            smartPrefs.getInt(SmartFaceEngine.KEY_SECURITY_LEVEL, SecurityProfile.LEVEL_BALANCED)
        )
        edgeValueText.text = edgeLabel(smartPrefs.getString(SmartFaceEngine.KEY_CAMERA_EDGE, "auto"))
        fillValueText.text = "${smartPrefs.getInt(SmartFaceEngine.KEY_FILL_STRENGTH, 90)}%"
    }

    private fun showSecurityPicker() {
        val labels = arrayOf(
            "متوازن • إطاران أو ثلاثة حسب الثقة",
            "صارم • ٣ إلى ٤ إطارات وعتبات أعلى",
            "أقصى • 4 إطارات متتالية بلا تعلّم تكيّفي"
        )
        val current = smartPrefs.getInt(SmartFaceEngine.KEY_SECURITY_LEVEL, SecurityProfile.LEVEL_BALANCED).coerceIn(0, 2)
        AlertDialog.Builder(themedCtx)
            .setTitle("مستوى الأمان")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                smartPrefs.edit().putInt(SmartFaceEngine.KEY_SECURITY_LEVEL, which).apply()
                securityValueText.text = securityLabel(which)
                dialog.dismiss()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showEdgePicker() {
        val values = arrayOf("auto", "top", "right", "bottom", "left")
        val rotation = window.decorView.display?.rotation ?: 0
        val physical = Array(values.size) { i -> if (i == 0) "auto" else values[1 + ((i - 1 + rotation) % 4)] }
        val labels = Array(values.size) { i ->
            if (i == 0) "تلقائي حسب الجهاز وفتحة الشاشة" else currentEdgeLabel(i - 1)
        }
        val current = physical.indexOf(smartPrefs.getString(SmartFaceEngine.KEY_CAMERA_EDGE, "auto")).coerceAtLeast(0)
        AlertDialog.Builder(themedCtx)
            .setTitle("أين العدسة في وضع الشاشة الحالي؟")
            .setSingleChoiceItems(labels, current) { dialog, which ->
                smartPrefs.edit().putString(SmartFaceEngine.KEY_CAMERA_EDGE, physical[which]).apply()
                edgeValueText.text = edgeLabel(physical[which])
                dialog.dismiss()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun showFillPicker() {
        val values = intArrayOf(50, 60, 70, 80, 90, 100)
        val labels = Array(values.size) { i -> "${values[i]}%" }
        val cur = values.indexOf(smartPrefs.getInt(SmartFaceEngine.KEY_FILL_STRENGTH, 90))
        AlertDialog.Builder(themedCtx)
            .setTitle("شدة إضاءة الظلام")
            .setSingleChoiceItems(labels, if (cur < 0) 4 else cur) { dialog, which ->
                smartPrefs.edit().putInt(SmartFaceEngine.KEY_FILL_STRENGTH, values[which]).apply()
                fillValueText.text = labels[which]
                dialog.dismiss()
            }
            .setNegativeButton("إلغاء", null)
            .show()
    }

    private fun stateLabel(state: Int): String = when (state) {
        SmartFaceEngine.STATE_OK -> "سليم"
        SmartFaceEngine.STATE_MISSING -> "مفقود"
        SmartFaceEngine.STATE_INVALID -> "غير متوافق"
        else -> "جارٍ الفحص"
    }

    private fun updateModelStatusRow() {
        val rec = SmartFaceEngine.recognizerState
        val spf = SmartFaceEngine.spoofState
        val text: String
        val color: Int
        when {
            rec == SmartFaceEngine.STATE_UNKNOWN -> {
                text = "جارٍ فحص نماذج الذكاء الاصطناعي…"
                color = textSecondary
            }
            rec != SmartFaceEngine.STATE_OK -> {
                text = "نموذج التعرّف غير متوافق أو مفقود: التعرّف معطّل (اضغط للتفاصيل)"
                color = appleRed
            }
            spf == SmartFaceEngine.STATE_OK -> {
                text = "نماذج التعرّف ومكافحة التزييف سليمة"
                color = appleGreen
            }
            else -> {
                text = "مكافحة التزييف غير متاحة • الفتح معطّل لحمايتك"
                color = appleRed
            }
        }
        modelRowText.text = text
        modelRowText.setTextColor(color)
    }

    private fun showModelDetails() {
        val reason = SmartFaceEngine.modelReason.ifEmpty { "لا توجد مشكلات في النماذج." }
        val builder = AlertDialog.Builder(themedCtx)
            .setTitle("حالة النماذج")
            .setMessage(
                "نموذج التعرّف: ${stateLabel(SmartFaceEngine.recognizerState)}\n" +
                        "نموذج مكافحة التزييف: ${stateLabel(SmartFaceEngine.spoofState)}\n\n" +
                        reason
            )
            .setPositiveButton("حسناً", null)

        builder.show()
    }

    private fun updatePerformanceText() {
        val count = smartPrefs.getInt(SmartFaceEngine.KEY_STAT_COUNT, 0)
        if (count == 0) {
            perfValueText.text = "لا توجد بيانات بعد"
            return
        }
        val last = smartPrefs.getLong(SmartFaceEngine.KEY_STAT_LAST_MS, 0L) / 1000.0
        val avg = smartPrefs.getLong(SmartFaceEngine.KEY_STAT_AVG_MS, 0L) / 1000.0
        perfValueText.text = String.format(Locale.US, "آخر: %.2f ث · المتوسط: %.2f ث", last, avg)
    }

    private fun isAccessServiceEnabled(context: Context, accessibilityServiceClass: Class<*>): Boolean {
        val prefString = Settings.Secure.getString(context.contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
        val expected = android.content.ComponentName(context, accessibilityServiceClass)
        return prefString?.split(":")?.any {
            android.content.ComponentName.unflattenFromString(it) == expected
        } == true
    }

    private var pendingRemoval = false
    private var pendingChange = false
    private val confirmDevice = registerForActivityResult(
        androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (!pendingChange) return@registerForActivityResult
        pendingChange = false
        val remove = pendingRemoval
        pendingRemoval = false
        if (result.resultCode == RESULT_OK) {
            if (!remove) startActivity(Intent(this, SetupFaceIntroActivity::class.java))
            else removeFace()
        }
    }

    @Suppress("DEPRECATION")
    private fun confirmChange(remove: Boolean = false) {
        val prompt = getSystemService(android.app.KeyguardManager::class.java)
            .createConfirmDeviceCredentialIntent("تأكيد الهوية", "أكّد قفل الجهاز لتغيير بيانات الوجه")
        if (prompt == null) {
            Toast.makeText(this, "اضبط قفل شاشة آمن أولاً", Toast.LENGTH_LONG).show()
            return
        }
        pendingChange = true
        pendingRemoval = remove
        confirmDevice.launch(prompt)
    }

    private fun removeFace() {
        FaceRuntime.remove(this) { ok ->
            if (!isFinishing && !isDestroyed) {
                Toast.makeText(this, if (ok) "حُذفت بيانات الوجه" else "تعذّر حذف بيانات الوجه", Toast.LENGTH_LONG).show()
                updateDashboardState()
            }
        }
    }

    private class FaceIdEmblemView(ctx: Context, color: Int) : View(ctx) {
        private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            this.color = color
            style = Paint.Style.STROKE
            strokeCap = Paint.Cap.ROUND
            strokeJoin = Paint.Join.ROUND
            strokeWidth = 3.2f * ctx.resources.displayMetrics.density
        }

        override fun onDraw(canvas: Canvas) {
            super.onDraw(canvas)
            val w = width.toFloat()
            val h = height.toFloat()
            val pad = paint.strokeWidth
            val arm = w * 0.22f
            val r = w * 0.16f

            canvas.drawArc(RectF(pad, pad, pad + 2 * r, pad + 2 * r), 180f, 90f, false, paint)
            canvas.drawLine(pad + r, pad, pad + arm, pad, paint)
            canvas.drawLine(pad, pad + r, pad, pad + arm, paint)

            canvas.drawArc(RectF(w - pad - 2 * r, pad, w - pad, pad + 2 * r), 270f, 90f, false, paint)
            canvas.drawLine(w - pad - arm, pad, w - pad - r, pad, paint)
            canvas.drawLine(w - pad, pad + r, w - pad, pad + arm, paint)

            canvas.drawArc(RectF(pad, h - pad - 2 * r, pad + 2 * r, h - pad), 90f, 90f, false, paint)
            canvas.drawLine(pad + r, h - pad, pad + arm, h - pad, paint)
            canvas.drawLine(pad, h - pad - arm, pad, h - pad - r, paint)

            canvas.drawArc(RectF(w - pad - 2 * r, h - pad - 2 * r, w - pad, h - pad), 0f, 90f, false, paint)
            canvas.drawLine(w - pad - arm, h - pad, w - pad - r, h - pad, paint)
            canvas.drawLine(w - pad, h - pad - arm, w - pad, h - pad - r, paint)

            val eyeY = h * 0.40f
            canvas.drawLine(w * 0.35f, eyeY - h * 0.04f, w * 0.35f, eyeY + h * 0.04f, paint)
            canvas.drawLine(w * 0.65f, eyeY - h * 0.04f, w * 0.65f, eyeY + h * 0.04f, paint)

            canvas.drawLine(w * 0.50f, h * 0.42f, w * 0.50f, h * 0.55f, paint)
            canvas.drawLine(w * 0.46f, h * 0.55f, w * 0.50f, h * 0.55f, paint)

            canvas.drawArc(RectF(w * 0.36f, h * 0.48f, w * 0.64f, h * 0.68f), 25f, 130f, false, paint)
        }
    }
}
