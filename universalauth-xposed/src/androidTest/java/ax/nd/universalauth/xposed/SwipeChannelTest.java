package ax.nd.universalauth.xposed;

import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.os.Messenger;
import android.os.Process;
import android.os.ResultReceiver;
import android.os.SystemClock;

import androidx.test.platform.app.InstrumentationRegistry;
import org.junit.After;
import org.junit.Test;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;
import ax.nd.universalauth.xposed.common.SwipeWindow;
import static ax.nd.universalauth.xposed.common.XposedConstants.*;
import static org.junit.Assert.*;

/** Uses no real Keyguard or camera. A plain host simulates a ROM without a swipe callback. */
public class SwipeChannelTest {
    private final KeyguardSwipeObserver observer = new KeyguardSwipeObserver();
    private final LinkedBlockingQueue<Integer> replies = new LinkedBlockingQueue<>();
    private final ResultReceiver result = new ResultReceiver(new Handler(Looper.getMainLooper())) {
        @Override protected void onReceiveResult(int code, Bundle data) {
            if (data != null) {
                endpoint = data.getParcelable(EXTRA_SWIPE_CONTROL);
                protocol = data.getInt(EXTRA_SWIPE_PROTOCOL);
                controlStatus = data.getInt(EXTRA_CONTROL_STATUS, -1);
            }
            replies.offer(code);
        }
    };
    private volatile Messenger endpoint;
    private volatile int protocol, controlStatus;
    private long start;

    private void main(Runnable block) {
        InstrumentationRegistry.getInstrumentation().runOnMainSync(block);
    }

    private Messenger watch(int uid) throws Exception {
        start = SystemClock.elapsedRealtime();
        endpoint = null;
        main(() -> observer.watch(new Object(), new SwipeWindow(start, start, 0), result, uid));
        assertEquals(Integer.valueOf(SWIPE_CONTROL_ONLY), replies.poll(1, TimeUnit.SECONDS));
        assertEquals(SWIPE_PROTOCOL, protocol);
        assertEquals(CONTROL_VERIFIED, controlStatus);
        assertNotNull(endpoint);
        return endpoint;
    }

    private boolean consume() {
        AtomicBoolean success = new AtomicBoolean();
        main(() -> {
            long now = SystemClock.elapsedRealtime();
            success.set(observer.consume(start, now, now, 0));
        });
        return success.get();
    }

    @Test public void filteredPackageUsesSharedAndroidIdentity() throws Exception {
        int me = Process.myUid();
        Messenger channel = watch(SwipeSender.resolve(me, me, SwipeSender.PACKAGE, -1));
        channel.send(Message.obtain(null, SWIPE_CONTROL_UP));
        assertEquals(Integer.valueOf(SWIPE_CONTROL_OBSERVED), replies.poll(1, TimeUnit.SECONDS));
        assertTrue(consume());
    }

    @Test public void missingSenderAndDisabledControlHaveDistinctDiagnoses() throws Exception {
        for (int uid : new int[]{SwipeSender.DISABLED, SwipeSender.UNKNOWN}) {
            start = SystemClock.elapsedRealtime();
            main(() -> observer.watch(new Object(), new SwipeWindow(start, start, 0), result, uid));
            assertEquals(Integer.valueOf(SWIPE_UNAVAILABLE), replies.poll(1, TimeUnit.SECONDS));
            assertEquals(uid == SwipeSender.DISABLED ? CONTROL_OFF : CONTROL_UNKNOWN, controlStatus);
            assertNull(endpoint);
            assertFalse(consume());
        }
    }

    @After public void clear() { main(observer::clear); }

    @Test public void oneConfirmationOnApprovedChannel() throws Exception {
        Messenger link = watch(Process.myUid());
        assertTrue(replies.isEmpty());
        link.send(Message.obtain(null, SWIPE_CONTROL_UP));
        assertEquals(Integer.valueOf(SWIPE_CONTROL_OBSERVED), replies.poll(1, TimeUnit.SECONDS));
        assertTrue(consume());
        assertFalse(consume());
    }

    @Test public void earlierWakeCannotConfirmReplacement() throws Exception {
        Messenger old = watch(Process.myUid());
        watch(Process.myUid());
        old.send(Message.obtain(null, SWIPE_CONTROL_UP));
        assertNull(replies.poll(200, TimeUnit.MILLISECONDS));
        assertFalse(consume());
    }

    @Test public void rejectWrongUidAndMissingGesture() throws Exception {
        Messenger link = watch(Process.myUid() + 1);
        link.send(Message.obtain(null, SWIPE_CONTROL_UP));
        assertNull(replies.poll(200, TimeUnit.MILLISECONDS));
        assertFalse(consume());
        watch(Process.myUid());
        assertFalse(consume());
    }
}
