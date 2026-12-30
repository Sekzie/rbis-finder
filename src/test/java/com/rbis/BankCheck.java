package com.rbis;

import com.bisfinder.calc.Gear;
import com.rbis.calc.RaidPlan;
import com.rbis.calc.RaidPlanner;
import com.rbis.calc.RaidType;
import java.nio.file.Files;
import java.nio.file.Paths;
import java.util.List;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

/** Development aid: plans raids for a list of item ids in a file. Args: file, then raid:switches:extras:party (the last two optional). */
public class BankCheck
{
	public static void main(String[] args) throws Exception
	{
		List<Gear> owned = TestGear.byIds(new String(Files.readAllBytes(Paths.get(args[0]))).trim());
		ExecutorService pool = Executors.newFixedThreadPool(10);
		for (int i = 1; i < args.length; i++)
		{
			String[] a = args[i].split(":");
			RaidPlanner.Options o = new RaidPlanner.Options();
			o.maxSwitch = Integer.parseInt(a[1]);
			o.maxExtras = a.length > 2 ? Integer.parseInt(a[2]) : 3;
			int party = a.length > 3 ? Integer.parseInt(a[3]) : 1;
			long t = System.currentTimeMillis();
			RaidPlan p = new RaidPlanner(owned, TestGear.player(), TestGear.fights(RaidType.valueOf(a[0]), party), o, TestGear.provided(), pool).plan();
			for (RaidPlan.Kill k : p.kills)
			{
				StringBuilder sb = new StringBuilder(k.fight.part.name + " [" + TestGear.time(k.seconds) + "]: ");
				for (int j = 0; j < 14; j++)
				{
					sb.append(k.loadout.get(j) == null ? "-" : k.loadout.get(j).displayName).append(" | ");
				}
				System.out.println(sb);
			}
			TestGear.print(args[i] + " [" + (System.currentTimeMillis() - t) + " ms]", p);
		}
		pool.shutdown();
	}
}
