package com.example.btchat;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.*;
import android.content.pm.PackageManager;
import android.database.Cursor;
import android.graphics.*;
import android.graphics.drawable.GradientDrawable;
import android.media.MediaMetadataRetriever;
import android.net.Uri;
import android.os.*;
import android.provider.OpenableColumns;
import android.view.*;
import android.widget.*;
import java.io.*;
import java.text.SimpleDateFormat;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final UUID ID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66");
    private static final int TEXT = 0, FILE = 1;
    private static final int PICK = 3, SAVE = 4;
    private static final int BG = 0xFF07111F, BAR = 0xFF0E1E36, MINE = 0xFF1677C8,
            THEIRS = 0xFF1B2B45, ACCENT = 0xFF29B6F6;

    private final BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private final ExecutorService worker = Executors.newSingleThreadExecutor();
    private volatile BluetoothServerSocket server;
    private BluetoothSocket socket;
    private DataOutputStream out;
    private TextView status, progress;
    private LinearLayout chat;
    private EditText input;
    private ScrollView scroll;
    private File saving;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        getWindow().setStatusBarColor(BAR);
        LinearLayout root = column();
        root.setBackgroundColor(BG);

        LinearLayout header = new LinearLayout(this);
        header.setBackgroundColor(BAR);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setPadding(dp(12), dp(10), dp(12), dp(10));
        ImageView logo = new ImageView(this);
        logo.setImageResource(R.mipmap.ic_launcher);
        header.addView(logo, new LinearLayout.LayoutParams(dp(46), dp(46)));
        LinearLayout titles = column();
        titles.setPadding(dp(12), 0, 0, 0);
        titles.addView(label("BT Chat", 19, Color.WHITE));
        status = label("Not connected", 13, ACCENT);
        titles.addView(status);
        header.addView(titles, new LinearLayout.LayoutParams(0, -2, 1));
        header.addView(round("Connect", v -> pickDevice()));

        chat = column();
        chat.setPadding(dp(10), dp(8), dp(10), dp(8));
        scroll = new ScrollView(this);
        scroll.addView(chat);

        progress = label("", 13, ACCENT);
        progress.setPadding(dp(14), dp(4), dp(14), dp(4));
        progress.setVisibility(View.GONE);

        LinearLayout row = new LinearLayout(this);
        row.setBackgroundColor(BAR);
        row.setGravity(Gravity.CENTER_VERTICAL);
        row.setPadding(dp(8), dp(8), dp(8), dp(8));
        input = new EditText(this);
        input.setHint("Type a message");
        input.setTextColor(Color.WHITE);
        input.setHintTextColor(0xFF8A9BB5);
        input.setMaxLines(4);
        input.setBackground(shape(THEIRS, 22));
        input.setPadding(dp(16), dp(10), dp(16), dp(10));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(0, -2, 1);
        p.setMargins(dp(8), 0, dp(8), 0);
        row.addView(round("+", v -> attach()));
        row.addView(input, p);
        row.addView(round("\u27A4", v -> sendText()));

        root.addView(header);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(progress);
        root.addView(row);
        setContentView(root);

        if (adapter == null) status.setText("This phone has no Bluetooth");
        else if (!allowed()) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
    }

    // ---------- look ----------

    private int dp(int v) {
        return Math.round(v * getResources().getDisplayMetrics().density);
    }

    private LinearLayout column() {
        LinearLayout l = new LinearLayout(this);
        l.setOrientation(LinearLayout.VERTICAL);
        return l;
    }

    private TextView label(String s, int size, int color) {
        TextView t = new TextView(this);
        t.setText(s);
        t.setTextSize(size);
        t.setTextColor(color);
        return t;
    }

    private GradientDrawable shape(int color, int radius) {
        GradientDrawable g = new GradientDrawable();
        g.setColor(color);
        g.setCornerRadius(dp(radius));
        return g;
    }

    private TextView round(String s, View.OnClickListener click) {
        TextView t = label(s, s.length() == 1 ? 22 : 14, Color.WHITE);
        t.setGravity(Gravity.CENTER);
        t.setBackground(shape(MINE, 22));
        t.setMinWidth(dp(44));
        t.setMinHeight(dp(44));
        t.setPadding(dp(10), 0, dp(10), 0);
        t.setOnClickListener(click);
        return t;
    }

    private LinearLayout bubble(boolean mine) {
        LinearLayout box = column();
        box.setBackground(shape(mine ? MINE : THEIRS, 16));
        box.setPadding(dp(12), dp(8), dp(12), dp(6));
        LinearLayout.LayoutParams p = new LinearLayout.LayoutParams(-2, -2);
        p.gravity = mine ? Gravity.END : Gravity.START;
        p.setMargins(mine ? dp(56) : 0, dp(4), mine ? 0 : dp(56), dp(4));
        chat.addView(box, p);
        return box;
    }

    private void finishBubble(LinearLayout box) {
        TextView time = label(new SimpleDateFormat("h:mm a", Locale.getDefault()).format(new Date()), 11, 0xFFB9CBE3);
        time.setGravity(Gravity.END);
        box.addView(time, new LinearLayout.LayoutParams(-2, -2));
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
    }

    private void addText(boolean mine, String text) {
        LinearLayout box = bubble(mine);
        TextView t = label(text, 17, Color.WHITE);
        t.setMaxWidth(dp(260));
        t.setTextIsSelectable(true);
        box.addView(t);
        finishBubble(box);
    }

    private void addFile(boolean mine, File f, String name) {
        LinearLayout box = bubble(mine);
        String type = MediaProvider.type(f.getName());
        boolean image = type.startsWith("image/"), video = type.startsWith("video/");
        View.OnClickListener open = v -> open(f);
        View.OnLongClickListener save = v -> { save(f, name); return true; };
        if (image || video) {
            ImageView pic = new ImageView(this);
            pic.setAdjustViewBounds(true);
            pic.setMaxWidth(dp(230));
            pic.setMaxHeight(dp(280));
            pic.setMinimumWidth(dp(160));
            pic.setMinimumHeight(dp(100));
            pic.setOnClickListener(open);
            pic.setOnLongClickListener(save);
            box.addView(pic);
            worker.execute(() -> {
                Bitmap m = thumbnail(f, video);
                if (m != null) runOnUiThread(() -> {
                    pic.setImageBitmap(m);
                    scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
                });
            });
        }
        String icon = video ? "\u25B6 " : image ? "" : "\uD83D\uDCC4 ";
        TextView t = label(icon + name + "\n" + size(f.length()), 14, Color.WHITE);
        t.setMaxWidth(dp(230));
        t.setOnClickListener(open);
        t.setOnLongClickListener(save);
        box.addView(t);
        finishBubble(box);
    }

    private static Bitmap thumbnail(File f, boolean video) {
        try {
            if (video) {
                MediaMetadataRetriever r = new MediaMetadataRetriever();
                try {
                    r.setDataSource(f.getPath());
                    Bitmap m = r.getFrameAtTime();
                    if (m == null) return null;
                    int w = Math.min(600, m.getWidth());
                    return Bitmap.createScaledBitmap(m, w, Math.max(1, m.getHeight() * w / m.getWidth()), true);
                } finally {
                    r.release();
                }
            }
            if (Build.VERSION.SDK_INT >= 28) {
                return ImageDecoder.decodeBitmap(ImageDecoder.createSource(f), (d, info, src) -> {
                    int big = Math.max(info.getSize().getWidth(), info.getSize().getHeight());
                    d.setTargetSampleSize(Math.max(1, big / 600));
                });
            }
            BitmapFactory.Options o = new BitmapFactory.Options();
            o.inJustDecodeBounds = true;
            BitmapFactory.decodeFile(f.getPath(), o);
            o.inSampleSize = Math.max(1, Math.max(o.outWidth, o.outHeight) / 600);
            o.inJustDecodeBounds = false;
            return BitmapFactory.decodeFile(f.getPath(), o);
        } catch (Exception | OutOfMemoryError e) {
            return null;
        }
    }

    private static String size(long n) {
        return n < 1048576 ? (n / 1024 + 1) + " KB" : String.format(Locale.US, "%.1f MB", n / 1048576.0);
    }

    // ---------- files ----------

    private void attach() {
        synchronized (this) {
            if (out == null) {
                toast("Connect first");
                return;
            }
        }
        final String[] types = {"image/*", "video/*", "*/*"};
        new AlertDialog.Builder(this).setTitle("Send")
                .setItems(new String[]{"Photo", "Video", "File"}, (d, i) -> {
                    Intent in = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                    in.addCategory(Intent.CATEGORY_OPENABLE);
                    in.setType(types[i]);
                    in.putExtra(Intent.EXTRA_ALLOW_MULTIPLE, true);
                    startActivityForResult(in, PICK);
                }).show();
    }

    @Override
    protected void onActivityResult(int code, int result, Intent data) {
        if (result != RESULT_OK || data == null) return;
        if (code == PICK) {
            ClipData many = data.getClipData();
            if (many != null) {
                for (int i = 0; i < many.getItemCount(); i++) sendFile(many.getItemAt(i).getUri());
            } else if (data.getData() != null) {
                sendFile(data.getData());
            }
        } else if (code == SAVE && saving != null && data.getData() != null) {
            final File from = saving;
            final Uri to = data.getData();
            worker.execute(() -> {
                try (InputStream in = new FileInputStream(from);
                     OutputStream o = getContentResolver().openOutputStream(to)) {
                    copy(in, o);
                    runOnUiThread(() -> toast("Saved"));
                } catch (Exception e) {
                    runOnUiThread(() -> toast("Could not save"));
                }
            });
        }
    }

    private void open(File f) {
        Intent i = new Intent(Intent.ACTION_VIEW);
        i.setDataAndType(MediaProvider.uri(f), MediaProvider.type(f.getName()));
        i.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
        try {
            startActivity(i);
        } catch (ActivityNotFoundException e) {
            toast("No app can open this. Long press to save it");
        }
    }

    private void save(File f, String name) {
        saving = f;
        Intent i = new Intent(Intent.ACTION_CREATE_DOCUMENT);
        i.addCategory(Intent.CATEGORY_OPENABLE);
        i.setType(MediaProvider.type(f.getName()));
        i.putExtra(Intent.EXTRA_TITLE, name);
        startActivityForResult(i, SAVE);
    }

    private static void copy(InputStream in, OutputStream o) throws IOException {
        byte[] buf = new byte[16384];
        for (int n; (n = in.read(buf)) > 0; ) o.write(buf, 0, n);
    }

    private static String clean(String name) {
        name = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
        if (name.length() > 60) name = name.substring(name.length() - 60);
        return name.isEmpty() || name.equals(".") || name.equals("..") ? "file" : name;
    }

    private File newFile(String name) {
        File d = MediaProvider.dir(this);
        File f = new File(d, System.currentTimeMillis() + "_" + name);
        while (f.exists()) f = new File(d, System.nanoTime() + "_" + name);
        return f;
    }

    private void showProgress(String s) {
        runOnUiThread(() -> {
            progress.setText(s);
            progress.setVisibility(s.isEmpty() ? View.GONE : View.VISIBLE);
        });
    }

    // ---------- sending ----------

    private void sendText() {
        final String m = input.getText().toString().trim();
        final DataOutputStream o;
        synchronized (this) { o = out; }
        if (m.isEmpty()) return;
        if (o == null) {
            toast("Not connected");
            return;
        }
        if (m.length() > 5000) {
            toast("Message is too long");
            return;
        }
        input.setText("");
        sender.execute(() -> {
            try {
                o.writeByte(TEXT);
                o.writeUTF(m);
                o.flush();
                runOnUiThread(() -> addText(true, m));
            } catch (IOException e) {
                runOnUiThread(() -> toast("Message not sent"));
            }
        });
    }

    private void sendFile(Uri uri) {
        final DataOutputStream o;
        synchronized (this) { o = out; }
        if (o == null) {
            toast("Not connected");
            return;
        }
        sender.execute(() -> {
            String name = "file";
            try (Cursor c = getContentResolver().query(uri, new String[]{OpenableColumns.DISPLAY_NAME}, null, null, null)) {
                if (c != null && c.moveToFirst() && c.getString(0) != null) name = clean(c.getString(0));
            } catch (Exception ignored) { }
            if (!name.contains(".")) {
                String ext = android.webkit.MimeTypeMap.getSingleton()
                        .getExtensionFromMimeType(getContentResolver().getType(uri));
                if (ext != null) name = name + "." + ext;
            }
            final String shown = name;
            final File f = newFile(shown);
            // copy first, so the exact size is known before anything is sent
            showProgress("Preparing " + shown);
            try (InputStream in = getContentResolver().openInputStream(uri);
                 OutputStream to = new FileOutputStream(f)) {
                copy(in, to);
            } catch (Exception e) {
                f.delete();
                showProgress("");
                runOnUiThread(() -> toast("Could not read the file"));
                return;
            }
            try (InputStream in = new FileInputStream(f)) {
                long total = f.length(), done = 0;
                o.writeByte(FILE);
                o.writeUTF(shown);
                o.writeLong(total);
                byte[] buf = new byte[4096];
                int last = -1;
                for (int n; (n = in.read(buf)) > 0; ) {
                    o.write(buf, 0, n);
                    done += n;
                    int pc = (int) (done * 100 / total);
                    if (pc != last) showProgress("Sending " + shown + "  " + (last = pc) + "%");
                }
                o.flush();
                runOnUiThread(() -> addFile(true, f, shown));
            } catch (IOException e) {
                f.delete();
                runOnUiThread(() -> toast("File not sent"));
            }
            showProgress("");
        });
    }

    // ---------- receiving ----------

    private void receive(DataInputStream in) throws IOException {
        while (true) {
            int kind = in.readByte();
            if (kind == TEXT) {
                String m = in.readUTF();
                runOnUiThread(() -> addText(false, m));
            } else if (kind == FILE) {
                String name = clean(in.readUTF());
                long total = in.readLong(), done = 0;
                if (total < 0 || total > getFilesDir().getUsableSpace()) {
                    runOnUiThread(() -> toast("Not enough space for " + name));
                    throw new IOException("too large");
                }
                File f = newFile(name);
                boolean complete = false;
                try (OutputStream to = new FileOutputStream(f)) {
                    byte[] buf = new byte[4096];
                    int last = -1;
                    while (done < total) {
                        int n = in.read(buf, 0, (int) Math.min(buf.length, total - done));
                        if (n < 0) throw new EOFException();
                        to.write(buf, 0, n);
                        done += n;
                        int pc = (int) (done * 100 / total);
                        if (pc != last) showProgress("Receiving " + name + "  " + (last = pc) + "%");
                    }
                    complete = true;
                } finally {
                    if (!complete) f.delete();
                    showProgress("");
                }
                runOnUiThread(() -> addFile(false, f, name));
            } else {
                throw new IOException("Both phones need the same app version");
            }
        }
    }

    // ---------- Bluetooth ----------

    private boolean allowed() {
        return Build.VERSION.SDK_INT < 31
                || checkSelfPermission(Manifest.permission.BLUETOOTH_CONNECT) == PackageManager.PERMISSION_GRANTED;
    }

    @Override
    protected void onResume() {
        super.onResume();
        listen();
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] p, int[] r) {
        listen();
    }

    private boolean ready() {
        if (adapter == null) return false;
        if (!allowed()) {
            toast("Allow Nearby devices permission in app settings");
            return false;
        }
        if (!adapter.isEnabled()) {
            startActivityForResult(new Intent(BluetoothAdapter.ACTION_REQUEST_ENABLE), 2);
            return false;
        }
        return true;
    }

    private synchronized void listen() {
        if (server != null || adapter == null || !allowed() || !adapter.isEnabled()) return;
        try {
            server = adapter.listenUsingRfcommWithServiceRecord("BtChat", ID);
        } catch (IOException | SecurityException e) {
            return;
        }
        final BluetoothServerSocket s = server;
        new Thread(() -> {
            try {
                while (true) use(s.accept());
            } catch (IOException e) {
                if (server == s) server = null;
            }
        }).start();
    }

    private void pickDevice() {
        if (!ready()) return;
        listen();
        final List<BluetoothDevice> list = new ArrayList<>(adapter.getBondedDevices());
        if (list.isEmpty()) {
            toast("First pair the two phones in Bluetooth settings");
            startActivity(new Intent(android.provider.Settings.ACTION_BLUETOOTH_SETTINGS));
            return;
        }
        String[] names = new String[list.size()];
        for (int i = 0; i < names.length; i++) names[i] = String.valueOf(list.get(i).getName());
        new AlertDialog.Builder(this).setTitle("Choose the other phone")
                .setItems(names, (d, i) -> connectTo(list.get(i))).show();
    }

    private void connectTo(BluetoothDevice device) {
        status.setText("Connecting...");
        new Thread(() -> {
            BluetoothSocket s = null;
            try {
                s = device.createRfcommSocketToServiceRecord(ID);
                s.connect();
                use(s);
            } catch (IOException | SecurityException e) {
                close(s);
                runOnUiThread(() -> status.setText("Failed. Open the app on both phones"));
            }
        }).start();
    }

    private void use(BluetoothSocket s) {
        final DataInputStream in;
        try {
            in = new DataInputStream(new BufferedInputStream(s.getInputStream()));
            synchronized (this) {
                close(socket);
                socket = s;
                out = new DataOutputStream(s.getOutputStream());
            }
        } catch (IOException e) {
            close(s);
            return;
        }
        runOnUiThread(() -> status.setText("Connected"));
        new Thread(() -> {
            try {
                receive(in);
            } catch (IOException e) {
                boolean current;
                synchronized (this) {
                    current = socket == s;
                    if (current) out = null;
                }
                close(s);
                if (current) runOnUiThread(() -> status.setText("Disconnected"));
            }
        }).start();
    }

    private void toast(String t) {
        Toast.makeText(this, t, Toast.LENGTH_LONG).show();
    }

    private static void close(Closeable c) {
        try { if (c != null) c.close(); } catch (IOException ignored) { }
    }

    @Override
    protected void onDestroy() {
        close(server);
        synchronized (this) { close(socket); }
        sender.shutdown();
        worker.shutdown();
        super.onDestroy();
    }
}
