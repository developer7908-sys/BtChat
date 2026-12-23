package com.example.btchat;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.bluetooth.*;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.widget.*;
import java.io.*;
import java.util.*;
import java.util.concurrent.*;

public class MainActivity extends Activity {
    private static final UUID ID = UUID.fromString("8ce255c0-200a-11e0-ac64-0800200c9a66");
    private final BluetoothAdapter adapter = BluetoothAdapter.getDefaultAdapter();
    private final ExecutorService sender = Executors.newSingleThreadExecutor();
    private volatile BluetoothServerSocket server;
    private BluetoothSocket socket;
    private DataOutputStream out;
    private TextView status, chat;
    private EditText input;
    private ScrollView scroll;

    @Override
    protected void onCreate(Bundle b) {
        super.onCreate(b);
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(24, 24, 24, 24);

        status = new TextView(this);
        status.setText("Not connected");
        Button connect = new Button(this);
        connect.setText("Connect");
        connect.setOnClickListener(v -> pickDevice());

        chat = new TextView(this);
        chat.setTextSize(18);
        scroll = new ScrollView(this);
        scroll.addView(chat);

        LinearLayout row = new LinearLayout(this);
        input = new EditText(this);
        input.setHint("Message");
        Button send = new Button(this);
        send.setText("Send");
        send.setOnClickListener(v -> send());
        row.addView(input, new LinearLayout.LayoutParams(0, -2, 1));
        row.addView(send);

        root.addView(status);
        root.addView(connect);
        root.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        root.addView(row);
        setContentView(root);

        if (adapter == null) {
            status.setText("This phone has no Bluetooth");
            return;
        }
        if (!allowed()) requestPermissions(new String[]{Manifest.permission.BLUETOOTH_CONNECT}, 1);
    }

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

    // waits for the other phone to connect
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
                runOnUiThread(() -> status.setText("Failed. Keep the app open on both phones and try again"));
            }
        }).start();
    }

    private void use(BluetoothSocket s) {
        final DataInputStream in;
        try {
            in = new DataInputStream(s.getInputStream());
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
                while (true) {
                    String m = in.readUTF();
                    runOnUiThread(() -> add("Friend: " + m));
                }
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

    private void send() {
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
                o.writeUTF(m);
                o.flush();
                runOnUiThread(() -> add("Me: " + m));
            } catch (IOException e) {
                runOnUiThread(() -> toast("Message not sent"));
            }
        });
    }

    private void add(String line) {
        chat.append(line + "\n");
        scroll.post(() -> scroll.fullScroll(ScrollView.FOCUS_DOWN));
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
        super.onDestroy();
    }
}
