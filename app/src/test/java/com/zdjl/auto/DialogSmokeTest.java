package com.zdjl.auto;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.os.Build;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.ui.GlassDialogBuilder;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class DialogSmokeTest {

    /** 玻璃 Builder 能正常构建并显示，不抛异常 */
    /** 皮肤偏好是持久化的，别的用例可能已经把它改成 CLASSIC；
     *  这里强制回到玻璃，避免用例之间互相污染（否则 MainActivity 会用经典主题启动）。 */
    @Before
    public void resetSkin() {
        com.zdjl.auto.ui.Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                com.zdjl.auto.ui.Skin.GLASS);
    }

    @Test
    public void glassDialogShows() {
        Activity ctx = org.robolectric.Robolectric.buildActivity(
                com.zdjl.auto.ui.MainActivity.class).setup().get();
        AlertDialog d = new GlassDialogBuilder(ctx)
                .setTitle("测试标题")
                .setMessage("测试正文")
                .setNegativeButton("取消", null)
                .setPositiveButton("确定", null)
                .create();
        assertNotNull(d);
        d.show();
        ShadowLooper.idleMainLooper();
        assertTrue("弹窗未显示", d.isShowing());
        d.dismiss();
    }

    /** 列表型弹窗（单选）也要能正常显示 */
    @Test
    public void glassListDialogShows() {
        Activity ctx = org.robolectric.Robolectric.buildActivity(
                com.zdjl.auto.ui.MainActivity.class).setup().get();
        AlertDialog d = new GlassDialogBuilder(ctx)
                .setTitle("排序方式")
                .setSingleChoiceItems(new String[]{"按名称", "最近使用"},
                        0, (x, w) -> { })
                .setNegativeButton("取消", null)
                .create();
        d.show();
        ShadowLooper.idleMainLooper();
        assertTrue("列表弹窗未显示", d.isShowing());
        assertNotNull("ListView 未初始化", d.getListView());
        d.dismiss();
    }
}
