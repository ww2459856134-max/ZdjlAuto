package com.zdjl.auto.ble;

import android.bluetooth.BluetoothAdapter;
import android.bluetooth.BluetoothDevice;
import android.bluetooth.BluetoothGatt;
import android.bluetooth.BluetoothGattCallback;
import android.bluetooth.BluetoothGattCharacteristic;
import android.bluetooth.BluetoothGattService;
import android.bluetooth.BluetoothManager;
import android.bluetooth.BluetoothProfile;
import android.content.Context;
import android.os.Build;

import java.util.UUID;

/**
 * v2.24.36：蓝牙 HID 触摸客户端。
 *
 * <p>配套 ESP32 固件 ZdjlTouchHID：设备以 BLE HID（HID over GATT）模拟
 * 真触摸屏，手机配对后触摸事件来自真实蓝牙外设；本类通过同一连接上的
 * 自定义服务 0xFFE0 下发点击指令（"C x y pressMs"）。
 *
 * <p>坐标说明：固件 HID 描述符使用 0~32767 绝对坐标，Android InputReader
 * 会自动映射到全屏，因此 App 直接发送屏幕物理像素即可。
 */
public final class BleHidTouch {

    public static final String DEVICE_PREFIX = "ZDJL-Touch";
    private static final UUID SVC_CMD =
            UUID.fromString("0000ffe0-0000-1000-8000-00805f9b34fb");
    private static final UUID CHR_CMD =
            UUID.fromString("0000ffe1-0000-1000-8000-00805f9b34fb");

    private static BluetoothGatt gatt;
    private static BluetoothGattCharacteristic cmdChr;
    private static volatile boolean connecting;

    private BleHidTouch() {
    }

    /** 指令通道是否就绪（已配对、已连接、已发现命令特征）。 */
    public static boolean connected() {
        return gatt != null && cmdChr != null;
    }

    /** 是否存在已配对的 ZDJL-Touch 设备。v2.26.2：无权限时返回 null 不再抛异常。 */
    public static BluetoothDevice bondedDevice(Context ctx) {
        BluetoothAdapter ad = adapter(ctx);
        if (ad == null || !ad.isEnabled() || !hasPermission(ctx)) {
            return null;
        }
        try {
            for (BluetoothDevice d : ad.getBondedDevices()) {
                String n = d.getName();
                if (n != null && n.startsWith(DEVICE_PREFIX)) {
                    return d;
                }
            }
        } catch (Throwable t) {
            return null;
        }
        return null;
    }

    /** 连接已配对设备并查找命令特征（异步）。 */
    public static void connect(Context ctx) {
        BluetoothDevice dev = bondedDevice(ctx);
        if (dev == null || connecting || connected()) {
            return;
        }
        connecting = true;
        try {
            gatt = dev.connectGatt(ctx, true, new GattCb());
        } catch (Throwable t) {
            connecting = false;
        }
    }

    /** 发送一次点击指令（非阻塞）。 */
    public static boolean click(int x, int y, int pressMs) {
        if (!connected() || gatt == null) {
            return false;
        }
        try {
            String cmd = "C " + Math.max(0, Math.min(32767, x))
                    + " " + Math.max(0, Math.min(32767, y))
                    + " " + Math.max(10, Math.min(5000, pressMs));
            cmdChr.setValue(cmd);
            return gatt.writeCharacteristic(cmdChr);
        } catch (Throwable t) {
            return false;
        }
    }

    public static void disconnect() {
        if (gatt != null) {
            try {
                gatt.disconnect();
                gatt.close();
            } catch (Throwable ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "BleHidTouch Throwable: " + ignored);
        }
        }
        gatt = null;
        cmdChr = null;
        connecting = false;
    }

    /** Android 12+ 需要 BLUETOOTH_CONNECT 权限。 */
    public static boolean hasPermission(Context ctx) {
        if (Build.VERSION.SDK_INT >= 31) {
            return ctx.checkSelfPermission("android.permission.BLUETOOTH_CONNECT")
                    == android.content.pm.PackageManager.PERMISSION_GRANTED;
        }
        return true;
    }

    private static BluetoothAdapter adapter(Context ctx) {
        BluetoothManager bm = (BluetoothManager)
                ctx.getSystemService(Context.BLUETOOTH_SERVICE);
        return bm == null ? null : bm.getAdapter();
    }

    private static final class GattCb extends BluetoothGattCallback {
        @Override
        public void onConnectionStateChange(BluetoothGatt g, int status,
                                            int newState) {
            if (newState == BluetoothProfile.STATE_CONNECTED) {
                try {
                    g.discoverServices();
                } catch (Throwable t) {
                    connecting = false;
                }
            } else if (newState == BluetoothProfile.STATE_DISCONNECTED) {
                cmdChr = null;
                connecting = false;
            }
        }

        @Override
        public void onServicesDiscovered(BluetoothGatt g, int status) {
            BluetoothGattService svc = g.getService(SVC_CMD);
            if (svc != null) {
                cmdChr = svc.getCharacteristic(CHR_CMD);
            }
            connecting = false;
        }
    }
}
