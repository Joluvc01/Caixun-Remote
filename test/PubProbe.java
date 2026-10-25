import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.util.zip.CRC32;

/**
 * Flujo de autorización de una clave NUEVA (como la que generará el móvil):
 *   CNXN -> AUTH token -> firma (arg0=2, rechazada) -> AUTH token -> AUTH PUBKEY (arg0=N) -> ¿CNXN?
 *
 * Uso: PubProbe <arg0Pubkey> <host> <port> <segundosDeEspera> <dirClave>
 */
public class PubProbe {

    static final int CMD_CNXN = 0x4e584e43, CMD_AUTH = 0x48545541;

    public static void main(String[] a) throws Exception {
        int pubArg = Integer.parseInt(a[0]);
        String host = a[1];
        int port = Integer.parseInt(a[2]);
        int waitSec = Integer.parseInt(a[3]);
        File keyDir = new File(a[4]);

        KeyPair kp = loadOrCreate(keyDir);
        System.out.println("clave nueva SHA-256: " + fp(kp));

        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 5000);
        s.setSoTimeout(15000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        send(out, CMD_CNXN, 0x01000001, 256 * 1024, "host::\0".getBytes(StandardCharsets.US_ASCII));

        Msg m = read(in);
        System.out.println("recv " + cmd(m.command) + " arg0=" + m.arg0 + " len=" + m.payload.length);
        if (m.command != CMD_AUTH) throw new IOException("esperaba AUTH");

        send(out, CMD_AUTH, 2, 0, sign(kp, m.payload));
        System.out.println("enviada firma (arg0=2)");

        m = read(in);
        System.out.println("recv " + cmd(m.command) + " arg0=" + m.arg0 + " len=" + m.payload.length);

        if (m.command == CMD_AUTH) {
            send(out, CMD_AUTH, pubArg, 0, pubBlob(kp));
            System.out.println("enviada pubkey con arg0=" + pubArg + " -> esperando " + waitSec + "s (mira la TV)");
            s.setSoTimeout(waitSec * 1000);
            try {
                Msg r = read(in);
                System.out.println("REPLY " + cmd(r.command) + " arg0=" + r.arg0 + " len=" + r.payload.length
                        + (r.command == CMD_CNXN ? "   <<< CLAVE ACEPTADA" : ""));
            } catch (Exception e) {
                System.out.println("sin respuesta (" + e.getClass().getSimpleName() + ")");
            }
        } else if (m.command == CMD_CNXN) {
            System.out.println("ya estaba autorizada (no hace falta diálogo)");
        }
        s.close();
    }

    // misma firma que AdbClient: DigestInfo(SHA-1, token) en crudo
    static byte[] sign(KeyPair kp, byte[] token) throws Exception {
        byte[] prefix = new byte[]{
                0x30, (byte) (13 + token.length),
                0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00,
                0x04, (byte) token.length
        };
        byte[] di = new byte[prefix.length + token.length];
        System.arraycopy(prefix, 0, di, 0, prefix.length);
        System.arraycopy(token, 0, di, prefix.length, token.length);
        javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
        c.init(javax.crypto.Cipher.ENCRYPT_MODE, kp.getPrivate());
        return c.doFinal(di);
    }

    static byte[] pubBlob(KeyPair kp) throws IOException {
        byte[] pub = kp.getPublic().getEncoded();
        byte[] comment = "caixun-remote@android\0".getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        le(b, pub.length); b.write(pub);
        le(b, comment.length); b.write(comment);
        return b.toByteArray();
    }

    static void le(ByteArrayOutputStream b, int v) {
        b.write(v & 0xff); b.write((v >> 8) & 0xff); b.write((v >> 16) & 0xff); b.write((v >> 24) & 0xff);
    }

    static KeyPair loadOrCreate(File dir) throws Exception {
        dir.mkdirs();
        File privF = new File(dir, "k.priv"), pubF = new File(dir, "k.pub");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (privF.exists()) {
            byte[] p = java.util.Base64.getDecoder().decode(new String(java.nio.file.Files.readAllBytes(privF.toPath())).trim());
            byte[] u = java.util.Base64.getDecoder().decode(new String(java.nio.file.Files.readAllBytes(pubF.toPath())).trim());
            return new KeyPair(kf.generatePublic(new java.security.spec.X509EncodedKeySpec(u)),
                    kf.generatePrivate(new java.security.spec.PKCS8EncodedKeySpec(p)));
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        java.nio.file.Files.write(privF.toPath(),
                java.util.Base64.getEncoder().encode(kp.getPrivate().getEncoded()));
        java.nio.file.Files.write(pubF.toPath(),
                java.util.Base64.getEncoder().encode(kp.getPublic().getEncoded()));
        return kp;
    }

    static String fp(KeyPair kp) throws Exception {
        MessageDigest md = MessageDigest.getInstance("SHA-256");
        byte[] d = md.digest(kp.getPublic().getEncoded());
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < 8; i++) sb.append(String.format("%02X", d[i]));
        return sb.toString();
    }

    static final class Msg { int command, arg0, arg1; byte[] payload; }

    static Msg read(InputStream in) throws IOException {
        byte[] h = readFully(in, 24);
        ByteBuffer b = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.command = b.getInt(); m.arg0 = b.getInt(); m.arg1 = b.getInt();
        int len = b.getInt(); b.getInt(); b.getInt();
        m.payload = len > 0 ? readFully(in, len) : new byte[0];
        return m;
    }

    static void send(OutputStream out, int c, int a0, int a1, byte[] p) throws IOException {
        ByteBuffer b = ByteBuffer.allocate(24 + p.length).order(ByteOrder.LITTLE_ENDIAN);
        CRC32 crc = new CRC32(); crc.update(p);
        b.putInt(c).putInt(a0).putInt(a1).putInt(p.length).putInt((int) crc.getValue())
                .putInt(c ^ 0xFFFFFFFF).put(p);
        out.write(b.array()); out.flush();
    }

    static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n]; int off = 0;
        while (off < n) { int r = in.read(b, off, n - off); if (r < 0) throw new EOFException(); off += r; }
        return b;
    }

    static String cmd(int c) {
        return "" + (char) (c & 0xff) + (char) ((c >> 8) & 0xff) + (char) ((c >> 16) & 0xff) + (char) ((c >> 24) & 0xff);
    }
}
