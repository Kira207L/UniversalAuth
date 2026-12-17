package ax.nd.faceunlock.overlay;

/**
 * هندسة الكبسولة في "الإحداثيات المحلية":
 *   u = على امتداد حافة الشاشة (0 عند مركز فتحة الكاميرا)،
 *   v = للداخل من الحافة (0 عند الحافة، موجب نحو الشاشة).
 * يحوّل المُصيِّر هذه الإحداثيات للشاشة بتدوير اللوحة (canvas) حسب الحافة، فيعمل التصميم نفسه
 * على الحواف الأربع بلا تكرار.
 *
 * الحبّة ملتصقة بالحافة وتبدأ {@link #BEZEL_OVERLAP_PX} خلف الإطار (قاعدة التصميم)،
 * وتنمو من حجم فتحة الكاميرا نفسها إلى الحجم الكامل بنابض (p من 0 إلى ~1، وقد يتجاوز 1 قليلاً بالارتداد).
 */
public final class CapsuleGeometry {

    public static final int EDGE_TOP = 0;
    public static final int EDGE_RIGHT = 1;
    public static final int EDGE_BOTTOM = 2;
    public static final int EDGE_LEFT = 3;

    /** تداخل الحبّة خلف الإطار (بكسل) كي لا يظهر خط فاصل مع الحافة. */
    public static final float BEZEL_OVERLAP_PX = 2f;

    public static final float GLYPH_R_DP = 11f;
    public static final float MAX_HOLE_LEN_DP = 140f;

    public static final class Layout {
        public float halfW;
        public float depth;
        public float radius;
        public float glyphU;
        public float glyphV;
        public float glyphR;
        public float dotsU;
        public float contentAlpha;
        /** شفافية الحبّة نفسها: تظهر تدريجياً من فتحة الكاميرا كي لا "تقفز" عند البداية. */
        public float pillAlpha;
    }

    public static final class Anchor {
        public final int edge;
        /** مركز الفتحة على امتداد الحافة (x للأعلى/الأسفل، y لليمين/اليسار) بالبكسل. */
        public final float along;
        public final float holeLen;
        public final float holeDepth;
        public final boolean fromCutout;

        public Anchor(int edge, float along, float holeLen, float holeDepth, boolean fromCutout) {
            this.edge = edge;
            this.along = along;
            this.holeLen = holeLen;
            this.holeDepth = holeDepth;
            this.fromCutout = fromCutout;
        }
    }

    private CapsuleGeometry() {
    }

    public static void layout(Layout o, float p, float holeLenPx, float holeDepthPx, float density) {
        float dp = density;
        float holeHalf = Math.min(holeLenPx, MAX_HOLE_LEN_DP * dp) * .5f;
        boolean hole = holeLenPx > 0 && holeDepthPx > 0;
        float extension = Math.max(0f, p);
        // A hole in the panel and the lock sit side by side. A bezel camera needs no offset.
        float width = hole ? Math.max(88f * dp, holeHalf + 56f * dp) : 74f * dp;
        float height = hole ? Math.max(36f * dp, holeDepthPx + 2f * dp) : 32f * dp;
        o.halfW = lerp(Math.max(8f * dp, holeHalf), width, (float) Math.sqrt(extension));
        o.depth = lerp(1f, height, extension);
        o.radius = o.depth * .5f;
        o.glyphU = hole ? holeHalf + 16f * dp : 0;
        o.glyphV = Math.min(17f * dp, o.depth * .50f);
        o.glyphR = GLYPH_R_DP * dp * (.48f + .52f * clamp01(p));
        o.contentAlpha = smoothstep(.55f, .96f, p);
        o.pillAlpha = p > 0 ? 1 : 0;
    }

    /** Horizontal tangents join the bezel to the two shoulders and the rounded tip. */
    public static void pill(PathSink s, Layout o, float bezelPx) {
        float w = o.halfW, h = o.depth;
        s.moveTo(-w, -bezelPx);
        s.cubicTo(-.60f*w, -bezelPx, -.69f*w, h, 0, h);
        s.cubicTo(.69f*w, h, .60f*w, -bezelPx, w, -bezelPx);
        s.close();
    }

    /** Bezel cameras do not appear in DisplayCutout. Tab A7 uses the long edge. */
    public static int naturalEdge(String model, String device, int width, int height, int rotation) {
        boolean tabA7 = model != null && (model.startsWith("SM-T505") || model.startsWith("SM-T500"))
                || device != null && device.startsWith("gta4l");
        boolean portrait = (rotation & 1) == 0 ? width < height : height < width;
        return tabA7 && portrait ? EDGE_RIGHT : EDGE_TOP;
    }

    public static int rotatedEdge(int naturalEdge, int surfaceRotation) {
        return (naturalEdge - surfaceRotation + 4) % 4;
    }

    /** "top"/"right"/"bottom"/"left" => الحافة، وغير ذلك (auto) => autoEdge. */
    public static int parseEdge(String mode, int autoEdge) {
        if (mode == null) return autoEdge;
        switch (mode) {
            case "top":
                return EDGE_TOP;
            case "right":
                return EDGE_RIGHT;
            case "bottom":
                return EDGE_BOTTOM;
            case "left":
                return EDGE_LEFT;
            default:
                return autoEdge;
        }
    }

    /**
     * يختار فتحة الكاميرا من قائمة مستطيلات القطع [left,top,right,bottom]: أصغر مستطيل ملاصق لحافة.
     *
     * @return null إذا لم يوجد قطع ملاصق لحافة
     */
    public static Anchor fromCutouts(int[][] rects, int w, int h) {
        if (rects == null || w <= 0 || h <= 0) return null;
        float tol = Math.max(3f, 0.065f * Math.min(w, h));
        int best = -1;
        long bestArea = Long.MAX_VALUE;
        for (int i = 0; i < rects.length; i++) {
            int[] r = rects[i];
            if (r == null || r.length < 4) continue;
            long rw = r[2] - r[0];
            long rh = r[3] - r[1];
            if (rw <= 0 || rh <= 0) continue;
            float dTop = r[1];
            float dBottom = h - r[3];
            float dLeft = r[0];
            float dRight = w - r[2];
            float m = Math.min(Math.min(dTop, dBottom), Math.min(dLeft, dRight));
            if (m > tol) continue;
            long area = rw * rh;
            if (area < bestArea) {
                bestArea = area;
                best = i;
            }
        }
        if (best < 0) return null;

        int[] r = rects[best];
        float dTop = r[1];
        float dBottom = h - r[3];
        float dLeft = r[0];
        float dRight = w - r[2];
        float m = Math.min(Math.min(dTop, dBottom), Math.min(dLeft, dRight));
        if (m == dTop) {
            return new Anchor(EDGE_TOP, (r[0] + r[2]) * 0.5f, r[2] - r[0], r[3], true);
        }
        if (m == dBottom) {
            return new Anchor(EDGE_BOTTOM, (r[0] + r[2]) * 0.5f, r[2] - r[0], h - r[1], true);
        }
        if (m == dLeft) {
            return new Anchor(EDGE_LEFT, (r[1] + r[3]) * 0.5f, r[3] - r[1], r[2], true);
        }
        return new Anchor(EDGE_RIGHT, (r[1] + r[3]) * 0.5f, r[3] - r[1], w - r[0], true);
    }

    /** بلا قطع: الحبّة معلّقة من منتصف الحافة المختارة. */
    public static Anchor centered(int edge, int w, int h) {
        boolean horizontal = (edge == EDGE_TOP || edge == EDGE_BOTTOM);
        return new Anchor(edge, horizontal ? w * 0.5f : h * 0.5f, 0f, 0f, false);
    }

    public static float clamp01(float v) {
        return v < 0f ? 0f : (v > 1f ? 1f : v);
    }

    public static float lerp(float a, float b, float t) {
        return a + (b - a) * t;
    }

    public static float smoothstep(float e0, float e1, float x) {
        float t = clamp01((x - e0) / (e1 - e0));
        return t * t * (3f - 2f * t);
    }
}
