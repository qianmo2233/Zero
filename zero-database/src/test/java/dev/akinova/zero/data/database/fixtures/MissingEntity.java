package dev.akinova.zero.data.database.fixtures;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;

@Table("missing_table")
public final class MissingEntity extends Entity<String> {

    @Column("value")
    private String value;

    public MissingEntity() {}
}
