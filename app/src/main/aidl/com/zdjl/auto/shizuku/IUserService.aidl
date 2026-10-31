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

    /** 释放服务。 */
    void destroy();
}
