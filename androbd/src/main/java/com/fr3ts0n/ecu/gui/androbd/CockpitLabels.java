/*
 * Yaris Monitor - the words the cockpit pages write
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * Every word a cockpit page writes, in one place, so the layout can be measured
 * without a phone: the views fill this from the resources, and a test fills it
 * from the Arabic strings file.
 */
public final class CockpitLabels
{
	public String kmh = "km/h";
	public String rpm = "RPM";
	public String throttle = "Throttle";
	public String throttleOpen = "Throttle opening";
	public String engineLoad = "Engine load";
	public String coolant = "Coolant";
	public String battery = "Battery";
	public String trip = "Trip";
	public String fuelUsed = "Fuel used";
	public String per100km = "L/100km";
	public String perHour = "L/h";
	public String volt = "V";
	public String celsius = "C";
	public String km = "km";
	public String litre = "L";
	public String recording = "Recording";
	public String demo = "DEMO";
	public String notConnected = "Not connected";
	public String reconnecting = "Reconnecting data";
	public String connecting = "Connecting to the car";
	/** his point 1 after b14: the car does not answer before the engine starts */
	public String carNotReady = "Car not ready. Start the engine";
}
