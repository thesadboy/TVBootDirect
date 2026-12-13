package com.local.tvboot;

import android.content.Context;
import android.util.Base64;
import android.util.Log;

import java.io.ByteArrayOutputStream;
import java.io.DataInputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.math.BigInteger;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.security.KeyFactory;
import java.security.KeyPair;
import java.security.KeyPairGenerator;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;

import javax.crypto.Cipher;

/**
 * Minimal pure-Java ADB-over-TCP client for executing shell commands on localhost:5555.
 */
public class LocalAdbClient {

    private static final String TAG = "TVBoot";
    private static final int A_CNXN = 0x4e584e43;
    private static final int A_AUTH = 0x48545541;
    private static final int A_OPEN = 0x4e45504f;
    private static final int A_OKAY = 0x59414b4f;
    private static final int A_CLSE = 0x45534c43;
    private static final int A_WRTE = 0x45545257;

    private static final int ADB_VERSION = 0x01000000;
    private static final int MAX_DATA = 4096;
    private static final int MAX_PACKET_LENGTH = 1024 * 1024;
    private static final int AUTH_TYPE_TOKEN = 1;
    private static final int AUTH_TYPE_SIGNATURE = 2;
    private static final int AUTH_TYPE_RSAPUBLICKEY = 3;

    private static final Object KEY_LOCK = new Object();
    private static final byte[] SHA1_DIGEST_INFO_PREFIX = new byte[]{
            0x30, 0x21, 0x30, 0x09, 0x06, 0x05, 0x2b, 0x0e,
            0x03, 0x02, 0x1a, 0x05, 0x00, 0x04, 0x14
    };

    private final KeyPair keyPair;
    private Socket socket;
    private DataInputStream in;
    private OutputStream out;
    private int nextLocalId = 1;

    public LocalAdbClient(Context context) throws Exception {
        this.keyPair = loadOrCreateKeyPair(context);
    }

    public void connect(String host, int port, int timeoutMs) throws Exception {
        socket = new Socket();
        socket.connect(new InetSocketAddress(host, port), 3000);
        socket.setSoTimeout(timeoutMs);
        in = new DataInputStream(socket.getInputStream());
        out = socket.getOutputStream();

        sendPacket(A_CNXN, ADB_VERSION, MAX_DATA, "host::\0".getBytes(StandardCharsets.UTF_8));

        boolean sentPubKey = false;
        while (true) {
            AdbPacket pkt = readPacket();
            if (pkt.command == A_CNXN) {
                Log.i(TAG, "Local ADB connected");
                return;
            }
            if (pkt.command == A_AUTH && pkt.arg0 == AUTH_TYPE_TOKEN) {
                if (!sentPubKey) {
                    sentPubKey = true;
                    byte[] sig = signToken(pkt.data);
                    sendPacket(A_AUTH, AUTH_TYPE_SIGNATURE, 0, sig);
                } else {
                    byte[] pubKeyPayload = encodeAndroidPubKey((RSAPublicKey) keyPair.getPublic());
                    sendPacket(A_AUTH, AUTH_TYPE_RSAPUBLICKEY, 0, pubKeyPayload);
                }
            } else {
                throw new IOException("Unexpected ADB handshake command: 0x"
                        + Integer.toHexString(pkt.command));
            }
        }
    }

    public String runShell(String command) throws IOException {
        int localId = nextLocalId++;
        sendPacket(A_OPEN, localId, 0, ("shell:" + command + "\0").getBytes(StandardCharsets.UTF_8));

        int remoteId = 0;
        ByteArrayOutputStream stdout = new ByteArrayOutputStream();
        while (true) {
            AdbPacket pkt = readPacket();
            if (pkt.command == A_OKAY && pkt.arg1 == localId) {
                remoteId = pkt.arg0;
            } else if (pkt.command == A_WRTE && pkt.arg1 == localId) {
                if (pkt.data != null && pkt.data.length > 0) {
                    stdout.write(pkt.data);
                }
                sendPacket(A_OKAY, localId, pkt.arg0, new byte[0]);
            } else if (pkt.command == A_CLSE && pkt.arg1 == localId) {
                if (remoteId != 0) {
                    sendPacket(A_CLSE, localId, remoteId, new byte[0]);
                }
                break;
            }
        }
        return stdout.toString(StandardCharsets.UTF_8.name()).trim();
    }

    public void close() {
        if (socket != null) {
            try {
                socket.close();
            } catch (IOException ignored) {
            }
        }
    }

    private void sendPacket(int command, int arg0, int arg1, byte[] data) throws IOException {
        int sum = 0;
        for (byte b : data) {
            sum += (b & 0xFF);
        }
        ByteBuffer header = ByteBuffer.allocate(24).order(ByteOrder.LITTLE_ENDIAN);
        header.putInt(command);
        header.putInt(arg0);
        header.putInt(arg1);
        header.putInt(data.length);
        header.putInt(sum);
        header.putInt(command ^ 0xffffffff);
        out.write(header.array());
        if (data.length > 0) {
            out.write(data);
        }
        out.flush();
    }

    private AdbPacket readPacket() throws IOException {
        byte[] headerBytes = new byte[24];
        in.readFully(headerBytes);
        ByteBuffer header = ByteBuffer.wrap(headerBytes).order(ByteOrder.LITTLE_ENDIAN);
        int command = header.getInt();
        int arg0 = header.getInt();
        int arg1 = header.getInt();
        int length = header.getInt();
        header.getInt(); // checksum
        int magic = header.getInt();
        if (magic != (command ^ 0xffffffff)) {
            throw new IOException("Invalid ADB packet magic: 0x" + Integer.toHexString(magic));
        }
        if (length < 0 || length > MAX_PACKET_LENGTH) {
            throw new IOException("Invalid ADB packet length: " + length);
        }
        byte[] data = new byte[length];
        if (length > 0) {
            in.readFully(data);
        }
        return new AdbPacket(command, arg0, arg1, data);
    }

    private byte[] signToken(byte[] token) throws Exception {
        byte[] digestInfo = new byte[SHA1_DIGEST_INFO_PREFIX.length + token.length];
        System.arraycopy(SHA1_DIGEST_INFO_PREFIX, 0, digestInfo, 0, SHA1_DIGEST_INFO_PREFIX.length);
        System.arraycopy(token, 0, digestInfo, SHA1_DIGEST_INFO_PREFIX.length, token.length);
        Cipher cipher = Cipher.getInstance("RSA/ECB/PKCS1Padding");
        cipher.init(Cipher.ENCRYPT_MODE, keyPair.getPrivate());
        return cipher.doFinal(digestInfo);
    }

    private static byte[] encodeAndroidPubKey(RSAPublicKey key) {
        int keyWords = 64; // 2048-bit
        int keyBytes = keyWords * 4;
        BigInteger n = key.getModulus();
        BigInteger r32 = BigInteger.ONE.shiftLeft(32);
        BigInteger n0inv = n.mod(r32).modInverse(r32).negate().mod(r32);
        BigInteger r = BigInteger.ONE.shiftLeft(2048);
        BigInteger rr = r.multiply(r).mod(n);

        ByteBuffer buf = ByteBuffer.allocate(4 + 4 + keyBytes + keyBytes + 4)
                .order(ByteOrder.LITTLE_ENDIAN);
        buf.putInt(keyWords);
        buf.putInt(n0inv.intValue());
        buf.put(toLittleEndianPadded(n, keyBytes));
        buf.put(toLittleEndianPadded(rr, keyBytes));
        buf.putInt(key.getPublicExponent().intValue());

        String b64 = Base64.encodeToString(buf.array(), Base64.NO_WRAP);
        return (b64 + " tvboot@local\0").getBytes(StandardCharsets.UTF_8);
    }

    private static byte[] toLittleEndianPadded(BigInteger val, int size) {
        byte[] be = val.toByteArray();
        byte[] le = new byte[size];
        int copyLen = Math.min(be.length, size);
        for (int i = 0; i < copyLen; i++) {
            le[i] = be[be.length - 1 - i];
        }
        return le;
    }

    private static KeyPair loadOrCreateKeyPair(Context context) throws Exception {
        synchronized (KEY_LOCK) {
            File dir = context.getApplicationContext().getFilesDir();
            File privFile = new File(dir, "adb_key.priv");
            File pubFile = new File(dir, "adb_key.pub");
            if (privFile.exists() && pubFile.exists() && privFile.length() > 0 && pubFile.length() > 0) {
                try {
                    byte[] privBytes = readFile(privFile);
                    byte[] pubBytes = readFile(pubFile);
                    KeyFactory kf = KeyFactory.getInstance("RSA");
                    return new KeyPair(
                            kf.generatePublic(new X509EncodedKeySpec(pubBytes)),
                            kf.generatePrivate(new PKCS8EncodedKeySpec(privBytes))
                    );
                } catch (Exception e) {
                    Log.w(TAG, "Stored ADB key pair corrupted, regenerating: " + e.getMessage());
                }
            }
            KeyPairGenerator gen = KeyPairGenerator.getInstance("RSA");
            gen.initialize(2048);
            KeyPair kp = gen.generateKeyPair();
            writeFileAtomically(privFile, kp.getPrivate().getEncoded());
            writeFileAtomically(pubFile, kp.getPublic().getEncoded());
            return kp;
        }
    }

    private static byte[] readFile(File file) throws IOException {
        byte[] data = new byte[(int) file.length()];
        try (FileInputStream fis = new FileInputStream(file)) {
            int read = 0;
            while (read < data.length) {
                int n = fis.read(data, read, data.length - read);
                if (n < 0) break;
                read += n;
            }
        }
        return data;
    }

    private static void writeFileAtomically(File target, byte[] data) throws IOException {
        File tmp = new File(target.getParentFile(), target.getName() + ".tmp");
        try (FileOutputStream fos = new FileOutputStream(tmp)) {
            fos.write(data);
            fos.getFD().sync();
        }
        if (!tmp.renameTo(target)) {
            try (FileOutputStream fos = new FileOutputStream(target)) {
                fos.write(data);
            } finally {
                //noinspection ResultOfMethodCallIgnored
                tmp.delete();
            }
        }
    }

    private static class AdbPacket {
        final int command;
        final int arg0;
        final int arg1;
        final byte[] data;

        AdbPacket(int command, int arg0, int arg1, byte[] data) {
            this.command = command;
            this.arg0 = arg0;
            this.arg1 = arg1;
            this.data = data;
        }
    }
}
