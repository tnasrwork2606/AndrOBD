package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

import java.io.File;
import java.io.IOException;
import java.nio.charset.Charset;
import java.nio.file.Files;

/**
 * F3: the one message rule on every screen, and a stall which stays one stall.
 * <p>
 * R6 was done on the OBD Data list only: the cockpit pages and the dashboard still
 * asked isSetupSlow() alone, so after a reset they showed nothing for eleven to
 * sixteen seconds. And the recovery state was never reset, so a disconnect during
 * a stall could leave "Connecting to the car" on for ever. The pages cannot be
 * built without a phone, so their sources are checked; the stall facts are tested
 * as they behave.
 */
public class OneMessageEverywhereTest
{
	private String read(String path) throws IOException
	{
		File file = null;
		for (String candidate : new String[]{"androbd/" + path, path, "../androbd/" + path})
		{
			if (new File(candidate).isFile())
			{
				file = new File(candidate);
				break;
			}
		}
		assertTrue("the source " + path + " was found", file != null);
		return new String(Files.readAllBytes(file.toPath()), Charset.forName("UTF-8"));
	}

	@Test
	public void theCockpitAndTheDashboardUseTheOneRule() throws IOException
	{
		for (String name : new String[]{"CockpitViewBase.java", "DashBoardActivity.java"})
		{
			String source = read("src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name);
			assertTrue(name + " uses the one message rule",
				source.contains("LiveDataPolicy.message("));
			assertTrue(name + " knows the recovering state",
				source.contains("isRecovering()"));
			assertFalse(name + " does not decide on the setup notice alone",
				source.contains("!reconnecting && TripService.isSetupSlow()"));
		}
	}

	@Test
	public void aNewConnectionStartsFromNothing() throws IOException
	{
		String service = read("src/main/java/com/fr3ts0n/ecu/gui/androbd/TripService.java");
		assertTrue("a new connection resets the recovery",
			service.contains("recovery.reset()"));
		assertTrue("and the stall facts", service.contains("stallFacts.reset()"));
		// the disconnect is where a stale message used to stay for ever
		int stop = service.indexOf("private void stopConnection()");
		assertTrue("stopConnection is there", stop > 0);
		int end = service.indexOf("private ", stop + 10);
		String body = service.substring(stop, end > stop ? end : service.length());
		assertTrue("the disconnect resets both: " + body,
			body.contains("recovery.reset()") && body.contains("stallFacts.reset()"));
	}

	@Test
	public void aStallThroughAResetStaysOneStall()
	{
		StallFacts facts = new StallFacts();
		assertEquals("the silence at the first line", 1000L, facts.onStall(10_000L, 9_000L, 0L));
		// a reset takes the stalled flag away and it comes back: still one stall
		assertEquals("the same stall keeps its first start", 3000L,
			facts.onStall(12_000L, 0L, 11_000L));
		assertTrue("and it is still one stall", facts.isStalled());
		assertEquals("the line it ends with covers the whole silence", 5000L,
			facts.onAnswer(14_000L));
	}
}
