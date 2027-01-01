package com.zdjl.auto;

import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.os.Build;
import android.view.View;
import android.view.ViewGroup;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.ui.BottomNavStyle;
import com.zdjl.auto.ui.MainActivity;
import com.zdjl.auto.ui.Skin;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/**
 * v2.37.133: the create FAB must be lifted above the floating bottom nav.
 * Previously it stayed at its 20dp margin under the nav host's touch area,
 * so taps were swallowed (MIUIX side padding / last tab in PillBottomNav).
 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class FabClearanceTest {

    private static Context app() {
        return ApplicationProvider.getApplicationContext();
    }

    private int originalStyle;

    @Before
    public void setUp() {
        Skin.set(app(), Skin.GLASS);
        originalStyle = BottomNavStyle.get(app());
    }

    @After
    public void tearDown() {
        Skin.set(app(), Skin.GLASS);
        BottomNavStyle.set(app(), originalStyle);
    }

    @Test
    public void createFabIsLiftedAboveBottomNav() {
        // The reported case is the default MIUIX bar. PillBottomNav's
        // Choreographer blur loop never idles under Robolectric, so the other
        // styles are covered by the same clearanceDp() formula in production.
        BottomNavStyle.set(app(), BottomNavStyle.MIUIX);
        try (ActivityScenario<MainActivity> scenario =
                     ActivityScenario.launch(MainActivity.class)) {
            scenario.onActivity(activity -> {
                View fab = activity.findViewById(R.id.fab_create);
                assertNotNull("fab_create must exist on the scripts tab", fab);
                assertTrue("fab_create must keep its click listener",
                        fab.hasOnClickListeners());
                int density = Math.round(
                        activity.getResources().getDisplayMetrics().density);
                int clearance = BottomNavStyle.clearanceDp(BottomNavStyle.MIUIX) * density;
                ViewGroup.MarginLayoutParams lp =
                        (ViewGroup.MarginLayoutParams) fab.getLayoutParams();
                assertTrue("FAB bottomMargin=" + lp.bottomMargin
                                + " must clear bottom nav (" + clearance + "px)",
                        lp.bottomMargin >= clearance + 20 * density);
            });
        }
    }
}
