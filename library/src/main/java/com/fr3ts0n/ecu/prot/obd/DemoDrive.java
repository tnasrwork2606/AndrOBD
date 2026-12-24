/*
 * Yaris Monitor - the drive the demo plays on service 01
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.prot.obd;

/**
 * Demo data for service 01 looks like a normal drive instead of a ramp, so the
 * pages and later the graph can be judged from it: idle, acceleration, cruise,
 * slowing down with a fuel cut, and a stop, in a loop of three minutes.
 * <p>
 * Every reading is worked out in physical units and then encoded with the same
 * conversion the app decodes with, so the numbers on the screen are the ones
 * this class names: speed in km/h, engine speed in rpm, coolant in °C, battery
 * in volts, throttle, pedal and load in percent and air flow in g/s.
 * <p>
 * The second throttle sensor follows the first one the way the car reports it,
 * so (TP_B * 0.8 - TP) * 0.05 stays between 1.05 V and 1.12 V.
 * <p>
 * Nothing here touches Android, so the whole drive can be checked without a
 * phone.
 */
public final class DemoDrive
{
	/** how long one loop of the drive takes */
	public static final long CYCLE_MS = 180000L;

	/** coolant when the loop starts, °C */
	public static final double COOLANT_START_C = 30.0;
	/** coolant once the engine is warm, °C */
	public static final double COOLANT_WARM_C = 90.0;
	/** how long the engine takes to warm up from the start of the loop */
	public static final long WARMUP_MS = 150000L;

	/** battery at idle, V */
	public static final double BATTERY_IDLE_V = 13.6;
	/** battery at speed, V */
	public static final double BATTERY_RUNNING_V = 14.2;

	/** closed throttle position, percent */
	public static final double CLOSED_THROTTLE_PCT = 17.5;

	/**
	 * The moment of the loop where the car misbehaves, so the graph and the fault
	 * marks can be tried without a real fault: eight seconds with the pedal
	 * pressed, the throttle near closed, the speed falling, the two throttle
	 * sensors 0.80 V apart, and the fault lamp on with one code.
	 */
	public static final long FAULT_START_MS = 125000L;
	public static final long FAULT_END_MS = 133000L;
	/** the difference of the two throttle sensors during that moment, V */
	public static final double FAULT_VOLTS = 0.80;
	/** the pedal during that moment, percent */
	public static final double FAULT_PEDAL_PCT = 40.0;
	/** how many codes the lamp reports during that moment */
	public static final int FAULT_CODES = 1;

	/** one moment of the drive, in physical units */
	public static final class Sample
	{
		public double speedKmh;
		public double rpm;
		public double coolantC;
		public double batteryV;
		public double throttlePct;
		public double relativeThrottlePct;
		public double pedalPct;
		public double mafGps;
		public double loadPct;
		public double timingDeg;
		public double intakeC = 30.0;
		public double shortTrimPct = 2.0;
		public double longTrimPct = 3.0;
		public double o2Mv = 450.0;
		public double o2TrimPct = 0.0;
		/** the fault lamp of PID 01 */
		public boolean lampOn;
		/** the number of codes of PID 01 */
		public int numCodes;
		/** the difference of the two throttle sensors when the car misbehaves */
		public double sensorVolts = Double.NaN;

		/** @return true during the eight seconds the car misbehaves */
		public boolean isFault()
		{
			return lampOn;
		}

		/** @return the second throttle sensor, as the car reports it */
		public double throttleBPct()
		{
			if (!Double.isNaN(sensorVolts))
			{
				// the sensor the graph shows as a difference: (TP_B*0.8 - TP)*0.05
				return (sensorVolts / 0.05 + throttlePct) / 0.8;
			}
			// (TP_B * 0.8 - TP) * 0.05 is the sensor voltage the car shows
			return (throttlePct + 21.7) / 0.8;
		}
	}

	/**
	 * the drive as a table: start and end of a stretch, and the readings at both
	 * ends; the values in between are interpolated
	 */
	private static final double[][] PHASES = {
		// start, end, speedFrom, speedTo, rpmFrom, rpmTo, pedalFrom, pedalTo,
		// throttleFrom, throttleTo, loadFrom, loadTo, mafFrom, mafTo
		{0, 10, 0, 0, 750, 750, 0, 0, 17.5, 17.5, 20, 20, 2.4, 2.4},
		{10, 30, 0, 50, 900, 2400, 35, 45, 22, 28, 55, 65, 6.0, 12.0},
		{30, 50, 50, 50, 1800, 1800, 18, 18, 20, 20, 30, 30, 7.5, 7.5},
		{50, 70, 50, 90, 2000, 2900, 40, 42, 26, 30, 60, 62, 14.0, 15.0},
		{70, 100, 90, 90, 2400, 2400, 22, 22, 21, 21, 33, 33, 11.0, 11.0},
		{100, 115, 90, 110, 2600, 3400, 50, 50, 32, 34, 75, 75, 20.0, 20.0},
		{115, 125, 110, 110, 3000, 3000, 25, 25, 22, 22, 35, 35, 13.0, 13.0},
		// slowing down with the pedal released and no fuel
		{125, 145, 110, 0, 3000, 1200, 0, 0, 17.5, 17.5, 12, 12, 1.2, 1.2},
		{145, 180, 0, 0, 750, 750, 0, 0, 17.5, 17.5, 20, 20, 2.4, 2.4}
	};

	private DemoDrive()
	{
		// static use only
	}

	/**
	 * @param elapsedMs time since the demo started
	 * @return the drive at that moment
	 */
	public static Sample at(long elapsedMs)
	{
		long t = elapsedMs % CYCLE_MS;
		if (t < 0)
		{
			t += CYCLE_MS;
		}
		double s = t / 1000.0;
		Sample d = new Sample();
		for (double[] phase : PHASES)
		{
			if (s >= phase[0] && s < phase[1])
			{
				double span = phase[1] - phase[0];
				double part = (span <= 0) ? 0.0 : (s - phase[0]) / span;
				d.speedKmh = lerp(phase[2], phase[3], part);
				d.rpm = lerp(phase[4], phase[5], part);
				d.pedalPct = lerp(phase[6], phase[7], part);
				d.throttlePct = lerp(phase[8], phase[9], part);
				d.loadPct = lerp(phase[10], phase[11], part);
				d.mafGps = lerp(phase[12], phase[13], part);
				break;
			}
		}
		d.relativeThrottlePct = Math.max(0.0, Math.min(100.0, d.pedalPct * 0.5));
		d.coolantC = COOLANT_START_C
			+ (COOLANT_WARM_C - COOLANT_START_C) * Math.min(1.0, (double) t / WARMUP_MS);
		// the alternator charges from idle speed upwards, and not before
		double charging = Math.max(0.0, Math.min(1.0, (d.rpm - 750.0) / 2250.0));
		d.batteryV = BATTERY_IDLE_V + (BATTERY_RUNNING_V - BATTERY_IDLE_V) * charging;
		d.timingDeg = 12.0 + 8.0 * d.loadPct / 100.0;
		if (t >= FAULT_START_MS && t < FAULT_END_MS)
		{
			// the pedal is pressed while the throttle stays near closed
			d.pedalPct = FAULT_PEDAL_PCT;
			d.relativeThrottlePct = FAULT_PEDAL_PCT * 0.5;
			d.throttlePct = CLOSED_THROTTLE_PCT;
			d.sensorVolts = FAULT_VOLTS;
			d.lampOn = true;
			d.numCodes = FAULT_CODES;
		}
		return d;
	}

	private static double lerp(double from, double to, double part)
	{
		return from + (to - from) * part;
	}

	/**
	 * @param pid the PID that is being answered
	 * @param elapsedMs time since the demo started
	 * @return the four data bytes of the answer, as the car would send them
	 */
	public static int[] payload(int pid, long elapsedMs)
	{
		Sample d = at(elapsedMs);
		int[] b = new int[4];
		switch (pid)
		{
			case 0x01:
				// the lamp in the highest bit, the number of codes in the rest
				b[0] = (d.lampOn ? 0x80 : 0x00) | (d.numCodes & 0x7F);
				break;
			case 0x04:
				b[0] = percent(d.loadPct);
				break;
			case 0x05:
				b[0] = temperature(d.coolantC);
				break;
			case 0x06:
				b[0] = trim(d.shortTrimPct);
				break;
			case 0x07:
				b[0] = trim(d.longTrimPct);
				break;
			case 0x0C:
				word(b, d.rpm * 4.0);
				break;
			case 0x0D:
				b[0] = clamp((int) Math.round(d.speedKmh));
				break;
			case 0x0E:
				b[0] = clamp(128 + (int) Math.round(d.timingDeg * 2.0));
				break;
			case 0x0F:
				b[0] = temperature(d.intakeC);
				break;
			case 0x10:
				word(b, d.mafGps * 100.0);
				break;
			case 0x11:
				b[0] = percent(d.throttlePct);
				break;
			case 0x14:
			case 0x15:
				b[0] = clamp((int) Math.round(d.o2Mv / 5.0));
				b[1] = trim(d.o2TrimPct);
				break;
			case 0x42:
				word(b, d.batteryV * 1000.0);
				break;
			case 0x45:
				b[0] = percent(d.relativeThrottlePct);
				break;
			case 0x47:
				b[0] = percent(d.throttleBPct());
				break;
			case 0x49:
			case 0x4A:
				b[0] = percent(d.pedalPct);
				break;
			case 0x4C:
				b[0] = percent(d.throttlePct * 0.9);
				break;
			default:
				// a PID this demo says nothing about is answered with zeros
				break;
		}
		return b;
	}

	private static void word(int[] b, double raw)
	{
		// a two byte reading has 16 bits, not one byte
		int value = Math.max(0, Math.min(0xFFFF, (int) Math.round(raw)));
		b[0] = (value >> 8) & 0xFF;
		b[1] = value & 0xFF;
	}

	private static int percent(double pct)
	{
		return clamp((int) Math.round(pct * 255.0 / 100.0));
	}

	private static int temperature(double celsius)
	{
		return clamp((int) Math.round(celsius + 40.0));
	}

	private static int trim(double pct)
	{
		return clamp((int) Math.round(pct * 128.0 / 100.0 + 128.0));
	}

	private static int clamp(int value)
	{
		return Math.max(0, Math.min(255, value));
	}
}
