package dev.akinova.zero.data.database.fixtures;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;

@Table("homes")
public final class Home extends Entity<String> {

    @Column("player_id")
    private String playerId;

    @Column("name")
    private String name;

    @Column("level")
    private int level;

    @Column("balance")
    private double balance;

    @Column("active")
    private boolean active;

    @Column("world")
    private String world;

    @Column("note")
    private String note;

    public Home() {}

    public Home(String playerId, String name, int level, double balance, boolean active) {
        this.playerId = playerId;
        this.name = name;
        this.level = level;
        this.balance = balance;
        this.active = active;
    }

    public String playerId() {
        return playerId;
    }

    public String name() {
        return name;
    }

    public int level() {
        return level;
    }

    public double balance() {
        return balance;
    }

    public boolean active() {
        return active;
    }

    public String world() {
        return world;
    }

    public void world(String world) {
        this.world = world;
    }

    public String note() {
        return note;
    }

    public void note(String note) {
        this.note = note;
    }
}
