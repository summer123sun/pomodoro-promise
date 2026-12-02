package com.xy.promisepromise.model;

/** 中断标记：内部中断（撇号）/ 外部中断（减号）。 */
public final class Mark {

    public final String id;
    public final String at;
    public final String title;

    public Mark(String id, String at, String title) {
        this.id = (id == null) ? "" : id;
        this.at = (at == null) ? "" : at;
        this.title = (title == null) ? "" : title;
    }

    public static Mark fromJson(J j) {
        return new Mark(j.str("id", ""), j.str("at", ""), j.str("title", ""));
    }
}
