package com.joluvc01.tvremote;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.graphics.BitmapFactory;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.text.TextUtils;
import android.view.MotionEvent;
import android.view.View;
import android.widget.EditText;
import android.widget.ImageView;
import android.widget.TextView;

import java.io.File;
import java.io.IOException;
import java.util.HashMap;
import java.util.Map;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/**
 * Mando de la TV Caixun Apollo Pro4K desde el móvil.
 * Habla ADB directamente con la TV por Wi-Fi (sin root, sin apps extra en la TV).
 */
public class MainActivity extends Activity {

    private static final String PREFS = "tv";
    private static final String KEY_HOST = "host";
    private static final String KEY_OK = "key_ok";   // aprobado en la TV

    private EditText hostField;
    private TextView status;
    private AdbClient client;
    private final ExecutorService io = Executors.newSingleThreadExecutor();
    private final Handler main = new Handler(Looper.getMainLooper());

    // Reenvío automático al mantener pulsado (volumen / cruceta)
    private final Handler repeat = new Handler(Looper.getMainLooper());
    private Runnable repeatTask;
    private String repeatCmd;

    // Paquetes de accesos rápidos: etiqueta -> paquete
    private final Map<String, String> apps = new HashMap<>();

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_main);

        hostField = findViewById(R.id.host);
        status = findViewById(R.id.status);

        SharedPreferences sp = getSharedPreferences(PREFS, MODE_PRIVATE);
        hostField.setText(sp.getString(KEY_HOST, "192.168.1.17:5555"));

        apps.put("SmartTube", "org.smarttube.stable");
        apps.put("Xuper TV", "com.xuper.netxxus");
        apps.put("Stremio", "com.stremio.one");
        apps.put("Navegador", "com.tcl.browser");
        apps.put("Netflix", "com.netflix.ninja");
        apps.put("YouTube", "com.google.android.youtube.tv");

        wire(R.id.btn_connect, this::connect);
        wire(R.id.btn_back, () -> key("KEYCODE_BACK"));
        wire(R.id.btn_home, () -> key("KEYCODE_HOME"));
        wire(R.id.btn_recent, () -> key("KEYCODE_APP_SWITCH"));
        wire(R.id.btn_power, () -> key("KEYCODE_POWER"));
        wire(R.id.btn_input, () -> key("KEYCODE_TV_INPUT"));
        wire(R.id.btn_vol_up, () -> key("KEYCODE_VOLUME_UP"));
        wire(R.id.btn_vol_down, () -> key("KEYCODE_VOLUME_DOWN"));
        wire(R.id.btn_mute, () -> key("KEYCODE_VOLUME_MUTE"));

        // Cruceta con retención (mantener pulsado = repetir)
        hold(R.id.pad_up, "KEYCODE_DPAD_UP");
        hold(R.id.pad_down, "KEYCODE_DPAD_DOWN");
        hold(R.id.pad_left, "KEYCODE_DPAD_LEFT");
        hold(R.id.pad_right, "KEYCODE_DPAD_RIGHT");
        wire(R.id.pad_ok, () -> key("KEYCODE_DPAD_CENTER"));

        // Accesos a apps
        for (Map.Entry<String, String> e : apps.entrySet()) {
            int id = appId(e.getKey());
            if (id != 0) {
                final String pkg = e.getValue();
                wire(id, () -> launch(pkg));
            }
        }

        wire(R.id.btn_send_text, this::sendText);
        wire(R.id.btn_shot, this::screenshot);

        // El primer toque en la zona de texto conecta si hace falta
        findViewById(R.id.text_input).setOnClickListener(v -> ensureConnected());
    }

    private int appId(String label) {
        switch (label) {
            case "SmartTube": return R.id.app_smarttube;
            case "Xuper TV": return R.id.app_xuper;
            case "Stremio": return R.id.app_stremio;
            case "Navegador": return R.id.app_browser;
            case "Netflix": return R.id.app_netflix;
            case "YouTube": return R.id.app_youtube;
            default: return 0;
        }
    }

    // ---------------------------------------------------------------- acciones

    private void connect() {
        final String hostPort = hostField.getText().toString().trim();
        getSharedPreferences(PREFS, MODE_PRIVATE).edit().putString(KEY_HOST, hostPort).apply();
        setEstado("Conectando a " + hostPort + "…");
        io.execute(() -> {
            closeClient();
            try {
                AdbClient c = newAdbClient(hostPort);
                c.connect(120_000); // 2 min por si hay que aceptar el diálogo en la TV
                client = c;
                main.post(() -> setEstado("Conectado ✓"));
            } catch (Exception e) {
                main.post(() -> setEstado("Fallo: " + msg(e)));
            }
        });
    }

    private AdbClient newAdbClient(String hostPort) throws Exception {
        int colon = hostPort.lastIndexOf(':');
        String h = colon > 0 ? hostPort.substring(0, colon) : hostPort;
        int p = colon > 0 ? Integer.parseInt(hostPort.substring(colon + 1)) : 5555;
        java.security.KeyPair kp = AdbClient.loadOrCreateKey(new File(getFilesDir(), "keys"));
        AdbClient c = new AdbClient(h, p, kp);
        c.onPedirAprobacion = () -> main.post(() ->
                setEstado("Acepta «¿Permitir depuración por USB?» en la TV (marca «Permitir siempre»)"));
        return c;
    }

    /** Conecta desde el hilo de E/S (bloquea a ese hilo, no a la UI). */
    private AdbClient connectBlocking(int waitMs) throws Exception {
        AdbClient c = newAdbClient(hostField.getText().toString().trim());
        c.connect(waitMs);
        client = c;
        return c;
    }

    private void ensureConnected() {
        if (client == null || !client.isConnected()) connect();
    }

    private void key(String code) {
        run("input keyevent " + code);
    }

    private void launch(String pkg) {
        // monkey con la categoría LEANBACK lanza la app de TV sin conocer la actividad
        run("monkey -p " + pkg + " -c android.intent.category.LEANBACK_LAUNCHER 1");
    }

    private void sendText() {
        EditText t = findViewById(R.id.text_input);
        String text = t.getText().toString();
        if (TextUtils.isEmpty(text)) return;
        // input text: espacios como %s y escapado de caracteres de shell
        String esc = text.replace("\\", "\\\\").replace("'", "\\'")
                .replace("\"", "\\\"").replace(" ", "%s")
                .replace(";", "\\;").replace("&", "\\&")
                .replace("(", "\\(").replace(")", "\\)")
                .replace("|", "\\|").replace("<", "\\<")
                .replace(">", "\\>").replace("$", "\\$")
                .replace("`", "\\`").replace("*", "\\*")
                .replace("?", "\\?").replace("#", "\\#")
                .replace("~", "\\~").replace("^", "\\^")
                .replace("{", "\\{").replace("}", "\\}");
        run("input text " + esc, () -> t.setText(""));
    }

    private void screenshot() {
        io.execute(() -> {
            try {
                if (client == null || !client.isConnected()) connectBlocking(60_000);
                main.post(() -> setEstado("Capturando pantalla…"));
                byte[] raw = client.exec("screencap -p", 20_000);
                int off = pngOffset(raw);
                if (off < 0) throw new IOException("la TV no devolvió un PNG");
                final byte[] png = java.util.Arrays.copyOfRange(raw, off, raw.length);
                main.post(() -> showShot(png));
            } catch (Exception e) {
                main.post(() -> setEstado("Fallo: " + msg(e)));
            }
        });
    }

    private void showShot(byte[] png) {
        ImageView img = new ImageView(this);
        img.setImageBitmap(BitmapFactory.decodeByteArray(png, 0, png.length));
        img.setAdjustViewBounds(true);
        int p = (int) (16 * getResources().getDisplayMetrics().density);
        img.setPadding(p, p, p, p);
        new AlertDialog.Builder(this)
                .setTitle("Pantalla de la TV")
                .setView(img)
                .setPositiveButton("Cerrar", null)
                .show();
        setEstado("Conectado ✓");
    }

    /** screencap a veces antepone texto de log: buscamos la firma PNG. */
    private static int pngOffset(byte[] b) {
        for (int i = 0; i + 8 <= b.length; i++) {
            if ((b[i] & 0xff) == 0x89 && b[i + 1] == 'P' && b[i + 2] == 'N' && b[i + 3] == 'G'
                    && (b[i + 4] & 0xff) == 0x0d && (b[i + 5] & 0xff) == 0x0a
                    && (b[i + 6] & 0xff) == 0x1a && (b[i + 7] & 0xff) == 0x0a) return i;
        }
        return -1;
    }

    // ----------------------------------------------------------------- motor

    private void run(String cmd) { run(cmd, null); }

    private void run(String cmd, Runnable onDone) {
        io.execute(() -> {
            try {
                if (client == null || !client.isConnected()) connectBlocking(60_000);
                client.exec(cmd, 8_000);
                main.post(() -> {
                    if (onDone != null) onDone.run();
                    setEstado("Conectado ✓");
                });
            } catch (Exception e) {
                // la Wi-Fi de estas TVs se cae a veces: reintentamos una vez con reconexión
                try {
                    closeClient();
                    connectBlocking(60_000);
                    client.exec(cmd, 8_000);
                    main.post(() -> {
                        if (onDone != null) onDone.run();
                        setEstado("Conectado ✓ (reconectado)");
                    });
                } catch (Exception e2) {
                    final String m = msg(e2);
                    main.post(() -> setEstado("Fallo: " + m));
                }
            }
        });
    }

    private void closeClient() {
        AdbClient c = client;
        client = null;
        if (c != null) c.close();
    }

    private void setEstado(String s) {
        status.setText(s);
    }

    private static String msg(Exception e) {
        String m = e.getMessage();
        return (m == null || m.isEmpty()) ? e.getClass().getSimpleName() : m;
    }

    // ----------------------------------------------------------------- binds

    private void wire(int id, Runnable action) {
        View v = findViewById(id);
        if (v == null) return;
        v.setOnClickListener(v1 -> action.run());
    }

    /** Botón con repetición: primer disparo al pulsar, luego cada 280 ms. */
    private void hold(int id, String code) {
        View v = findViewById(id);
        if (v == null) return;
        v.setOnTouchListener((view, event) -> {
            switch (event.getAction()) {
                case MotionEvent.ACTION_DOWN:
                    repeatCmd = "input keyevent " + code;
                    view.performClick();
                    io.execute(() -> fire(repeatCmd));
                    stopRepeat();
                    // Se reprograma a sí misma: primer disparo inmediato, luego uno a
                    // los 450 ms y después cada 280 ms mientras se mantenga pulsado.
                    repeatTask = new Runnable() {
                        @Override
                        public void run() {
                            String cmd = repeatCmd;
                            if (cmd == null) return;
                            io.execute(() -> fire(cmd));
                            repeat.postDelayed(this, 280);
                        }
                    };
                    repeat.postDelayed(repeatTask, 450);
                    return true;
                case MotionEvent.ACTION_UP:
                case MotionEvent.ACTION_CANCEL:
                    stopRepeat();
                    repeatCmd = null;
                    return true;
            }
            return false;
        });
    }

    private void stopRepeat() {
        if (repeatTask != null) {
            repeat.removeCallbacks(repeatTask);
            repeatTask = null;
        }
    }

    /** Ejecuta ya, sin pasar por run() (para no re-conectar en cada repetición). */
    private void fire(String cmd) {
        try {
            AdbClient c = client;
            if (c == null) return;
            c.exec(cmd, 4_000);
        } catch (Exception ignored) {
            // se reintenta en la próxima pulsación normal
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();
        stopRepeat();
        io.execute(this::closeClient);
        io.shutdown();
    }
}
