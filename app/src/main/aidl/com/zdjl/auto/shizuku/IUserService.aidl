package com.zdjl.auto.shizuku;

/**
 * v2.24.34：Shizuku 用户服务接口（以 shell 身份运行）。
 * 通过 InputManager.injectInputEvent 注入带压力/触点大小的 MotionEvent。
 */
interface IUserService {
    /** 存活探测。 */
    String ping();

    /**
     * 注入一次点击（按下 pressMs 后抬起）。
     *
     * @param pressure 压力 0~1（默认 0.7）
     * @param size     触点大小 0~1（默认 0.15）
     * @return 是否注入成功
     */
    boolean click(int x, int y, float pressure, float size, int pressMs);

    /**
     * v2.37.129：以 shell 身份执行一条命令（等价 adb shell <args>）。
     *
     * @param cmd 命令与参数（直接 exec，不经过 shell 解析）
     * @return [stdout, stderr, exitCode]，异常时 exitCode 为 "-1"
     */
    String[] execCmd(in String[] cmd);

    /** 释放服务。 */
    void destroy();
}
