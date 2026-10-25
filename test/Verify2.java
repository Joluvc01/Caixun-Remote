import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.*;

/** ¿Qué algoritmo de firma usa el adb que SÍ funcionó con esta TV? */
public class Verify2 {
    public static void main(String[] a) throws Exception {
        String pem = new String(Files.readAllBytes(
                Paths.get(System.getProperty("user.home"), ".android/adbkey")));
        byte[] der = Base64.getMimeDecoder().decode(
                pem.replace("-----BEGIN PRIVATE KEY-----", "").replace("-----END PRIVATE KEY-----", ""));
        PrivateKey priv = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
        PublicKey pub = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));

        byte[] token = h("8c6f69248779cabe1bb50cac35045e1e8fb265b1");
        byte[] sig = h("925d05016bd95c6130c1b323ce54636ec26299edb3c2432d9874bc95de6a1321"
                + "ae050da7fc043b1035609260780d47e1cd3e7d7eb62663dfb4c61442dbbc4a3f"
                + "12fa8e331c9c010d97f4f75cd20870a37eca7eb3cfab3e828e95e184d403124d"
                + "c7353d3b696913eda6698d7488a7e7b0c915dc0bd564be133b100de212f09d38"
                + "f6679c2daf80c0d5ab76ae888daf3f790795f160f3aad252d5135bc192e7ec57"
                + "4e9401ce896a24c426c45843cdf6223afd494658e455a13c3d03aa69935167c1"
                + "9a975361c23559fb0d329ccb4d717f0e65f7d2d2854002428e5e7e7fc942a61d"
                + "4a9a5314cf1f3f311613881ea8dd868a97f1b7a1c2615c829da2d33fba597b46");

        String[] algs = {"SHA1withRSA", "SHA256withRSA", "SHA384withRSA", "SHA512withRSA", "MD5withRSA"};
        for (String alg : algs) {
            try {
                Signature v = Signature.getInstance(alg);
                v.initVerify(pub);
                v.update(token);
                System.out.println(alg + " -> " + (v.verify(sig) ? "VALIDA" : "no"));
            } catch (Exception e) {
                System.out.println(alg + " -> error " + e.getMessage());
            }
        }

        // ¿y si fuera RSA "crudo" PKCS#1 v1.5 de los 20 bytes sin hash?
        try {
            javax.crypto.Cipher c = javax.crypto.Cipher.getInstance("RSA/ECB/PKCS1Padding");
            c.init(javax.crypto.Cipher.DECRYPT_MODE, pub);
            byte[] dec = c.doFinal(sig); // "descifrar" con pública = ver el bloque de padding
            System.out.println("raw PKCS1 decrypt -> " + dec.length + " bytes, primeros: " + hex(dec, Math.min(40, dec.length)));
        } catch (Exception e) {
            System.out.println("raw PKCS1 -> error " + e.getMessage());
        }

        // ¿la firma es de OTRO token? (por si el proxy mezcló conexiones)
        byte[] token2 = h("f6878d22c5e018a24ddfaf76b73f1dca8161f6fd");
        Signature v = Signature.getInstance("SHA1withRSA");
        v.initVerify(pub); v.update(token2);
        System.out.println("SHA1 con otro token -> " + v.verify(sig));
    }

    static byte[] h(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return r;
    }

    static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(String.format("%02x ", b[i]));
        return sb.toString();
    }
}
