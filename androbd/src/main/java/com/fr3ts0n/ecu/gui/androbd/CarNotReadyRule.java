/*
 * Yaris Monitor - when the car is not ready, and when it is only quiet
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.CarReadiness;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

/**
 * His point 5 after b14: a stall while driving was treated as "engine off". Five seconds of
 * silence made the car not ready, and everything which recovers a stall ran only while the car
 * was ready, so the watchdog with its RESET_ADAPTER step, the stall log line and "Reconnecting
 * data" never ran, and the cockpit said "Car not ready. Start the engine" while he was driving.
 * <p>
 * His rule: the first two minutes of silence after good answers are b13's recovery in full. The
 * words "Car not ready. Start the engine" belong to a refusal, to a car which never answered in
 * this connection, and to silence which has lasted longer than those two minutes.
 */
final class CarNotReadyRule
{
	private CarNotReadyRule()
	{
		// static use only
	}

	/**
	 * @param now the moment
	 * @return true when b13's recovery has to run: the car answers, or it is quiet and the
	 *         two minutes after its last good answer are not over yet
	 */
	static boolean recoveryRuns(long now)
	{
		CarReadiness readiness = ObdProt.readiness();
		if (readiness.isReady())
		{
			return true;
		}
		return readiness.isSilent() && readiness.hasHadGoodAnswer()
			&& readiness.recoveryAsInB13(now);
	}

	/**
	 * @param now the moment
	 * @return true when the pages say "Car not ready. Start the engine"
	 */
	static boolean saysStartTheEngine(long now)
	{
		CarReadiness readiness = ObdProt.readiness();
		if (readiness.isReady())
		{
			return false;
		}
		if (readiness.isRefused())
		{
			// it refused a request: it is awake and says no
			return true;
		}
		if (!readiness.hasHadGoodAnswer())
		{
			// it never answered in this connection
			return true;
		}
		return !readiness.recoveryAsInB13(now);
	}
}
