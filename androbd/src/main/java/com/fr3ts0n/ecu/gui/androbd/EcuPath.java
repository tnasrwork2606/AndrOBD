/*
 * Yaris Monitor - the app's own decision about the computer and the filter
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import java.util.Set;

/**
 * His K5 review: the tests proved the class and not the app, because the app's own
 * two lines - choose a computer, then send the filter only when it is needed - were
 * inside the page. They are here now, and both the page and the tests call this one
 * method, so what the tests see is what the app does.
 */
final class EcuPath
{
	private EcuPath()
	{
	}

	/**
	 * His K5 review, item 3: the engine the app picks itself is applied as the app's
	 * choice, not as his, so the sweep still asks every computer. Only an address he
	 * chose, by hand or from what this car remembers, is remembered as his.
	 *
	 * @param elm the protocol of this connection
	 * @param detected the addresses the detection found
	 * @param chosen the address which is listened to
	 * @param selection the choice of this connection
	 */
	private static void apply(ElmProt elm, Set<Integer> detected, int chosen,
	                          EcuSelection selection)
	{
		if (chosen == 0 || !EcuFilter.maySend(detected.size(), ObdProt.isCanProtocol()))
		{
			return;
		}
		if (selection.isHisChoice(chosen))
		{
			elm.setEcuAddress(chosen);
		}
		else
		{
			elm.setEcuAddressAutomatic(chosen);
		}
	}

	/**
	 * The computers were detected: choose one, and send a filter command only when
	 * there are two computers on a CAN bus.
	 *
	 * @param elm the protocol of this connection
	 * @param detected the addresses the detection found
	 * @param carId the car this connection is on
	 * @param selection the choice of this connection
	 * @return the computer chosen, 0 when the car reported none
	 */
	static int select(ElmProt elm, Set<Integer> detected, long carId, EcuSelection selection)
	{
		if (detected == null || detected.isEmpty())
		{
			return 0;
		}
		/* his point 9: the detection of a connection starts here, so nothing of the
		   car before it is kept */
		selection.reset();
		int chosen = selection.chooseFor(detected, carId);
		apply(elm, detected, chosen, selection);
		return chosen;
	}

	/**
	 * The car is known now, recognised or answered: the choice of that car is used,
	 * and a hand choice made before is saved for it.
	 *
	 * @param elm the protocol of this connection
	 * @param detected the addresses the detection found
	 * @param carId the car
	 * @param selection the choice of this connection
	 * @return the computer chosen, 0 when the car reported none
	 */
	static int carKnown(ElmProt elm, Set<Integer> detected, long carId,
	                    EcuSelection selection)
	{
		if (detected == null || detected.isEmpty())
		{
			return 0;
		}
		int chosen = selection.carKnown(carId, detected);
		apply(elm, detected, chosen, selection);
		return chosen;
	}
}
