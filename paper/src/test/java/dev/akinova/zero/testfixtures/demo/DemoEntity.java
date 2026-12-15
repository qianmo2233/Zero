package dev.akinova.zero.testfixtures.demo;

import dev.akinova.zero.kernel.data.Column;
import dev.akinova.zero.kernel.data.Entity;
import dev.akinova.zero.kernel.data.Table;

@Table("demo_entities")
public final class DemoEntity extends Entity<String> {

    @Column("name")
    private String name;

    public DemoEntity() {}

    public DemoEntity(String name) {
        this.name = name;
    }

    public String name() {
        return name;
    }
}
