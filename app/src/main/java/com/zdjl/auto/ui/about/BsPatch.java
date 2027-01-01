package com.zdjl.auto.ui.about;

import org.apache.commons.compress.compressors.bzip2.BZip2CompressorInputStream;

import java.io.BufferedInputStream;
import java.io.BufferedOutputStream;
import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.io.RandomAccessFile;
import java.nio.charset.StandardCharsets;

/**
 * 纯 Java bspatch（bsdiff 格式），用于 APK 差量更新合成。
 * 与发布侧 bsdiff4 生成的 patch 配对；base 即设备上已安装的 base.apk。
 * 任何异常都向上抛出，由调用方回退全量下载。
 */
public final class BsPatch {
    private static final int CHUNK = 8192;
    private static final long MAX_PATCH = 64L * 1024L * 1024L;
    private static final long MAX_OUT = 512L * 1024L * 1024L;

    private BsPatch() {
    }

    /** 将 patchFile 应用到 baseFile，结果原子写入 outFile（先写 .tmp，成功后 rename，中途失败不留半截文件）。 */
    public static void apply(File baseFile, File patchFile, File outFile) throws IOException {
        File tmpFile = new File(outFile.getParentFile(), outFile.getName() + ".tmp");
        boolean ok = false;
        try {
            applyInner(baseFile, patchFile, tmpFile);
            ok = true;
        } finally {
            if (!ok && tmpFile.isFile()) tmpFile.delete();
        }
        if (outFile.exists()) outFile.delete();
        if (!tmpFile.renameTo(outFile)) {
            try (InputStream in = new BufferedInputStream(new FileInputStream(tmpFile));
                 OutputStream out2 = new BufferedOutputStream(new FileOutputStream(outFile))) {
                byte[] buf = new byte[64 * 1024];
                int n;
                while ((n = in.read(buf)) != -1) out2.write(buf, 0, n);
            }
            tmpFile.delete();
        }
    }

    private static void applyInner(File baseFile, File patchFile, File outFile) throws IOException {
        byte[] patchData;
        try (InputStream in = new BufferedInputStream(new FileInputStream(patchFile))) {
            ByteArrayOutputStream buffer = new ByteArrayOutputStream();
            byte[] tmp = new byte[64 * 1024];
            int n;
            while ((n = in.read(tmp)) != -1) {
                buffer.write(tmp, 0, n);
                if (buffer.size() > MAX_PATCH) throw new IOException("patch 过大");
            }
            patchData = buffer.toByteArray();
        }
        if (patchData.length < 32) throw new IOException("patch 不完整");
        // bsdiff 数字编码（offtin）：buf[0..6] 小端组成数值，buf[7] 仅作符号位
        long ctrlLen = off64(patchData, 8);
        long diffLen = off64(patchData, 16);
        long newSize = off64(patchData, 24);
        if (newSize <= 0 || newSize > MAX_OUT) throw new IOException("patch 目标大小异常");
        if (ctrlLen < 0 || diffLen < 0 || 32L + ctrlLen + diffLen > patchData.length) throw new IOException("patch 段长度不匹配");

        int offset = 32;
        try (InputStream ctrl = bzip2(patchData, offset, ctrlLen)) {
            offset += (int) ctrlLen;
            try (InputStream diff = bzip2(patchData, offset, diffLen)) {
                offset += (int) diffLen;
                try (InputStream extra = bzip2(patchData, offset, patchData.length - offset)) {
                    applyStreams(baseFile, ctrl, diff, extra, newSize, outFile);
                }
            }
        }
    }

    private static void applyStreams(File baseFile, InputStream ctrl, InputStream diff, InputStream extra,
                                     long newSize, File outFile) throws IOException {
        try (RandomAccessFile base = new RandomAccessFile(baseFile, "r");
             OutputStream out = new BufferedOutputStream(new FileOutputStream(outFile), 128 * 1024)) {
            byte[] baseBuf = new byte[CHUNK];
            byte[] diffBuf = new byte[CHUNK];
            byte[] extraBuf = new byte[CHUNK];
            long oldpos = 0;
            long newpos = 0;
            while (newpos < newSize) {
                long add = readOff64(ctrl);
                long copy = readOff64(ctrl);
                long seek = readOff64(ctrl);
                if (newpos + add > newSize) throw new IOException("patch 控制流越界");
                // diff 段：base + diff
                long remaining = add;
                base.seek(oldpos);
                while (remaining > 0) {
                    int chunk = (int) Math.min(remaining, CHUNK);
                    readFully(diff, diffBuf, chunk);
                    base.readFully(baseBuf, 0, chunk);
                    for (int i = 0; i < chunk; i++) diffBuf[i] = (byte) (diffBuf[i] + baseBuf[i]);
                    out.write(diffBuf, 0, chunk);
                    remaining -= chunk;
                }
                newpos += add;
                oldpos += add;
                // extra 段：直接拷贝
                remaining = copy;
                while (remaining > 0) {
                    int chunk = (int) Math.min(remaining, CHUNK);
                    readFully(extra, extraBuf, chunk);
                    out.write(extraBuf, 0, chunk);
                    remaining -= chunk;
                }
                newpos += copy;
                // seek（有符号）
                oldpos += seek;
            }
            // 收尾 adjust：剩余部分直接从 base 顺序拷贝
            while (newpos < newSize) {
                base.seek(oldpos);
                base.readFully(baseBuf, 0, 1);
                out.write(baseBuf[0]);
                newpos++;
                oldpos++;
            }
        }
    }

    private static InputStream bzip2(byte[] data, int offset, long length) throws IOException {
        return new BZip2CompressorInputStream(new ByteArrayInputStream(data, offset, (int) length));
    }

    private static void readFully(InputStream in, byte[] buf, int len) throws IOException {
        int done = 0;
        while (done < len) {
            int n = in.read(buf, done, len - done);
            if (n < 0) throw new IOException("patch 流提前结束");
            done += n;
        }
    }

    /** bsdiff offtin：buf[0..6] 小端为数值低位，buf[7] 低 7 位为最高字节、最高位为符号。 */
    private static long readOff64(InputStream in) throws IOException {
        byte[] b = new byte[8];
        for (int i = 0; i < 8; i++) {
            int v = in.read();
            if (v < 0) throw new IOException("patch 流提前结束");
            b[i] = (byte) v;
        }
        return off64(b, 0);
    }

    private static long off64(byte[] b, int offset) {
        long y = b[offset + 7] & 0x7F;
        for (int i = 6; i >= 0; i--) y = (y << 8) | (b[offset + i] & 0xFFL);
        if ((b[offset + 7] & 0x80) != 0) y = -y;
        return y;
    }
}
