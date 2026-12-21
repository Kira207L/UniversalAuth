package ax.nd.faceunlock.util;

import android.app.NotificationManager;
import android.content.Context;

public final class NotificationUtils {
    private NotificationUtils() {}

    /** Clear the setup reminder left by older builds. */
    public static void cancelNotification(Context context) {
        context.getSystemService(NotificationManager.class).cancel(1);
    }
}
