package com.zdjl.auto.ui;

import android.app.Dialog;
import android.content.Context;
import android.graphics.drawable.ColorDrawable;
import android.view.Window;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;
import androidx.appcompat.app.AlertDialog;

import com.google.android.material.dialog.MaterialAlertDialogBuilder;

/**
 * v2.37.12 玻璃对话框 Builder（安全版）。
 *
 * <p>与 v2.37.11 的区别：
 * <ul>
 *   <li>构造参数<b>不做</b>任何 ThemeOverlay 包装，完全沿用 Material 原生主题；</li>
 *   <li>不在构造里访问窗口（此时窗口可能还没建好）；</li>
 *   <li>玻璃化只在 show 之后通过 setOnShowListener 触发，且内部整体 try-catch。</li>
 * </ul>
 * 即使玻璃化失败，弹窗也只是回到库的默认外观，不会抛异常导致闪退。
 */
public class GlassDialogBuilder extends MaterialAlertDialogBuilder {

    public GlassDialogBuilder(@NonNull Context context) {
        super(context);
    }

    /**
     * create() 之后把窗口底板清成透明，避免第一帧闪一下白底。失败就跳过。
     *
     * <p>v2.37.132：经典白底皮肤下必须保留 Material 自己的不透明窗口底。
     * 此前这里无条件清成透明，而 {@link Dialogs#polish} 在经典皮肤下又直接
     * 返回，导致经典模式下所有 GlassDialogBuilder 弹窗都只剩透明文字叠在
     * 页面上（界面风格 / 明亮程度 / 底栏样式等）。玻璃皮肤仍走透明底 +
     * polish 自绘玻璃。
     */
    @NonNull
    @Override
    public AlertDialog create() {
        AlertDialog dialog = super.create();
        // Material 的 create() 会读取并消费 Builder 上的 showListener，
        // 因此必须在 super.create() 之后再挂，否则会被覆盖掉。
        dialog.setOnShowListener(d -> {
            try {
                if (d instanceof AlertDialog) {
                    Dialogs.polish((AlertDialog) d);
                }
            } catch (Throwable ignore) {
                // 吞掉：弹窗保持默认外观，功能不受影响
            }
        });
        try {
            Window w = dialog.getWindow();
            if (w != null && !Skin.isClassic(dialog.getContext())) {
                w.setBackgroundDrawable(new ColorDrawable(0x00000000));
            }
        } catch (Throwable ignore) {
            // ignore
        }
        return dialog;
    }

    /** 平台 Dialog 也要能接上（多窗口、进度框等）。 */
    public static void attach(@Nullable final Dialog dialog) {
        if (dialog == null) {
            return;
        }
        dialog.setOnShowListener(d -> {
            try {
                if (d instanceof AlertDialog) {
                    Dialogs.polish((AlertDialog) d);
                }
            } catch (Throwable ignore) {
                // ignore
            }
        });
    }
}
