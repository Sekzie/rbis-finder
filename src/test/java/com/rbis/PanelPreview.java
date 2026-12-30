package com.rbis;

import com.bisfinder.calc.Gear;
import com.rbis.calc.Fight;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.ui.RbisPanel;
import java.awt.Color;
import java.awt.Component;
import java.awt.Container;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;
import net.runelite.client.game.ItemManager;
import net.runelite.client.game.SpriteManager;
import net.runelite.client.ui.laf.RuneLiteLAF;
import net.runelite.client.util.AsyncBufferedImage;

/** Development aid: draws the side panel to a PNG without starting the game. Args: bank ids file, output folder. */
public class PanelPreview
{
	private static RaidRequest asked;

	public static void main(String[] args) throws Exception
	{
		List<Gear> owned = TestGear.byIds(new String(Files.readAllBytes(Paths.get(args[0]))).trim());
		ExecutorService pool = Executors.newFixedThreadPool(8);
		ItemManager items = FakeGame.manager(ItemManager.class);
		SpriteManager sprites = FakeGame.manager(SpriteManager.class);
		SwingUtilities.invokeAndWait(RuneLiteLAF::setup);
		RbisPanel[] p = new RbisPanel[1];
		SwingUtilities.invokeAndWait(() ->
		{
			p[0] = new RbisPanel(TestGear.RAIDS, items, sprites, "preview", q -> asked = q, g -> { });
			p[0].setOwned(owned);
			p[0].setStatus("Bank loaded: 1050 items.");
		});
		shot(p[0], args[1], "start");
		SwingUtilities.invokeAndWait(() -> FakeGame.press(p[0], "Outlines: on  ▸"));
		shot(p[0], args[1], "outlines");
		SwingUtilities.invokeAndWait(() -> FakeGame.press(p[0], "Outlines: on  ▾"));
		SwingUtilities.invokeAndWait(() -> FakeGame.click(p[0], args.length > 2 ? args[2] : "Vasa Nistirio"));
		for (boolean read : new boolean[]{false, true})
		{
			if (read)
			{
				SwingUtilities.invokeAndWait(() -> FakeGame.press(p[0], "Read My Gear"));
			}
			RaidRequest q = asked;
			List<Fight> fights = TestGear.fights(q.raid, 1);
			RaidPlan plan = new RaidPlanner(owned, TestGear.player(), fights, q.options, TestGear.provided(), pool).plan();
			List<Gear> carried = TestGear.byIds("26219,12006,21295,6570,19553,13239,7462,11773,26225,12954");
			RaidPlan now = read ? RaidPlanner.evaluate(carried, TestGear.player(), fights, null, null, q.options, TestGear.provided(), pool) : null;
			// stand-in icons (the real ones come from the game): a different shape and shade per item
			for (Gear g : plan.allItems())
			{
				AsyncBufferedImage img = items.getImage(g.displayId);
				Graphics2D d = img.createGraphics();
				d.setColor(new Color(110 + g.displayId % 7 * 20, 110 + g.displayId % 5 * 25, 100));
				d.fillPolygon(new int[]{6, 16 + g.displayId % 13, 29, 20}, new int[]{8 + g.displayId % 11, 4, 12, 27}, 4);
				d.dispose();
				img.loaded();
			}
			SwingUtilities.invokeAndWait(() -> p[0].show(q, plan, now, carried, RaidPlanner.bestDart(owned), "Overload (+), Piety, Rigour, Augury", "Done."));
			shot(p[0], args[1], read ? "read" : "monster");
			if (!read)
			{
				SwingUtilities.invokeAndWait(() -> FakeGame.press(p[0], "What to bring"));
				shot(p[0], args[1], "bring");
				SwingUtilities.invokeAndWait(() -> FakeGame.press(p[0], "Monsters"));
			}
		}
		pool.shutdown();
	}

	private static void shot(RbisPanel p, String folder, String name) throws Exception
	{
		SwingUtilities.invokeAndWait(() ->
		{
			int w = 225;
			p.setSize(w, 4000);
			p.addNotify();
			layout(p);
			int h = p.getPreferredSize().height;
			p.setSize(w, h);
			layout(p);
			BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			p.printAll(g);
			g.dispose();
			try
			{
				ImageIO.write(img, "png", new File(folder, name + ".png"));
			}
			catch (java.io.IOException e)
			{
				throw new IllegalStateException(e);
			}
			System.out.println(name + " " + w + "x" + h);
		});
	}

	private static void layout(Component c)
	{
		c.doLayout();
		if (c instanceof Container)
		{
			for (Component x : ((Container) c).getComponents())
			{
				layout(x);
			}
		}
	}
}
