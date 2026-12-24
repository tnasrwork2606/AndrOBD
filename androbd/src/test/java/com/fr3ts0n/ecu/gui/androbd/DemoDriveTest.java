package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.DemoDrive;

import org.junit.Test;

/**
 * Demo data for service 01 has to look like a normal drive, so the pages and
 * later the graph can be judged from it. Every value is decoded here with the
 * same conversion the app uses, so the test checks what the screen shows.
 */
public class DemoDriveTest
{
	/** the whole drive, ten minutes of it */
	private static final long TEN_MINUTES_MS = 600000L;
	private static final long STEP_MS = 100L;

	private static double percent(int[] payload)
	{
		return payload[0] * 100.0 / 255.0;
	}

	private static double word(int[] payload)
	{
		return payload[0] * 256.0 + payload[1];
	}

	@Test
	public void everyReadingIsThereForTenMinutes()
	{
		for (long t = 0; t < TEN_MINUTES_MS; t += STEP_MS)
		{
			for (int pid : TripPids.REQUIRED)
			{
				int[] payload = DemoDrive.payload(pid, t);
				assertEquals("PID " + Integer.toHexString(pid) + " has four bytes",
					4, payload.length);
				for (int value : payload)
				{
					assertTrue("PID " + Integer.toHexString(pid) + " at " + t + "ms is a byte",
						value >= 0 && value <= 255);
				}
			}
			// the readings the pages always show are never empty
			assertTrue(speed(t) >= 0.0);
			assertTrue(rpm(t) > 0.0);
			assertTrue(percent(DemoDrive.payload(0x11, t)) > 0.0);
			assertTrue(percent(DemoDrive.payload(0x04, t)) > 0.0);
			assertTrue(word(DemoDrive.payload(0x10, t)) / 100.0 > 0.0);
			assertTrue(coolant(t) >= DemoDrive.COOLANT_START_C);
			assertTrue(battery(t) >= DemoDrive.BATTERY_IDLE_V - 0.01);
		}
	}

	@Test
	public void theDriveLooksLikeADrive()
	{
		double maxSpeed = 0.0;
		double minRpm = Double.MAX_VALUE;
		double maxRpm = 0.0;
		double minCoolant = Double.MAX_VALUE;
		double maxCoolant = 0.0;
		double minBattery = Double.MAX_VALUE;
		double maxBattery = 0.0;
		boolean idle = false;
		boolean accelerating = false;
		boolean cruise = false;
		boolean fuelCut = false;
		boolean stopped = false;
		double previousSpeed = 0.0;
		for (long t = 0; t < DemoDrive.CYCLE_MS; t += STEP_MS)
		{
			double speed = speed(t);
			double rpm = rpm(t);
			double pedal = percent(DemoDrive.payload(0x49, t));
			maxSpeed = Math.max(maxSpeed, speed);
			minRpm = Math.min(minRpm, rpm);
			maxRpm = Math.max(maxRpm, rpm);
			minCoolant = Math.min(minCoolant, coolant(t));
			maxCoolant = Math.max(maxCoolant, coolant(t));
			minBattery = Math.min(minBattery, battery(t));
			maxBattery = Math.max(maxBattery, battery(t));
			idle |= (speed == 0.0 && rpm < 1000.0 && pedal == 0.0);
			accelerating |= (speed > previousSpeed + 0.001 && pedal > 30.0);
			cruise |= (speed > 80.0 && Math.abs(speed - previousSpeed) < 0.001
				&& pedal > 10.0 && pedal < 30.0);
			fuelCut |= (speed > 10.0 && rpm > 1200.0 && pedal == 0.0);
			stopped |= (speed == 0.0 && t > 140000L);
			previousSpeed = speed;
		}
		assertTrue("the drive idles", idle);
		assertTrue("the drive accelerates", accelerating);
		assertTrue("the drive cruises", cruise);
		assertTrue("the drive slows down with the pedal released", fuelCut);
		assertTrue("the drive comes to a stop", stopped);
		assertTrue("it reaches at least 105 km/h, was " + maxSpeed, maxSpeed >= 105.0);
		assertTrue("the engine idles, min was " + minRpm, minRpm <= 800.0);
		assertTrue("the engine revs, max was " + maxRpm, maxRpm >= 3300.0);
		assertTrue("coolant starts cold, was " + minCoolant, minCoolant <= 31.0);
		assertTrue("coolant warms up, was " + maxCoolant, maxCoolant >= 89.0);
		assertTrue("battery idles at 13.6 V, was " + minBattery, minBattery <= 13.65);
		assertTrue("battery charges at 14.2 V, was " + maxBattery, maxBattery >= 14.15);
	}

	@Test
	public void theSecondThrottleFollowsTheFirst()
	{
		double lowest = Double.MAX_VALUE;
		double highest = 0.0;
		for (long t = 0; t < TEN_MINUTES_MS; t += STEP_MS)
		{
			if (isFaultMoment(t))
			{
				// the eight seconds where the car misbehaves have their own test
				continue;
			}
			double throttle = percent(DemoDrive.payload(0x11, t));
			double throttleB = percent(DemoDrive.payload(0x47, t));
			double volts = (throttleB * 0.8 - throttle) * 0.05;
			lowest = Math.min(lowest, volts);
			highest = Math.max(highest, volts);
			assertTrue("TP_B " + throttleB + " against TP " + throttle + " at " + t
				+ "ms gives " + volts + " V", volts >= 1.05 && volts <= 1.12);
		}
		assertTrue("the sensor voltage moves, was " + lowest + " to " + highest,
			highest - lowest > 0.0);
	}

	@Test
	public void theFuelCutPhaseCanBeDetected()
	{
		// the closed throttle of the car, which is what the detector learns at idle
		double closed = percent(DemoDrive.payload(0x11, 0L));
		boolean found = false;
		for (long t = 125000L; t < 145000L; t += STEP_MS)
		{
			if (isFaultMoment(t))
			{
				// the pedal is pressed on purpose there, so it is not a fuel cut
				continue;
			}
			double speed = speed(t);
			double rpm = rpm(t);
			double throttle = percent(DemoDrive.payload(0x11, t));
			double relative = percent(DemoDrive.payload(0x45, t));
			if (speed > FuelCutDetector.MIN_SPEED_KMH && rpm > FuelCutDetector.MIN_RPM)
			{
				found = true;
				assertEquals("the pedal is released", 0.0, percent(DemoDrive.payload(0x49, t)),
					0.001);
				assertTrue("the throttle is closed, was " + throttle,
					throttle <= closed + FuelCutDetector.CLOSED_MARGIN_PCT);
				assertTrue("the relative throttle does not veto the cut, was " + relative,
					relative <= FuelCutDetector.RELATIVE_OPEN_PCT);
			}
		}
		assertTrue("the slowing down phase shows a fuel cut", found);
	}

	/** @return true inside the eight seconds where the car misbehaves on purpose */
	private static boolean isFaultMoment(long t)
	{
		long moment = t % DemoDrive.CYCLE_MS;
		return moment >= DemoDrive.FAULT_START_MS && moment < DemoDrive.FAULT_END_MS;
	}

	@Test
	public void theFaultMomentOfTheLoopLooksLikeAFault()
	{
		// the pedal pressed, the throttle near closed, the speed falling, the two
		// throttle sensors 0.80 V apart, and the lamp on with one code
		long start = DemoDrive.FAULT_START_MS;
		long before = start - 500L;
		double speedBefore = speed(before);
		boolean sawFalling = false;
		for (long t = start; t < DemoDrive.FAULT_END_MS; t += STEP_MS)
		{
			double pedal = percent(DemoDrive.payload(0x49, t));
			double throttle = percent(DemoDrive.payload(0x11, t));
			double throttleB = percent(DemoDrive.payload(0x47, t));
			double volts = (throttleB * 0.8 - throttle) * 0.05;
			int[] lamp = DemoDrive.payload(0x01, t);

			assertTrue("the pedal is pressed at " + t + "ms, was " + pedal, pedal > 30.0);
			assertTrue("the throttle stays near closed at " + t + "ms, was " + throttle,
				throttle <= DemoDrive.CLOSED_THROTTLE_PCT + 1.0);
			assertTrue("the sensors are 0.80 V apart at " + t + "ms, was " + volts,
				Math.abs(volts - DemoDrive.FAULT_VOLTS) < 0.01);
			assertTrue("the lamp is on at " + t + "ms", (lamp[0] & 0x80) != 0);
			assertEquals("one code at " + t + "ms", DemoDrive.FAULT_CODES, lamp[0] & 0x7F);
			assertTrue("the speed is falling at " + t + "ms", speed(t) <= speedBefore);
		}
		// and it goes back to normal at the next loop
		long after = DemoDrive.FAULT_END_MS + 500L;
		int[] quiet = DemoDrive.payload(0x01, after);
		assertEquals("the lamp is off again", 0, quiet[0] & 0x80);
		assertEquals("no codes again", 0, quiet[0] & 0x7F);
		double throttle = percent(DemoDrive.payload(0x11, after));
		double throttleB = percent(DemoDrive.payload(0x47, after));
		double volts = (throttleB * 0.8 - throttle) * 0.05;
		assertTrue("the sensors are back to normal, was " + volts,
			volts >= 1.05 && volts <= 1.12);
	}

	private static double speed(long t)
	{
		return DemoDrive.payload(0x0D, t)[0];
	}

	private static double rpm(long t)
	{
		return word(DemoDrive.payload(0x0C, t)) / 4.0;
	}

	private static double coolant(long t)
	{
		return DemoDrive.payload(0x05, t)[0] - 40.0;
	}

	private static double battery(long t)
	{
		return word(DemoDrive.payload(0x42, t)) / 1000.0;
	}
}
