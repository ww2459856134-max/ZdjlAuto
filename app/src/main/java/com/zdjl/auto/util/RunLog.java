package com.zdjl.auto.util;

import java.text.SimpleDateFormat;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Date;
import java.util.Deque;
import java.util.List;
import java.util.Locale;

/**
 * v2.35.83 运行日志：脚本执行引擎的关键事件环形缓冲。
 *
 * <p>内存态（最多 800 条），设置页「运行日志」查看/复制，
 * 不落盘、进程退出即丢——用于排查"脚本为什么没点/跳错了节点"。
 */
public final class RunLog {

    private static final int MAX = 800;
    private static final Deque<String> BUF = new ArrayDeque<>();
    private static final SimpleDateFormat FMT =
            new SimpleDateFormat("HH:mm:ss.SSS", Locale.US);

    private RunLog() {
    }

    /** 记一条运行日志（自动带 HH:mm:ss.SSS 前缀，多行文本压成一行）。 */
    public static void log(String msg) {
        if (msg == null) {
            return;
        }
        String line = FMT.format(new Date()) + " "
                + msg.replace('\n', ' ').replace('\r', ' ');
        synchronized (BUF) {
            BUF.addLast(line);
            while (BUF.size() > MAX) {
                BUF.pollFirst();
            }
        }
    }

    /** 取当前全部日志快照（旧→新）。 */
    public static List<String> snapshot() {
        synchronized (BUF) {
            return new ArrayList<>(BUF);
        }
    }

    /** 清空。 */
    public static void clear() {
        synchronized (BUF) {
            BUF.clear();
        }
    }

    /** 当前条数。 */
    public static int count() {
        synchronized (BUF) {
            return BUF.size();
        }
    }
}
