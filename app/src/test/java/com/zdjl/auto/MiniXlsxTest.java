package com.zdjl.auto;

import com.zdjl.auto.util.MiniXlsx;

import org.junit.Test;

import java.io.File;
import java.util.ArrayList;
import java.util.List;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/**
 * MiniXlsx 读写往返 + 秒表基准（秒表专项）。
 * 纯 JVM 测试：xlsx 走 zip+XML 解析，CSV 走文本；android.util.Log
 * 在 JVM 测试里被 returnDefaultValues 置为 no-op。
 */
public class MiniXlsxTest {

    private static List<List<String>> sample(int rows, int cols) {
        List<List<String>> grid = new ArrayList<>();
        for (int r = 0; r < rows; r++) {
            List<String> row = new ArrayList<>();
            for (int c = 0; c < cols; c++) {
                row.add("r" + r + "c" + c + (r == 1 && c == 1 ? ",带,逗号" : ""));
            }
            grid.add(row);
        }
        return grid;
    }

    @Test
    public void csv_roundtrip() throws Exception {
        File f = File.createTempFile("zdjl_test", ".csv");
        List<List<String>> grid = sample(5, 3);
        MiniXlsx.writeCsv(f.getAbsolutePath(), grid);
        List<List<String>> back = MiniXlsx.readCsv(f.getAbsolutePath());
        assertEquals(grid.size(), back.size());
        for (int r = 0; r < grid.size(); r++) {
            for (int c = 0; c < grid.get(r).size(); c++) {
                assertEquals(grid.get(r).get(c), back.get(r).get(c));
            }
        }
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }

    @Test
    public void xlsx_roundtrip_and_benchmark() throws Exception {
        File f = File.createTempFile("zdjl_test", ".xlsx");
        List<List<String>> grid = sample(500, 8);

        long t0 = System.nanoTime();
        MiniXlsx.writeXlsx(f.getAbsolutePath(), grid);
        long writeMs = (System.nanoTime() - t0) / 1_000_000;

        t0 = System.nanoTime();
        List<List<String>> back = MiniXlsx.readXlsx(
                f.getAbsolutePath(), "");
        long readMs = (System.nanoTime() - t0) / 1_000_000;

        assertEquals(grid.size(), back.size());
        assertEquals(grid.get(499).get(7), back.get(499).get(7));

        // 秒表：打印而非硬断言（不同机器性能差异大），
        // CI/本地跑 `gradle test` 时看 stdout 建立性能直觉
        System.out.println("[benchmark] xlsx write 500x8 = " + writeMs + "ms");
        System.out.println("[benchmark] xlsx read  500x8 = " + readMs + "ms");
        assertTrue("写 500x8 不应超过 5s（实际 " + writeMs + "ms）",
                writeMs < 5000);
        assertTrue("读 500x8 不应超过 5s（实际 " + readMs + "ms）",
                readMs < 5000);
        //noinspection ResultOfMethodCallIgnored
        f.delete();
    }
}
