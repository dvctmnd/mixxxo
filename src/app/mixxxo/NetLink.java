package app.mixxxo;

import java.io.IOException;
import java.net.DatagramPacket;
import java.net.DatagramSocket;
import java.net.InetAddress;
import java.net.InetSocketAddress;
import java.net.InterfaceAddress;
import java.net.NetworkInterface;
import java.net.SocketException;
import java.net.SocketTimeoutException;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.ArrayList;
import java.util.Collections;
import java.util.List;
import java.util.concurrent.LinkedBlockingQueue;
import java.util.concurrent.TimeUnit;

/*
 * MIXXXO Wireless, phone side: MIDI to the PC over Wi-Fi (for example the
 * phone's own hotspot with the PC connected to it).
 *
 * The PC runs mixxxo-bridge, which offers the MIDI device "MIXXXO Wireless"
 * to Mixxx. This class finds it by itself: every second it broadcasts a hello
 * on all networks of the phone; the bridge answers, and from then on MIDI goes
 * straight to it. If the answers stop for 3 seconds, it searches again.
 *
 * Protocol (UDP, PC port 21928), every packet: "MXO1" + type byte + session(u32)
 *   'H' hello / keep-alive + phone name     'A' answer + PC name
 *   'M' MIDI: + seq(u32) + MIDI bytes        'B' bye
 * MIDI packets hold all messages waiting at that moment and are sent twice; the
 * other side drops the copy by its sequence number, so a single lost Wi-Fi
 * packet loses nothing. Packets are marked DSCP EF (Wi-Fi voice queue).
 *
 * Pure Java (java.net), no Android classes. The listener is called from
 * background threads.
 */
public final class NetLink {

    public interface Listener {
        void onNetState(boolean connected, String pcName);
        /** The MIDI messages of one packet: msgs[i] = status << 16 | data1 << 8 | data2. */
        void onNetMidiIn(int[] msgs, int count);
    }

    public static final int PC_PORT = 21928;
    static final long HELLO_MS = 1000;
    static final long TIMEOUT_MS = 3000;

    private final Listener listener;
    private final byte[] name;
    private final int session = new SecureRandom().nextInt();
    /** MIDI to send, each message packed as status << 16 | d1 << 8 | d2. */
    private final LinkedBlockingQueue<Integer> txq = new LinkedBlockingQueue<>(4096);
    private long rxSession = -1, rxSeq;
    private volatile DatagramSocket socket;
    private volatile InetSocketAddress pc;
    private volatile String pcName;
    private volatile long lastAnswer;
    private volatile boolean running;
    private int seq;
    private Thread rx, tx, beat;

    public NetLink(String phoneName, Listener listener) {
        this.listener = listener;
        byte[] n = phoneName.getBytes(StandardCharsets.UTF_8);
        this.name = n.length > 40 ? java.util.Arrays.copyOf(n, 40) : n;
    }

    public boolean connected() {
        return pc != null;
    }

    /** The PC running mixxxo-bridge, null while not connected. */
    public InetAddress pcAddress() {
        InetSocketAddress p = pc;
        return p == null ? null : p.getAddress();
    }

    public synchronized void start() {
        if (running) {
            return;
        }
        try {
            socket = new DatagramSocket();
            socket.setBroadcast(true);
            socket.setSoTimeout(500);
            socket.setTrafficClass(0xB8);   // DSCP EF: Wi-Fi sends it in the voice queue, first
        } catch (SocketException e) {
            return;
        }
        running = true;
        rx = new Thread(this::receiveLoop, "mixxxo-net-rx");
        tx = new Thread(this::sendLoop, "mixxxo-net-tx");
        beat = new Thread(this::helloLoop, "mixxxo-net-hello");
        rx.setDaemon(true);
        rx.setPriority(Thread.MAX_PRIORITY);
        tx.setPriority(Thread.MAX_PRIORITY);
        tx.setDaemon(true);
        beat.setDaemon(true);
        rx.start();
        tx.start();
        beat.start();
    }

    public synchronized void stop() {
        if (!running) {
            return;
        }
        final InetSocketAddress target = pc;
        final DatagramSocket s = socket;
        final byte[] bye = packet('B', 0);
        running = false;
        // say bye and close on a short thread (Android forbids network on the main thread)
        new Thread(() -> {
            if (target != null) {
                sendNow(bye, target);
            }
            s.close();
        }, "mixxxo-net-bye").start();
        beat.interrupt();
        tx.interrupt();
        if (pc != null) {
            pc = null;
            listener.onNetState(false, null);
        }
    }

    /** Sends one MIDI message to the PC (never blocks; dropped while not connected). */
    public void send(int status, int d1, int d2) {
        if (pc == null) {
            return;
        }
        txq.offer((status & 0xFF) << 16 | (d1 & 0x7F) << 8 | (d2 & 0x7F));
    }

    // ---- packets ----

    private byte[] packet(char type, int extra) {
        byte[] p = new byte[9 + extra];
        p[0] = 'M';
        p[1] = 'X';
        p[2] = 'O';
        p[3] = '1';
        p[4] = (byte) type;
        put32(p, 5, session);
        return p;
    }

    private static void put32(byte[] p, int at, int v) {
        p[at] = (byte) (v >>> 24);
        p[at + 1] = (byte) (v >>> 16);
        p[at + 2] = (byte) (v >>> 8);
        p[at + 3] = (byte) v;
    }

    private void sendNow(byte[] p, InetSocketAddress to) {
        try {
            socket.send(new DatagramPacket(p, p.length, to));
        } catch (IOException ignored) {
            // network gone for a moment: the hello loop notices
        }
    }

    // ---- threads ----

    /**
     * Waits for the next message, then sends it together with everything else
     * waiting in one packet (twice; the bridge drops the copy by its number).
     */
    private void sendLoop() {
        final int max = 160;   // messages per packet
        java.util.ArrayList<Integer> batch = new java.util.ArrayList<>(max);
        while (running) {
            try {
                Integer first = txq.take();
                batch.clear();
                batch.add(first);
                txq.drainTo(batch, max - 1);
                InetSocketAddress to = pc;
                if (to == null) {
                    continue;
                }
                byte[] p;
                synchronized (this) {
                    p = packet('M', 4 + 3 * batch.size());
                    put32(p, 9, ++seq);
                }
                int at = 13;
                for (int m : batch) {
                    p[at++] = (byte) (m >> 16);
                    p[at++] = (byte) (m >> 8);
                    p[at++] = (byte) m;
                }
                sendNow(p, to);
                sendNow(p, to);   // the copy: one lost packet loses nothing
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void helloLoop() {
        while (running) {
            byte[] hello = packet('H', name.length);
            System.arraycopy(name, 0, hello, 9, name.length);
            InetSocketAddress to = pc;
            if (to != null && System.currentTimeMillis() - lastAnswer > TIMEOUT_MS) {
                pc = null;          // the PC stopped answering
                txq.clear();
                to = null;
                listener.onNetState(false, null);
            }
            if (to != null) {
                sendNow(hello, to);
            } else {
                for (InetAddress b : broadcastAddresses()) {
                    sendNow(hello, new InetSocketAddress(b, PC_PORT));
                }
            }
            try {
                Thread.sleep(HELLO_MS);
            } catch (InterruptedException e) {
                return;
            }
        }
    }

    private void receiveLoop() {
        byte[] buf = new byte[1500];
        while (running) {
            DatagramPacket dp = new DatagramPacket(buf, buf.length);
            try {
                socket.receive(dp);
            } catch (SocketTimeoutException e) {
                continue;
            } catch (IOException e) {
                return;   // socket closed
            }
            int n = dp.getLength();
            if (n < 9 || buf[0] != 'M' || buf[1] != 'X' || buf[2] != 'O' || buf[3] != '1') {
                continue;
            }
            if (buf[4] == 'A') {
                lastAnswer = System.currentTimeMillis();
                if (pc == null) {
                    pcName = new String(buf, 9, n - 9, StandardCharsets.UTF_8);
                    pc = new InetSocketAddress(dp.getAddress(), dp.getPort());
                    listener.onNetState(true, pcName);
                }
            } else if (buf[4] == 'M' && n >= 13) {
                lastAnswer = System.currentTimeMillis();
                // every packet comes twice: only the first of each number counts
                long session = get32(buf, 5), seqNo = get32(buf, 9);
                if (session != rxSession) {
                    rxSession = session;
                } else if ((int) (seqNo - rxSeq) <= 0) {
                    continue;
                }
                rxSeq = seqNo;
                parseMidi(buf, 13, n);
            }
        }
    }

    private static long get32(byte[] p, int at) {
        return (p[at] & 0xFFL) << 24 | (p[at + 1] & 0xFFL) << 16 | (p[at + 2] & 0xFFL) << 8 | (p[at + 3] & 0xFFL);
    }

    private void parseMidi(byte[] b, int from, int to) {
        int[] msgs = new int[(to - from) / 2 + 1];
        int count = 0;
        int i = from;
        while (i < to) {
            int s = b[i] & 0xFF;
            if (s < 0x80 || s >= 0xF0) {
                i++;
                continue;
            }
            int need = (s & 0xF0) == 0xC0 || (s & 0xF0) == 0xD0 ? 1 : 2;
            if (i + need >= to) {
                break;   // incomplete message
            }
            int d1 = b[i + 1] & 0x7F;
            int d2 = need == 2 ? b[i + 2] & 0x7F : 0;
            msgs[count++] = s << 16 | d1 << 8 | d2;
            i += 1 + need;
        }
        if (count > 0) {
            listener.onNetMidiIn(msgs, count);
        }
    }

    /** Broadcast address of every network the phone is in (Wi-Fi, hotspot, ...). */
    static List<InetAddress> broadcastAddresses() {
        List<InetAddress> list = new ArrayList<>();
        try {
            for (NetworkInterface ni : Collections.list(NetworkInterface.getNetworkInterfaces())) {
                if (!ni.isUp() || ni.isLoopback()) {
                    continue;
                }
                for (InterfaceAddress a : ni.getInterfaceAddresses()) {
                    if (a.getBroadcast() != null && !list.contains(a.getBroadcast())) {
                        list.add(a.getBroadcast());
                    }
                }
            }
        } catch (SocketException ignored) {
            // no networks
        }
        try {
            list.add(InetAddress.getByName("255.255.255.255"));
        } catch (IOException ignored) {
            // cannot happen for a literal address
        }
        return list;
    }
}
