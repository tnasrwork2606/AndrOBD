package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

public class Probe
{
	public static void main(String[] a)
	{
		java.util.logging.Logger root = java.util.logging.Logger.getLogger("");
		root.setLevel(java.util.logging.Level.FINE);
		for (java.util.logging.Handler h : root.getHandlers())
		{
			h.setLevel(java.util.logging.Level.FINE);
		}
		ObdProt.resetAnswerState();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(1_700_000_000_000L);
		ObdProt.setClock(clock);
		ServiceSupervisor sup = new ServiceSupervisor();
		ElmProt prot = new ElmProt();
		BenchLink link = new BenchLink(prot, clock);
		link.driveWith(sup);
		link.answerWithHeaders(true);
		link.carOff("UNABLE TO CONNECT", clock.now() + 15000L);
		prot.reset();
		ElmProt.STAT last = null;
		long t = 0L;
		while (t < 25000L)
		{
			link.advance(250L);
			t += 250L;
			if (prot.getStatus() != last || t % 2000L == 0L)
			{
				System.out.println("PROBE " + t + " ms status " + prot.getStatus() + " service "
					+ prot.getService() + " live=" + link.liveAnswers() + " sent=" + link.sent().size()
					+ " waiting=" + prot.isWaitingForCar() + " busy=" + ObdProt.isBusy()
					+ " complete=" + ObdProt.isAnswerComplete());
				last = prot.getStatus();
			}
		}
		System.out.println("commands: " + link.sent());
		System.out.println("waiting for car " + prot.isWaitingForCar());
		System.out.println("live answers " + link.liveAnswers() + " set up " + sup.isAdapterSetUp());
	}
}
