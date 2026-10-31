package com.zdjl.auto.data;

import com.zdjl.auto.model.Action;
import com.zdjl.auto.model.MarketScript;

import java.util.ArrayList;
import java.util.List;

/**
 * 脚本市场的演示数据源。
 *
 * <p>真实产品这里应该是网络请求 + 缓存；本工程为了能离线跑通完整闭环，
 * 内置了一批可直接导入的脚本。动作里的坐标是示例值，导入后用户需要
 * 按自己手机的屏幕尺寸在编辑器里调整。
 */
public final class MarketRepository {

    private MarketRepository() {
    }

    private static List<MarketScript> cache;

    public static List<MarketScript> getScripts() {
        if (cache == null) {
            cache = build();
        }
        return cache;
    }

    /** 按分类筛选，category 为 null 或"全部"时返回全部。 */
    public static List<MarketScript> byCategory(String category) {
        if (category == null || category.isEmpty() || "全部".equals(category)) {
            return getScripts();
        }
        List<MarketScript> result = new ArrayList<>();
        for (MarketScript s : getScripts()) {
            if (category.equals(s.getCategory())) {
                result.add(s);
            }
        }
        return result;
    }

    public static final String[] CATEGORIES = {
            "全部", "游戏", "效率", "签到", "工具"
    };

    private static List<MarketScript> build() {
        List<MarketScript> list = new ArrayList<>();

        List<Action> checkin = new ArrayList<>();
        checkin.add(Action.launchApp("com.tencent.mm"));
        checkin.add(Action.ofWait(3000));
        checkin.add(Action.click(120, 2200));
        checkin.add(Action.ofWait(1500));
        checkin.add(Action.swipe(540, 1600, 540, 700, 400));
        checkin.add(Action.ofWait(1000));
        checkin.add(Action.click(540, 1200));
        checkin.add(Action.ofWait(2000));
        checkin.add(Action.back());
        checkin.add(Action.back());
        checkin.add(Action.home());
        list.add(new MarketScript("m001", "微信每日签到", "老司机阿泰", "签到",
                "自动打开微信完成每日签到并返回桌面，适合固定时间的日常任务。",
                128422, 4.8f, checkin));

        List<Action> gameDaily = new ArrayList<>();
        gameDaily.add(Action.comment("进入游戏主界面后执行"));
        gameDaily.add(Action.click(880, 1820));
        gameDaily.add(Action.ofWait(4000));
        gameDaily.add(Action.click(460, 1300));
        gameDaily.add(Action.ofWait(2500));
        gameDaily.add(Action.click(700, 1700));
        gameDaily.add(Action.ofWait(3000));
        gameDaily.add(Action.click(700, 1700));
        gameDaily.add(Action.ofWait(3000));
        gameDaily.add(Action.back());
        gameDaily.add(Action.back());
        list.add(new MarketScript("m002", "手游日常任务一键领", "夜猫子", "游戏",
                "循环点击领取按钮，自动领取每日任务奖励，可自行在编辑器里加长循环。",
                96310, 4.6f, gameDaily));

        List<Action> videoScroll = new ArrayList<>();
        videoScroll.add(Action.launchApp("com.ss.android.ugc.aweme"));
        videoScroll.add(Action.ofWait(5000));
        for (int i = 0; i < 5; i++) {
            videoScroll.add(Action.swipe(540, 1700, 540, 500, 300));
            videoScroll.add(Action.ofWait(8000));
        }
        videoScroll.add(Action.home());
        list.add(new MarketScript("m003", "短视频自动下滑", "摸鱼冠军", "效率",
                "按固定间隔自动下滑浏览，间隔可在编辑器里逐条调整。",
                74205, 4.4f, videoScroll));

        List<Action> shopping = new ArrayList<>();
        shopping.add(Action.comment("请先把商品加到购物车"));
        shopping.add(Action.click(540, 1850));
        shopping.add(Action.ofWait(1200));
        shopping.add(Action.click(540, 1850));
        shopping.add(Action.ofWait(1200));
        shopping.add(Action.click(540, 1850));
        list.add(new MarketScript("m004", "整点抢购连点", "手速怪", "工具",
                "在指定位置高频连点，配合定时任务使用，请遵守平台规则。",
                58117, 4.2f, shopping));

        List<Action> clockIn = new ArrayList<>();
        clockIn.add(Action.launchApp("com.alibaba.android.rimet"));
        clockIn.add(Action.ofWait(6000));
        clockIn.add(Action.click(540, 1900));
        clockIn.add(Action.ofWait(2500));
        clockIn.add(Action.click(540, 1250));
        clockIn.add(Action.ofWait(3000));
        clockIn.add(Action.home());
        list.add(new MarketScript("m005", "钉钉打卡提醒流程", "上班不倒翁", "签到",
                "自动打开钉钉并走完打卡流程，建议配合定时任务在上班前执行。",
                43980, 4.5f, clockIn));

        List<Action> cleanUp = new ArrayList<>();
        cleanUp.add(Action.swipe(540, 1900, 540, 900, 250));
        cleanUp.add(Action.ofWait(800));
        cleanUp.add(Action.swipe(540, 1900, 540, 900, 250));
        cleanUp.add(Action.ofWait(800));
        cleanUp.add(Action.swipe(540, 1900, 540, 900, 250));
        cleanUp.add(Action.ofWait(800));
        cleanUp.add(Action.home());
        list.add(new MarketScript("m006", "批量清理后台", "洁癖患者", "效率",
                "连续上滑清理后台应用，适合作为一连串任务的收尾动作。",
                31866, 4.1f, cleanUp));

        return list;
    }
}
