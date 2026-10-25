import java.io.*;
import java.nio.file.*;
import java.security.*;
import java.security.interfaces.*;
import java.security.spec.*;
import java.util.*;

/** ¿Es el payload de 256B que manda adb oficial una firma SHA1-RSA del token de 20B? */
public class VerifySig {
    public static void main(String[] a) throws Exception {
        // clave pública derivada de la privada del portátil
        String pem = new String(Files.readAllBytes(
                Paths.get(System.getProperty("user.home"), ".android/adbkey")));
        byte[] der = Base64.getMimeDecoder().decode(
                pem.replace("-----BEGIN PRIVATE KEY-----", "")
                   .replace("-----END PRIVATE KEY-----", ""));
        PrivateKey priv = KeyFactory.getInstance("RSA").generatePrivate(new PKCS8EncodedKeySpec(der));
        RSAPrivateCrtKey crt = (RSAPrivateCrtKey) priv;
        PublicKey pub = KeyFactory.getInstance("RSA")
                .generatePublic(new RSAPublicKeySpec(crt.getModulus(), crt.getPublicExponent()));
        System.out.println("bits de la clave del portátil: " + crt.getModulus().bitLength());
        System.out.println("tamaño SPKI DER: " + pub.getEncoded().length + " bytes");

        byte[] token = h("8c6f69248779cabe1bb50cac35045e1e8fb265b1");
        byte[] payload = h("925d05016bd95c6130c1b323ce54636ec26299edb3c2432d9874bc95de6a1321"
                + "ae050da7fc043b1035609260780d47e1cd3e7d7eb62663dfb4c61442dbbc4a3f"
                + "12fa8e331c9c010d97f4f75cd20870a37eca7eb3cfab3e828e95e184d403124d"
                + "c7353d3b696913eda6698d7488a7e7b0c915dc0bd564be133b100de212f09d38"
                + "f6679c2daf80c0d5ab76ae888daf3f790795f160f3aad252d5135bc192e7ec57"
                + "4e9401ce896a24c426c45843cdf6223afd494658e455a13c3d03aa69935167c1"
                + "9a975361c23559fb0d329ccb4d717f0e65f7d2d2854002428e5e7e7fc942a61d"
                + "4a9a5314cf1f3f311613881ea8dd868a97f1b7a1c2615c829da2d33fba597b46");
        System.out.println("payload recibido: " + payload.length + " bytes");

        Signature v = Signature.getInstance("SHA1withRSA");
        v.initVerify(pub);
        v.update(token);
        System.out.println("¿firma SHA1-RSA válida del token? " + v.verify(payload));

        // ¿y como si fuera clave pública? (por si adb mandó la pubkey con otro formato)
        System.out.println("primer byte (0x30=DER): " + String.format("%02x", payload[0]));
    }

    static byte[] h(String s) {
        byte[] r = new byte[s.length() / 2];
        for (int i = 0; i < r.length; i++) r[i] = (byte) Integer.parseInt(s.substring(i * 2, i * 2 + 2), 16);
        return r;
    }
}
