package com.zdjl.auto;

import com.zdjl.auto.model.Action;

import org.json.JSONObject;
import org.junit.Test;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

/** Action JSON 序列化往返测试（秒表专项：核心纯逻辑覆盖）。 */
public class ActionJsonTest {

    @Test
    public void roundtrip_keepsCoreFields() throws Exception {
        Action a = new Action(Action.ActionType.SHELL_CMD);
        a.setX1(120);
        a.setY1(340);
        a.setOp(1);
        a.setText("pm clear com.example.app");
        a.setText2("resultVar");

        Action b = Action.fromJson(new JSONObject(a.toJson().toString()));
        assertEquals(Action.ActionType.SHELL_CMD, b.getType());
        assertEquals(120, b.getX1());
        assertEquals(340, b.getY1());
        assertEquals(1, b.getOp());
        assertEquals("pm clear com.example.app", b.getText());
        assertEquals("resultVar", b.getText2());
    }

    @Test
    public void roundtrip_toleratesNullText() throws Exception {
        Action a = new Action(Action.ActionType.CLICK);
        Action b = Action.fromJson(new JSONObject(a.toJson().toString()));
        assertEquals(Action.ActionType.CLICK, b.getType());
        assertTrue(b.getText() == null || b.getText().isEmpty());
    }
}
