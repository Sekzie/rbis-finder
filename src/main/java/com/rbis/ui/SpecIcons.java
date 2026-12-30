package com.rbis.ui;

import com.bisfinder.calc.Gear;
import com.bisfinder.ui.EquipmentGrid;
import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;
import javax.swing.JComponent;
import net.runelite.client.game.ItemManager;
import net.runelite.client.util.AsyncBufferedImage;

/** Adds small tiles for special attack weapons to a gear picture, on the line from the weapon to the gloves. */
final class SpecIcons
{
	private static final int SIZE = 26;
	/** The part of the picture left of the legs, where the tiles have to fit. */
	private static final int WIDTH = 82;
	/** Middle of the line from the weapon to the gloves. */
	private static final int X = 42;
	private static final int Y = 140;

	private SpecIcons()
	{
	}

	/** @param specs what to show when hovering each weapon */
	static void add(EquipmentGrid grid, Map<Gear, String> specs, Supplier<Color> color, ItemManager itemManager)
	{
		if (specs.isEmpty())
		{
			return;
		}
		// a blowpipe's darts already have a small tile there: they move over
		List<Component> tiles = new ArrayList<>();
		for (Component c : grid.getComponents())
		{
			if (c.getWidth() == SIZE)
			{
				tiles.add(c);
			}
		}
		specs.forEach((weapon, tip) ->
		{
			Tile t = new Tile(weapon, tip, color, itemManager);
			grid.add(t);
			tiles.add(t);
		});
		int size = Math.min(SIZE, WIDTH / tiles.size() - 1);
		int left = X - (tiles.size() * (size + 1) - 1) / 2;
		for (int i = 0; i < tiles.size(); i++)
		{
			tiles.get(i).setBounds(left + i * (size + 1), Y - size / 2, size, size);
		}
	}

	static final class Tile extends JComponent
	{
		private final AsyncBufferedImage icon;
		private final Supplier<Color> color;

		Tile(Gear weapon, String tip, Supplier<Color> color, ItemManager itemManager)
		{
			this.color = color;
			icon = itemManager.getImage(weapon.displayId);
			icon.onLoaded(this::repaint);
			setToolTipText(tip);
		}

		@Override
		protected void paintComponent(Graphics g)
		{
			Graphics2D g2 = (Graphics2D) g.create();
			int w = getWidth();
			int h = getHeight();
			g2.setColor(new Color(0x2c, 0x26, 0x1e));
			g2.fillRoundRect(0, 0, w, h, 6, 6);
			g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			int iw = icon.getWidth() * (w - 4) / 36;
			int ih = icon.getHeight() * (w - 4) / 36;
			g2.drawImage(icon, (w - iw) / 2, (h - ih) / 2, iw, ih, null);
			// the colour it's outlined with in the inventory
			g2.setColor(color.get());
			g2.drawRoundRect(0, 0, w - 1, h - 1, 6, 6);
			g2.dispose();
		}
	}
}
