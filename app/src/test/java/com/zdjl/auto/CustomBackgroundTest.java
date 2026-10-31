package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.app.Activity;
import android.content.Context;
import android.graphics.Bitmap;
import android.graphics.Canvas;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.LayerDrawable;
import android.net.Uri;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import com.zdjl.auto.ui.CustomBackground;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.android.controller.ActivityController;

import java.io.File;
import java.io.FileOutputStream;
import java.lang.reflect.Method;

/**
 * v2.37.25 「自定义背景」功能的守卫测试。
 *
 * <p>重点验证三件事：
 * <ol>
 *   <li>存图 → enabled → tone 往返 → clear，偏好与文件生命周期完整；</li>
 *   <li>Backdrop 三层合成可绘制、不崩（含自动/更亮/更暗/原图四档明暗）；</li>
 *   <li>bind / applyLive 在真 Activity 上把根布局背景换过去再换回来，
 *       且经典皮肤下整条链路不生效（available = false）。</li>
 * </ol>
 */
@RunWith(RobolectricTestRunner.class)
public class CustomBackgroundTest {

    private static Context app() {
        return RuntimeEnvironment.getApplication();
    }

    /** 造一张 64×64 的纯色 PNG 存进私有目录，模拟"用户选了一张图"。 */
    private static boolean saveTestImage(Context c, int color) throws Exception {
        Bitmap bmp = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
        bmp.eraseColor(color);
        File tmp = new File(c.getFilesDir(), "custom_bg.png.tmp");
        FileOutputStream fo = new FileOutputStream(tmp);
        bmp.compress(Bitmap.CompressFormat.PNG, 100, fo);
        fo.flush();
        fo.close();
        // saveFromUri 走 ContentResolver 读 Uri，测试里直接构造等价状态：
        // 重命名成正式文件名 + 写偏好，等价于 saveFromUri 成功后的落盘结果。
        File dst = new File(c.getFilesDir(), "custom_bg.png");
        if (!tmp.renameTo(dst)) {
            return false;
        }
        c.getSharedPreferences("theme", Context.MODE_PRIVATE)
                .edit().putInt("bg_image_tone", CustomBackground.TONE_AUTO).apply();
        return true;
    }

    private static File bgFile(Context c) {
        return new File(c.getFilesDir(), "custom_bg.png");
    }

    @Test
    public void disabledByDefault() {
        assertFalse(CustomBackground.isEnabled(app()));
        assertFalse(CustomBackground.available(app()) && CustomBackground.isEnabled(app()));
    }

    @Test
    public void enabledAfterImageSaved() throws Exception {
        Context c = app();
        assertFalse(CustomBackground.isEnabled(c));
        assertTrue(saveTestImage(c, 0xFF8090A0));
        assertTrue(CustomBackground.isEnabled(c));
        // 清理
        CustomBackground.clear(c);
        assertFalse(CustomBackground.isEnabled(c));
        assertFalse(bgFile(c).exists());
    }

    @Test
    public void toneRoundTrip() throws Exception {
        Context c = app();
        assertEquals(CustomBackground.TONE_AUTO, CustomBackground.tone(c));
        CustomBackground.setTone(c, CustomBackground.TONE_DARK);
        assertEquals(CustomBackground.TONE_DARK, CustomBackground.tone(c));
        assertEquals("更暗", CustomBackground.toneName(CustomBackground.TONE_DARK));
        assertEquals("自动", CustomBackground.toneName(CustomBackground.TONE_AUTO));
        CustomBackground.setTone(c, CustomBackground.TONE_AUTO);
    }

    @Test
    public void backdropDrawsUnderAllTones() throws Exception {
        Context c = app();
        assertTrue(saveTestImage(c, 0xFFB0C4DE));
        // 四档明暗都画一遍，不崩即可。
        //
        // 注意不做像素断言：Robolectric 的画布对带 scale/translate 变换的
        // 绘制是部分失效的（探针实测 drawRect/drawBitmap 变换后整块不出像素），
        // 像素级验证只能在真机上做。这里守住的是「四档参数都能构建 + 绘制不抛」。
        int[] tones = {CustomBackground.TONE_AUTO, CustomBackground.TONE_LIGHT,
                CustomBackground.TONE_DARK, CustomBackground.TONE_NONE};
        for (int tone : tones) {
            CustomBackground.setTone(c, tone);
            Drawable d = backdropInstance(c);
            assertNotNull("tone=" + tone + " 拿不到背景", d);
            Bitmap out = Bitmap.createBitmap(64, 64, Bitmap.Config.ARGB_8888);
            d.setBounds(0, 0, 64, 64);
            d.draw(new Canvas(out));
            out.recycle();
        }
        CustomBackground.clear(c);
    }

    /** 反射取私有 Backdrop，绕开 UI 线程限制直接测绘制。 */
    private static Drawable backdropInstance(Context c) throws Exception {
        assertTrue(saveTestImage(c, 0xFFB0C4DE));
        Method m = CustomBackground.class.getDeclaredMethod("obtain", Context.class);
        m.setAccessible(true);
        return (Drawable) m.invoke(null, c);
    }

    @Test
    public void bindReplacesRootBackgroundAndClearRestoresIt() throws Exception {
        Context c = app();
        assertTrue(saveTestImage(c, 0xFF8090A0));

        ActivityController<Activity> ctrl = Robolectric.buildActivity(Activity.class);
        Activity act = ctrl.get();
        // 模拟 Theme.Zdjl 的窗口背景（3 层 layer-list 的判定依赖）
        act.setTheme(R.style.Theme_Zdjl);
        FrameLayout root = new FrameLayout(c);
        root.setBackgroundResource(R.drawable.bg_glass_page);
        act.setContentView(root);

        ViewGroup.LayoutParams lp = root.getLayoutParams();
        lp.width = ViewGroup.LayoutParams.MATCH_PARENT;
        lp.height = ViewGroup.LayoutParams.MATCH_PARENT;

        CustomBackground.bind(act, root);
        // 根布局背景已被换成 Backdrop（不是 3 层 layer-list 了）
        assertFalse("bind 后根布局还是玻璃渐变",
                root.getBackground() instanceof LayerDrawable
                        && ((LayerDrawable) root.getBackground()).getNumberOfLayers() == 3);

        // 移除背景 → 还原成渐变
        CustomBackground.clear(c);
        CustomBackground.applyLive(act, false);
        assertTrue("移除后根布局应恢复玻璃渐变",
                root.getBackground() instanceof LayerDrawable
                        && ((LayerDrawable) root.getBackground()).getNumberOfLayers() == 3);
    }

    @Test
    public void classicSkinHidesFeature() throws Exception {
        Context c = app();
        com.zdjl.auto.ui.Skin.set(c, com.zdjl.auto.ui.Skin.CLASSIC);
        assertFalse("经典白底下不应提供自定义背景", CustomBackground.available(c));
        com.zdjl.auto.ui.Skin.set(c, com.zdjl.auto.ui.Skin.GLASS);
        assertTrue(CustomBackground.available(c));
    }

    @Test
    public void saveFromUriRejectsNull() {
        Context c = app();
        assertFalse(CustomBackground.saveFromUri(c, null));
    }
}
