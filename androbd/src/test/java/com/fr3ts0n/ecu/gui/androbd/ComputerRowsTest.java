package com.fr3ts0n.ecu.gui.androbd;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertTrue;

import com.fr3ts0n.ecu.prot.obd.ElmProt;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.List;

/**
 * His K5: each computer gets its own row on the vehicle info page, the engine first,
 * with its own VIN and calibration ID - one must never overwrite the other.
 */
public class ComputerRowsTest
{
	private ElmProt prot;

	@Before
	public void setUp()
	{
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
		BenchLink.MutableClock clock = new BenchLink.MutableClock(1_700_000_000_000L);
		ObdProt.setClock(clock);
		// a CAN connection: the first byte after the PID is the number of items
		ObdProt.setCanProtocol(true);
		prot = new ElmProt();
		prot.reset();
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
	}

	@After
	public void tearDown()
	{
		ObdProt.setClock(null);
		ObdProt.resetAnswerState();
		ObdProt.resetAnswerAddresses();
	}

	/**
	 * the answer of one computer to a vehicle info PID, fed through the protocol the
	 * way a filtered answer arrives: the address is the one the filter is set to
	 */
	private void answered(String address, int pid, String payload)
	{
		ObdProt.setAnswerAddress(address);
		prot.handleTelegram(payload.toCharArray());
	}

	@Test
	public void oneComputerGetsOneRow()
	{
		answered("7E8", ComputerRows.PID_VIN, "4902014C4743");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertEquals("one computer, one row", 1, rows.size());
		assertEquals("named as the engine", "Engine (7E8)", rows.get(0).name);
		assertEquals("with its VIN", "4C4743", rows.get(0).vin);
	}

	@Test
	public void twoComputersEachKeepTheirOwnVIN()
	{
		answered("7E9", ComputerRows.PID_VIN, "490201414142");
		answered("7E8", ComputerRows.PID_VIN, "4902014C4743");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertEquals("both computers", 2, rows.size());
		assertTrue("the engine is first", rows.get(0).isEngine());
		assertEquals("engine VIN", "4C4743", rows.get(0).vin);
		assertEquals("the other computer's own VIN", "414142", rows.get(1).vin);
		assertEquals("and its own name", "Computer 7E9", rows.get(1).name);
	}

	@Test
	public void theCalibrationIdIsKeptApartToo()
	{
		answered("7E8", ComputerRows.PID_CALIBRATION, "490401014C47");
		answered("7E9", ComputerRows.PID_CALIBRATION, "490401014141");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertEquals("engine calibration", "014C47", rows.get(0).calibration);
		assertEquals("the other one's", "014141", rows.get(1).calibration);
	}

	@Test
	public void theLampOfEachComputerIsShown()
	{
		answered("7E8", ComputerRows.PID_VIN, "4902014C4743");
		answered("7E9", ComputerRows.PID_VIN, "490201414142");
		ObdProt.setAnswerAddress("7E9");
		prot.setService(ObdProt.OBD_SVC_DATA);
		prot.handleTelegram("410183000000".toCharArray());
		prot.setService(ObdProt.OBD_SVC_VEH_INFO);
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertNotNull("the other computer's lamp", rows.get(1).lamp);
		assertTrue("its lamp is on", rows.get(1).lamp.lampOn);
		assertEquals("and it has three codes", 3, rows.get(1).lamp.codeCount);
	}
}
