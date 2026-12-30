# RBIS (Raid BIS)

A [RuneLite](https://runelite.net) plugin that finds the **best gear for a whole raid from the items you own**, instead
of a different best-in-slot setup for every boss.

**Work in progress.** This is a personal project. It isn't on the Plugin Hub, so for now it only runs from source.

It's the companion to [BIS Finder](https://github.com/Sekzie/bis-finder), which finds the best setup for one monster at
a time. RBIS uses BIS Finder's damage calculator, item data and monster data.

## What it does

- **Plans the whole raid:** picks gear by the total time to kill everything in it, so a setup that's a little slower on
  a short fight can win if it's faster on a long one.
- **Raids:** Chambers of Xeric (normal and Challenge Mode), Theatre of Blood (Entry, Normal and Hard) and Tombs of
  Amascut, scaled to your team size and invocation.
- **Switch limit:** choose the most items you want to change between styles, from a small switch up to no limit. It's a
  maximum: a smaller switch is used when it's just as fast.
- **Extra items:** things worth packing for single rooms, like a salve amulet, and how much time each must save to earn
  its inventory slot.
- **Special attacks:** plans your special attack energy boss by boss: which weapons are worth bringing, when to lower
  Defence and when to go for damage. The Wardens' core is played out down by down.
- **Ammo slot:** works out whether to wear ammo or a blessing.
- **Setups per monster:** open any room or monster to see exactly what to wear there.
- **Read My Gear:** the kill time of what you're wearing and carrying now, compared to the best plan.
- **Overrides:** lock in your own gear, ammo or darts and plan around them, or rule out spells that use wrath runes.
- **Runes:** a plan that casts spells counts your rune pouch as a slot (3 kinds of runes, a divine one 4) and says what to put in it.
- **Outlines in the game:** the gear for the room you're in is outlined in your inventory and worn equipment: red for
  melee, green for ranged, blue for magic, white for special attack weapons, or colours you pick. Items used by two styles get both. You can turn it off.
- **Show in bank:** a bank tab with just the plan's items (needs RuneLite's Bank Tags plugin).

## What the times mean

They're average **kill times only**. Walking, puzzles, phases where a boss can't be hit, and mistakes aren't counted, and your team is assumed to hit as hard as you do. Use them to compare gear, not to predict your
finishing time.

## Running it from source

You need Git and a JDK 11. RBIS builds against BIS Finder's source, which has to sit next to it in a folder named
`best-setup`:

```
git clone https://github.com/Sekzie/bis-finder.git best-setup
git clone https://github.com/Sekzie/rbis-finder.git
cd rbis-finder
./gradlew runClient
```

That starts RuneLite in developer mode with both plugins loaded. Open your bank once so RBIS knows what you own.
`./gradlew test` runs the tests.

## Licence and credits

The code is under the BSD 2-Clause licence (see [LICENSE](LICENSE)). The item and monster data comes with BIS Finder
under [its own data licence](https://github.com/Sekzie/bis-finder/blob/main/DATA-LICENSE.md) (CC BY-NC-SA 3.0). How each
raid is laid out comes from the [Old School RuneScape Wiki](https://oldschool.runescape.wiki).

RuneScape and Old School RuneScape are trademarks of Jagex Limited. This is a fan-made tool and is not endorsed by or
affiliated with Jagex.
