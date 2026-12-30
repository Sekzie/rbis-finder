package com.rbis;

import com.bisfinder.calc.Optimizer.Group;
import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.Function;
import java.util.function.IntFunction;
import java.util.function.IntSupplier;
import java.util.function.Supplier;
import net.runelite.api.widgets.WidgetItem;
import net.runelite.client.ui.overlay.WidgetItemOverlay;

/** Outlines switches in the inventory and on the worn equipment, in a colour for each combat style and one for special attacks. */
class SwitchOverlay extends WidgetItemOverlay
{
	private final SwitchHighlights highlights;
	/** An item's plain name whatever its charges, or "" when it isn't gear. */
	private final IntFunction<String> nameOf;
	/** An item's picture without its shadow, see-through around the item, or null. */
	private final IntFunction<BufferedImage> pictureOf;
	private final Function<Group, Color> colorOf;
	private final Supplier<Color> specColor;
	private final IntSupplier thickness;
	/** Looked up once per item, since this runs every frame. */
	private final Map<Integer, String> names = new HashMap<>();
	/** Finished outlines by item, styles and whether it's for a special attack, in the current look. */
	private final Map<List<Object>, BufferedImage> outlines = new HashMap<>();
	/** The colours and thickness {@link #outlines} were made with. */
	private List<Object> look;

	SwitchOverlay(SwitchHighlights highlights, IntFunction<String> nameOf, IntFunction<BufferedImage> pictureOf,
		Function<Group, Color> colorOf, Supplier<Color> specColor, IntSupplier thickness)
	{
		this.highlights = highlights;
		this.nameOf = nameOf;
		this.pictureOf = pictureOf;
		this.colorOf = colorOf;
		this.specColor = specColor;
		this.thickness = thickness;
		// over Inventory Tags' outlines
		setPriority(PRIORITY_HIGHEST);
		showOnInventory();
		showOnEquipment();
	}

	@Override
	public void renderItemOverlay(Graphics2D g, int itemId, WidgetItem item)
	{
		Map<String, Set<Group>> items = highlights.items();
		if (items.isEmpty() && highlights.specs().isEmpty())
		{
			names.clear();
			outlines.clear();
			return;
		}
		String name = names.computeIfAbsent(itemId, nameOf::apply);
		Set<Group> styles = items.getOrDefault(name, Collections.emptySet());
		boolean spec = highlights.specs().contains(name);
		if (styles.isEmpty() && !spec)
		{
			return;
		}
		int thick = thickness.getAsInt();
		List<Object> now = Arrays.asList(colorOf.apply(Group.MELEE), colorOf.apply(Group.RANGED), colorOf.apply(Group.MAGIC), specColor.get(), thick);
		if (!now.equals(look))
		{
			look = now;
			outlines.clear();
		}
		// a picture that isn't there yet isn't remembered, so it's asked for again
		BufferedImage outline = outlines.computeIfAbsent(Arrays.asList(itemId, styles, spec), k ->
		{
			BufferedImage picture = pictureOf.apply(itemId);
			List<Color> colors = new ArrayList<>();
			styles.forEach(g2 -> colors.add(colorOf.apply(g2)));
			if (spec)
			{
				colors.add(specColor.get());
			}
			return picture == null ? null : outline(picture, colors.toArray(new Color[0]), thick);
		});
		if (outline != null)
		{
			Rectangle at = item.getCanvasBounds();
			g.drawImage(outline, at.x - thick, at.y - thick, null);
		}
	}

	/**
	 * Only the outline, growing outwards so it never covers the item. An item of two styles gets half of it in each of their colours.
	 * The result is {@code thick} pixels larger than the picture on every side.
	 */
	static BufferedImage outline(BufferedImage item, Color[] colors, int thick)
	{
		int w = item.getWidth() + 2 * thick;
		int h = item.getHeight() + 2 * thick;
		BufferedImage out = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for (int y = 0; y < h; y++)
		{
			for (int x = 0; x < w; x++)
			{
				if (!solid(item, x - thick, y - thick) && near(item, x - thick, y - thick, thick))
				{
					int part = Math.max(0, Math.min(item.getWidth() - 1, x - thick)) * colors.length / item.getWidth();
					out.setRGB(x, y, colors[part].getRGB());
				}
			}
		}
		return out;
	}

	private static boolean near(BufferedImage item, int x, int y, int distance)
	{
		for (int dy = -distance; dy <= distance; dy++)
		{
			int across = distance - Math.abs(dy);
			for (int dx = -across; dx <= across; dx++)
			{
				if (solid(item, x + dx, y + dy))
				{
					return true;
				}
			}
		}
		return false;
	}

	private static boolean solid(BufferedImage img, int x, int y)
	{
		return x >= 0 && y >= 0 && x < img.getWidth() && y < img.getHeight() && img.getRGB(x, y) >>> 24 != 0;
	}
}
