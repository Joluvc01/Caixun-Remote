import java.io.*;
import java.net.*;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.*;
import java.security.spec.X509EncodedKeySpec;
import java.util.zip.CRC32;

/**
 * adbd simulado: implementa el mismo handshake y streams que el adbd real de Android
 * para validar AdbClient sin la TV.
 *
 * Ruta 1 (clave desconocida): AUTH TOKEN -> (firma rechazada) -> AUTH TOKEN -> AUTH PUBKEY -> CNXN
 * Ruta 2 (clave conocida):    AUTH TOKEN -> AUTH SIGNATURE verificada -> CNXN
 * Streams: OPEN "shell:cmd" -> OKAY -> WRTE(s) con la salida -> CLSE
 */
public class FakeAdbd {

    private static final int CMD_CNXN = 0x4e584e43, CMD_AUTH = 0x48545541, CMD_OPEN = 0x4e45504f,
            CMD_OKAY = 0x59414b4f, CMD_CLSE = 0x45534c43, CMD_WRTE = 0x45545257;
    private static final int AUTH_TOKEN = 0, AUTH_SIGNATURE = 1, AUTH_RSAPUBLICKEY = 2;
    private static final int MAX_PAYLOAD = 4096; // como adbd clásico: fuerza varios WRTE

    private static PublicKey knownKey = null; // "clave autorizada" de la ruta 2
    private static final boolean VERBOSE = System.getProperty("v") != null;

    public static void main(String[] args) throws Exception {
        int port = args.length > 0 ? Integer.parseInt(args[0]) : 5555;
        try (ServerSocket ss = new ServerSocket(port)) {
            System.out.println("FakeAdbd escuchando en " + port);
            while (true) {
                Socket s = ss.accept();
                s.setTcpNoDelay(true);
                new Thread(() -> handle(s)).start();
            }
        }
    }

    private static void handle(Socket s) {
        try (Socket sock = s) {
            InputStream in = new BufferedInputStream(sock.getInputStream());
            OutputStream out = new BufferedOutputStream(sock.getOutputStream());
            Object wlock = new Object();

            // 1) el cliente manda primero CNXN
            Msg hello = read(in);
            if (hello.command != CMD_CNXN) throw new IOException("esperaba CNXN");
            log("CNXN del cliente (maxdata=" + hello.arg1 + ")");

            // 2) autenticación
            PublicKey pub = knownKey;
            if (pub == null) {
                send(out, wlock, CMD_AUTH, AUTH_TOKEN, 0, token());
                Msg m1 = read(in);
                log("AUTH cmd=" + cmd(m1.command) + " arg0=" + m1.arg0 + " len=" + m1.payload.length);
                if (m1.command != CMD_AUTH || m1.arg0 != AUTH_SIGNATURE)
                    throw new IOException("esperaba firma");
                // sin clave conocida: rechazamos y pedimos la pública (como adbd)
                send(out, wlock, CMD_AUTH, AUTH_TOKEN, 0, token());
                Msg m2 = read(in);
                log("AUTH cmd=" + cmd(m2.command) + " arg0=" + m2.arg0);
                if (m2.command != CMD_AUTH || m2.arg0 != AUTH_RSAPUBLICKEY)
                    throw new IOException("esperaba clave pública");
                pub = parsePubKey(m2.payload);
                knownKey = pub;
                log("clave pública recibida y guardada (" + pub.getAlgorithm() + ")");
            } else {
                send(out, wlock, CMD_AUTH, AUTH_TOKEN, 0, token());
                Msg m1 = read(in);
                log("AUTH cmd=" + cmd(m1.command) + " arg0=" + m1.arg0 + " len=" + m1.payload.length);
                if (m1.command != CMD_AUTH || m1.arg0 != AUTH_SIGNATURE)
                    throw new IOException("esperaba firma");
                Signature v = Signature.getInstance("SHA1withRSA");
                v.initVerify(pub);
                byte[] tok = lastToken;
                if (!v.verify(m1.payload)) throw new IOException("FIRMA INVALIDA");
                log("firma verificada OK contra la clave conocida");
            }

            // 3) aceptación
            send(out, wlock, CMD_CNXN, 0x01000001, 1024 * 1024, "device::\0".getBytes(StandardCharsets.US_ASCII));
            log("CNXN enviado -> conectado");

            // 4) streams shell
            int localSeq = 1;
            while (true) {
                Msg m = read(in);
                if (m.command == CMD_OPEN) {
                    String dest = new String(m.payload, StandardCharsets.UTF_8).replace("\0", "");
                    int remoteId = localSeq++;
                    int localId = m.arg0;
                    log("OPEN local=" + localId + " destino=" + dest);
                    send(out, wlock, CMD_OKAY, remoteId, localId, new byte[0]);
                    byte[] outBytes = runShell(dest);
                    for (int i = 0; i < outBytes.length; i += MAX_PAYLOAD) {
                        int n = Math.min(MAX_PAYLOAD, outBytes.length - i);
                        byte[] chunk = new byte[n];
                        System.arraycopy(outBytes, i, chunk, 0, n);
                        send(out, wlock, CMD_WRTE, remoteId, localId, chunk);
                        Msg ok = read(in); // el OKAY del cliente
                        if (ok.command != CMD_OKAY) throw new IOException("esperaba OKAY tras WRTE");
                    }
                    send(out, wlock, CMD_CLSE, remoteId, localId, new byte[0]);
                    log("CLSE enviado (stream cerrado)");
                }
            }
        } catch (EOFException e) {
            log("cliente desconectado");
        } catch (Exception e) {
            System.out.println("  !! " + e);
        }
    }

    private static byte[] lastToken;

    private static byte[] token() {
        byte[] t = new byte[20];
        new SecureRandom().nextBytes(t);
        lastToken = t;
        return t;
    }

    /** Formato ADB: [u32 len][DER][u32 comment][comment] */
    private static PublicKey parsePubKey(byte[] blob) throws Exception {
        ByteBuffer bb = ByteBuffer.wrap(blob).order(ByteOrder.LITTLE_ENDIAN);
        int klen = bb.getInt();
        byte[] der = new byte[klen];
        bb.get(der);
        int clen = bb.getInt();
        byte[] comment = new byte[clen];
        bb.get(comment);
        log("pubkey comment=" + new String(comment, StandardCharsets.US_ASCII).trim());
        return KeyFactory.getInstance("RSA").generatePublic(new X509EncodedKeySpec(der));
    }

    /** Ejecuta el comando como lo haría adbd (sh -c) y devuelve la salida. */
    private static byte[] runShell(String dest) {
        String cmd = dest.startsWith("shell:") ? dest.substring(6)
                : dest.startsWith("exec-out:") ? dest.substring(9) : dest;
        if (cmd.startsWith("exec-out screencap")) {
            try {
                return Files_read("fake-screen.png");
            } catch (Exception e) { /* cae al shell */ }
        }
        try {
            Process p = new ProcessBuilder("/bin/sh", "-c", cmd)
                    .redirectErrorStream(true).start();
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            InputStream is = p.getInputStream();
            long deadline = System.currentTimeMillis() + 5000;
            while (System.currentTimeMillis() < deadline && (r = is.read(buf)) > 0) b.write(buf, 0, r);
            p.destroy();
            return b.toByteArray();
        } catch (Exception e) {
            return ("error: " + e + "\n").getBytes();
        }
    }

    private static byte[] Files_read(String path) throws IOException {
        try (FileInputStream f = new FileInputStream(path)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] buf = new byte[8192];
            int r;
            while ((r = f.read(buf)) > 0) b.write(buf, 0, r);
            return b.toByteArray();
        }
    }

    // --------------------------------------------------------------- framing

    private static final class Msg {
        final int command, arg0, arg1;
        final byte[] payload;
        Msg(int c, int a0, int a1, byte[] p) { command = c; arg0 = a0; arg1 = a1; payload = p; }
    }

    private static Msg read(InputStream in) throws IOException {
        byte[] h = readFully(in, 24);
        ByteBuffer bb = ByteBuffer.wrap(h).order(ByteOrder.LITTLE_ENDIAN);
        int c = bb.getInt(), a0 = bb.getInt(), a1 = bb.getInt(), len = bb.getInt();
        bb.getInt(); // crc
        int magic = bb.getInt();
        if (magic != (c ^ 0xFFFFFFFF)) throw new IOException("magic incorrecto en " + cmd(c));
        byte[] p = len > 0 ? readFully(in, len) : new byte[0];
        CRC32 crc = new CRC32();
        crc.update(p);
        if (len > 0 && (int) crc.getValue() != bb0(h)) log("AVISO: crc distinto en " + cmd(c));
        return new Msg(c, a0, a1, p);
    }

    private static int bb0(byte[] h) {
        return ByteBuffer.wrap(h, 16, 4).order(ByteOrder.LITTLE_ENDIAN).getInt();
    }

    private static void send(OutputStream out, Object lock, int c, int a0, int a1, byte[] p) throws IOException {
        ByteBuffer bb = ByteBuffer.allocate(24 + p.length).order(ByteOrder.LITTLE_ENDIAN);
        bb.putInt(c).putInt(a0).putInt(a1);
        CRC32 crc = new CRC32();
        crc.update(p);
        bb.putInt(p.length).putInt((int) crc.getValue()).putInt(c ^ 0xFFFFFFFF);
        bb.put(p);
        synchronized (lock) {
            out.write(bb.array());
            out.flush();
        }
    }

    private static byte[] readFully(InputStream in, int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException();
            off += r;
        }
        return b;
    }

    private static String cmd(int c) {
        return new String(new byte[]{(byte) c, (byte) (c >> 8), (byte) (c >> 16), (byte) (c >> 24)},
                StandardCharsets.US_ASCII);
    }

    private static void log(String s) {
        if (VERBOSE || true) System.out.println("  [adbd] " + s);
    }
}
