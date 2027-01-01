# Recipe verification for 0.11.0

Historical test matrix for [the recipe extension](adr/0029-recipes-and-ultraft.md). See [the reader guide](https://qianmo2233.github.io/Zero-Docs/docs/guides/recipes/) for usage.


The Java 25 build uses `./mvnw -B -ntp clean verify -P relocation`. The Core-only sample's
`zero-smoke` command checks the managed recipe plus temporary registration and cleanup of the
other ten families. `StationCostsTest` checks the shared computation for all 11 factories and five
cost strategies. These are separate from the live checks below.

An isolated client and a temporary test plugin exercised Paper 26.3 build 258 and Folia 26.3
build 31. Both servers produced the following results.

| Check | Observed result |
| --- | --- |
| Marked emerald renamed on the stack | The marked stack matched. A renamed plain emerald did not. |
| Workbench Shift, 9 flints and 1 reusable stick, cost 4 | Delivered 4 emeralds in two crafts, left 1 flint and the stick. |
| Stonecutter, 5 flints, cost 2 | Delivered 2 diamonds, left 1 flint. |
| Smithing transform, 3 emeralds, cost 2 | Preserved the template, consumed the sword, delivered the transformed sword and left 1 emerald. |
| Transmutation, inputs reversed in an offset grid | The diamond axe retained the name Ruby and 1 of 3 flints remained. |
| Furnace, blast furnace and smoker, 3 flints, cost 2 | Each made 1 diamond and left 1 flint. A hopper collected the smoker output. |
| Three simultaneous campfire slots preloaded with 2 flints each | Produced 3 diamonds in total. |
| Two potions, one unrelated splash potion and 3 flints | Produced 2 diamonds, preserved the splash potion and left 1 flint after one normal brew cycle. |
| Redstone pulses | A full barrel caused ejection. A second crafter retained its disabled slot. An identity-dependent recipe with no machine branch left its inputs intact. |

The live checks sampled station behavior. They did not exhaust all storage layouts, third-party
listeners, chunk unloads or cross-region races. Repeat those cases against the target server's
plugin set before deployment.
