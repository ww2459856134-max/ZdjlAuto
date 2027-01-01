package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import android.content.Intent;
import android.os.Build;
import android.view.View;
import android.widget.TextView;

import androidx.test.core.app.ActivityScenario;
import androidx.test.core.app.ApplicationProvider;

import com.zdjl.auto.ui.about.AboutActivity;
import com.zdjl.auto.ui.about.AppUpdater;
import com.zdjl.auto.ui.setting.SettingWidgetNormal;
import com.zdjl.auto.ui.setting.SettingWidgetSwitch;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

/** v2.37.135：TouchTool 关于页移植到 ZdjlAuto 的回归测试。 */
@RunWith(RobolectricTestRunner.class)
@Config(sdk = {Build.VERSION_CODES.TIRAMISU})
public class AboutActivityTest {

    private boolean originalAutoInstall;

    @Before
    public void setUp() {
        originalAutoInstall = AppUpdater.isAutoInstall(ApplicationProvider.getApplicationContext());
        AppUpdater.setAutoInstall(ApplicationProvider.getApplicationContext(), true);
    }

    @After
    public void tearDown() {
        AppUpdater.setAutoInstall(ApplicationProvider.getApplicationContext(), originalAutoInstall);
    }

    @Test
    public void aboutPageShowsHeroVersionAndAllFeatureRows() {
        try (ActivityScenario<AboutActivity> scenario =
                     ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                TextView version = activity.findViewById(R.id.versionText);
                assertEquals(BuildConfig.VERSION_NAME + " (" + BuildConfig.VERSION_CODE + ")",
                        version.getText().toString());
                assertNotNull(activity.findViewById(R.id.appIcon));
                assertTrue(activity.findViewById(R.id.checkUpdate)
                        .findViewById(R.id.card).hasOnClickListeners());
                assertNotNull(activity.findViewById(R.id.autoInstallSwitch));
                int[] normalRows = {R.id.releaseNotes, R.id.starGithub,
                        R.id.issuesFeedback, R.id.privacyPolicy,
                        R.id.openLicense, R.id.thirdPartyNotices};
                for (int id : normalRows) {
                    assertTrue("row must be clickable: " + id,
                            activity.findViewById(id)
                                    .findViewById(R.id.card).hasOnClickListeners());
                }
                CharSequence copyright = ((TextView)
                        activity.findViewById(R.id.copyrightText)).getText();
                assertTrue(copyright.toString().contains("自动精灵"));
                assertTrue(copyright.toString().contains("GPL-3.0"));
            });
        }
    }

    @Test
    public void autoInstallSwitchPersistsChoice() {
        try (ActivityScenario<AboutActivity> scenario =
                     ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                SettingWidgetSwitch row = activity.findViewById(R.id.autoInstallSwitch);
                assertTrue(row.isChecked());
                row.getSwitch().performClick();
                assertFalse(AppUpdater.isAutoInstall(activity));
                assertFalse(row.isChecked());
            });
        }
    }

    @Test
    public void githubRowsOpenTheZdjlAutoRepository() {
        org.robolectric.shadows.ShadowApplication shadowApp =
                org.robolectric.shadow.api.Shadow.extract(
                        ApplicationProvider.getApplicationContext());
        try (ActivityScenario<AboutActivity> scenario =
                     ActivityScenario.launch(AboutActivity.class)) {
            scenario.onActivity(activity -> {
                SettingWidgetNormal repo = activity.findViewById(R.id.starGithub);
                repo.findViewById(R.id.card).performClick();
                Intent started = shadowApp.getNextStartedActivity();
                assertNotNull(started);
                assertEquals(Intent.ACTION_VIEW, started.getAction());
                assertEquals("https://github.com/ww2459856134-max/ZdjlAuto",
                        started.getDataString());

                SettingWidgetNormal issues = activity.findViewById(R.id.issuesFeedback);
                issues.findViewById(R.id.card).performClick();
                Intent issuesIntent = shadowApp.getNextStartedActivity();
                assertNotNull(issuesIntent);
                assertEquals("https://github.com/ww2459856134-max/ZdjlAuto/issues",
                        issuesIntent.getDataString());
            });
        }
    }
}
