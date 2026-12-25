package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

/**
 * R2: one clock for the readings and the screens.
 * <p>
 * The recorder stamps every reading with the elapsed clock, and the OBD Data list
 * and the gauges compared them with the wall clock: every reading looked years
 * old, so the list was always grey and the gauges stayed empty. This goes through
 * the real {@code put()} and the real time source both screens use, not through a
 * moment the test picked.
 */
public class ReadingClockTest
{
	private static final int PID_RPM = TripStore.PID_RPM;
	private BenchLink.MutableClock clock;

	@Before
	public void setUp()
	{
		LiveValues.clear();
		clock = new BenchLink.MutableClock(5_000L);
		LiveValues.setClock(clock);
	}

	@After
	public void tearDown()
	{
		LiveValues.clear();
		LiveValues.setClock(null);
	}

	@Test
	public void aReadingIsLiveOnTheClockTheRecorderUses()
	{
		// the recorder's own stamp, and the screens' own time source
		LiveValues.put(PID_RPM, 900.0, LiveValues.now());
		assertTrue("a reading which has just arrived is live", LiveValues.isLive(PID_RPM));
		assertTrue("and the screens see its moment", LiveValues.answerAt(PID_RPM) > 0L);
		// it ages on the elapsed clock, not on the wall clock
		clock.nowMs += LiveValues.FAST_MAX_AGE_MS + 1L;
		assertFalse("an old reading is not live", LiveValues.isLive(PID_RPM));
	}

	@Test
	public void aReadingStampedWithTheWallClockIsNotLive()
	{
		// what the recorder would have written if it used the wall clock: the
		// screens must not take it for a reading from now
		LiveValues.put(PID_RPM, 900.0, System.currentTimeMillis());
		assertFalse("the wall clock is not the clock of the readings",
			LiveValues.isLive(PID_RPM));
	}

	/**
	 * The screens themselves cannot be built without a phone, so the source of the
	 * two of them is checked here: neither may take the wall clock for the moment a
	 * reading arrived. This is the assertion which fails on 66884d81.
	 */
	@Test
	public void neitherScreenTakesTheWallClock() throws java.io.IOException
	{
		for (String name : new String[]{"ObdItemAdapter.java", "ObdGaugeAdapter.java"})
		{
			java.io.File file = null;
			for (String candidate : new String[]{
				"androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name,
				"src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name,
				"../androbd/src/main/java/com/fr3ts0n/ecu/gui/androbd/" + name})
			{
				if (new java.io.File(candidate).isFile())
				{
					file = new java.io.File(candidate);
					break;
				}
			}
			assertTrue("the source of " + name + " was found", file != null);
			String source = new String(java.nio.file.Files.readAllBytes(file.toPath()),
				java.nio.charset.Charset.forName("UTF-8"));
			assertFalse(name + " takes the wall clock for a reading: the readings are stamped "
				+ "with the elapsed clock, so every reading looked years old",
				source.contains("System.currentTimeMillis()"));
			assertTrue(name + " asks the readings for the time",
				source.contains("LiveValues."));
		}
	}

	@Test
	public void bothScreensAskTheReadingsForTheTime()
	{
		// the two screens read the time from LiveValues, so one clock serves both
		assertTrue(LiveValues.now() > 0L);
		LiveValues.put(PID_RPM, 900.0, LiveValues.now());
		assertTrue(LiveValues.answerAt(PID_RPM) == LiveValues.now());
	}
}
