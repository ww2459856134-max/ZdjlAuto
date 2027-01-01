package com.zdjl.auto.ui.about;

import android.content.ActivityNotFoundException;
import android.content.Intent;
import android.content.pm.PackageInfo;
import android.net.Uri;
import android.os.Bundle;
import android.view.View;
import android.widget.ImageView;
import android.widget.TextView;
import android.widget.Toast;

import androidx.appcompat.app.AppCompatActivity;

import com.google.android.material.appbar.MaterialToolbar;
import com.zdjl.auto.R;
import com.zdjl.auto.ui.GlassDialogBuilder;
import com.zdjl.auto.ui.setting.SettingWidgetNormal;
import com.zdjl.auto.ui.setting.SettingWidgetSwitch;

import java.util.Calendar;

/**
 * v2.37.135 关于页：移植自 TouchTool（ww2459856134-max/-x）的 AboutView。
 *
 * <p>Hero（图标 / 名称 / 版本）→ 应用信息（检查更新 / 下载后自动安装 / 更新日志）
 * → 社区（GitHub 仓库 / Issues 反馈）→ 开源与隐私（隐私政策 / 开源许可 /
 * 第三方声明）→ 版权页脚。样式复用 ZdjlAuto 设置页的 SettingWidget 卡片。
 */
public class AboutActivity extends AppCompatActivity {

    private static final String GITHUB_URL =
            "https://github.com/ww2459856134-max/ZdjlAuto";

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        setContentView(R.layout.activity_about);

        MaterialToolbar toolbar = findViewById(R.id.about_toolbar);
        toolbar.setNavigationOnClickListener(v -> finish());

        // Hero：版本号取 PackageManager，与构建产物保持一致
        TextView versionText = findViewById(R.id.versionText);
        try {
            PackageInfo info = getPackageManager().getPackageInfo(getPackageName(), 0);
            versionText.setText(info.versionName + " (" + info.versionCode + ")");
        } catch (Exception ignored) {
        }
        ImageView appIcon = findViewById(R.id.appIcon);
        appIcon.setContentDescription(getString(R.string.app_name));

        TextView copyright = findViewById(R.id.copyrightText);
        copyright.setText(getString(R.string.about_copyright,
                Calendar.getInstance().get(Calendar.YEAR)));

        // 应用信息：检查更新
        SettingWidgetNormal checkUpdate = findViewById(R.id.checkUpdate);
        checkUpdate.setOnClickListener(v -> AppUpdater.check(this, true));

        // 应用信息：下载后自动安装（默认开）
        SettingWidgetSwitch autoInstall = findViewById(R.id.autoInstallSwitch);
        autoInstall.setChecked(AppUpdater.isAutoInstall(this));
        autoInstall.setOnSwitchClickListener(v ->
                AppUpdater.setAutoInstall(this, autoInstall.isChecked()));

        // 应用信息：更新日志 → GitHub Releases
        SettingWidgetNormal releaseNotes = findViewById(R.id.releaseNotes);
        releaseNotes.setOnClickListener(v -> openUrl(GITHUB_URL + "/releases"));

        // 社区：GitHub 仓库 / Issues 反馈
        SettingWidgetNormal starGithub = findViewById(R.id.starGithub);
        starGithub.setOnClickListener(v -> openUrl(GITHUB_URL));
        SettingWidgetNormal issues = findViewById(R.id.issuesFeedback);
        issues.setOnClickListener(v -> openUrl(GITHUB_URL + "/issues"));

        // 开源与隐私：隐私政策（本地说明）
        SettingWidgetNormal privacy = findViewById(R.id.privacyPolicy);
        privacy.setOnClickListener(v -> new GlassDialogBuilder(this)
                .setTitle(R.string.about_privacy)
                .setMessage(R.string.about_privacy_content)
                .setPositiveButton(R.string.dialog_confirm, null)
                .show());

        // 开源与隐私：开源许可 → GPL-3.0 官方全文（仓库当前未推送 LICENSE 时也可正常打开）
        SettingWidgetNormal license = findViewById(R.id.openLicense);
        license.setOnClickListener(v -> openUrl("https://www.gnu.org/licenses/gpl-3.0.html"));

        // 开源与隐私：第三方声明（本地说明）
        SettingWidgetNormal thirdParty = findViewById(R.id.thirdPartyNotices);
        thirdParty.setOnClickListener(v -> new GlassDialogBuilder(this)
                .setTitle(R.string.about_third_party)
                .setMessage(R.string.about_third_party_content)
                .setPositiveButton(R.string.dialog_confirm, null)
                .show());
    }

    @Override
    protected void onResume() {
        super.onResume();
        // 从系统设置/授权页返回后同步开关（AppUpdater 偏好可能在别处被修改）
        SettingWidgetSwitch autoInstall = findViewById(R.id.autoInstallSwitch);
        if (autoInstall != null) {
            autoInstall.setChecked(AppUpdater.isAutoInstall(this));
        }
    }

    private void openUrl(String url) {
        try {
            Intent intent = new Intent(Intent.ACTION_VIEW, Uri.parse(url));
            startActivity(intent);
        } catch (ActivityNotFoundException error) {
            Toast.makeText(this, "没有可打开链接的浏览器", Toast.LENGTH_SHORT).show();
        } catch (Throwable error) {
            Toast.makeText(this, "无法打开链接：" + error, Toast.LENGTH_SHORT).show();
        }
    }
}
