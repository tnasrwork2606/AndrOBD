package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * The car is given to the planner, so the real requests follow it.
 * <p>
 * His review of K2: the difference was hidden on the page but the planner still
 * asked the BMW and the Honda for PID 47 at full speed.
 */
public class PlannerGetsTheCarTest
{
	private static String source(String path)
	{
		File file = new File(path);
		if (!file.isFile())
		{
			file = new File("../" + path);
		}
		try
		{
			return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
		}
		catch (java.io.IOException failure)
		{
			throw new IllegalStateException("cannot read " + file.getAbsolutePath(), failure);
		}
	}

	@Test
	public void thePlannerIsToldWhichCarItIs()
	{
		String service = source("androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		assertTrue("the car decides the fast group when it is recognised",
			service.contains("PollPlanner.setPairEnabled(CarProfile.hasThrottleSensorDifference(carId))"));
		assertTrue("and when the planner is switched on",
			service.contains("selectedCarIdForPlanner()"));
	}
}
