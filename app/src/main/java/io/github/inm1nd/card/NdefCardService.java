package io.github.inm1nd.card;

import android.nfc.cardemulation.HostApduService;
import android.os.Bundle;

import java.util.Arrays;

/**
 * Makes the phone look like an NFC Forum Type 4 tag holding one NDEF message, so another phone
 * that touches it opens the link / contact as if it read a sticker. Silent while {@link #ndef} is null.
 */
public class NdefCardService extends HostApduService {
    /** NDEF message to serve; set by MainActivity while "Tap to share" is on. */
    static volatile byte[] ndef;
    /** Called once a reader has fetched the whole message. */
    static volatile Runnable onSent;

    private static final byte[] OK = {(byte) 0x90, 0x00};
    private static final byte[] NOT_FOUND = {0x6A, (byte) 0x82};
    private static final byte[] SELECT_APP = hex("00A4040007D276000085010100");

    private byte[] file; // currently selected file: capability container or NDEF file
    private boolean ndefSelected;

    @Override
    public byte[] processCommandApdu(byte[] apdu, Bundle extras) {
        byte[] msg = ndef;
        if (msg == null) return NOT_FOUND;

        if (startsWith(apdu, Arrays.copyOf(SELECT_APP, 12))) { file = null; return OK; } // Le byte is optional
        if (selectsFile(apdu, 0x03)) { file = capabilityContainer(msg.length + 2); ndefSelected = false; return OK; }
        if (selectsFile(apdu, 0x04)) { file = withLength(msg); ndefSelected = true; return OK; }

        if (apdu.length >= 5 && apdu[0] == 0x00 && apdu[1] == (byte) 0xB0 && file != null) { // READ BINARY
            int offset = ((apdu[2] & 0xFF) << 8) | (apdu[3] & 0xFF);
            int le = apdu[4] & 0xFF;
            if (le == 0) le = 256;
            if (offset > file.length) return NOT_FOUND;
            int end = Math.min(file.length, offset + le);
            byte[] out = Arrays.copyOf(Arrays.copyOfRange(file, offset, end), end - offset + 2);
            out[out.length - 2] = (byte) 0x90;
            if (ndefSelected && end == file.length) { // last chunk of the message went out
                Runnable r = onSent;
                if (r != null) r.run();
            }
            return out;
        }
        return NOT_FOUND;
    }

    @Override
    public void onDeactivated(int reason) {
        file = null;
        ndefSelected = false;
    }

    /** CC file, NFC Forum Type 4 Tag v2.0: read-only NDEF file E104, 127-byte reads. */
    private static byte[] capabilityContainer(int maxNdef) {
        return new byte[]{
                0x00, 0x0F, 0x20, 0x00, 0x7F, 0x00, 0x7F,
                0x04, 0x06, (byte) 0xE1, 0x04, (byte) (maxNdef >> 8), (byte) maxNdef, 0x00, (byte) 0xFF};
    }

    private static byte[] withLength(byte[] msg) {
        byte[] f = new byte[msg.length + 2];
        f[0] = (byte) (msg.length >> 8);
        f[1] = (byte) msg.length;
        System.arraycopy(msg, 0, f, 2, msg.length);
        return f;
    }

    /** SELECT by file id E1xx (CC = E103, NDEF = E104); readers differ on P2, so only the id is checked. */
    private static boolean selectsFile(byte[] a, int id) {
        return a.length >= 7 && a[0] == 0x00 && a[1] == (byte) 0xA4 && a[2] == 0x00 && a[4] == 0x02
                && a[5] == (byte) 0xE1 && a[6] == (byte) id;
    }

    private static boolean startsWith(byte[] a, byte[] prefix) {
        return a.length >= prefix.length && Arrays.equals(Arrays.copyOf(a, prefix.length), prefix);
    }

    private static byte[] hex(String s) {
        byte[] b = new byte[s.length() / 2];
        for (int i = 0; i < b.length; i++) b[i] = (byte) Integer.parseInt(s.substring(2 * i, 2 * i + 2), 16);
        return b;
    }
}
