package app.mixxxo;

import android.content.Context;
import android.media.midi.MidiDevice;
import android.media.midi.MidiDeviceInfo;
import android.media.midi.MidiInputPort;
import android.media.midi.MidiManager;
import android.media.midi.MidiOutputPort;
import android.media.midi.MidiReceiver;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;

import java.io.IOException;
import java.util.ArrayList;
import java.util.Collection;
import java.util.List;

/*
 * The MIDI connection to the PC.
 *
 * Main way: Android's USB MIDI mode. Plug the phone into the PC, pick "MIDI"
 * in the USB notification, and the PC sees the phone as a class compliant USB
 * MIDI device. On the phone that connection shows up as a MIDI device of type
 * USB without a USB device behind it (the "USB Peripheral Port"); this class
 * finds it and connects by itself, also when it appears later.
 * Any other MIDI device (Bluetooth, network, virtual) can be picked by hand.
 */
final class MidiLink {

    interface Listener {
        void onMidiState(int state, String deviceName);
        /** A block of MIDI messages from the PC: msgs[i] = status << 16 | data1 << 8 | data2. */
        void onMidiIn(int[] msgs, int count);
    }

    static final int STATE_NONE = 0;          // nothing connected
    static final int STATE_CONNECTED = 1;
    static final int STATE_UNSUPPORTED = 2;   // phone has no MIDI support

    private final MidiManager manager;
    private final Listener listener;
    private final Handler main = new Handler(Looper.getMainLooper());
    private MidiDevice device;
    private MidiDeviceInfo deviceInfo;
    private MidiInputPort toPc;       // we send into this
    private MidiOutputPort fromPc;    // LEDs come out of this
    private boolean manualPick;       // user picked a device: don't switch on our own
    private final byte[] buf = new byte[3];

    private final MidiManager.DeviceCallback callback = new MidiManager.DeviceCallback() {
        @Override
        public void onDeviceAdded(MidiDeviceInfo info) {
            if (device == null && !manualPick && isUsbPeripheral(info)) {
                open(info);
            }
        }

        @Override
        public void onDeviceRemoved(MidiDeviceInfo info) {
            if (deviceInfo != null && info.getId() == deviceInfo.getId()) {
                close();
                manualPick = false;
                autoConnect();
            }
        }
    };

    MidiLink(Context context, Listener listener) {
        this.listener = listener;
        this.manager = (MidiManager) context.getSystemService(Context.MIDI_SERVICE);
        if (manager == null) {
            listener.onMidiState(STATE_UNSUPPORTED, null);
            return;
        }
        registerCallback();
        listener.onMidiState(STATE_NONE, null);
        autoConnect();
    }

    @SuppressWarnings("deprecation")
    private void registerCallback() {
        if (Build.VERSION.SDK_INT >= 33) {
            manager.registerDeviceCallback(MidiManager.TRANSPORT_MIDI_BYTE_STREAM, main::post, callback);
        } else {
            manager.registerDeviceCallback(callback, main);
        }
    }

    @SuppressWarnings("deprecation")
    List<MidiDeviceInfo> devices() {
        List<MidiDeviceInfo> list = new ArrayList<>();
        if (manager == null) {
            return list;
        }
        Collection<MidiDeviceInfo> all;
        if (Build.VERSION.SDK_INT >= 33) {
            all = manager.getDevicesForTransport(MidiManager.TRANSPORT_MIDI_BYTE_STREAM);
        } else {
            all = java.util.Arrays.asList(manager.getDevices());
        }
        for (MidiDeviceInfo info : all) {
            if (info.getInputPortCount() > 0) {
                list.add(info);
            }
        }
        return list;
    }

    /** The phone's own USB MIDI connection to a PC (not a MIDI keyboard plugged into the phone). */
    static boolean isUsbPeripheral(MidiDeviceInfo info) {
        if (info.getType() != MidiDeviceInfo.TYPE_USB || info.getInputPortCount() == 0) {
            return false;
        }
        Bundle p = info.getProperties();
        String name = (p.getString(MidiDeviceInfo.PROPERTY_NAME, "") + " "
                + p.getString(MidiDeviceInfo.PROPERTY_PRODUCT, "")).toLowerCase();
        return name.contains("peripheral") || !p.containsKey(MidiDeviceInfo.PROPERTY_USB_DEVICE);
    }

    static String nameOf(MidiDeviceInfo info) {
        Bundle p = info.getProperties();
        String name = p.getString(MidiDeviceInfo.PROPERTY_NAME);
        if (name == null || name.isEmpty()) {
            name = p.getString(MidiDeviceInfo.PROPERTY_PRODUCT, "MIDI device");
        }
        return isUsbPeripheral(info) ? "USB to PC" : name;
    }

    private void autoConnect() {
        if (device != null) {
            return;
        }
        for (MidiDeviceInfo info : devices()) {
            if (isUsbPeripheral(info)) {
                open(info);
                return;
            }
        }
    }

    /** Connects to the device the user picked. */
    void pick(MidiDeviceInfo info) {
        close();
        manualPick = true;
        open(info);
    }

    private void open(MidiDeviceInfo info) {
        deviceInfo = info;
        manager.openDevice(info, dev -> {
            if (dev == null) {
                deviceInfo = null;
                listener.onMidiState(STATE_NONE, null);
                return;
            }
            device = dev;
            toPc = dev.openInputPort(0);
            if (info.getOutputPortCount() > 0) {
                fromPc = dev.openOutputPort(0);
                if (fromPc != null) {
                    fromPc.connect(new Parser());
                }
            }
            listener.onMidiState(toPc != null ? STATE_CONNECTED : STATE_NONE, nameOf(info));
        }, main);
    }

    void close() {
        try {
            if (fromPc != null) fromPc.close();
            if (toPc != null) toPc.close();
            if (device != null) device.close();
        } catch (IOException ignored) {
            // closing anyway
        }
        fromPc = null;
        toPc = null;
        device = null;
        deviceInfo = null;
        listener.onMidiState(manager == null ? STATE_UNSUPPORTED : STATE_NONE, null);
    }

    void shutdown() {
        if (manager != null) {
            manager.unregisterDeviceCallback(callback);
        }
        close();
    }

    void send(int status, int d1, int d2) {
        MidiInputPort port = toPc;
        if (port == null) {
            return;
        }
        buf[0] = (byte) status;
        buf[1] = (byte) d1;
        buf[2] = (byte) d2;
        try {
            port.send(buf, 0, 3);
        } catch (IOException e) {
            close();
            main.post(this::autoConnect);
        }
    }

    /** Splits the byte stream from the PC into messages (with running status). */
    private final class Parser extends MidiReceiver {
        private int status;
        private final int[] data = new int[2];
        private int count;

        @Override
        public void onSend(byte[] msg, int offset, int len, long timestamp) {
            final int[] msgs = new int[len / 2 + 1];
            int n = 0;
            for (int i = offset; i < offset + len; i++) {
                int b = msg[i] & 0xFF;
                if (b >= 0xF8) {
                    continue;                 // clock etc.
                }
                if (b >= 0x80) {
                    status = b < 0xF0 ? b : 0; // system messages are ignored
                    count = 0;
                    continue;
                }
                if (status == 0) {
                    continue;
                }
                data[count++] = b;
                int need = (status & 0xF0) == 0xC0 || (status & 0xF0) == 0xD0 ? 1 : 2;
                if (count == need) {
                    msgs[n++] = status << 16 | data[0] << 8 | (need == 2 ? data[1] : 0);
                    count = 0;
                }
            }
            if (n > 0) {   // one hand-over to the screen per block, not one per message
                final int total = n;
                main.post(() -> listener.onMidiIn(msgs, total));
            }
        }
    }
}
