package com.zdjl.auto;

import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.graphics.drawable.RippleDrawable;
import android.os.Build;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.google.android.material.card.MaterialCardView;
import com.zdjl.auto.ui.GlassCards;
import com.zdjl.auto.ui.MainActivity;
import com.zdjl.auto.ui.Skin;

import org.junit.After;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** v2.37.146：主页任务卡的参考图描边样式回归。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class TaskCardOutlineTest {

    @After
    public void restore() {
        Context ctx = ApplicationProvider.getApplicationContext();
        Skin.set(ctx, Skin.GLASS);
    }

    @Test
    public void taskCardUsesOutlinedBackgroundInGlassAndClassic() {
        Context app = ApplicationProvider.getApplicationContext();
        for (int skin : new int[]{Skin.GLASS, Skin.CLASSIC}) {
            Skin.set(app, skin);
            try (ActivityScenario<MainActivity> sc = ActivityScenario.launch(MainActivity.class)) {
                sc.onActivity(a -> {
                    MaterialCardView card = new MaterialCardView(a);
                    GlassCards.applyTaskCard(card);
                    assertTrue("任务卡背景应为带描边的 GradientDrawable",
                            card.getBackground() instanceof GradientDrawable);
                    assertTrue("保留圆角点击涟漪", card.getForeground() instanceof RippleDrawable);
                });
            }
        }
    }
}
