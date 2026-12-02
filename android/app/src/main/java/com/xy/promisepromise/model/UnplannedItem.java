package com.xy.promisepromise.model;

/** 计划外紧急区的一条事项。 */
public final class UnplannedItem {

    public final String id;
    public final String title;
    /** internal（撇号） / external（减号） */
    public final String from;
    public final String at;
    public final boolean done;

    public UnplannedItem(String id, String title, String from, String at, boolean done) {
        this.id = (id == null) ? "" : id;
        this.title = (title == null) ? "" : title;
        this.from = (from == null) ? "internal" : from;
        this.at = (at == null) ? "" : at;
        this.done = done;
    }

    public static UnplannedItem fromJson(J j) {
        return new UnplannedItem(j.str("id", ""), j.str("title", ""), j.str("from", "internal"),
                j.str("at", ""), j.b("done", false));
    }
}
