package com.zdjl.auto;

import static org.junit.Assert.assertEquals;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.util.StrOps;

import org.junit.Test;

/** 文本处理动作（STR_OP）单测（架构 #5 测试补课）。 */
public class StrOpsTest {

    private static Action op(int op) {
        Action a = new Action();
        a.setOp(op);
        return a;
    }

    @Test
    public void toNumber() {
        assertEquals("123", StrOps.apply(op(0), "abc123def"));
        assertEquals("1.5", StrOps.apply(op(0), "1.5"));
        assertEquals("-12", StrOps.apply(op(0), "x-12y"));
        assertEquals("", StrOps.apply(op(0), "abc")); // 无数字
        assertEquals("123", StrOps.apply(op(0), "123."));
    }

    @Test
    public void caseAndTrim() {
        assertEquals("ABC", StrOps.apply(op(1), "aBc"));
        assertEquals("abc", StrOps.apply(op(2), "aBc"));
        assertEquals("x", StrOps.apply(op(3), "  x  "));
    }

    @Test
    public void replace() {
        Action a = op(4);
        a.setText3("cat=dog");
        assertEquals("hot dog", StrOps.apply(a, "hot cat"));
        // 无 '=' 或 '=' 在首位：原样返回
        Action b = op(4);
        b.setText3("nosep");
        assertEquals("abc", StrOps.apply(b, "abc"));
        Action c = op(4);
        c.setText3("=v");
        assertEquals("abc", StrOps.apply(c, "abc"));
    }

    @Test
    public void substring() {
        Action a = op(5);
        a.setX1(2);
        assertEquals("cdef", StrOps.apply(a, "abcdef"));
        Action b = op(5);
        b.setX1(1);
        b.setX2(2);
        assertEquals("bc", StrOps.apply(b, "abcdef"));
        Action c = op(5);
        c.setX1(10);
        assertEquals("", StrOps.apply(c, "abc")); // 越界
        Action d = op(5);
        d.setX1(0);
        d.setX2(99);
        assertEquals("abc", StrOps.apply(d, "abc")); // 长度超限取到尾
    }

    @Test
    public void splitAndPick() {
        Action a = op(6);
        a.setX1(1);
        assertEquals("b", StrOps.apply(a, "a, b ,c")); // 默认逗号，去空格
        Action b = op(6);
        b.setX1(2);
        b.setText3("|");
        assertEquals("c", StrOps.apply(b, "a|b|c"));
        Action c = op(6);
        c.setX1(5);
        assertEquals("", StrOps.apply(c, "a,b")); // 段越界
    }

    @Test
    public void unknownOpPassthrough() {
        assertEquals("abc", StrOps.apply(op(99), "abc"));
    }
}
