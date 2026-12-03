package io.github.inm1nd.card;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import java.io.ByteArrayOutputStream;
import java.util.Arrays;

import org.junit.Test;

/** Plays the reader side of an NFC Forum Type 4 tag read, the way a phone does, and checks the message comes back intact. */
public class NdefCardServiceTest {
    private final NdefCardService tag = new NdefCardService();

    private byte[] send(String hex) {
        byte[] b = new byte[hex.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(hex.substring(2 * i, 2 * i + 2), 16);
        return tag.processCommandApdu(b, null);
    }

    private static void ok(byte[] r) {
        assertEquals((byte) 0x90, r[r.length - 2]);
        assertEquals(0x00, r[r.length - 1]);
    }

    private byte[] read(int offset, int le) {
        byte[] r = send(String.format("00B0%04X%02X", offset, le));
        ok(r);
        return Arrays.copyOf(r, r.length - 2);
    }

    @Test
    public void silentWhenOff() {
        NdefCardService.ndef = null;
        assertArrayEquals(new byte[]{0x6A, (byte) 0x82}, send("00A4040007D276000085010100"));
    }

    @Test
    public void readerGetsWholeMessage() {
        byte[] msg = new byte[300]; // longer than one 127-byte read
        for (int i = 0; i < msg.length; i++) msg[i] = (byte) i;
        NdefCardService.ndef = msg;
        boolean[] sent = {false};
        NdefCardService.onSent = () -> sent[0] = true;

        ok(send("00A4040007D276000085010100"));
        ok(send("00A4000C02E103"));
        byte[] cc = read(0, 15);
        assertEquals(0x0F, cc[1]);
        assertEquals((byte) 0xE1, cc[9]);
        assertEquals(0x04, cc[10]);
        int mle = ((cc[3] & 0xFF) << 8) | (cc[4] & 0xFF);

        ok(send("00A4000002E104")); // P2 = 00 variant
        byte[] nlen = read(0, 2);
        int len = ((nlen[0] & 0xFF) << 8) | (nlen[1] & 0xFF);
        assertEquals(msg.length, len);
        assertTrue(!sent[0]);

        ByteArrayOutputStream got = new ByteArrayOutputStream();
        for (int off = 2; off < len + 2; off += mle) {
            byte[] chunk = read(off, Math.min(mle, len + 2 - off));
            got.write(chunk, 0, chunk.length);
        }
        assertArrayEquals(msg, got.toByteArray());
        assertTrue(sent[0]);
    }
}
