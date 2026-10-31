package com.zdjl.auto.model;

import java.util.ArrayList;
import java.util.List;

/** 脚本市场里的一个脚本条目（演示数据，真实产品应由服务端下发）。 */
public class MarketScript {

    private final String id;
    private final String name;
    private final String author;
    private final String category;
    private final String description;
    private final int downloads;
    private final float rating;
    private final List<Action> actions;

    public MarketScript(String id, String name, String author, String category,
                        String description, int downloads, float rating, List<Action> actions) {
        this.id = id;
        this.name = name;
        this.author = author;
        this.category = category;
        this.description = description;
        this.downloads = downloads;
        this.rating = rating;
        this.actions = actions == null ? new ArrayList<Action>() : actions;
    }

    public String getId() {
        return id;
    }

    public String getName() {
        return name;
    }

    public String getAuthor() {
        return author;
    }

    public String getCategory() {
        return category;
    }

    public String getDescription() {
        return description;
    }

    public int getDownloads() {
        return downloads;
    }

    public float getRating() {
        return rating;
    }

    public List<Action> getActions() {
        return actions;
    }

    /** 转成用户自己的脚本，便于导入后直接编辑。 */
    public Script toScript() {
        Script s = new Script(name);
        s.setDescription(description);
        List<Action> copies = new ArrayList<>();
        for (Action a : actions) {
            copies.add(a.copy());
        }
        s.setActions(copies);
        return s;
    }
}
