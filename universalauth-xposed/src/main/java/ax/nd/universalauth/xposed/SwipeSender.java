package ax.nd.universalauth.xposed;

/** Validate the app's claim against Android's identity, never against extras alone.
 * The caller also enforces the signature permission on the ordered broadcast. */
final class SwipeSender {
    static final String PACKAGE = "ax.nd.faceunlock";
    static final int DISABLED = -1, UNKNOWN = -2, CONFLICT = -3;

    static int resolve(int claim, int uid, String name, int installed) {
        if (claim < 0 || (name != null && !PACKAGE.equals(name))
                || (uid >= 0 && uid != claim) || (installed >= 0 && installed != claim)) {
            return CONFLICT;
        }
        // Android 14+ can supply both independently of package visibility.
        if (uid == claim && PACKAGE.equals(name)) return uid;
        return installed == claim ? installed : UNKNOWN;
    }

    private SwipeSender() {}
}
