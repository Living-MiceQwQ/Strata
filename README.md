# Strata

A Minecraft agent mod combining Numen model planning and VexBot tactical execution on one body.

## Version & Dependencies

- Version: `0.2.3`

| Component | Version |
| --- | --- |
| Minecraft | `1.21.11` |
| Fabric Loader | `>= 0.19.3` |
| Fabric API | `0.139.5+1.21.11` |
| Numen | `0.1.5` |
| VexBot | `3.4.24+mc1.21.11` |
| Java | Runtime `21` / Gradle build JDK `25` |

## Combat control

Install Strata and the matching VexBot Fabric JAR together. Keep one copy of each in `mods`. VexBot 3.4.24 retains your existing settings. To opt into wind-charge healing, run `/vexbot settings healing windcharge`. Companions can eat on the ground when charges run out or when Numen controls retreat movement. The command `/vexbot settings totemdelay 2` sets a two-second delay after a totem saves the companion. Zero allows immediate replacement and the default `-1` uses VexBot's reaction timing. These commands change global VexBot settings.

Ground spear attacks respect owner, team and attack restrictions. Strata gives sustained spear use a limited grace period before checking for a stalled pursuit. Mending spears and maces with one durability left are reserved during weapon selection.

During an attack, VexBot owns ordinary weapon choice, aim, movement and combos. Normal survival reflexes resume outside combat. The managed combat defaults for scaffolding and healing retreats can be disabled with `-Dstrata.vex.scaffolding.enabled=false` and `-Dstrata.vex.retreat.enabled=false`. Mining follows VexBot's effective `mineToTarget` setting. Tactical pearls require at least 16 in inventory before a throw. These settings do not edit global VexBot configuration.

An explicit pursuit can ask Numen for a route after 160 active ticks without progress. A bounded background search leaves VexBot in charge. At a safe handoff Numen can reuse a full or partial route, or search from the new position. A blocked moving body can enter navigation directly. Newly cleared obstacles and newly used bridge supports count toward pursuit progress. At 320 ticks, an unresolved order ends with `attack_stalled` at a safe action boundary. The outer task deadline still applies. Owner commands, target invalidation and permission changes take priority.

VexBot owns native bow use. For explicit attacks on ordinary targets, Strata checks the actual launch direction and draw before release. It can adjust aim, wait for more charge, or retry with a shorter draw. Repeated obstruction temporarily rules out that shooting position. Numen projectile shots and Strata precision shots share the same solver with 80 and 128 tick budgets respectively. Hitscan stays with Numen. Designated End crystals, flying dragons and distant targets with a confirmed failed approach can use a dedicated firing sequence with the same solver. In server logs, match `[strata-arrow]` launch and first contact by arrow ID. `[strata-shot]` identifies dedicated shots and `[strata-attack]` records route planning and handoffs.

## Survival travel and rescue

Use `strata.move.travel(where, distance)` for trips. A third argument such as `{y_range={min=60,max=80}}` constrains ground travel. Fixed open-air destinations can use elytra legs. Travel compares ground and boat time against flying and the approach on foot. With a comparable route, the estimated saving must reach both 200 ticks and 15%. Each departure requires at least twice the projected remaining wear plus 10 usable durability and twice the projected rocket count plus 8. These are estimates. Unknown terrain is checked as it loads. The original arrival condition still applies after landing.

The MLG reflex can use water, soft blocks, flight or a checked pearl trajectory. Survival emergencies can spend travel reserves. During combat, an imminent lethal fall can pause an ongoing Vex task. The rescue evaluates observed motion and available responses each tick. A pending native combo alone cannot guarantee recovery. After landing, the scheduler checks the original task again. Combat pearl limits still apply.

## Build & Test

```sh
./gradlew test build
```

On Windows, run `gradlew.bat test build`. Built JARs are written to `build/libs/strata-0.2.3.jar` and `build/libs/strata-0.2.3-sources.jar`.

With the local isolated server fixtures installed, run `python tools/survival_regression.py CASE`. Combat cases include `adaptive_bow` (cover and draw selection), `islands` (moving target), `confined` (digging and bridging), `arena` (four companions on continuous ground), `sky` (four separated islands), `numen_archery`, `archery`, `pursuit`, `fallback`, `denied`, `safety`, `ceasefire`, `snipe` and `arcs`. Each creates a temporary world. The arc tests use vanilla projectile spread and allow retries.

## License

Released under the [MIT + NO CLAUDE License (MITNC-1.0)](LICENSE) (`LicenseRef-MITNC-1.0`).
