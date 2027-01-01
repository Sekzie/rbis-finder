# RBIS: to do

## Queued for next update (wait for the go-ahead)
Nothing.

## Done in v0.6.3 (2027-01-01)
BIS Finder v0.3.52 gives boss phases only their part of the HP, which RBIS then shrank again. Shares are now always of the full
health bar. All of them were checked against the wiki: only hard mode Verzik's 30% heal was missing. Tekton's enraged quarter is
still a guess (the wiki gives no number).

## Notes from BIS Finder v0.3.47 (2026-12-31), for when RBIS is picked up again
RBIS uses BIS Finder's `calc` code, so it gets these by itself: the faster, exact search, the damage formula fixes, new special
attacks, boss max hits, drain and prayer rules. Its 46 tests last passed on 2026-12-30, before the final boss rules: run them first.
Its 46 tests passed again on 2027-01-01 with BIS Finder v0.3.52.
What it would have to copy:
- [ ] Twinflame staff: `Spell.strongestOf` offers waves, blasts and bolts. `Rater.spells` doesn't.
- [ ] Blowpipes: Rosewood holds darts up to rune, Ironwood and Camphor up to adamant, and none poisoned. RBIS's own `bestDart` ignores that.
- [ ] Ammo inside Dizana's quiver and the assumed rune darts are read in `BisFinderPlugin`, not in the shared code.
- [ ] `Raid.mining` (health of the Guardians in the Chambers) is 99 unless it's set from the player's level.
