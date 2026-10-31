package com.zdjl.auto.util;

import java.util.List;

/**
 * 跨模块共享事件集中定义（架构解耦 #4）。
 *
 * <p>发布方：ScriptEngine / ColorFindEngine / ImageFindEngine / EngineState。
 * 订阅方：FloatingService 等 UI 组件。事件只携带数据，不持有 Context/View。
 */
public final class AppEvents {

    private AppEvents() {
    }

    // ------------------------------------------------------------ 引擎状态

    /** 脚本状态推进（由 {@link EngineState#update} 发布）。 */
    public static final class EngineStateChanged {
        public final EngineState.Status status;
        public final long scriptId;
        public final String scriptName;
        public final int actionIndex;
        public final int totalActions;

        public EngineStateChanged(EngineState.Status status, long scriptId,
                                  String scriptName, int actionIndex,
                                  int totalActions) {
            this.status = status;
            this.scriptId = scriptId;
            this.scriptName = scriptName;
            this.actionIndex = actionIndex;
            this.totalActions = totalActions;
        }
    }

    /** 脚本结束（由 {@link EngineState#notifyFinished} 发布）。 */
    public static final class ScriptFinished {
        public final long scriptId;
        public final boolean completed;

        public ScriptFinished(long scriptId, boolean completed) {
            this.scriptId = scriptId;
            this.completed = completed;
        }
    }

    /** 队列变化（由 {@link EngineState#updateQueue} 发布）。 */
    public static final class QueueChanged {
        public final List<EngineState.QueueItem> queue;

        public QueueChanged(List<EngineState.QueueItem> queue) {
            this.queue = queue;
        }
    }

    // ------------------------------------------------------------ 悬浮窗诊断

    /** 点击落点可视化（原 FloatingService.flashClickDot）。 */
    public static final class ClickDot {
        public final int x;
        public final int y;

        public ClickDot(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    /** 图片识别诊断条（原 FloatingService.showImageDiag）。 */
    public static final class ImageDiag {
        public final String text;

        public ImageDiag(String text) {
            this.text = text;
        }
    }

    /** 隐藏图片诊断条（原 FloatingService.hideImageDiag）。 */
    public static final class HideImageDiag {
    }

    /** 命中标记（原 FloatingService.showHitMark）。 */
    public static final class HitMark {
        public final int x;
        public final int y;

        public HitMark(int x, int y) {
            this.x = x;
            this.y = y;
        }
    }

    /** 隐藏帧检查覆盖层（原 FloatingService.hideFrameInspect）。 */
    public static final class HideFrameInspect {
    }

    /** 命中帧检查窗（原 FloatingService.showFrameInspect）。Bitmap 同进程直传不复制。 */
    public static final class ShowFrameInspect {
        public final android.graphics.Bitmap frame;
        public final int hitX;
        public final int hitY;
        public final int hitW;
        public final int hitH;
        public final android.graphics.Bitmap tpl;
        public final String info;

        public ShowFrameInspect(android.graphics.Bitmap frame, int hitX,
                                int hitY, int hitW, int hitH,
                                android.graphics.Bitmap tpl, String info) {
            this.frame = frame;
            this.hitX = hitX;
            this.hitY = hitY;
            this.hitW = hitW;
            this.hitH = hitH;
            this.tpl = tpl;
            this.info = info;
        }
    }
}
