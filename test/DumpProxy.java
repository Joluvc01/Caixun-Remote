import java.io.*;
import java.net.*;

/** Proxy TCP que vuelca en hex los bytes en ambas direcciones (handshake de referencia de adb). */
public class DumpProxy {
    public static void main(String[] a) throws Exception {
        int listen = Integer.parseInt(a[0]);
        String rhost = a[1];
        int rport = Integer.parseInt(a[2]);
        String logPath = a[3];
        PrintWriter log = new PrintWriter(new FileWriter(logPath), true);

        try (ServerSocket ss = new ServerSocket(listen)) {
            System.out.println("proxy " + listen + " -> " + rhost + ":" + rport);
            while (true) {
                Socket c = ss.accept();
                Socket r = new Socket(rhost, rport);
                c.setTcpNoDelay(true);
                r.setTcpNoDelay(true);
                Thread t1 = dump(c.getInputStream(), r.getOutputStream(), log, "H->D");
                Thread t2 = dump(r.getInputStream(), c.getOutputStream(), log, "D->H");
                t1.join();
                t2.join();
                r.close();
                c.close();
                log.println("--- conexión cerrada ---");
                log.flush();
            }
        }
    }

    private static Thread dump(InputStream in, OutputStream out, PrintWriter log, String tag) {
        Thread t = new Thread(() -> {
            byte[] b = new byte[4096];
            try {
                int n;
                while ((n = in.read(b)) > 0) {
                    out.write(b, 0, n);
                    out.flush();
                    log.println(tag + " " + n + "B: " + hex(b, n));
                    log.flush();
                }
            } catch (IOException ignored) { }
        });
        t.setDaemon(true);
        t.start();
        return t;
    }

    private static String hex(byte[] b, int n) {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < n; i++) sb.append(String.format("%02x", b[i]));
        return sb.toString();
    }
}
