package com.zdjl.auto.service;

/**
 * v2.35.94 架构#1 拆分 FloatingService 第五批：输入配置模板簇。
 * showInputTemplates（一键套用常用输入组合）与 applyTemplate（把组合
 * 写回对话框状态并联动按钮/输入框显隐）。
 */
final class FloatingInputTpl {

    private final FloatingService s;

    FloatingInputTpl(FloatingService s) {
        this.s = s;
    }

    /** v2.30.2 输入配置模板：一键套用常用组合（保留已填文字/路径）。 */
    void showInputTemplates() {
        final String[] names = {
                "搜索回车（常规·覆盖·回车·间隔50~150）",
                "文件逐行循环（文件·循环·覆盖）",
                "文件随机取一行（文件·随机）",
                "文件按行号取行（文件·指定·默认 last）",
                "变量输入（常规·覆盖·内容 {{验证码}}）"};
        final Runnable[] apply = {
                () -> applyTemplate(0, 0, 0, 0, 1, "50~150", null),
                () -> applyTemplate(3, 0, 0, 0, 0, "", null),
                () -> applyTemplate(3, 0, 2, 0, 0, "", null),
                () -> applyTemplate(3, 0, 4, 0, 0, "", "last"),
                () -> applyTemplate(0, 0, 0, 0, 0, "0", "{{验证码}}")};
        android.app.AlertDialog dlg = new android.app.AlertDialog.Builder(s)
                .setTitle("套用输入模板")
                .setItems(names, (d, which) -> apply[which].run())
                .setNegativeButton("取消", null)
                .create();
        s.showOverlayDialog(dlg);
    }

    /** 应用模板：method=执行方式 fm=读取方式 append=覆盖0/追加1
     *  enter=回车 dur=间隔 text=内容覆盖（null 保留原文）。 */
    void applyTemplate(int method, int src, int fm,
            int append, int enter, String dur, String text) {
        s.dlgInputMethod = method;
        s.dlgInputSrc = src;
        s.dlgFileRead = fm;
        s.dlgInputAppend = append;
        s.dlgInputEnter = enter;
        if (s.tplMtB != null) {
            s.applyShellModeButtons(s.tplMtB, method);
        }
        if (s.tplSrcB != null) {
            s.applyShellModeButtons(s.tplSrcB, src);
        }
        if (s.tplFrB != null) {
            s.applyShellModeButtons(s.tplFrB, fm);
        }
        if (s.tplImB != null) {
            s.applyTwoButtons(s.tplImB, append);
        }
        if (s.tplEnB != null) {
            s.applyTwoButtons(s.tplEnB, enter);
        }
        if (s.cfgText != null && text != null) {
            s.cfgText.setText(text);
        }
        if (s.cfgDuration != null) {
            s.cfgDuration.setText(dur == null ? "" : dur);
        }
        if (method == 3 && s.dlgFileRead == 4 && s.frNumRef != null) {
            s.frNumRef.setText("last");
        }
        if (s.cfgText != null) {
            s.cfgText.setHint(method == 3
                    ? "文件的完整路径；支持 {{变量}}；点「浏览」选择"
                    : "要输入的文字内容；支持 {{变量}} 与多行");
        }
        s.refreshInputVis();
    }
}
