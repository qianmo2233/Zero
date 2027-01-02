# Zero Ultraft demo

Build with JDK 25 from the Zero repository root. This example uses the two local 0.13.0 artifacts.

```bash
./mvnw -B -ntp clean install -P relocation
./mvnw -B -ntp -f examples/zero-ultraft/pom.xml clean package
```

Install only `examples/zero-ultraft/target/ultraft-demo-1.0.0.jar` on a Paper 26.3 or compatible
Folia test server. Maven Shade packages and relocates both artifacts. The example does not need a
separate server plugin.

- Put four flints in one cell and a stick in another. One arrow costs four flints. The stick stays.
  Repeat in a powered crafter. The seasonal recipe binds to `Material.CRAFTER` and explicitly
  enables automation with `.automation(machine -> {})`.
- Give the player `ultraft.forge`. Put eight emeralds each in the top and middle cells of the
  rightmost column, a stick below them and an iron axe immediately left of the stick. The sword
  carries the player's name and the axe loses one durability point. An automatic crafter cannot
  create this player-specific item.

See [UltraftDemo.java](src/main/java/com/example/ultraft/UltraftDemo.java) for manual registration
and [Forge.java](src/main/java/com/example/ultraft/Forge.java) for a managed recipe. The
[recipe guide](https://qianmo2233.github.io/Zero-Docs/docs/guides/recipes/) documents costs, machine behavior and reloads.
