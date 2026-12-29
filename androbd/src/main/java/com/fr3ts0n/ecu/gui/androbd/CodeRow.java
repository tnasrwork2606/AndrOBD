/*
 * Yaris Monitor - the fault code row, with the computer which reported the code
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.prot.obd.ObdProt;

/**
 * His K5 review, item 10: the fault codes of both computers are listed, and the row
 * says which computer reported each one. The computer goes in front of the code in
 * the code column: the page keeps its three columns, and the way it binds them does
 * not change.
 */
final class CodeRow
{
	private CodeRow()
	{
	}

	/**
	 * @param item the code as it was reported
	 * @return the text of the code column: the computer, then the code, or the code
	 *         alone when the answer carried no address
	 */
	static String codeText(EcuCodeItem item)
	{
		if (item == null)
		{
			return "";
		}
		String code = String.valueOf(item.get(EcuCodeItem.FID_CODE));
		String computer = ObdProt.computerOfCode(item);
		return computer.length() == 0 ? code : computer + " " + code;
	}
}
