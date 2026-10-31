package com.zdjl.auto;

import com.zdjl.auto.model.Trigger;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;

/** Trigger JSON 往返测试。 */
public class TriggerJsonTest {

    @Test
    public void roundtrip_keepsFields() throws Exception {
        Trigger t = new Trigger();
        t.id = 7;
        t.scriptId = 42;
        t.scriptName = "每日签到";
        t.type = 6;
        t.param1 = "验证码";
        t.param2 = "通知按钮";
        t.num = 5;
        t.enabled = false;

        Trigger b = Trigger.fromJson(new JSONObject(t.toJson().toString()));
        assertEquals(7, b.id);
        assertEquals(42, b.scriptId);
        assertEquals("每日签到", b.scriptName);
        assertEquals(6, b.type);
        assertEquals("验证码", b.param1);
        assertEquals("通知按钮", b.param2);
        assertEquals(5, b.num);
        assertEquals(false, b.enabled);
    }
}
