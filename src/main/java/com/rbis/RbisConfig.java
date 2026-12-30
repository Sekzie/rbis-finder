package com.rbis;

import com.bisfinder.calc.Optimizer.Group;
import java.awt.Color;
import net.runelite.client.config.Config;
import net.runelite.client.config.ConfigGroup;
import net.runelite.client.config.ConfigItem;
import net.runelite.client.config.Range;

/** The raid choices are made in the side panel and remembered here; the settings page only has the item outlines (also in the panel). */
@ConfigGroup(RbisConfig.GROUP)
public interface RbisConfig extends Config
{
	String GROUP = "rbis";
	String SPEC_COLOR = "specColor";
	Color DEFAULT_SPEC_COLOR = Color.WHITE;

	@ConfigItem(keyName = "highlightSwitches", name = "Outline gear",
		description = "Outlines the gear for the room you're in (or have open in the panel) in your inventory and worn equipment: "
			+ "in a colour for each style, and one for special attack weapons", position = 1)
	default boolean highlightSwitches()
	{
		return true;
	}

	@Range(min = 1, max = 4)
	@ConfigItem(keyName = "outlineThickness", name = "Outline thickness", description = "How thick the outlines are, in pixels (1 is as thin as Inventory Tags)",
		position = 6)
	default int outlineThickness()
	{
		return 2;
	}

	@ConfigItem(keyName = "meleeColor", name = "Melee colour", description = "The outline of melee gear", position = 2)
	default Color meleeColor()
	{
		return defaultColor(Group.MELEE);
	}

	@ConfigItem(keyName = "rangedColor", name = "Ranged colour", description = "The outline of ranged gear", position = 3)
	default Color rangedColor()
	{
		return defaultColor(Group.RANGED);
	}

	@ConfigItem(keyName = "magicColor", name = "Magic colour", description = "The outline of magic gear", position = 4)
	default Color magicColor()
	{
		return defaultColor(Group.MAGIC);
	}

	@ConfigItem(keyName = SPEC_COLOR, name = "Spec colour", description = "The outline of weapons to use the special attack of", position = 5)
	default Color specColor()
	{
		return DEFAULT_SPEC_COLOR;
	}

	@ConfigItem(keyName = "panelState", name = "", description = "", hidden = true)
	default String panelState()
	{
		return "";
	}

	/** The player's outline colour for a style. */
	static Color color(RbisConfig config, Group g)
	{
		return g == Group.MELEE ? config.meleeColor() : g == Group.RANGED ? config.rangedColor() : config.magicColor();
	}

	static Color defaultColor(Group g)
	{
		return g == Group.MELEE ? Color.RED : g == Group.RANGED ? Color.GREEN : Color.BLUE;
	}

	/** The setting a style's colour is stored under. */
	static String colorKey(Group g)
	{
		return g == Group.MELEE ? "meleeColor" : g == Group.RANGED ? "rangedColor" : "magicColor";
	}
}
