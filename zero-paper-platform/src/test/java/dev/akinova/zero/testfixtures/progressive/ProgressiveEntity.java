package dev.akinova.zero.testfixtures.progressive;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;

/** A minimal entity for the lazy data-store test. */
@Table("progressive_entities")
public final class ProgressiveEntity extends Entity<String> {

    @Column("name")
    private String name;

    public ProgressiveEntity() {}

    public ProgressiveEntity(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }
}
