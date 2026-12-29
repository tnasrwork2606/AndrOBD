/*
 * Yaris Monitor - when a receive filter command may be sent at all
 * Part of a fork of AndrOBD, GPL-2.0-or-later, original credits kept.
 */

package com.fr3ts0n.ecu.gui.androbd;

/**
 * His K5 review, blocker 2: b13 sent no ATH0 and no ATCRA on the Yaris or on the
 * BMW, and the pushed build sent both, because the computer choice was applied
 * even when there was only one computer. A filter is only ever needed when there
 * are two computers to tell apart, and only a CAN bus can be filtered this way:
 * a K-line adapter takes no such command.
 */
final class EcuFilter
{
	private EcuFilter()
	{
	}

	/**
	 * @param computers how many computers the detection found
	 * @param can true when the adapter is talking to a CAN bus
	 * @return true when a filter command may be sent, false when nothing at all may
	 *         be sent and the connection stays exactly as it was in b13
	 */
	static boolean maySend(int computers, boolean can)
	{
		return can && computers > 1;
	}
}
