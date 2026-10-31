package com.zdjl.auto.util;

import android.security.keystore.KeyGenParameterSpec;
import android.security.keystore.KeyProperties;

import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.security.KeyStore;
import java.security.SecureRandom;

import javax.crypto.Cipher;
import javax.crypto.KeyGenerator;
import javax.crypto.SecretKey;
import javax.crypto.spec.GCMParameterSpec;

/**
 * S-A2 敏感文件加密：脚本变量 / 触发器配置可能含账号、API Key、内网地址，
 * 明文落盘在 root 设备或 adb 拉取下可直接读取。改用 Android Keystore 的
 * AES-256/GCM 加密，密钥不出硬件安全模块（支持的设备），应用卸载即销毁。
 *
 * <p>文件格式：[1B 版本=1][12B IV][密文+Tag]。加载侧兼容旧的明文 JSON
 * （首字节不是版本号即按明文解析，读后自动加密迁移）。
 */
public final class VarCipher {

    private static final String KS_ALIAS = "zdjl_vars_key";
    private static final byte VERSION = 1;
    private static final int IV_LEN = 12;
    private static final int TAG_BITS = 128;

    private VarCipher() {
    }

    /** 取 Keystore 里的密钥，不存在则生成（失败返回 null → 调用方退回明文）。 */
    private static SecretKey key() throws Exception {
        KeyStore ks = KeyStore.getInstance("AndroidKeyStore");
        ks.load(null);
        KeyStore.Entry e = ks.getEntry(KS_ALIAS, null);
        if (e instanceof KeyStore.SecretKeyEntry) {
            return ((KeyStore.SecretKeyEntry) e).getSecretKey();
        }
        KeyGenerator kg = KeyGenerator.getInstance(
                KeyProperties.KEY_ALGORITHM_AES, "AndroidKeyStore");
        kg.init(new KeyGenParameterSpec.Builder(KS_ALIAS,
                KeyProperties.PURPOSE_ENCRYPT | KeyProperties.PURPOSE_DECRYPT)
                .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
                .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
                .setKeySize(256)
                .build());
        return kg.generateKey();
    }

    /** 判断字节流是否为本工具的加密格式。 */
    public static boolean isEncrypted(byte[] d) {
        return d != null && d.length > 1 + IV_LEN && d[0] == VERSION;
    }

    /** 加密文本 → [ver][IV][GCM 密文]；密钥不可用时抛异常，由调用方决定退回。 */
    public static byte[] encrypt(String text) throws Exception {
        byte[] iv = new byte[IV_LEN];
        new SecureRandom().nextBytes(iv);
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.ENCRYPT_MODE, key(), new GCMParameterSpec(TAG_BITS, iv));
        byte[] ct = c.doFinal(text.getBytes("UTF-8"));
        byte[] out = new byte[1 + IV_LEN + ct.length];
        out[0] = VERSION;
        System.arraycopy(iv, 0, out, 1, IV_LEN);
        System.arraycopy(ct, 0, out, 1 + IV_LEN, ct.length);
        return out;
    }

    /** 解密本工具格式的字节流；非加密格式按明文返回（旧文件兼容）。 */
    public static String decrypt(byte[] d) throws Exception {
        if (!isEncrypted(d)) {
            return new String(d == null ? new byte[0] : d, "UTF-8");
        }
        Cipher c = Cipher.getInstance("AES/GCM/NoPadding");
        c.init(Cipher.DECRYPT_MODE, key(),
                new GCMParameterSpec(TAG_BITS, d, 1, IV_LEN));
        return new String(c.doFinal(d, 1 + IV_LEN,
                d.length - 1 - IV_LEN), "UTF-8");
    }

    /** 原子加密写：tmp + rename + fsync。返回 false 表示退化为明文也失败。 */
    public static boolean write(File f, String text) {
        try {
            byte[] data = encrypt(text);
            File tmp = new File(f.getParentFile(), f.getName() + ".etmp");
            try (FileOutputStream out = new FileOutputStream(tmp)) {
                out.write(data);
                out.flush();
                out.getFD().sync();
            }
            if (tmp.renameTo(f)) {
                return true;
            }
            // rename 失败的极少数文件系统：直接覆盖兜底
            try (FileOutputStream out = new FileOutputStream(f)) {
                out.write(data);
            }
            //noinspection ResultOfMethodCallIgnored
            tmp.delete();
            return true;
        } catch (Exception e) {
            android.util.Log.w("ZdjlIgnored", "VarCipher write: " + e);
            return false;
        }
    }

    /** 读文件并解密（兼容明文旧格式）。失败返回 null。 */
    public static String read(File f) {
        try (FileInputStream in = new FileInputStream(f)) {
            byte[] buf = new byte[(int) f.length()];
            int off = 0, n;
            while (off < buf.length
                    && (n = in.read(buf, off, buf.length - off)) != -1) {
                off += n;
            }
            return decrypt(buf);
        } catch (Exception e) {
            android.util.Log.w("ZdjlIgnored", "VarCipher read: " + e);
            return null;
        }
    }
}
