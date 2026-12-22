package ax.nd.faceunlock.camera;

import org.junit.Test;
import static org.junit.Assert.*;
import java.nio.ByteBuffer;

public class Nv21Test {
    @Test public void contiguousDirectBufferKeepsOffsetAndLimit() {
        ByteBuffer buffer = ByteBuffer.allocateDirect(8);
        buffer.put(new byte[]{0,1,2,3,4,5,6,7}).flip();
        buffer.position(1);
        buffer.limit(7);
        byte[] dest = new byte[8];
        Nv21.plane(buffer,3,1,3,2,dest,1,1);
        assertArrayEquals(new byte[]{0,1,2,3,4,5,6,0}, dest);
        assertEquals(1, buffer.position());
        assertEquals(7, buffer.limit());
    }

    @Test public void paddedPlanarAndInterleavedChromaPreservePosition() {
        byte[] dest = new byte[16];
        ByteBuffer padded = ByteBuffer.wrap(new byte[]{0,1,2,3,4,0,0,5,6,7,8});
        padded.position(1);
        Nv21.plane(padded, 6, 1, 4, 2, dest, 0, 1);
        assertEquals(1, padded.position());
        Nv21.plane(ByteBuffer.wrap(new byte[]{9,0,11,0,13,0,15}), 4, 2, 2, 2, dest, 8, 2);
        Nv21.plane(ByteBuffer.wrap(new byte[]{10,12,14,16}), 2, 1, 2, 2, dest, 9, 2);
        assertArrayEquals(new byte[]{1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16}, dest);
    }
}
