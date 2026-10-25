import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/** Vuelca en hex los primeros mensajes que manda la TV tras nuestro CNXN. */
public class RawDump {
    public static void main(String[] a) throws Exception {
        String host = a.length > 0 ? a[0] : "192.168.1.17";
        int port = a.length > 1 ? Integer.parseInt(a[1]) : 5555;
        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 5000);
        s.setSoTimeout(10000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        // CNXN como lo manda AdbClient
        byte[] payload = "host::\0".getBytes("US-ASCII");
        ByteBuffer bb = ByteBuffer.allocate(24 + payload.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(0x4e584e43).putInt(0x01000001).putInt(256 * 1024);
        java.util.zip.CRC32 crc = new java.util.zip.CRC32();
        crc.update(payload);
        bb.putInt(payload.length).putInt((int) crc.getValue()).putInt(0x4e584e43 ^ 0xFFFFFFFF);
        bb.put(payload);
        out.write(bb.array());
        out.flush();

        for (int i = 0; i < 3; i++) {
            byte[] h = readFully(in, 24);
            ByteBuffer r = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
            int c = r.getInt(), a0 = r.getInt(), a1 = r.getInt(), len = r.getInt();
            r.getInt();
            int magic = r.getInt();
            String cmdStr = new String(new byte[]{(byte) c, (byte) (c >> 8), (byte) (c >> 16), (byte) (c >> 24)}, "US-ASCII");
            System.out.println("msg " + i + ": cmd=" + printable(c) + " ascii=[" + cmdStr + "]"
                    + " arg0=" + a0 + " arg1=" + a1 + " len=" + len
                    + " magicOK=" + (magic == (c ^ 0xFFFFFFFF)));
            if (len > 0) {
                byte[] p = readFully(in, Math.min(len, 64));
                System.out.println("   payload(" + len + "): " + hex(p, Math.min(len, 64)));
                for (int k = 64; k < len; k += 1) readFully(in, 1);
            }
            if (c == 0x4e584e43) break;
        }
        s.close();
    }

    static String printable(int c) {
        return "" + (char) (c & 0xff) + (char) ((c >> 8) & 0xff) + (char) ((c >> 16) & 0xff) + (char) ((c >> 24) & 0xff);
    }

    static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(String.format("%02x ", b[i]));
        return sb.toString();
    }

    static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException();
            off += r;
        }
        return b;
    }
}
