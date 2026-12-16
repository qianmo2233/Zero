package dev.akinova.zero.data.database.fixtures;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;

@Table("counters_long")
public final class CounterLong extends Entity<Long> {

    @Column("label")
    private String label;

    public CounterLong() {}

    public CounterLong(String label) {
        this.label = label;
    }

    public String label() {
        return label;
    }
}
