package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import org.junit.Before;
import org.junit.Test;

/**
 * The cockpit only reads. Opening, closing, swiping or rotating it during a trip
 * must leave the same trip, with no gap in it and no reading taken away.
 * <p>
 * The pages are phone-bound views, so the test stands in for them: it does
 * exactly what they do, read the live readings and the trip totals, between the
 * readings of a running trip, and compares the trip with one recorded without
 * any of that.
 */
public class CockpitTripTest
{
	private static final long START = 1700000000000L;
	private static final int SECONDS = 60;

	@Before
	public void clearTheReadings()
	{
		LiveValues.clear();
	}

	/** sixty seconds at 60 km/h, once with the cockpit reading along */
	private TripTotals recordTrip(boolean withCockpit)
	{
		TripTotals totals = new TripTotals();
		for (int second = 0; second <= SECONDS; second++)
		{
			long ts = START + second * 1000L;
			double rpm = 2000.0 + second;
			LiveValues.put(TripStore.PID_RPM, rpm, ts);
			LiveValues.put(TripStore.PID_SPEED, 60.0, ts);
			LiveValues.put(TripStore.PID_MAF, 9.0, ts);
			LiveValues.put(TripStore.PID_COOLANT, 85.0, ts);
			totals.add(ts, TripStore.PID_RPM, rpm);
			totals.add(ts, TripStore.PID_SPEED, 60.0);
			totals.add(ts, TripStore.PID_MAF, 9.0);
			totals.add(ts, TripStore.PID_COOLANT, 85.0);
			if (withCockpit)
			{
				readLikeACockpit(totals, ts);
			}
		}
		return totals;
	}

	/** what a page does on every tick, and what a swipe or a rotation does again */
	private void readLikeACockpit(TripTotals totals, long now)
	{
		for (int pid : new int[]{TripStore.PID_RPM, TripStore.PID_SPEED, TripStore.PID_MAF,
			TripStore.PID_COOLANT, TripStore.PID_TP})
		{
			double value = LiveValues.value(pid, now);
			CockpitText.number(value, 0);
			FuelDisplay.Meter meter = new FuelDisplay.Meter();
			meter.add(now, totals.getLitresPerHour(), value);
			meter.current(now, totals.isFuelCut(now));
		}
		totals.getDistanceKm();
		totals.getFuelLitres();
		totals.getLastSpeedKmhOrNaN();
		totals.getLastRpmOrNaN();
	}

	@Test
	public void theCockpitReadsTheSameTripTotals()
	{
		TripTotals without = recordTrip(false);
		LiveValues.clear();
		TripTotals with = recordTrip(true);
		assertEquals(without.getDistanceKm(), with.getDistanceKm(), 0.0001);
		assertEquals(without.getFuelLitres(), with.getFuelLitres(), 0.0001);
		assertEquals(without.getMaxSpeedKmh(), with.getMaxSpeedKmh(), 0.0001);
		assertEquals(without.getMaxRpm(), with.getMaxRpm(), 0.0001);
		assertEquals(without.getMaxCoolantC(), with.getMaxCoolantC(), 0.0001);
	}

	@Test
	public void theTripHasNoGap()
	{
		TripTotals totals = recordTrip(true);
		// sixty seconds at 60 km/h is one kilometre
		assertEquals(1.0, totals.getDistanceKm(), 0.02);
	}

	@Test
	public void readingDoesNotTakeAReadingAway()
	{
		TripTotals totals = recordTrip(true);
		// the last reading of the trip is still the one that arrived
		assertEquals(60.0, totals.getLastSpeedKmhOrNaN(), 0.0001);
		assertEquals(2060.0, totals.getLastRpmOrNaN(), 0.0001);
		assertTrue(totals.getFuelLitres() > 0.0);
	}

	@Test
	public void aStaleReadingAgesOutAndTheTripStaysAsItWas()
	{
		TripTotals totals = recordTrip(true);
		long now = START + SECONDS * 1000L;
		double distanceBefore = totals.getDistanceKm();
		assertTrue(Double.isNaN(LiveValues.value(TripStore.PID_SPEED, now + 10000L)));
		assertEquals(distanceBefore, totals.getDistanceKm(), 0.0001);
	}

	@Test
	public void theCockpitCannotReachTheConnectionOrTheRecorder()
	{
		Class<?>[] pages = new Class<?>[]{
			CockpitActivity.class, CockpitViewBase.class, CockpitCarView.class,
			CockpitAircraftView.class, LiveValues.class
		};
		Class<?>[] forbidden = new Class<?>[]{
			CommService.class, TripService.class, TripStore.class, TripRecorder.class
		};
		for (Class<?> page : pages)
		{
			for (java.lang.reflect.Field field : page.getDeclaredFields())
			{
				assertNotOfType(page, field.getType(), forbidden);
			}
			for (java.lang.reflect.Method method : page.getDeclaredMethods())
			{
				assertNotOfType(page, method.getReturnType(), forbidden);
				for (Class<?> parameter : method.getParameterTypes())
				{
					assertNotOfType(page, parameter, forbidden);
				}
			}
		}
	}

	private void assertNotOfType(Class<?> owner, Class<?> type, Class<?>[] forbidden)
	{
		for (Class<?> banned : forbidden)
		{
			assertTrue(owner.getSimpleName() + " holds a " + banned.getSimpleName(),
				type != banned);
		}
	}
}
