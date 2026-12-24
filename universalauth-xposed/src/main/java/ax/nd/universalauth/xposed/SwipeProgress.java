package ax.nd.universalauth.xposed;

/** Only an increasing user-driven dismissal from a resting, visible lock screen. */
final class SwipeProgress {
    private boolean atRest;
    private boolean done;

    boolean update(boolean visible, boolean fromSwipe, float amount) {
        if (done) return false;
        if (!visible || !(amount >= 0 && amount <= 1)) {
            atRest = false;
            return false;
        }
        if (amount <= .025f) atRest = true;
        if (!fromSwipe && amount > .025f) atRest = false;
        if (atRest && fromSwipe && amount >= .16f) {
            done = true;
            return true;
        }
        return false;
    }
}
