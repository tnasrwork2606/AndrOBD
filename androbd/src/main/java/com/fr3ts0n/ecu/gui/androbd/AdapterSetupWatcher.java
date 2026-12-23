/*
 * Yaris Monitor - remembers that the adapter setup finished
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;

import java.beans.PropertyChangeEvent;
import java.beans.PropertyChangeListener;

/**
 * Listens to the protocol status and records the one moment that matters: the
 * setup finished and the ECU was found.
 * <p>
 * The status itself is momentary. A screen which is open starts live data at
 * once, and the first answer turns the status into CONNECTED again, so a check
 * made once per second can miss ECU_DETECTED completely and live data would
 * never come back after another service.
 */
public final class AdapterSetupWatcher implements PropertyChangeListener
{
	private final ServiceSupervisor supervisor;

	public AdapterSetupWatcher(ServiceSupervisor supervisor)
	{
		this.supervisor = supervisor;
	}

	@Override
	public void propertyChange(PropertyChangeEvent event)
	{
		if (supervisor == null || event == null)
		{
			return;
		}
		if (ElmProt.PROP_STATUS.equals(event.getPropertyName())
			&& event.getNewValue() == ElmProt.STAT.ECU_DETECTED)
		{
			supervisor.noteAdapterSetUp();
		}
	}
}
