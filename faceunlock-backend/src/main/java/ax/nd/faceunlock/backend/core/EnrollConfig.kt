package ax.nd.faceunlock.backend.core

/**
 * إعدادات التسجيل: نطاقات الزوايا ومهلات الالتقاط.
 * 
 * تم تخفيف النطاقات لتسهيل التسجيل (من 12° إلى 8°) وإضافة hysteresis
 * لتجنب الوميض بين الحالات.
 */
object EnrollConfig {
    // نطاقات الزوايا (بالدرجات)
    const val YAW_MIN = 8f       // كان 12f - الحد الأدنى لدوران الرأس أفقياً
    const val YAW_MAX = 44f      // الحد الأقصى
    const val PITCH_MIN = 7f     // كان 9f - الحد الأدنى لدوران الرأس عمودياً
    const val PITCH_MAX = 38f    // الحد الأقصى
    
    // التسامح في الاتجاه العمودي/الأفقي المعاكس
    const val CROSS_TOLERANCE = 22f
    
    // الحد الأقصى لميل الرأس (roll)
    const val MAX_ROLL = 40f
    
    // الحد الأدنى لنسبة حجم الوجه
    const val MIN_FACE_RATIO = 0.15f
    const val MAX_FACE_RATIO = 0.92f
    
    // المهلة بين الالتقاطات (ميلي ثانية)
    const val CAPTURE_COOLDOWN_MS = 350L  // كان 380L - تقليل قليلاً
    
    // نطاق "الأمامي" للالتقاط التلقائي
    const val FRONTAL_YAW_MAX = 13f
    const val FRONTAL_PITCH_MAX = 13f
}
