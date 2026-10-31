package com.zdjl.auto.service;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.widget.Toast;

/** v2.35.12 通知按钮回调：把按钮值写入变量「通知按钮」供脚本读取。 */
public class NotifyBtnReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context context, Intent intent) {
        String v = intent.getStringExtra("value");
        if (v == null) {
            v = "";
        }
        ScriptEngine.get(context).setVarManual("通知按钮", v);
        Toast.makeText(context, "通知按钮 → 通知按钮=" + v, Toast.LENGTH_SHORT).show();
    }
}
