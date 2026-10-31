package com.zdjl.auto.util;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.Charset;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.Paths;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.zip.ZipEntry;
import java.util.zip.ZipInputStream;
import java.util.zip.ZipOutputStream;

/**
 * v2.35.14 轻量 Excel(.xlsx)/CSV 读写工具，零外部依赖。
 * <p>xlsx 本质是 zip+xml：读取解析 sharedStrings + worksheet；
 * 写入生成单工作表内联字符串（inlineStr）的最小合规包。
 * 仅支持单元格文本/数值（自动化场景足够），不支持样式/公式/图片。
 */
public final class MiniXlsx {

    private MiniXlsx() {
    }

    /** 判断是否可处理的表格文件（xlsx 或 csv）。 */
    public static boolean isTableFile(String path) {
        String p = path == null ? "" : path.toLowerCase();
        return p.endsWith(".xlsx") || p.endsWith(".csv");
    }

    /**
     * 读整个表格。sheet 为工作表名或 1-based 序号（空/0=第一个），
     * 仅 xlsx 有效，csv 忽略。返回按行组织、按列对齐的二维表。
     */
    public static List<List<String>> read(String path, String sheet) {
        if (path != null && path.toLowerCase().endsWith(".csv")) {
            return readCached(path, "");
        }
        return readCached(path, sheet == null ? "" : sheet);
    }

    // ---------------- S-A4 读缓存 ----------------

    private static final class ReadEntry {
        final List<List<String>> rows;
        final long mtime;
        final long cachedAt;
        ReadEntry(List<List<String>> rows, long mtime, long cachedAt) {
            this.rows = rows;
            this.mtime = mtime;
            this.cachedAt = cachedAt;
        }
    }

    private static final int READ_CACHE_MAX = 8;
    private static final long READ_TTL_MS = 2000L;
    private static final java.util.LinkedHashMap<String, ReadEntry> READ_CACHE =
            new java.util.LinkedHashMap<String, ReadEntry>(
                    READ_CACHE_MAX, 0.75f, true) {
                @Override
                protected boolean removeEldestEntry(
                        java.util.Map.Entry<String, ReadEntry> e) {
                    return size() > READ_CACHE_MAX;
                }
            };

    /**
     * S-A4 性能：Excel 读类节点常连发（读单元格→读行→查找），
     * 每次都完整 zip+XML 解析。2 秒 TTL 内且文件 mtime 未变时复用解析结果。
     */
    private static List<List<String>> readCached(String path, String sheet) {
        String key = path + "|" + sheet;
        synchronized (READ_CACHE) {
            ReadEntry e = READ_CACHE.get(key);
            if (e != null) {
                long mtime = new java.io.File(path).lastModified();
                if (System.currentTimeMillis() - e.cachedAt < READ_TTL_MS
                        || mtime == e.mtime) {
                    return e.rows;
                }
                READ_CACHE.remove(key);
            }
        }
        List<List<String>> rows =
                path.toLowerCase().endsWith(".csv")
                        ? readCsv(path) : readXlsx(path, sheet);
        synchronized (READ_CACHE) {
            READ_CACHE.put(key, new ReadEntry(rows,
                    new java.io.File(path).lastModified(),
                    System.currentTimeMillis()));
        }
        return rows;
    }

    /** 写整个表格（覆盖）。xlsx 写单工作表 Sheet1；csv 按逗号写。 */
    public static void write(String path, List<List<String>> rows)
            throws java.io.IOException {
        if (path != null && path.toLowerCase().endsWith(".csv")) {
            writeCsv(path, rows);
            invalidateReadCache(path);
            return;
        }
        writeXlsx(path, rows);
        invalidateReadCache(path);
    }

    /** S-A4：写后失效该文件的所有读缓存条目。 */
    private static void invalidateReadCache(String path) {
        synchronized (READ_CACHE) {
            READ_CACHE.keySet()
                    .removeIf(k -> k.startsWith(path + "|"));
        }
    }

    // ---------------- CSV ----------------

    public static List<List<String>> readCsv(String path) {
        List<List<String>> rows = new ArrayList<>();
        try {
            List<String> lines = Files.readAllLines(Paths.get(path),
                    Charset.forName("UTF-8"));
            for (String line : lines) {
                rows.add(splitCsvLine(line));
            }
        } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "MiniXlsx Exception: " + ignored);
        }
        return rows;
    }

    public static void writeCsv(String path, List<List<String>> rows)
            throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        for (List<String> r : rows) {
            for (int i = 0; i < r.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                String v = r.get(i) == null ? "" : r.get(i);
                if (v.contains(",") || v.contains("\"")
                        || v.contains("\n")) {
                    sb.append('"').append(
                            v.replace("\"", "\"\"")).append('"');
                } else {
                    sb.append(v);
                }
            }
            sb.append("\r\n");
        }
        // v2.35.84 原子替换：直接写目标会先截断，写入过程被中断就只剩半个
        // 文件；改 tmp + rename。用 File API 而非 java.nio.file（minSdk 24
        // 下 nio 需要 API 26）。
        java.io.File f = new java.io.File(path);
        java.io.File parent = f.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        java.io.File tmp = new java.io.File(path + ".tmp");
        try (java.io.FileOutputStream fos =
                     new java.io.FileOutputStream(tmp)) {
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
            fos.flush();
            fos.getFD().sync();
        }
        if (!tmp.renameTo(f)) {
            // 个别文件系统 rename 失败：显式拷贝覆盖
            copyFile(tmp, f);
            tmp.delete();
        }
    }

    /** v2.35.84 File 级拷贝，rename 不可用时的兜底。 */
    private static void copyFile(java.io.File src, java.io.File dst)
            throws java.io.IOException {
        try (java.io.FileInputStream in = new java.io.FileInputStream(src);
             java.io.FileOutputStream out = new java.io.FileOutputStream(dst)) {
            byte[] buf = new byte[8192];
            int n;
            while ((n = in.read(buf)) > 0) {
                out.write(buf, 0, n);
            }
        }
    }

    /** v2.35.15 CSV 末尾直接追加一行（不读不重建，大文件友好）。 */
    public static void appendCsvLine(String path, List<String> cols)
            throws java.io.IOException {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < cols.size(); i++) {
                if (i > 0) {
                    sb.append(',');
                }
                String v = cols.get(i) == null ? "" : cols.get(i);
                if (v.contains(",") || v.contains("\"")
                        || v.contains("\n")) {
                    sb.append('"').append(v.replace("\"", "\"\""))
                            .append('"');
                } else {
                    sb.append(v);
                }
            }
            sb.append("\r\n");
        // v2.35.84 不再吞异常：追加失败要让上层脚本节点知道（走失败钩子）。
        // 用 File API（java.nio.file 需要 API 26，minSdk 24 下不可用）
        java.io.File f = new java.io.File(path);
        java.io.File parent = f.getParentFile();
        if (parent != null && !parent.exists()) {
            parent.mkdirs();
        }
        try (java.io.FileOutputStream fos =
                     new java.io.FileOutputStream(f, true)) {
            fos.write(sb.toString().getBytes(StandardCharsets.UTF_8));
        }
    }

    private static List<String> splitCsvLine(String line) {
        List<String> out = new ArrayList<>();
        StringBuilder cur = new StringBuilder();
        boolean inQ = false;
        for (int i = 0; i < line.length(); i++) {
            char c = line.charAt(i);
            if (inQ) {
                if (c == '"') {
                    if (i + 1 < line.length()
                            && line.charAt(i + 1) == '"') {
                        cur.append('"');
                        i++;
                    } else {
                        inQ = false;
                    }
                } else {
                    cur.append(c);
                }
            } else if (c == '"') {
                inQ = true;
            } else if (c == ',') {
                out.add(cur.toString());
                cur.setLength(0);
            } else {
                cur.append(c);
            }
        }
        out.add(cur.toString());
        return out;
    }

    // ---------------- XLSX 读取 ----------------

    public static List<List<String>> readXlsx(String path, String sheet) {
        Map<String, String> entries = new LinkedHashMap<>();
        try (ZipInputStream zin = new ZipInputStream(
                new java.io.FileInputStream(path))) {
            ZipEntry e;
            byte[] buf = new byte[8192];
            while ((e = zin.getNextEntry()) != null) {
                if (e.isDirectory()) {
                    continue;
                }
                ByteArrayOutputStream bo = new ByteArrayOutputStream();
                int n;
                while ((n = zin.read(buf)) > 0) {
                    bo.write(buf, 0, n);
                }
                entries.put(e.getName(), bo.toString("UTF-8"));
            }
        } catch (Exception e) {
            return new ArrayList<>();
        }
        // 确定目标 worksheet 路径
        String target = pickSheetPath(entries, sheet);
        if (target == null || !entries.containsKey(target)) {
            return new ArrayList<>();
        }
        List<String> shared = parseSharedStrings(
                entries.get("xl/sharedStrings.xml"));
        return parseSheet(entries.get(target), shared);
    }

    private static String pickSheetPath(Map<String, String> entries,
                                        String sheet) {
        String wb = entries.get("xl/workbook.xml");
        String rels = entries.get("xl/_rels/workbook.xml.rels");
        if (wb == null) {
            return entries.containsKey("xl/worksheets/sheet1.xml")
                    ? "xl/worksheets/sheet1.xml" : null;
        }
        // 依序取所有 <sheet name=.. r:id=..>
        List<String> names = new ArrayList<>();
        List<String> rids = new ArrayList<>();
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "<sheet[^>]*>").matcher(wb);
        while (m.find()) {
            String tag = m.group();
            names.add(attr(tag, "name"));
            String rid = attr(tag, "r:id");
            if (rid == null || rid.isEmpty()) {
                rid = attr(tag, "id");
            }
            rids.add(rid == null ? "" : rid);
        }
        int idx = 0;
        if (sheet != null && !sheet.trim().isEmpty()) {
            String s = sheet.trim();
            try {
                idx = Integer.parseInt(s) - 1;
            } catch (Exception e) {
                idx = names.indexOf(s);
            }
        }
        if (idx < 0 || idx >= rids.size()) {
            idx = 0;
        }
        if (rels != null && rids.get(idx) != null) {
            java.util.regex.Matcher rm = java.util.regex.Pattern.compile(
                    "<Relationship[^>]*Id=\"" + java.util.regex.Pattern
                            .quote(rids.get(idx)) + "\"[^>]*>")
                    .matcher(rels);
            if (rm.find()) {
                String t = attr(rm.group(), "Target");
                if (t != null && !t.isEmpty()) {
                    if (t.startsWith("/")) {
                        return t.substring(1);
                    }
                    return "xl/" + t;
                }
            }
        }
        return "xl/worksheets/sheet" + (idx + 1) + ".xml";
    }

    private static List<String> parseSharedStrings(String xml) {
        List<String> out = new ArrayList<>();
        if (xml == null) {
            return out;
        }
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                "<si>([\\s\\S]*?)</si>").matcher(xml);
        while (m.find()) {
            StringBuilder sb = new StringBuilder();
            java.util.regex.Matcher tm = java.util.regex.Pattern.compile(
                    "<t[^>]*>([\\s\\S]*?)</t>").matcher(m.group(1));
            while (tm.find()) {
                sb.append(unescape(tm.group(1)));
            }
            out.add(sb.toString());
        }
        return out;
    }

    private static List<List<String>> parseSheet(String xml,
                                                 List<String> shared) {
        List<List<String>> grid = new ArrayList<>();
        if (xml == null) {
            return grid;
        }
        java.util.regex.Matcher rm = java.util.regex.Pattern.compile(
                "<row[^>]*r=\"(\\d+)\"[^>]*>([\\s\\S]*?)</row>")
                .matcher(xml);
        while (rm.find()) {
            int rowNo = Integer.parseInt(rm.group(1));
            while (grid.size() < rowNo) {
                grid.add(new ArrayList<>());
            }
            List<String> row = grid.get(rowNo - 1);
            java.util.regex.Matcher cm = java.util.regex.Pattern.compile(
                    "<c[^>]*r=\"([A-Z]+)\\d+\"[^>]*?([/>]>"
                    + "|>([\\s\\S]*?)</c>)").matcher(rm.group(2));
            while (cm.find()) {
                String ref = cm.group(1);
                String inner = cm.group(3) == null ? "" : cm.group(3);
                int col = colIndex(ref);
                while (row.size() <= col) {
                    row.add("");
                }
                row.set(col, cellValue(cm.group(0), inner, shared));
            }
        }
        return grid;
    }

    private static String cellValue(String wholeTag, String inner,
                                    List<String> shared) {
        String type = attr(wholeTag, "t");
        if ("inlineStr".equals(type)) {
            java.util.regex.Matcher tm = java.util.regex.Pattern.compile(
                    "<t[^>]*>([\\s\\S]*?)</t>").matcher(inner);
            StringBuilder sb = new StringBuilder();
            while (tm.find()) {
                sb.append(unescape(tm.group(1)));
            }
            return sb.toString();
        }
        java.util.regex.Matcher vm = java.util.regex.Pattern.compile(
                "<v>([\\s\\S]*?)</v>").matcher(inner);
        String v = vm.find() ? unescape(vm.group(1)) : "";
        if ("s".equals(type)) {
            try {
                int i = Integer.parseInt(v.trim());
                return i >= 0 && i < shared.size() ? shared.get(i) : "";
            } catch (Exception e) {
                return "";
            }
        }
        return v; // 数字/公式缓存值/布尔原样返回
    }

    private static int colIndex(String letters) {
        int v = 0;
        for (int i = 0; i < letters.length(); i++) {
            v = v * 26 + (letters.charAt(i) - 'A' + 1);
        }
        return v - 1;
    }

    private static String colLetter(int idx) {
        StringBuilder sb = new StringBuilder();
        idx++;
        while (idx > 0) {
            idx--;
            sb.insert(0, (char) ('A' + idx % 26));
            idx /= 26;
        }
        return sb.toString();
    }

    // ---------------- XLSX 写入 ----------------

    public static void writeXlsx(String path, List<List<String>> rows)
            throws java.io.IOException {
        Path p = Paths.get(path);
        if (p.getParent() != null) {
            Files.createDirectories(p.getParent());
        }
        // v2.35.84 原子写：先写同目录 .tmp，再整体 move 覆盖目标。
        // 原先 Files.newOutputStream(p) 会先把目标截断成 0 字节，中途失败
        // （磁盘满、进程被杀）就留下一个空的 xlsx，而 catch 把异常全吞了，
        // 调用方以为写成功了。
        Path tmp = Paths.get(path + ".tmp");
        boolean ok = false;
        try {
            // 备份旧文件（保留原有行为，给人工兜底留一条路）
            try {
                if (Files.exists(p)) {
                    Files.copy(p, Paths.get(path + ".bak"),
                            java.nio.file.StandardCopyOption
                                    .REPLACE_EXISTING);
                }
            } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "MiniXlsx Exception: " + ignored);
        }
            String sheetXml = buildSheetXml(rows);
            try (OutputStream os = Files.newOutputStream(tmp);
                 ZipOutputStream zos = new ZipOutputStream(os,
                         StandardCharsets.UTF_8)) {
                put(zos, "[Content_Types].xml",
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Types xmlns=\"http://schemas.openxmlformats.org"
                        + "/package/2006/content-types\">"
                        + "<Default Extension=\"rels\" ContentType=\"application"
                        + "/vnd.openxmlformats-package.relationships+xml\"/>"
                        + "<Default Extension=\"xml\" ContentType=\"application/xml\"/>"
                        + "<Override PartName=\"/xl/workbook.xml\" ContentType="
                        + "\"application/vnd.openxmlformats-officedocument"
                        + ".spreadsheetml.sheet.main+xml\"/>"
                        + "<Override PartName=\"/xl/worksheets/sheet1.xml\" "
                        + "ContentType=\"application/vnd.openxmlformats-"
                        + "officedocument.spreadsheetml.worksheet+xml\"/>"
                        + "</Types>");
                put(zos, "_rels/.rels",
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org"
                        + "/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas."
                        + "openxmlformats.org/officeDocument/2006/relationships/"
                        + "officeDocument\" Target=\"xl/workbook.xml\"/>"
                        + "</Relationships>");
                put(zos, "xl/workbook.xml",
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<workbook xmlns=\"http://schemas.openxmlformats.org"
                        + "/spreadsheetml/2006/main\" xmlns:r=\"http://schemas."
                        + "openxmlformats.org/officeDocument/2006/relationships\">"
                        + "<sheets><sheet name=\"Sheet1\" sheetId=\"1\" "
                        + "r:id=\"rId1\"/></sheets></workbook>");
                put(zos, "xl/_rels/workbook.xml.rels",
                        "<?xml version=\"1.0\" encoding=\"UTF-8\"?>"
                        + "<Relationships xmlns=\"http://schemas.openxmlformats.org"
                        + "/package/2006/relationships\">"
                        + "<Relationship Id=\"rId1\" Type=\"http://schemas."
                        + "openxmlformats.org/officeDocument/2006/relationships/"
                        + "worksheet\" Target=\"worksheets/sheet1.xml\"/>"
                        + "</Relationships>");
                put(zos, "xl/worksheets/sheet1.xml", sheetXml);
            }
            // v2.35.84 用 File API 原子替换（java.nio.file 需要 API 26）
            java.io.File tmpF = new java.io.File(path + ".tmp");
            java.io.File dstF = new java.io.File(path);
            if (!tmpF.renameTo(dstF)) {
                copyFile(tmpF, dstF);
                tmpF.delete();
            }
            ok = true;
        } finally {
            if (!ok) {
                // 没走到替换这一步就把半成品删掉，绝不留下半个 xlsx
                try {
                    new java.io.File(path + ".tmp").delete();
                } catch (Exception ignored) {
            // G18: 静默吞异常改为留痕，线上问题可查
            android.util.Log.w("ZdjlIgnored", "MiniXlsx Exception: " + ignored);
        }
            }
        }
    }

    /** 工作表 XML：内联字符串形式，空单元格跳过。 */
    private static String buildSheetXml(List<List<String>> rows) {
        StringBuilder sh = new StringBuilder();
        sh.append("<?xml version=\"1.0\" encoding=\"UTF-8\"?>")
          .append("<worksheet xmlns=\"http://schemas.openxmlformats.org"
                  + "/spreadsheetml/2006/main\">");
        for (int r = 0; r < rows.size(); r++) {
            sh.append("<row r=\"").append(r + 1).append("\">");
            List<String> row = rows.get(r);
            for (int c = 0; c < row.size(); c++) {
                String v = row.get(c) == null ? "" : row.get(c);
                String ref = colLetter(c) + (r + 1);
                if (v.isEmpty()) {
                    continue;
                }
                sh.append("<c r=\"").append(ref).append('"')
                  .append(" t=\"inlineStr\"><is><t xml:space=\"preserve\">")
                  .append(escape(v))
                  .append("</t></is></c>");
            }
            sh.append("</row>");
        }
        sh.append("</worksheet>");
        return sh.toString();
    }

    private static void put(ZipOutputStream zos, String name, String content)
            throws java.io.IOException {
        zos.putNextEntry(new ZipEntry(name));
        zos.write(content.getBytes(StandardCharsets.UTF_8));
        zos.closeEntry();
    }

    // ---------------- XML 小工具 ----------------

    private static String attr(String tag, String name) {
        java.util.regex.Matcher m = java.util.regex.Pattern.compile(
                name + "=\"([^\"]*)\"").matcher(tag);
        return m.find() ? unescape(m.group(1)) : null;
    }

    private static String unescape(String s) {
        if (s == null) {
            return "";
        }
        return s.replace("&lt;", "<").replace("&gt;", ">")
                .replace("&quot;", "\"").replace("&apos;", "'")
                .replace("&#10;", "\n").replace("&#13;", "\r")
                .replace("&amp;", "&");
    }

    private static String escape(String s) {
        return s.replace("&", "&amp;").replace("<", "&lt;")
                .replace(">", "&gt;").replace("\"", "&quot;")
                .replace("\n", "&#10;").replace("\r", "&#13;");
    }
}
