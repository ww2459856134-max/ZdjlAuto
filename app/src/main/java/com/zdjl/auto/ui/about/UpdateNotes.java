package com.zdjl.auto.ui.about;

import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * 更新说明分组解析（2276，结构借鉴 XGesture UpdateChecker.parseUpdateNotes）：
 * 「## 标题」开启一个新分组（如 新增/变更/修复），「- 」开头为条目，其余非空行按旧格式
 * 兼容为普通条目（无分组的清单渲染成单一未分组列表）。
 */
final class UpdateNotes {
    /** 一组更新说明：可选标题（如 新增/变更/修复）+ 条目列表。 */
    static final class Group {
        final String title;
        final List<String> items = new ArrayList<>();

        Group(String title) {
            this.title = title;
        }
    }

    private UpdateNotes() {
    }

    static List<Group> parse(String notes) {
        List<Group> groups = new ArrayList<>();
        if (notes == null || notes.trim().isEmpty()) return groups;
        String title = null;
        List<String> items = new ArrayList<>();
        for (String rawLine : notes.replace('；', '\n').split("\n", -1)) {
            String line = rawLine.trim();
            if (line.isEmpty()) continue;
            if (line.startsWith("##")) {
                if (title != null || !items.isEmpty()) {
                    groups.add(new Group(title));
                    groups.get(groups.size() - 1).items.addAll(items);
                }
                items.clear();
                String t = line.substring(2).trim();
                title = t.isEmpty() ? null : t;
            } else if (line.startsWith("- ")) {
                items.add(line.substring(2).trim());
            } else {
                items.add(line);
            }
        }
        if (title != null || !items.isEmpty()) {
            Group group = new Group(title);
            group.items.addAll(items);
            groups.add(group);
        }
        return groups;
    }

    static String itemPrefix(int number) {
        if (Locale.getDefault().getLanguage().startsWith("zh")) return chineseOrdinal(number) + "、";
        return number + ". ";
    }

    /** 渲染为纯文本（用于安装确认等无富文本场景）：分组标题 + 中文序号条目，组间空行。 */
    static String formatPlain(String notes) {
        if (notes == null || notes.trim().isEmpty()) return "";
        List<Group> groups = parse(notes);
        if (groups.isEmpty()) return notes;
        StringBuilder builder = new StringBuilder();
        for (Group group : groups) {
            if (group.items.isEmpty()) continue;
            if (builder.length() > 0) builder.append('\n');
            if (group.title != null && !group.title.isEmpty()) builder.append(group.title).append('\n');
            int index = 0;
            for (String item : group.items) builder.append(itemPrefix(++index)).append(item).append('\n');
        }
        return builder.toString().trim();
    }

    /** 中文序号：一、二…十、十一…二十…（超过 99 回落阿拉伯数字）。 */
    static String chineseOrdinal(int number) {
        if (number <= 0 || number > 99) return String.valueOf(number);
        String[] digits = {"零", "一", "二", "三", "四", "五", "六", "七", "八", "九"};
        if (number <= 9) return digits[number];
        int tens = number / 10;
        int ones = number % 10;
        String prefix = tens == 1 ? "十" : digits[tens] + "十";
        return prefix + (ones == 0 ? "" : digits[ones]);
    }
}
