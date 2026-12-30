package com.rbis;

import java.awt.Component;
import java.awt.Container;
import java.awt.event.MouseEvent;
import java.lang.reflect.Constructor;
import java.lang.reflect.Field;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Predicate;
import javax.swing.AbstractButton;
import javax.swing.JLabel;
import net.runelite.api.Client;
import net.runelite.client.callback.ClientThread;
import net.runelite.client.eventbus.EventBus;

/** Just enough of RuneLite to use the panel without a game, and helpers to click around in it. */
final class FakeGame
{
	private FakeGame()
	{
	}

	private static <T> T proxy(Class<T> c)
	{
		return c.cast(Proxy.newProxyInstance(c.getClassLoader(), new Class<?>[]{c},
			(o, m, a) -> m.getReturnType() == boolean.class ? (Object) false : m.getReturnType() == int.class ? (Object) 0 : null));
	}

	/** RuneLite's item or sprite manager without a game behind it: icons never arrive, so slots show plain tiles. */
	static <T> T manager(Class<T> c) throws Exception
	{
		Client client = proxy(Client.class);
		ClientThread thread = new ClientThread();
		Field f = ClientThread.class.getDeclaredField("client");
		f.setAccessible(true);
		f.set(thread, client);
		Constructor<?> make = c.getDeclaredConstructors()[0];
		make.setAccessible(true);
		Object[] args = new Object[make.getParameterCount()];
		for (int i = 0; i < args.length; i++)
		{
			Class<?> t = make.getParameterTypes()[i];
			args[i] = t == ClientThread.class ? thread : t == EventBus.class ? new EventBus() : t.isInterface() ? proxy(t) : null;
		}
		return c.cast(make.newInstance(args));
	}

	static <T extends Component> List<T> all(Container root, Class<T> type, Predicate<T> which)
	{
		List<T> out = new ArrayList<>();
		for (Component c : root.getComponents())
		{
			if (type.isInstance(c) && which.test(type.cast(c)))
			{
				out.add(type.cast(c));
			}
			if (c instanceof Container)
			{
				out.addAll(all((Container) c, type, which));
			}
		}
		return out;
	}

	static void press(Container root, String button)
	{
		all(root, AbstractButton.class, b -> button.equals(b.getText())).get(0).doClick();
	}

	/** Clicks a monster in the list (a room of the same name comes before it). */
	static void click(Container root, String monster)
	{
		List<JLabel> l = rows(root, monster);
		press(l.get(l.size() - 1));
	}

	static void clickRoom(Container root, String room)
	{
		press(rows(root, room).get(0));
	}

	private static List<JLabel> rows(Container root, String name)
	{
		return all(root, JLabel.class, x -> x.getText() != null && x.getText().matches("[▸▾] " + java.util.regex.Pattern.quote(name) + "( x\\d+)?"));
	}

	private static void press(JLabel l)
	{
		l.dispatchEvent(new MouseEvent(l, MouseEvent.MOUSE_PRESSED, 0, 0, 1, 1, 1, false, MouseEvent.BUTTON1));
	}
}
