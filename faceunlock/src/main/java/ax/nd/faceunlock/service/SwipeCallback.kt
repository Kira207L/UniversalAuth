package ax.nd.faceunlock.service

import android.os.Parcel
import android.os.ResultReceiver

/**
 * An Intent writes a Parcelable's concrete class name. The anonymous app
 * callback isn't on SystemUI's class path. Pass just its framework Binder
 * endpoint, re-created as android.os.ResultReceiver before crossing processes.
 */
internal fun ResultReceiver.forSystemUi(): ResultReceiver {
    val parcel = Parcel.obtain()
    return try {
        writeToParcel(parcel, 0)
        parcel.setDataPosition(0)
        ResultReceiver.CREATOR.createFromParcel(parcel)
    } finally {
        parcel.recycle()
    }
}
