package ax.nd.faceunlock.overlay;

/** Local alternative for ROMs with no published lock-screen swipe progress.
 * Coordinates are relative to Astra's own visible bezel capsule only.
 */
public final class CapsuleSwipe {
    private CapsuleSwipe() {}

    public static boolean inward(int edge, float dx, float dy, long elapsedMs) {
        if (elapsedMs < 40 || elapsedMs > 1800) return false;
        float inward, sideways;
        switch (edge) {
            case CapsuleGeometry.EDGE_TOP: inward = dy; sideways = dx; break;
            case CapsuleGeometry.EDGE_RIGHT: inward = -dx; sideways = dy; break;
            case CapsuleGeometry.EDGE_LEFT: inward = dx; sideways = dy; break;
            case CapsuleGeometry.EDGE_BOTTOM: inward = -dy; sideways = dx; break;
            default: return false;
        }
        return inward >= 38 && inward > Math.abs(sideways) * 1.2f;
    }
}
