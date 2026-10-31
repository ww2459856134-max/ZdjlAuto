package com.zdjl.auto;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.zdjl.auto.util.FormulaEval;

import org.junit.Test;

/** 公式求值单测（架构 #5 测试补课）。 */
public class FormulaEvalTest {

    @Test
    public void arithmetic() {
        assertEquals("7", FormulaEval.eval("3+4"));
        assertEquals("6", FormulaEval.eval("2*3"));
        assertEquals("2.5", FormulaEval.eval("5/2"));
        assertEquals("1", FormulaEval.eval("5%2"));
        // 括号与优先级
        assertEquals("20", FormulaEval.eval("(2+3)*4"));
        assertEquals("14", FormulaEval.eval("2+3*4"));
        // 一元负号
        assertEquals("-5", FormulaEval.eval("-5"));
        assertEquals("1", FormulaEval.eval("-3+4"));
    }

    @Test
    public void functions() {
        assertEquals("3", FormulaEval.eval("abs(-3)"));
        assertEquals("3", FormulaEval.eval("floor(3.7)"));
        assertEquals("4", FormulaEval.eval("ceil(3.2)"));
        assertEquals("3", FormulaEval.eval("sqrt(9)"));
        assertEquals("5", FormulaEval.eval("max(3,5)"));
        assertEquals("3", FormulaEval.eval("min(3,5)"));
        // 嵌套
        assertEquals("5", FormulaEval.eval("max(1+1,2+3)"));
        // random(a,b) 落在闭区间
        for (int i = 0; i < 20; i++) {
            int r = Integer.parseInt(FormulaEval.eval("random(2,5)"));
            assertTrue(r >= 2 && r <= 5);
        }
    }

    @Test
    public void compare() {
        assertEquals("true", FormulaEval.eval("3>=3"));
        assertEquals("true", FormulaEval.eval("2<3"));
        assertEquals("false", FormulaEval.eval("2==3"));
        assertEquals("true", FormulaEval.eval("2!=3"));
        assertEquals("true", FormulaEval.eval("abc<abd")); // 字符串比较
    }

    @Test
    public void concat() {
        // & 拼接：可求值段替换，不可求值段原样保留
        assertEquals("ab12", FormulaEval.eval("ab&6*2"));
        // 历史行为：无 & 且不可求值的纯文本，parseExpr 失败后返回空串
        assertEquals("", FormulaEval.eval("x"));
    }

    @Test
    public void invalid() {
        assertEquals("", FormulaEval.eval(""));
        assertEquals("", FormulaEval.eval("2+"));
        assertEquals("", FormulaEval.eval("(2+3"));
        assertEquals("", FormulaEval.eval(null));
    }
}
