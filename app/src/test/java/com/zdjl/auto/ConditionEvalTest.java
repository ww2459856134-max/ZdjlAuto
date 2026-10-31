package com.zdjl.auto;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.zdjl.auto.util.ConditionEval;

import org.junit.Test;

/**
 * IF 条件求值单测（架构 #5 测试补课）。
 * 运算符下标与 Action.IF_OPERATORS 对应：0等于 1不等于 2包含 3大于 4小于 5为空 6不为空。
 */
public class ConditionEvalTest {

    @Test
    public void equals_and_notEquals() {
        assertTrue(ConditionEval.eval("abc", 0, "abc"));
        assertFalse(ConditionEval.eval("abc", 0, "abd"));
        // 区分大小写（历史行为）
        assertFalse(ConditionEval.eval("ABC", 0, "abc"));
        assertTrue(ConditionEval.eval("abc", 1, "abd"));
        assertFalse(ConditionEval.eval("abc", 1, "abc"));
    }

    @Test
    public void contains() {
        assertTrue(ConditionEval.eval("hello world", 2, "lo w"));
        assertFalse(ConditionEval.eval("hello", 2, "xyz"));
        // 空串包含于任意串
        assertTrue(ConditionEval.eval("hello", 2, ""));
    }

    @Test
    public void numberCompare() {
        assertTrue(ConditionEval.eval("10", 3, "9"));
        assertFalse(ConditionEval.eval("9", 3, "9"));
        assertTrue(ConditionEval.eval("9", 4, "10"));
        assertFalse(ConditionEval.eval("10", 4, "9"));
        // 带空格与浮点
        assertTrue(ConditionEval.eval(" 3.5 ", 3, "3.4"));
        assertTrue(ConditionEval.eval("3.5", 4, "3.6"));
        // 非数字一律 false
        assertFalse(ConditionEval.eval("abc", 3, "1"));
        assertFalse(ConditionEval.eval("1", 3, "abc"));
        // 相等时大于/小于均不成立
        assertFalse(ConditionEval.eval("5", 3, "5"));
        assertFalse(ConditionEval.eval("5", 4, "5"));
    }

    @Test
    public void emptyChecks() {
        assertTrue(ConditionEval.eval("", 5, ""));
        assertFalse(ConditionEval.eval("x", 5, ""));
        assertTrue(ConditionEval.eval("x", 6, ""));
        assertFalse(ConditionEval.eval("", 6, ""));
    }

    @Test
    public void unknownOperatorReturnsFalse() {
        assertFalse(ConditionEval.eval("a", 7, "a"));
        assertFalse(ConditionEval.eval("a", -1, "a"));
    }
}
