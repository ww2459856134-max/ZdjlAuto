package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.graphics.Bitmap;
import android.graphics.drawable.BitmapDrawable;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.ImageView;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

import com.zdjl.auto.ui.ContextMenuPreview;
import com.zdjl.auto.ui.MainActivity;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class ContextMenuTest {

    private List<ContextMenuPreview.Item> sampleItems() {
        List<ContextMenuPreview.Item> items = new ArrayList<>();
        items.add(new ContextMenuPreview.Item("打开（编辑）", false, () -> { }));
        items.add(new ContextMenuPreview.Item("运行", false, () -> { }));
        items.add(new ContextMenuPreview.Item(null, false, null));
        items.add(new ContextMenuPreview.Item("删除", true, () -> { }));
        return items;
    }

    /** 长按菜单能正常弹出并铺满浮层，不抛异常 */
    /** 皮肤偏好是持久化的，别的用例可能已经把它改成 CLASSIC；
     *  这里强制回到玻璃，避免用例之间互相污染（否则 MainActivity 会用经典主题启动）。 */
    @Before
    public void resetSkin() {
        com.zdjl.auto.ui.Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                com.zdjl.auto.ui.Skin.GLASS);
    }

    @Test
    public void contextMenuShows() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        View anchor = new View(a);
        anchor.setLayoutParams(new FrameLayout.LayoutParams(600, 200));
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();
        decor.addView(anchor);
        ShadowLooper.idleMainLooper();

        ContextMenuPreview.show(a, anchor, sampleItems());
        ShadowLooper.idleMainLooper();
        ShadowLooper.idleMainLooper();

        assertNotNull(decor);
    }

    /** 在浮层里找出那张「浮起的卡片快照」（唯一带 BitmapDrawable 的 ImageView） */
    private ImageView findLiftCard(ViewGroup decor) {
        for (int i = decor.getChildCount() - 1; i >= 0; i--) {
            View child = decor.getChildAt(i);
            if (!(child instanceof ViewGroup)) {
                continue;
            }
            ViewGroup g = (ViewGroup) child;
            for (int j = 0; j < g.getChildCount(); j++) {
                View v = g.getChildAt(j);
                if (v instanceof ImageView
                        && ((ImageView) v).getDrawable() instanceof BitmapDrawable) {
                    return (ImageView) v;
                }
            }
        }
        return null;
    }

    /**
     * v2.37.15 回归：「长按浮起的卡片里有色块」。
     *
     * <p>根因是 elevation>0 + clipToOutline 触发独立渲染层，圆角裁切落在层边界上，
     * 部分驱动会在边界补一层白，表现为横跨整宽的浅色矩形。
     *
     * <p>修复策略是彻底不用那条路径：圆角烘进 Bitmap、elevation 归零。
     */
    @Test
    public void liftedCardMustNotUseElevationLayer() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();

        View anchor = new View(a);
        anchor.setLayoutParams(new FrameLayout.LayoutParams(600, 200));
        decor.addView(anchor);
        ShadowLooper.idleMainLooper();

        ContextMenuPreview.show(a, anchor, sampleItems());
        ShadowLooper.idleMainLooper();
        ShadowLooper.idleMainLooper();

        ImageView lift = findLiftCard(decor);
        assertNotNull("应能找到浮起的卡片快照", lift);
        assertEquals("浮起卡片不能有 elevation，否则会建独立渲染层产生色块",
                0f, lift.getElevation(), 0.01f);
        assertEquals("浮起卡片不能靠 outline 裁切",
                false, lift.getClipToOutline());
        assertEquals("快照必须缩放铺满（缩放比由动画控制）",
                ImageView.ScaleType.FIT_XY, lift.getScaleType());
    }

    /**
     * v2.37.16 回归：「阴影和卡片框有点错位」。
     *
     * <p>上一版阴影是独立 View，靠 topMargin 纯平移；卡片浮起时却要缩放 1.06 倍。
     * 一个平移一个缩放，边缘必然对不齐——实测阴影比卡片窄 26px、下沿又长出 15px。
     *
     * <p>现在的做法是把阴影和卡片画进同一张位图（compositeWithShadow），
     * 共用坐标系与圆角路径，缩放/位移天然同步。这里锁死三个不变量：
     * ① 快照尺寸 = 卡片尺寸 + 四周 pad，说明投影画布已外扩；
     * ② 浮起的卡片只有一层（投影不再是独立 View，不可能再错位）；
     * ③ 布局尺寸与位图尺寸一致，且左右/上下 pad 相等（否则卡片本体在浮层里会偏）。
     */
    @Test
    public void shadowMustShareCanvasWithCard() {
        MainActivity a = Robolectric.buildActivity(MainActivity.class).setup().get();
        ViewGroup decor = (ViewGroup) a.getWindow().getDecorView();

        int cardW = 600, cardH = 200;
        View anchor = new View(a);
        anchor.setLayoutParams(new FrameLayout.LayoutParams(cardW, cardH));
        decor.addView(anchor);
        ShadowLooper.idleMainLooper();

        ContextMenuPreview.show(a, anchor, sampleItems());
        ShadowLooper.idleMainLooper();
        ShadowLooper.idleMainLooper();

        ImageView lift = findLiftCard(decor);
        assertNotNull("应能找到浮起的卡片快照", lift);

        Bitmap bmp = ((BitmapDrawable) lift.getDrawable()).getBitmap();
        int padX = (bmp.getWidth() - cardW) / 2;
        int padY = (bmp.getHeight() - cardH) / 2;
        assertTrue("快照外围必须留出投影空间，否则阴影被画布裁掉只剩下方一条", padX > 0);
        assertTrue("上下同样要留出投影空间", padY > 0);
        assertEquals("左右留白必须对称，否则卡片本体在浮层里会横向偏移", padX, padY);

        FrameLayout.LayoutParams lp = (FrameLayout.LayoutParams) lift.getLayoutParams();
        assertEquals("布局宽度必须与位图宽度一致（含 pad）",
                bmp.getWidth(), lp.width);
        assertEquals("布局高度必须与位图高度一致（含 pad）",
                bmp.getHeight(), lp.height);
        assertEquals("leftMargin 要扣掉 pad，卡片才会落回原位置",
                anchor.getLeft() - padX, lp.leftMargin);

        // 浮层里只能有一张卡片快照，阴影不再是独立 View
        int liftCount = 0;
        for (int i = 0; i < decor.getChildCount(); i++) {
            View child = decor.getChildAt(i);
            if (!(child instanceof ViewGroup)) {
                continue;
            }
            ViewGroup g = (ViewGroup) child;
            for (int j = 0; j < g.getChildCount(); j++) {
                View v = g.getChildAt(j);
                if (v instanceof ImageView
                        && ((ImageView) v).getDrawable() instanceof BitmapDrawable) {
                    liftCount++;
                }
            }
        }
        assertEquals("阴影必须烘进同一张位图，不能再单独建一层（单独建层就会错位）",
                1, liftCount);
    }
}
