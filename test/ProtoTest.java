import com.joluvc01.tvremote.adb.AdbClient;

import java.io.File;
import java.nio.file.Files;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.PrivateKey;
import java.security.PublicKey;
import java.security.interfaces.RSAPrivateCrtKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.RSAPublicKeySpec;

/**
 * Prueba del protocolo ADB del mando contra la TV real, usando la clave ADB que ya está
 * autorizada en la TV (la del portátil). Si el handshake y los comandos funcionan aquí,
 * funcionarán igual en el móvil (mismo código AdbClient).
 */
public class ProtoTest {

    private static KeyPair loadLaptopKey() throws Exception {
        File f = new File(System.getProperty("user.home"), ".android/adbkey");
        String pem = new String(Files.readAllBytes(f.toPath()));
        String b64 = pem.replace("-----BEGIN PRIVATE KEY-----", "")
                .replace("-----END PRIVATE KEY-----", "")
                .replaceAll("\\s", "");
        byte[] der = java.util.Base64.getDecoder().decode(b64);
        PrivateKey priv = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));

        // la clave pública se reconstruye de los parámetros CRT de la privada
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
        PublicKey pub = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        return new KeyPair(pub, priv);
    }

    public static void main(String[] args) throws Exception {
        String host = args.length > 0 ? args[0] : "192.168.1.17";
        int port = args.length > 1 ? Integer.parseInt(args[1]) : 5555;

        KeyPair kp = loadLaptopKey();
        System.out.println("clave SHA-256: " + AdbClient.fingerprint(kp));

        AdbClient c = new AdbClient(host, port, kp);
        long t0 = System.currentTimeMillis();
        c.connect(0);
        System.out.println("conectado en " + (System.currentTimeMillis() - t0) + " ms");

        System.out.println("echo -> [" + c.execText("echo HOLA_DESDE_EL_MANDO", 8000).trim() + "]");
        System.out.println("model -> [" + c.execText("getprop ro.product.model", 8000).trim() + "]");

        // tecla real que verá el usuario: abrir Ajustes y volver
        c.execText("input keyevent KEYCODE_HOME", 8000);
        Thread.sleep(400);
        System.out.println("home -> [" + c.execText(
                "dumpsys activity activities | grep -m1 topResumedActivity", 8000).trim() + "]");

        // captura de pantalla vía exec-out (lo que usará el botón del móvil)
        byte[] raw = c.exec("screencap -p", 20000);
        int png = -1;
        for (int i = 0; i + 8 <= raw.length; i++) {
            if ((raw[i] & 0xff) == 0x89 && raw[i + 1] == 'P' && raw[i + 2] == 'N' && raw[i + 3] == 'G') {
                png = i;
                break;
            }
        }
        System.out.println("screencap -> " + raw.length + " bytes, PNG en offset " + png);

        // texto
        System.out.println("texto -> [" + c.execText("input text PRUEBA_DE_TECLADO", 8000).trim() + "]");
        c.execText("input keyevent KEYCODE_BACK", 8000);

        c.close();
        System.out.println("TODO OK");
    }
}
