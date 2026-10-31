package com.zdjl.auto;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * v2.37.23 皮肤令牌使用规矩的静态守卫。
 *
 * <p>背景：{@code @color/skin_*} 的值是主题引用 {@code ?attr/skinColorXxx}，
 * 不是字面颜色。三类写法会直接崩：
 * <ul>
 *   <li>{@code ctx.getColor(R.color.skin_xxx)} —— getColor 不认主题引用，
 *       抛 {@code Resources$NotFoundException: ... type #0x2 is not valid}。
 *       <b>v2.37.21/22「切经典闪退」就是这一条</b>；</li>
 *   <li>布局里 {@code android:background="@color/skin_xxx"} ——
 *       两级间接在 inflate 阶段不展开；</li>
 *   <li>{@code ColorStateList} 里直接塞 {@code @color/skin_xxx} 资源 id ——
 *       同样绕过主题解析。</li>
 * </ul>
 * 这里扫全工程源码与资源，把违规写法挡在编译期之前。
 */
public class SkinTokenGuardTest {

    private static final File SRC = new File("src/main");
    private static final File JAVA = new File(SRC, "java");
    private static final File RES = new File(SRC, "res");

    /** 代码里把 skin_* 当颜色资源直接取。 */
    private static final Pattern BAD_JAVA = Pattern.compile(
            "get(Color|ColorStateList|Drawable)\\s*\\(\\s*[\\w.]*R\\.color\\.skin_");

    /** 布局里用 @color/skin_* 当属性值（应当写 ?attr/skinColorXxx）。 */
    private static final Pattern BAD_LAYOUT = Pattern.compile(
            "=\\s*\"@color/skin_");

    @Test
    public void noGetColorOnSkinTokens() throws IOException {
        List<String> hits = new ArrayList<>();
        for (File f : walk(JAVA, ".java", ".kt")) {
            String text = read(f);
            // 注释块里提到这些写法是说明文字，剥掉再扫
            String code = stripComments(text);
            Matcher m = BAD_JAVA.matcher(code);
            while (m.find()) {
                hits.add(f.getPath() + " → " + m.group());
            }
        }
        assertTrue("skin_* 是主题引用，不能传给 getColor/getColorStateList。"
                + "请改用 theme.resolveAttribute(R.attr.skinColorXxx, tv, true)。"
                + "违规位置：" + hits, hits.isEmpty());
    }

    @Test
    public void layoutsUseAttrNotColorToken() throws IOException {
        List<String> hits = new ArrayList<>();
        for (File f : walk(RES, ".xml")) {
            // drawable* / color* / values* 目录下的 @color/skin_* 是对的：
            // 它们由 Resources 在解析 drawable 时展开主题引用。
            // 只有 layout* 目录（inflate 阶段）不允许两级间接。
            // 注意 drawable-night、values-night、color-v23 这些带限定符的
            // 兄弟目录也要一起放过——按「res/ 下的第一层目录名」判断。
            String p = f.getPath().replace('\\', '/');
            String top = topResDir(p);
            if (top == null || !top.startsWith("layout")) {
                continue;
            }
            Matcher m = BAD_LAYOUT.matcher(read(f));
            while (m.find()) {
                hits.add(p + " → " + m.group());
            }
        }
        assertTrue("布局里请写 ?attr/skinColorXxx，不要写 @color/skin_xxx"
                + "（两级间接在 inflate 阶段不展开）。违规位置：" + hits,
                hits.isEmpty());
    }

    /** 每个 skin_* 令牌都必须有对应的 ?attr/skinColorXxx 指向它。 */
    @Test
    public void everyTokenPointsToAttr() throws IOException {
        File tokens = new File(SRC, "res/values/colors_skin_tokens.xml");
        assertTrue("令牌文件应存在: " + tokens.getAbsolutePath(), tokens.isFile());
        String text = read(tokens);
        Matcher m = Pattern.compile(
                "<color\\s+name=\"(skin_\\w+)\"\\s*>([^<]*)</color>").matcher(text);
        int count = 0;
        List<String> bad = new ArrayList<>();
        while (m.find()) {
            count++;
            String name = m.group(1);
            String value = m.group(2).trim();
            if (!value.startsWith("?attr/")) {
                bad.add(name + " = " + value);
            }
        }
        assertTrue("应至少定义 55 个令牌，实际 " + count, count >= 55);
        assertTrue("所有令牌都必须指向 ?attr：".concat(String.join(", ", bad)),
                bad.isEmpty());
    }

    private static List<File> walk(File dir, String... ext) {
        List<File> out = new ArrayList<>();
        collect(dir, ext, out);
        return out;
    }

    /** 取 {@code .../res/<这里>/xxx.xml} 的目录名（含 -night、-v23 等限定符）。 */
    private static String topResDir(String path) {
        int i = path.lastIndexOf("/res/");
        if (i < 0) {
            return null;
        }
        String rest = path.substring(i + 5);
        int slash = rest.indexOf('/');
        return slash < 0 ? null : rest.substring(0, slash);
    }

    private static void collect(File dir, String[] ext, List<File> out) {
        File[] kids = dir.listFiles();
        if (kids == null) {
            return;
        }
        for (File f : kids) {
            if (f.isDirectory()) {
                collect(f, ext, out);
                continue;
            }
            for (String e : ext) {
                if (f.getName().endsWith(e)) {
                    out.add(f);
                }
            }
        }
    }

    private static String read(File f) throws IOException {
        return new String(Files.readAllBytes(f.toPath()), StandardCharsets.UTF_8);
    }

    /** 去掉 // 行注释与块注释，避免把说明文字当成违规代码。 */
    private static String stripComments(String s) {
        StringBuilder sb = new StringBuilder(s.length());
        int i = 0;
        while (i < s.length()) {
            if (s.startsWith("//", i)) {
                while (i < s.length() && s.charAt(i) != '\n') {
                    i++;
                }
            } else if (s.startsWith("/*", i)) {
                int end = s.indexOf("*/", i + 2);
                i = end < 0 ? s.length() : end + 2;
            } else if (s.charAt(i) == '"') {
                int j = i + 1;
                while (j < s.length() && s.charAt(j) != '"') {
                    j += s.charAt(j) == '\\' ? 2 : 1;
                }
                sb.append(s, i, Math.min(j + 1, s.length()));
                i = j + 1;
            } else {
                sb.append(s.charAt(i));
                i++;
            }
        }
        return sb.toString();
    }
}
