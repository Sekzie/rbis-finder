package com.rbis;

import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

/** The raid choices are made in the side panel and remembered here; the settings page only has the item outlines. */
@ConfigGroup(RbisConfig.GROUP)
public interface RbisConfig extends Config
{
	String GROUP = "rbis";

	@ConfigItem(keyName = "highlightSwitches", name = "Outline gear",
		description = "Outlines the gear for the room you're in (or have open in the panel) in your inventory and worn equipment: "
			+ "red for melee, green for ranged, blue for magic")
	default boolean highlightSwitches()
	{
		return true;
	}

	@Range(min = 1, max = 4)
	@ConfigItem(keyName = "outlineThickness", name = "Outline thickness", description = "How thick the outlines are, in pixels (1 is as thin as Inventory Tags)")
	default int outlineThickness()
	{
		return 2;
	}

	@ConfigItem(keyName = "panelState", name = "", description = "", hidden = true)
	default String panelState()
	{
		return "";
	}
}
