package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.graphics.drawable.Drawable;
import android.os.Build;
import android.view.View;

import androidx.appcompat.app.AlertDialog;
import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.ui.GlassDialogBuilder;
import com.zdjl.auto.ui.MainActivity;
import com.zdjl.auto.ui.Skin;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

/**
 * v2.37.132: GlassDialogBuilder must keep Material's opaque window background
 * in the classic skin, while the glass skin still replaces it with polish()'s
 * translucent content background.
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class GlassDialogSkinTest {

    private static Context app() {
        return ApplicationProvider.getApplicationContext();
    }

    @Before
    public void setUp() {
        Skin.set(app(), Skin.GLASS);
    }

    @After
    public void tearDown() {
        Skin.set(app(), Skin.GLASS);
    }

    private static AlertDialog showDialog(MainActivity activity) {
        AlertDialog dialog = new GlassDialogBuilder(activity)
                .setTitle("dialog")
                .setMessage("dialog")
                .setPositiveButton("ok", null)
                .show();
        ShadowLooper.idleMainLooper();
        return dialog;
    }

    @Test
    public void classicKeepsOpaqueMaterialWindowBackground() {
        Skin.set(app(), Skin.CLASSIC);
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                AlertDialog dialog = showDialog(activity);
                Drawable windowBg = dialog.getWindow().getDecorView().getBackground();
                assertNotNull("classic dialog should keep Material window background", windowBg);
                assertTrue("classic dialog background must be opaque, alpha="
                                + windowBg.getAlpha(), windowBg.getAlpha() > 127);
                dialog.dismiss();
            });
        }
    }

    @Test
    public void glassStillUsesPolishedContentBackground() {
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                AlertDialog dialog = showDialog(activity);
                View content = dialog.getWindow().findViewById(android.R.id.content);
                assertNotNull("glass dialog should have polished content background",
                        content.getBackground());
                Drawable windowBg = dialog.getWindow().getDecorView().getBackground();
                assertEquals("glass dialog keeps transparent window background",
                        0, windowBg.getAlpha());
                dialog.dismiss();
            });
        }
    }
}
