/*
 * Yaris Monitor - what the cockpit reads from the running trip
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * A read-only picture of the trip the recorder is keeping. The cockpit shows
 * these numbers as they are; it never calculates them again.
 */
public final class TripSnapshot
{
	/** no trip is running */
	public static final TripSnapshot EMPTY =
		new TripSnapshot(Double.NaN, Double.NaN, Double.NaN, Double.NaN, false, false, false,
			false, false);

	public final double distanceKm;
	public final double fuelLitres;
	public final double litresPer100Km;
	public final double litresPerHour;
	public final boolean recording;
	public final boolean demo;
	public final boolean connected;
	public final boolean fuelCut;
	/** the link is up but the answers have stopped: the numbers are not live */
	public final boolean liveDataStalled;

	TripSnapshot(double distanceKm, double fuelLitres, double litresPer100Km,
	             double litresPerHour, boolean recording, boolean demo, boolean connected,
	             boolean fuelCut, boolean liveDataStalled)
	{
		this.distanceKm = distanceKm;
		this.fuelLitres = fuelLitres;
		this.litresPer100Km = litresPer100Km;
		this.litresPerHour = litresPerHour;
		this.recording = recording;
		this.demo = demo;
		this.connected = connected;
		this.fuelCut = fuelCut;
		this.liveDataStalled = liveDataStalled;
	}
}
