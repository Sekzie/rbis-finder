package com.rbis;

import com.bisfinder.calc.Optimizer.Group;
import com.rbis.calc.RaidPlan;
import java.util.Collections;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Decides which items to outline: the switches of the room you're in, else of the monster open in the
 * panel (to check your gear at the bank). Client thread only.
 */
class SwitchHighlights
{
	/** How long a room stays outlined with none of its monsters around, in game ticks (30 seconds): Olm goes away between phases. */
	static final int LINGER = 50;

	private RaidPlan plan;
	private RaidPlan.Kill open;
	private RaidPlan.Kill near;
	private int unseen;
	private int room;
	private Map<String, Set<Group>> items = Collections.emptyMap();
	private Set<String> specs = Collections.emptySet();

	/** @param open the fight open in the panel, or null */
	void show(RaidPlan plan, RaidPlan.Kill open)
	{
		if (plan != this.plan)
		{
			near = null;
		}
		this.plan = plan;
		this.open = open;
		refresh();
	}

	/**
	 * @param room the room you're in (see {@link Rooms#room})
	 * @param npcs names of the monsters in it, nearest first
	 */
	void tick(int room, List<String> npcs)
	{
		if (room != this.room)
		{
			// through the door: the last room's gear doesn't linger
			this.room = room;
			unseen = LINGER;
		}
		if (plan == null)
		{
			return;
		}
		RaidPlan.Kill seen = null;
		for (int i = 0; i < npcs.size() && seen == null; i++)
		{
			seen = fight(npcs.get(i));
		}
		unseen = seen != null ? 0 : unseen + 1;
		RaidPlan.Kill now = seen != null ? seen : unseen > LINGER ? null : near;
		if (now != near)
		{
			near = now;
			refresh();
		}
	}

	private RaidPlan.Kill fight(String npc)
	{
		for (RaidPlan.Kill k : plan.kills)
		{
			if (gameName(npc).equalsIgnoreCase(gameName(k.fight.part.monster.n)))
			{
				return k;
			}
		}
		return null;
	}

	/**
	 * A monster's plain name. The game adds a part to some ("Great Olm (Left claw)"), the wiki the place to others
	 * ("Guardian (Chambers of Xeric)"), and which of the two Wardens you fight depends on the raid.
	 */
	static String gameName(String name)
	{
		int bracket = name.indexOf(" (");
		String plain = bracket < 0 ? name : name.substring(0, bracket);
		return plain.endsWith("' Warden") || plain.endsWith("'s Warden") ? "Warden" : plain;
	}

	private void refresh()
	{
		RaidPlan.Kill k = near != null ? near : open;
		items = plan == null || k == null ? Collections.emptyMap() : plan.switches(k);
		specs = plan == null || k == null ? Collections.emptySet() : plan.specWeapons(k);
	}

	/** The styles to outline each item in, by its plain name (see {@link RaidPlan#switches}). */
	Map<String, Set<Group>> items()
	{
		return items;
	}

	/** The weapons to outline for their special attack, by plain name. */
	Set<String> specs()
	{
		return specs;
	}
}
