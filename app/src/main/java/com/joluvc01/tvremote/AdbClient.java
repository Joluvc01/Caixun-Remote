package com.joluvc01.tvremote;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayOutputStream;
import java.io.Closeable;
import java.io.EOFException;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.MessageDigest;
import java.security.PrivateKey;
import java.security.Signature;
import java.security.spec.PKCS8EncodedKeySpec;
import java.util.zip.CRC32;

/**
 * Cliente ADB mínimo, escrito a mano: abre un socket TCP al adbd de la TV (puerto 5555),
 * hace el handshake con clave RSA y ejecuta comandos shell ("input keyevent ...").
 *
 * Protocolo (ver system/core/adb/protocol.txt de AOSP):
 *   cabecera de 24 bytes little-endian: comando(4 ascii) arg0 arg1 longitud crc32 magic
 *   magic = comando ^ 0xFFFFFFFF
 *   CNXN -> AUTH(TOKEN) -> AUTH(SIGNATURE) -> [AUTH(TOKEN) otra vez] -> AUTH(PUBKEY) -> CNXN
 */
public final class AdbClient implements Closeable {

    private static final int A_VERSION = 0x01000001;
    private static final int A_MAX_PAYLOAD = 256 * 1024;

    private static final int CMD_CNXN = 0x4e584e43;
    private static final int CMD_AUTH = 0x48545541;
    private static final int CMD_OPEN = 0x4e45504f;
    private static final int CMD_OKAY = 0x59414b4f;
    private static final int CMD_CLSE = 0x45534c43;
    private static final int CMD_WRTE = 0x45545257;

    // Valores de AUTH en ESTA TV (desplazados +1 respecto al estándar de AOSP):
    //   la TV manda el token como arg0=1, la firma va en arg0=2 y la clave pública en arg0=3.
    private static final int AUTH_TOKEN = 1;
    private static final int AUTH_SIGNATURE = 2;
    private static final int AUTH_PUBKEY = 3;

    private final String host;
    private final int port;
    private final KeyPair keyPair;

    private Socket socket;
    private InputStream in;
    private OutputStream out;
    private final Object writeLock = new Object();
    private int localIdCounter = 0;
    private int peerMaxPayload = A_MAX_PAYLOAD;

    /** Se invoca (desde el hilo de E/S) cuando la TV pide autorizar la clave nueva. */
    public volatile Runnable onPedirAprobacion;

    public AdbClient(String host, int port, KeyPair keyPair) {
        this.host = host;
        this.port = port;
        this.keyPair = keyPair;
    }

    /** Handshake completo. Si la TV nunca ha visto esta clave, muestra el diálogo de
     *  "¿Permitir depuración USB?" y espera (esperaAprobacionMs) a que el usuario lo acepte. */
    public void connect(int esperaAprobacionMs) throws IOException {
        Socket s = new Socket();
        try {
            s.connect(new InetSocketAddress(host, port), 5000);
            s.setTcpNoDelay(true);
            s.setSoTimeout(15000);
            socket = s;
            in = new BufferedInputStream(s.getInputStream());
            out = new BufferedOutputStream(s.getOutputStream());

            sendMessage(CMD_CNXN, A_VERSION, A_MAX_PAYLOAD, "host::\0".getBytes(StandardCharsets.US_ASCII));

            boolean signatureSent = false;
            boolean pubkeySent = false;
            while (true) {
                Message m = readMessage();
                if (m.command == CMD_AUTH) {
                    // Este adbd (MStar/MediaTek) usa los valores de AUTH desplazados +1
                    // respecto al estándar: manda el TOKEN como arg0=1 y espera la FIRMA
                    // como arg0=2 y la CLAVE PÚBLICA como arg0=3 (comprobado en la TV).
                    if (!signatureSent) {
                        signatureSent = true;
                        sendMessage(CMD_AUTH, AUTH_SIGNATURE, 0, sign(m.payload));
                    } else if (!pubkeySent) {
                        // Clave desconocida: la TV abre el diálogo "¿Permitir depuración
                        // por USB?". Hay que esperar a que el usuario pulse Permitir.
                        pubkeySent = true;
                        Runnable aviso = onPedirAprobacion;
                        if (aviso != null) aviso.run();
                        s.setSoTimeout(Math.max(esperaAprobacionMs, 60_000));
                        sendMessage(CMD_AUTH, AUTH_PUBKEY, 0, pubkeyBlob());
                    } else {
                        throw new IOException("la TV rechazó la clave (¿pulsaste Cancelar?)");
                    }
                } else if (m.command == CMD_CNXN) {
                    int peer = m.arg1 > 0 ? m.arg1 : A_MAX_PAYLOAD;
                    peerMaxPayload = Math.min(A_MAX_PAYLOAD, peer);
                    s.setSoTimeout(15_000);
                    return;
                } else {
                    throw new IOException("mensaje inesperado en el handshake: comando="
                            + printable(m.command) + " arg0=" + m.arg0 + " arg1=" + m.arg1
                            + " len=" + m.payload.length);
                }
            }
        } catch (IOException e) {
            try { s.close(); } catch (IOException ignored) { }
            socket = null;
            throw e;
        }
    }

    public boolean isConnected() {
        return socket != null && socket.isConnected() && !socket.isClosed();
    }

    /**
     * Ejecuta un comando shell y devuelve la salida (stdout+stderr) en crudo.
     * Abre un stream "shell:..." nuevo por comando: simple y fiable en la red local.
     */
    public byte[] exec(String command, int timeoutMs) throws IOException {
        if (!isConnected()) throw new IOException("sin conexión");
        socket.setSoTimeout(timeoutMs);
        try {
            int localId = ++localIdCounter;
            // "exec-out:" va como servicio directo (sin PTY); el resto, por el shell.
            String destination = command.startsWith("exec-out:") ? command : "shell:" + command;
            sendMessage(CMD_OPEN, localId, 0,
                    (destination + "\0").getBytes(StandardCharsets.UTF_8));
            ByteArrayOutputStream buf = new ByteArrayOutputStream();
            int remoteId = -1;
            while (true) {
                Message m = readMessage();
                if (m.command == CMD_OKAY && m.arg1 == localId) {
                    remoteId = m.arg0;
                } else if (m.command == CMD_WRTE && m.arg1 == localId) {
                    buf.write(m.payload);
                    sendMessage(CMD_OKAY, localId, remoteId, new byte[0]);
                } else if (m.command == CMD_CLSE && m.arg1 == localId) {
                    sendMessage(CMD_CLSE, localId, remoteId, new byte[0]);
                    break;
                }
                // AUTH u otros streams se ignoran
            }
            return buf.toByteArray();
        } finally {
            try { socket.setSoTimeout(15_000); } catch (Exception ignored) { }
        }
    }

    /** Atajo: ejecuta y devuelve la salida como texto. */
    public String execText(String command, int timeoutMs) throws IOException {
        return new String(exec(command, timeoutMs), StandardCharsets.UTF_8);
    }

    @Override
    public void close() {
        try { if (socket != null) socket.close(); } catch (IOException ignored) { }
        socket = null;
    }

    // ------------------------------------------------------------------ crypto

    private byte[] sign(byte[] token) throws IOException {
        try {
            // El adbd de esta TV (y adb moderno) trata el token de 20 bytes como un digest
            // ya calculado: hay que firmar DigestInfo(SHA-1, token) en crudo, NO volver a
            // hashear el token. Con "SHA1withRSA" Java hasaría otra vez y la TV lo rechaza.
            byte[] prefix = new byte[]{
                    0x30, (byte) (13 + token.length), // SEQUENCE (11 alg + 2 octet hdr + token)
                    0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e, 0x03, 0x02, 0x1a, 0x05, 0x00, // alg SHA-1
                    0x04, (byte) token.length // OCTET STRING
            };
            byte[] digestInfo = new byte[prefix.length + token.length];
            System.arraycopy(prefix, 0, digestInfo, 0, prefix.length);
            System.arraycopy(token, 0, digestInfo, prefix.length, token.length);

            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(javax.crypto.Cipher.ENCRYPT_MODE, keyPair.getPrivate());
            return c.doFinal(digestInfo);
        } catch (Exception e) {
            throw new IOException("firma RSA fallida: " + e);
        }
    }

    /** Formato ADB: [u32 len clave][clave X.509 DER][u32 len comment][comment + NUL] */
    private byte[] pubkeyBlob() {
        try {
            byte[] pub = keyPair.getPublic().getEncoded(); // SubjectPublicKeyInfo DER
            byte[] comment = "caixun-remote@android\0".getBytes(StandardCharsets.US_ASCII);
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            writeLeInt(b, pub.length);
            b.write(pub);
            writeLeInt(b, comment.length);
            b.write(comment);
            return b.toByteArray();
        } catch (IOException e) {
            throw new AssertionError(e);
        }
    }

    // -------------------------------------------------------------- protocolo

    private static final class Message {
        final int command, arg0, arg1;
        final byte[] payload;
        Message(int command, int arg0, int arg1, byte[] payload) {
            this.command = command; this.arg0 = arg0; this.arg1 = arg1; this.payload = payload;
        }
    }

    private void sendMessage(int command, int arg0, int arg1, byte[] payload) throws IOException {
        if (payload == null) payload = new byte[0];
        byte[] header = new byte[24];
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        bb.putInt(command).putInt(arg0).putInt(arg1);
        CRC32 crc = new CRC32();
        crc.update(payload);
        bb.putInt(payload.length).putInt((int) crc.getValue()).putInt(command ^ 0xFFFFFFFF);
        synchronized (writeLock) {
            out.write(header);
            out.write(payload);
            out.flush();
        }
    }

    private Message readMessage() throws IOException {
        byte[] header = readFully(24);
        java.nio.ByteBuffer bb = java.nio.ByteBuffer.wrap(header).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        int command = bb.getInt();
        int arg0 = bb.getInt();
        int arg1 = bb.getInt();
        int length = bb.getInt();
        bb.getInt(); // crc
        bb.getInt(); // magic
        byte[] payload = length > 0 ? readFully(length) : new byte[0];
        return new Message(command, arg0, arg1, payload);
    }

    private byte[] readFully(int n) throws IOException {
        byte[] b = new byte[n];
        int off = 0;
        while (off < n) {
            int r = in.read(b, off, n - off);
            if (r < 0) throw new EOFException("la TV cerró la conexión");
            off += r;
        }
        return b;
    }

    private static void writeLeInt(OutputStream o, int v) throws IOException {
        o.write(v & 0xff);
        o.write((v >> 8) & 0xff);
        o.write((v >> 16) & 0xff);
        o.write((v >> 24) & 0xff);
    }

    /** Los comandos ADB son 4 ASCII en little-endian. */
    private static String printable(int c) {
        char[] s = new char[]{(char) (c & 0xff), (char) ((c >> 8) & 0xff),
                (char) ((c >> 16) & 0xff), (char) ((c >> 24) & 0xff)};
        return new String(s);
    }

    // -------------------------------------------------------------- keystore

    /** Carga (o crea) el par de claves RSA 2048 del mando, persistido en el almacenamiento
     *  privado de la app. La TV lo autoriza una sola vez. */
    public static KeyPair loadOrCreateKey(File dir) throws Exception {
        File privFile = new File(dir, "adbkey");
        File pubFile = new File(dir, "adbkey.pub");
        KeyFactory kf = KeyFactory.getInstance("RSA");
        if (privFile.exists() && pubFile.exists()) {
            byte[] priv = java.util.Base64.getDecoder().decode(readAll(privFile).trim());
            byte[] pub = java.util.Base64.getDecoder().decode(readAll(pubFile).trim());
            return new KeyPair(kf.generatePublic(new java.security.spec.X509EncodedKeySpec(pub)),
                    kf.generatePrivate(new PKCS8EncodedKeySpec(priv)));
        }
        KeyPairGenerator g = KeyPairGenerator.getInstance("RSA");
        g.initialize(2048);
        KeyPair kp = g.generateKeyPair();
        writeAll(privFile, java.util.Base64.getEncoder().encodeToString(kp.getPrivate().getEncoded()));
        writeAll(pubFile, java.util.Base64.getEncoder().encodeToString(kp.getPublic().getEncoded()));
        return kp;
    }

    private static String readAll(File f) throws IOException {
        try (FileInputStream fis = new FileInputStream(f)) {
            ByteArrayOutputStream b = new ByteArrayOutputStream();
            byte[] chunk = new byte[4096];
            int r;
            while ((r = fis.read(chunk)) > 0) b.write(chunk, 0, r);
            return b.toString("UTF-8");
        }
    }

    private static void writeAll(File f, String s) throws IOException {
        try (FileOutputStream fos = new FileOutputStream(f)) {
            fos.write(s.getBytes(StandardCharsets.UTF_8));
        }
    }

    /** Huella SHA-256 de la clave, para mostrarla en pantalla. */
    public static String fingerprint(KeyPair kp) {
        try {
            MessageDigest md = MessageDigest.getInstance("SHA-256");
            byte[] d = md.digest(kp.getPublic().getEncoded());
            StringBuilder sb = new StringBuilder();
            for (int i = 0; i < 8; i++) sb.append(String.format("%02X", d[i]));
            return sb.toString();
        } catch (Exception e) {
            return "?";
        }
    }
}
