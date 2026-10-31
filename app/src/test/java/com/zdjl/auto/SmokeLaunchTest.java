package com.zdjl.auto;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertFalse;

import android.os.Build;
import android.view.View;

import androidx.test.core.app.ActivityScenario;

import com.google.android.material.bottomnavigation.BottomNavigationView;
import com.zdjl.auto.ui.MainActivity;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class SmokeLaunchTest {

    /** 皮肤偏好是持久化的，别的用例可能已经把它改成 CLASSIC；
     *  这里强制回到玻璃，避免用例之间互相污染（否则 MainActivity 会用经典主题启动）。 */
    @Before
    public void resetSkin() {
        com.zdjl.auto.ui.Skin.set(
                androidx.test.core.app.ApplicationProvider.getApplicationContext(),
                com.zdjl.auto.ui.Skin.GLASS);
    }

    @Test
    public void mainActivityStarts() {
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> assertFalse(a.isFinishing()));
        }
    }

    /** 四个标签页逐个切换：任何一页的 onViewCreated 抛异常都会在这里暴露 */
    @Test
    public void allTabsSwitch() {
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(a -> {
                BottomNavigationView nav = a.findViewById(R.id.bottom_nav);
                assertNotNull("底部导航未找到", nav);
                int[] ids = {R.id.nav_market, R.id.nav_forum, R.id.nav_mine, R.id.nav_scripts};
                for (int id : ids) {
                    nav.setSelectedItemId(id);
                    ShadowLooper.idleMainLooper();
                    assertFalse("切换到 " + a.getResources().getResourceEntryName(id)
                            + " 后 Activity 已结束", a.isFinishing());
                }
                View container = a.findViewById(R.id.fragment_container);
                assertNotNull(container);
            });
        }
    }
}
