import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;
import java.util.Base64;
import java.util.zip.CRC32;

/**
 * Sondeo: ¿qué respuesta espera el adbd de la TV tras su AUTH?
 *   sig1 = AUTH arg0=1 (SIGNATURE) con firma SHA1-RSA del token
 *   sig2 = AUTH arg0=2 con la misma firma
 *   pub1 = AUTH arg0=1 con el blob de clave pública ADB
 *   pub2 = AUTH arg0=2 con el blob de clave pública ADB
 *   raw2 = AUTH arg0=2 con los 256 bytes que envió adb oficial (replay, por si acaso)
 * Si responde CNXN, ese modo es el correcto.
 */
public class AuthProbe {

    static final int CMD_CNXN = 0x4e584e43, CMD_AUTH = 0x48545541;
    static final int SIG = 1, PUB = 2;

    public static void main(String[] a) throws Exception {
        String mode = a.length > 0 ? a[0] : "sig1";
        String host = a.length > 1 ? a[1] : "192.168.1.17";
        int port = a.length > 2 ? Integer.parseInt(a[2]) : 5555;

        KeyPair kp = laptopKey();
        byte[] blob = pubBlob(kp);

        Socket s = new Socket();
        s.connect(new InetSocketAddress(host, port), 5000);
        s.setSoTimeout(15000);
        InputStream in = s.getInputStream();
        OutputStream out = s.getOutputStream();

        // 0) el host manda CNXN primero (como el adb real); la TV responde AUTH
        send(out, CMD_CNXN, 0x01000001, 256 * 1024, "host::\0".getBytes(StandardCharsets.US_ASCII));

        // 1) leemos el AUTH del dispositivo
        Msg auth = read(in);
        System.out.println(mode + ": recv " + printable(auth.command)
                + " arg0=" + auth.arg0 + " len=" + auth.payload.length
                + " token=" + hex(auth.payload, Math.min(20, auth.payload.length)));

        // 2) respondemos con el modo elegido
        byte[] resp;
        int arg0;
        switch (mode) {
            case "sig1": arg0 = SIG; resp = sign(kp, auth.payload); break;
            case "sig2": arg0 = PUB; resp = sign(kp, auth.payload); break;
            case "pub1": arg0 = SIG; resp = blob; break;
            case "pub2": arg0 = PUB; resp = blob; break;
            default:     arg0 = PUB; resp = h("925d05016bd95c6130c1b323ce54636ec26299edb3c2432d9874bc95de6a1321"
                            + "ae050da7fc043b1035609260780d47e1cd3e7d7eb62663dfb4c61442dbbc4a3f"
                            + "12fa8e331c9c010d97f4f75cd20870a37eca7eb3cfab3e828e95e184d403124d"
                            + "c7353d3b696913eda6698d7488a7e7b0c915dc0bd564be133b100de212f09d38"
                            + "f6679c2daf80c0d5ab76ae888daf3f790795f160f3aad252d5135bc192e7ec57"
                            + "4e9401ce896a24c426c45843cdf6223afd494658e455a13c3d03aa69935167c1"
                            + "9a975361c23559fb0d329ccb4d717f0e65f7d2d2854002428e5e7e7fc942a61d"
                            + "4a9a5314cf1f3f311613881ea8dd868a97f1b7a1c2615c829da2d33fba597b46");
        }
        send(out, CMD_AUTH, arg0, 0, resp);
        System.out.println(mode + ": enviado AUTH arg0=" + arg0 + " " + resp.length + "B");

        // 3) ¿responde CNXN?
        try {
            Msg r = read(in);
            System.out.println(mode + ": REPLY " + printable(r.command) + " arg0=" + r.arg0
                    + " len=" + r.payload.length
                    + (r.command == CMD_CNXN ? "   <<< ¡CONECTADO!" : ""));
            if (r.command == CMD_AUTH) System.out.println("   (otro AUTH: arg0=" + r.arg0 + ")");
        } catch (Exception e) {
            System.out.println(mode + ": SIN RESPUESTA (" + e.getClass().getSimpleName() + ")");
        }
        s.close();
    }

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
        byte[] comment = "probe@host\0".getBytes(StandardCharsets.US_ASCII);
        ByteArrayOutputStream b = new ByteArrayOutputStream();
        le(b, pub.length); b.write(pub);
        le(b, comment.length); b.write(comment);
        return b.toByteArray();
    }

    static void le(ByteArrayOutputStream b, int v) {
        b.write(v & 0xff); b.write((v >> 8) & 0xff); b.write((v >> 16) & 0xff); b.write((v >> 24) & 0xff);
    }

    static KeyPair laptopKey() throws Exception {
        String pem = new String(Files.readAllBytes(Paths.get(System.getProperty("user.home"), ".android/adbkey")));
        byte[] der = Base64.getMimeDecoder().decode(
                pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", ""));
        PrivateKey priv = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
        PublicKey pub = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        return new KeyPair(pub, priv);
    }

    static final class Msg {
        int command, arg0, arg1; byte[] payload;
    }

    static Msg read(InputStream in) throws IOException {
        byte[] h = readFully(in, 24);
        ByteBuffer bb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        Msg m = new Msg();
        m.command = bb.getInt(); m.arg0 = bb.getInt(); m.arg1 = bb.getInt();
        int len = bb.getInt();
        bb.getInt(); bb.getInt();
        m.payload = len > 0 ? readFully(in, len) : new byte[0];
        return m;
    }

    static void send(OutputStream out, int c, int a0, int a1, byte[] p) throws IOException {
        ByteBuffer bb = ByteBuffer.allocate(24 + p.length).order(ByteOrder.LITTLE_ENDIAN);
        CRC32 crc = new CRC32(); crc.update(p);
        bb.putInt(c).putInt(a0).putInt(a1).putInt(p.length).putInt((int) crc.getValue())
          .putInt(c ^ 0xFFFFFFFF).put(p);
        out.write(bb.array()); out.flush();
    }

    static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n]; int off = 0;
        while (off < n) { int r = in.read(b, off, n - off); if (r < 0) throw new EOFException(); off += r; }
        return b;
    }

    static String printable(int c) {
        return "" + (char) (c & 0xff) + (char) ((c >> 8) & 0xff) + (char) ((c >> 16) & 0xff) + (char) ((c >> 24) & 0xff);
    }

    static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(String.format("%02x", b[i]));
        return sb.toString();
    }

    static byte[] h(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return r;
    }
}
