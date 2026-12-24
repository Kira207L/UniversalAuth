package ax.nd.faceunlock.service

import android.content.Intent
import android.os.Bundle
import android.os.Parcel
import android.os.ResultReceiver
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit

class SwipeCallbackTest {
    @Test fun frameworkOnlyClassLoaderCanReceiveAndReply() {
        val heard = CountDownLatch(1)
        val local = object : ResultReceiver(null) {
            override fun onReceiveResult(code: Int, data: Bundle?) {
                if (code == 37) heard.countDown()
            }
        }
        val parcel = Parcel.obtain()
        try {
            val intent = Intent().putExtra("callback", local.forSystemUi())
            intent.writeToParcel(parcel, 0)
            parcel.setDataPosition(0)
            val remote = Intent.CREATOR.createFromParcel(parcel)
            remote.setExtrasClassLoader(ResultReceiver::class.java.classLoader)
            @Suppress("DEPRECATION")
            val callback = checkNotNull(remote.getParcelableExtra<ResultReceiver>("callback"))
            assertEquals(ResultReceiver::class.java, callback.javaClass)
            callback.send(37, null)
            assertTrue(heard.await(2, TimeUnit.SECONDS))
        } finally {
            parcel.recycle()
        }
    }
}
