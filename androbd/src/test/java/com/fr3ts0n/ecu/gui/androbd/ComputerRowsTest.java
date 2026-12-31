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
		assertEquals("with its VIN", "LGC", rows.get(0).vin);
	}

	/**
	 * His point 3 after b14: the VIN was gone on the Vehicle Info page of a one-computer
	 * car. The tables in pids.csv keep the item count at offset 0 and the VIN at offset 1,
	 * seventeen characters long, so the protocol must hand the count to the parse; the
	 * page drops it for the text it shows.
	 */
	@Test
	public void aCanVinKeepsAllSeventeenCharacters()
	{
		String vin = "WVWZZZ1JZXW000001";
		StringBuilder hex = new StringBuilder("490201");
		for (int i = 0; i < vin.length(); i++)
		{
			hex.append(String.format(java.util.Locale.US, "%02X", Integer.valueOf(vin.charAt(i))));
		}
		answered("7E8", ComputerRows.PID_VIN, hex.toString());

		assertEquals("the payload keeps the item count", "01" + hex.substring(6),
			ObdProt.getVehicleInfo("7E8", ComputerRows.PID_VIN));
		assertEquals("and the page shows the whole VIN", vin,
			ComputerRows.rows().get(0).vin);


	}

	@Test
	public void twoComputersEachKeepTheirOwnVIN()
	{
		answered("7E9", ComputerRows.PID_VIN, "490201414142");
		answered("7E8", ComputerRows.PID_VIN, "4902014C4743");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertEquals("both computers", 2, rows.size());
		assertTrue("the engine is first", rows.get(0).isEngine());
		assertEquals("engine VIN", "LGC", rows.get(0).vin);
		assertEquals("the other computer's own VIN", "AAB", rows.get(1).vin);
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

	/**
	 * His K5 review, item 8: an answer stored without an address and the engine
	 * address are one computer, so a one-computer car never gets the two-computer
	 * page on its second opening.
	 */
	@Test
	public void anAnswerWithoutAnAddressIsTheSameComputerAsTheEngine()
	{
		// the VIN arrived before the address was known, and the detection found 7E8
		ObdProt.setAnswerAddress("");
		prot.handleTelegram("4902014C4743".toCharArray());

		java.util.Set<Integer> detected = new java.util.HashSet<Integer>();
		detected.add(Integer.valueOf(0x7E8));
		List<ComputerRows.Row> rows = ComputerRows.rows(detected);

		assertEquals("one computer, one row", 1, rows.size());
		assertEquals("named as the engine", "Engine (7E8)", rows.get(0).name);
		assertEquals("and the value it read is still shown", "LGC", rows.get(0).vin);
		assertTrue("so the page of today is kept", !VidComputers.several(rows));
	}

	@Test
	public void twoRealComputersAreStillTwo()
	{
		ObdProt.setAnswerAddress("");
		prot.handleTelegram("4902014C4743".toCharArray());
		answered("7E9", ComputerRows.PID_VIN, "490201414142");

		java.util.Set<Integer> detected = new java.util.HashSet<Integer>();
		detected.add(Integer.valueOf(0x7E8));
		detected.add(Integer.valueOf(0x7E9));
		/* His review of 1383992a, point 2: an answer without an address is the engine's
		   only while the filter lets the engine through; then the two are one computer
		   (his K5 item 8). Without a filter the same answer belongs to no computer and
		   is shown without a computer name - that is RefusedFilterPageTest. */
		List<ComputerRows.Row> rows = ComputerRows.rows(detected, true);

		assertEquals("two computers", 2, rows.size());
		assertTrue("and the two-computer page is used", VidComputers.several(rows));
	}

	/**
	 * His K5 review, item 9: the VIN and the calibration ID are ASCII on the wire and
	 * arrived as hex, so the page showed "57424131" instead of "WBA1".
	 */
	@Test
	public void theVinIsShownAsTheTextItIs()
	{
		answered("7E8", ComputerRows.PID_VIN, "490201574241");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertEquals("the VIN as text, not 574241", "WBA", rows.get(0).vin);
	}

	@Test
	public void anItemWhichIsNotTextIsShownAsItArrived()
	{
		// the calibration ID of this car is not printable text: it stays as it came
		answered("7E8", ComputerRows.PID_CALIBRATION, "490401014C47");
		List<ComputerRows.Row> rows = ComputerRows.rows();
		assertEquals("left alone", "014C47", rows.get(0).calibration);
	}


	/**
	 * His C after b14: the calibration ID of his Honda showed as
	 * 33373830352D524E302D4B3933300000, which is "37805-RN0-K930" and two 00 bytes at the
	 * end. The car pads its answer, and the padding is not part of the text. The VIN is
	 * padded the same way.
	 */
	@Test
	public void thePaddingIsNotPartOfTheText()
	{
		String calId = "37805-RN0-K930";
		StringBuilder hex = new StringBuilder("490401");
		for (int i = 0; i < calId.length(); i++)
		{
			hex.append(String.format(java.util.Locale.US, "%02X", Integer.valueOf(calId.charAt(i))));
		}
		hex.append("0000");
		answered("7E8", ComputerRows.PID_CALIBRATION, hex.toString());
		assertEquals("the calibration ID reads as text, without its padding", calId,
			ComputerRows.rows().get(0).calibration);

		String vin = "WVWZZZ1JZXW000001";
		StringBuilder vinHex = new StringBuilder("490201");
		for (int i = 0; i < vin.length(); i++)
		{
			vinHex.append(String.format(java.util.Locale.US, "%02X", Integer.valueOf(vin.charAt(i))));
		}
		vinHex.append("00");
		answered("7E8", ComputerRows.PID_VIN, vinHex.toString());
		assertEquals("and the VIN too", vin, ComputerRows.rows().get(0).vin);
	}
}
