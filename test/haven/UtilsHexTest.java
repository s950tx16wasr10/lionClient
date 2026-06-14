package haven;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;

import org.junit.Test;

/** Round-trip tests for the hex helpers used by the auth/token code. */
public class UtilsHexTest {
    @Test
    public void hexRoundTrip() {
        byte[] in = { 0x00, 0x0f, (byte) 0xa5, (byte) 0xff, 0x10, 0x7e, 0x01 };
        String hex = Utils.byte2hex(in);
        assertEquals(in.length * 2, hex.length());
        assertArrayEquals(in, Utils.hex2byte(hex));
    }

    @Test
    public void emptyRoundTrip() {
        assertArrayEquals(new byte[0], Utils.hex2byte(Utils.byte2hex(new byte[0])));
    }
}
