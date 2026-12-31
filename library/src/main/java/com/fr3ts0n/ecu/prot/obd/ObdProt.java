/**
 * (C) Copyright 2015 by fr3ts0n <erwin.scheuch-heilig@gmx.at>
 * <p>
 * This program is free software; you can redistribute it and/or
 * modify it under the terms of the GNU General Public License as
 * published by the Free Software Foundation; either version 2 of
 * the License, or (at your option) any later version.
 * <p>
 * This program is distributed in the hope that it will be useful,
 * but WITHOUT ANY WARRANTY; without even the implied warranty of
 * MERCHANTABILITY or FITNESS FOR A PARTICULAR PURPOSE.  See the
 * GNU General Public License for more details.
 * <p>
 * You should have received a copy of the GNU General Public License
 * along with this program; if not, write to the Free Software
 * Foundation, Inc., 59 Temple Place, Suite 330, Boston,
 * MA 02111-1307 USA
 */

package com.fr3ts0n.ecu.prot.obd;

import com.fr3ts0n.ecu.Conversion;
import com.fr3ts0n.ecu.EcuCodeItem;
import com.fr3ts0n.ecu.EcuCodeList;
import com.fr3ts0n.ecu.EcuConversions;
import com.fr3ts0n.ecu.EcuDataItem;
import com.fr3ts0n.ecu.EcuDataItems;
import com.fr3ts0n.ecu.EcuDataPv;
import com.fr3ts0n.ecu.ObdCodeItem;
import com.fr3ts0n.ecu.ObdPid;
import com.fr3ts0n.prot.ProtoHeader;
import com.fr3ts0n.prot.TelegramListener;
import com.fr3ts0n.prot.TelegramWriter;
import com.fr3ts0n.pvs.PvChangeEvent;
import com.fr3ts0n.pvs.PvList;

import java.beans.PropertyChangeEvent;
import java.util.Arrays;
import java.util.Collections;
import java.util.HashMap;
import java.util.Stack;
import java.util.TreeSet;
import java.util.Vector;

/**
 * OBD communication protocol layer
 *
 * The OBD protocol supports services which serve multiple PID's
 * A request of PID which is a multiple of 0x20 (0x00,0x20...0xE0) for each
 * service returns a bitmask of the next 32 PIDs which are suppoted by the vehicle
 * @author erwin
 */
public class ObdProt extends ProtoHeader
        implements TelegramListener, TelegramWriter
{
    public static final int OBD_SVC_NONE = 0x00;
    public static final int OBD_SVC_DATA = 0x01;
    public static final int OBD_SVC_FREEZEFRAME = 0x02;
    public static final int OBD_SVC_READ_CODES = 0x03;
    public static final int OBD_SVC_CLEAR_CODES = 0x04;
    public static final int OBD_SVC_O2_RESULT = 0x05;
    public static final int OBD_SVC_MON_RESULT = 0x06;
    public static final int OBD_SVC_PENDINGCODES = 0x07;
    public static final int OBD_SVC_CTRL_MODE = 0x08;
    public static final int OBD_SVC_VEH_INFO = 0x09;

    /** true when the adapter reported a CAN protocol on this connection */
    private static volatile boolean canProtocol;

    /** @param can true when the adapter reported a CAN protocol */
    public static void setCanProtocol(boolean can)
    {
        canProtocol = can;
    }

    /** @return true when the adapter reported a CAN protocol on this connection */
    public static boolean isCanProtocol()
    {
        return canProtocol;
    }

    /** the computer which sent the answer being parsed, null on a K-line answer */
    private static volatile String answerAddress;

    /** @param address the computer which sent the answer now being parsed */
    public static void setAnswerAddress(String address)
    {
        answerAddress = address;
    }

    /** @return the computer which sent the answer now being parsed, null on K-line */
    public static String getAnswerAddress()
    {
        return answerAddress;
    }

    /**
     * His K5: with two computers on the bus both answer the vehicle info requests,
     * and one answer must not overwrite the other. The payload of every answer is
     * kept per computer, the engine's first.
     */
    private static final java.util.Map<String, java.util.Map<Integer, String>> vehicleInfo =
        new java.util.LinkedHashMap<>();

    /** the lamp and the number of codes one computer reported */
    public static final class LampReport
    {
        /** the computer which reported it */
        public final String address;
        /** true when its lamp is on */
        public final boolean lampOn;
        /** the number of codes it reported */
        public final int codeCount;

        public LampReport(String address, boolean lampOn, int codeCount)
        {
            this.address = address;
            this.lampOn = lampOn;
            this.codeCount = codeCount;
        }

        /** @return true when this is the engine computer */
        public boolean isEngine()
        {
            return isEngineAddress(address);
        }
    }

    /** the last lamp report of each computer, engine first */
    private static final java.util.Map<String, LampReport> lampReports =
        new java.util.LinkedHashMap<>();

    /**
     * The engine computer is the one the live data comes from: 7E8 on 11 bit,
     * 18DAF110 on 29 bit. When neither is there, the first computer which
     * answered is taken as the engine, so there is always a list to show.
     *
     * @param address the address of a computer
     * @return true when this address is the engine computer
     */
    public static boolean isEngineAddress(String address)
    {
        if (address == null)
        {
            // a K-line answer is the engine's: there is only one computer on it
            return true;
        }
        String text = address.toUpperCase(java.util.Locale.US);
        if ("7E8".equals(text) || "18DAF110".equals(text))
        {
            return true;
        }
        java.util.Set<String> known = vehicleInfo.keySet();
        if (known.isEmpty())
        {
            known = lampReports.keySet();
        }
        if (known.isEmpty())
        {
            return false;
        }
        // an engine address which is really there wins over the fallback
        for (String one : known)
        {
            if (one != null && ("7E8".equalsIgnoreCase(one) || "18DAF110".equalsIgnoreCase(one)))
            {
                return false;
            }
        }
        // no engine address seen: the first one which answered carries the engine
        for (String one : known)
        {
            if (one != null && !one.isEmpty())
            {
                return one.equalsIgnoreCase(text);
            }
        }
        return false;
    }

    /**
     * @param address the computer, "" for a K-line answer
     * @param pid the vehicle info PID
     * @return the last payload this computer sent for that PID, or null
     */
    public static String getVehicleInfo(String address, int pid)
    {
        java.util.Map<Integer, String> ofComputer = vehicleInfo.get(key(address));
        return ofComputer == null ? null : ofComputer.get(Integer.valueOf(pid));
    }

    /**
     * @return the computers which answered a vehicle info request, engine first
     */
    public static java.util.List<String> getVehicleInfoAddresses()
    {
        java.util.List<String> out = new java.util.ArrayList<>(vehicleInfo.keySet());
        java.util.Collections.sort(out, new java.util.Comparator<String>()
        {
            @Override
            public int compare(String one, String other)
            {
                boolean first = isEngineAddress(one);
                boolean second = isEngineAddress(other);
                if (first != second)
                {
                    return first ? -1 : 1;
                }
                return String.valueOf(one).compareTo(String.valueOf(other));
            }
        });
        return out;
    }

    /**
     * @return the lamp report of every computer which sent one, engine first
     */
    public static java.util.List<LampReport> getLampReports()
    {
        java.util.List<LampReport> out = new java.util.ArrayList<>(lampReports.values());
        java.util.Collections.sort(out, new java.util.Comparator<LampReport>()
        {
            @Override
            public int compare(LampReport one, LampReport other)
            {
                if (one.isEngine() != other.isEngine())
                {
                    return one.isEngine() ? -1 : 1;
                }
                return String.valueOf(one.address).compareTo(String.valueOf(other.address));
            }
        });
        return out;
    }

    /**
     * @return the lamp report of the engine computer, or null when it sent none
     */
    public static LampReport getEngineLamp()
    {
        for (LampReport one : getLampReports())
        {
            if (one.isEngine())
            {
                return one;
            }
        }
        return null;
    }

    private static String key(String address)
    {
        return address == null ? "" : address.toUpperCase(java.util.Locale.US);
    }

    /** which computer reported each fault code row, by the row itself */
    private static final java.util.Map<EcuCodeItem, String> codeComputers =
        new java.util.IdentityHashMap<>();

    /**
     * @param code the row in {@link #tCodes}
     * @return the computer which reported it, empty when it is not known
     */
    public static String computerOfCode(EcuCodeItem code)
    {
        String name = code == null ? null : codeComputers.get(code);
        return name == null ? "" : name;
    }

    /**
     * @param address the computer which answered, may be null
     * @return how the fault code page names that computer: the engine by its name,
     *         the others by their address
     */
    public static String codeComputer(String address)
    {
        String one = key(address);
        if (one.length() == 0)
        {
            return "";
        }
        return isEngineAddress(one) ? "Engine" : one;
    }

    /**
     * @param address the computer which answered, may be null
     * @param code the fault code it reported
     * @return the key of that code in the list, so two computers reporting the same
     *         code keep a row each
     */
    private static Integer codeKey(String address, int code)
    {
        int computer = 0;
        try
        {
            computer = Integer.parseInt(key(address), 16);
        }
        catch (NumberFormatException ignored)
        {
            // an answer with no address: the code keeps a row of its own
        }
        return Integer.valueOf((computer << 16) | (code & 0xFFFF));
    }

    /**
     * His point 8 after b14: the rows of these PIDs in pids.csv put the item count at offset 0
     * and the value after it, so the count stays in the payload for them and for them only.
     *
     * @param pid the 09 PID
     * @return true when the table expects the count byte in the payload
     */
    /**
     * His point 8 after b14: on CAN the first byte of a 09 answer is the item count, and the
     * table expects it only for the PIDs whose rows start at offset 1. For every other one the
     * count is taken off here, so the values are read from offset 0 as their rows say.
     *
     * @param pid the 09 PID
     * @param payload the answer as the adapter sent it
     * @param can true on a CAN bus, false on the K-line, where there is no count
     * @return the payload the table is read from
     */
    public static String payloadWithoutTheCount(int pid, String payload, boolean can)
    {
        if (!can || payload == null || payload.length() < 2 || countIsPartOfTheRow(pid))
        {
            return payload;
        }
        return payload.substring(2);
    }

    public static boolean countIsPartOfTheRow(int pid)
    {
        return pid == 0x02 || pid == 0x04;
    }

    private static void noteVehicleInfo(int pid, String payload)
    {
        String computer = key(answerAddress);
        java.util.Map<Integer, String> ofComputer = vehicleInfo.get(computer);
        if (ofComputer == null)
        {
            ofComputer = new java.util.LinkedHashMap<>();
            vehicleInfo.put(computer, ofComputer);
        }
        ofComputer.put(Integer.valueOf(pid), payload);
    }

    private static void noteLamp(String address, boolean lampOn, int codeCount)
    {
        lampReports.put(key(address), new LampReport(address, lampOn, codeCount));
    }

    /** forget what the computers said, for a new connection */
    public static void resetAnswerAddresses()
    {
        answerAddress = null;
        vehicleInfo.clear();
        lampReports.clear();
        codeComputers.clear();
    }
    public static final int OBD_SVC_PERMACODES = 0x0A;

    /** negative response ID */
    private static final int OBD_ID_NRC = 0x7F;

    /** perform immediate reset on NRC reception? */
    private boolean isResetOnNrc()
    {
        return resetOnNrc;
    }

    /** Set protocol parameter
     * @param resetOnNrc  perform immediate reset on NRC reception?
     */
    public void setResetOnNrc(boolean resetOnNrc)
    {
        log.info(String.format("Reset on NRC = %b", resetOnNrc));
        this.resetOnNrc = resetOnNrc;
    }

    /** the command which was repeated, and how often, so 0x21 and 0x78 cannot loop */
    private String repeatedCommand;
    private int repeatedCount;

    /** the PIDs this connection's car refused, with when they may be asked again */
    private static final RefusedPids refusedPids = new RefusedPids();

    /** whether the car answers at all, which it does not before the engine starts */
    private static final CarReadiness carReady = new CarReadiness();

    /** @return true when the car answers, false while it is not ready */
    public static boolean isCarReady()
    {
        return carReady.isReady();
    }

    /** @return the state of the car's readiness, for the protocol's own use */
    public static CarReadiness readiness()
    {
        return carReady;
    }


    /** @return the refused PIDs of this connection */
    public static RefusedPids refusedPids()
    {
        return refusedPids;
    }

    /** negative response codes */
    public enum NRC
    {
	    GR(0x10, "General reject",DISP.ERROR, REACT.RESET),
        SNS(0x11, "Service 0x%02X not supported", DISP.ERROR, REACT.CANCEL),
        SFNS(0x12, "Sub-Function not supported (SVC:0x%02X)", DISP.NOTIFY, REACT.SKIP),
        IMLOIF(0x13, "Incorrect message length or invalid format", DISP.NOTIFY, REACT.SKIP),
        RTL(0x14, "Response too long", DISP.NOTIFY, REACT.SKIP),
        BRR(0x21, "Busy repeat request", DISP.NOTIFY, REACT.REPEAT),
        CNC(0x22, "Conditions not correct (SVC:0x%02X)", DISP.ERROR, REACT.CANCEL),
        RSE(0x24, "Request sequence error", DISP.ERROR, REACT.CANCEL),
        NRFSC(0x25, "No response from sub-net component", DISP.ERROR, REACT.RESET),
        FPEORA(0x26, "Failure prevents execution of requested action", DISP.ERROR, REACT.CANCEL),
        ROOR(0x31, "Request out of range (SVC:0x%02X)", DISP.NOTIFY, REACT.SKIP),
        SAD(0x33, "Security access denied", DISP.ERROR, REACT.CANCEL),
        IK(0x35, "Invalid key", DISP.ERROR, REACT.RESET),
        ENOA(0x36, "Exceeded number of attempts", DISP.ERROR, REACT.RESET),
        RTDNE(0x37, "Required time delay not expired", DISP.NOTIFY, REACT.REPEAT),
        UDNA(0x70, "Upload/Download not accepted", DISP.ERROR, REACT.CANCEL),
        TDS(0x71, "Transfer data suspended", DISP.NOTIFY, REACT.REPEAT),
        GPF(0x72, "General programming failure", DISP.ERROR, REACT.CANCEL),
        WBSC(0x73, "Wrong Block Sequence Counter", DISP.ERROR, REACT.CANCEL),
        RCRRP(0x78, "Request correctly received  but response is pending", DISP.NOTIFY, REACT.IGNORE),
        SFNSIAS(0x7E, "Sub-Function not supported in active session (SVC:0x%02X)", DISP.NOTIFY, REACT.SKIP),
        SNSIAS(0x7F, "Service 0x%02X not supported in active session", DISP.ERROR, REACT.CANCEL);
    
        /** NRC display classifiers */
        public enum DISP
        {
            HIDE,       /**< Do NOT display error */
            NOTIFY,     /**< Display notification (w/o confirmation) */
            WARN,       /**< Display warning (w/ confirmation) */
            ERROR       /**< Display error (w/ confirmation) */
        }
    
        /** NRC immediate protocol reaction classifiers */
        public enum REACT
        {
            IGNORE,     /**< Ignore NRC */
            SKIP,       /**< Skip last command */
            REPEAT,     /**< Repeat last command */
            CANCEL,     /**< Cancel command sequence / loop */
            RESET       /**< Reset adapter */
        }
    
        public final int code;
        public final String description;
        public final DISP disp;
        public final REACT react;

        NRC(int _code, String _description, DISP _DISPClass, REACT _REACTClass)
        {
            code = _code;
            description = _description;
            disp = _DISPClass;
            react = _REACTClass;
        }
    
        /**
         * Get NRC with specified ID (NRC-code)
         * @param id ID (NRC-code) to search
         * @return specified NRC, or null if not found
         */
        static NRC get(int id)
        {
            NRC result = null;
            for (NRC nrc : values())
            {
                if (nrc.code == id)
                {
                    result = nrc;
                    break;
                }
            }
            return result;
        }

        /** return String representative */
        public String toString(int service)
        {
            return String.format("(NRC:0x%02X) %s", code, String.format(description, service));
        }
    }

    /** property name "number of codes" */
    public static final String PROP_NUM_CODES = "numCodes";
    public static final String PROP_NRC = "NRC";

    /**
     * His point 1 after b14: a live request was refused for one PID. The app writes one
     * line for it in the stall log, and shows no dialog.
     */
    public static final String PROP_PID_REFUSED = "pidRefused";

    /**
     * His point 1 after b14: the car is not ready before the engine starts, or it is
     * ready again. The app shows "Connected. Start the engine" and writes one line in
     * the stall log for each change, not for each refusal.
     */
    public static final String PROP_CAR_READY = "carReady";

    /**
     * His battery rule: ten minutes with no good answer and the app stops asking and
     * closes the connection, so a phone left connected does not keep the car awake.
     */
    public static final String PROP_CAR_GIVEN_UP = "carGivenUp";

    // current supported PID
    private static int currSupportedPid = 0;
    static boolean pidsWrapped = false;

    /**
     * His K5: with two computers the same questions are asked to each of them in
     * turn, so the list of PIDs runs from the beginning again for the next one.
     */
    static void restartPidRun()
    {
        synchronized (PID_LOCK)
        {
            currSupportedPid = 0;
        }
        pidsWrapped = false;
    }

    /**
     * His K5 review, item 4: each computer is asked the whole list, starting with
     * the question which tells what it supports. The list the last computer
     * answered was kept, so the next computer was asked only what was left of it
     * and the vehicle info of the second computer was one PID at most.
     */
    static void restartPidRunForComputer()
    {
        synchronized (PID_LOCK)
        {
            currSupportedPid = 0;
            pidSupported.clear();
            fallbackPids = new Vector<ObdPid>();
        }
        pidsWrapped = false;
        lastSupportedRequestMs = 0L;
    }

    /** content of last sent message */
    static String lastTxMsg = "";
    /** content of last received message */
    static String lastRxMsg = "";
    /** Holds value of property service. */
    int service = OBD_SVC_NONE;
    /** service of last incoming message */
    private int msgService = OBD_SVC_NONE;

    /** List of PIDs supported by the vehicle */
    private static final Vector<ObdPid> pidSupported = new Vector<ObdPid>();

    /** positive response fields */
    private static final int ID_OBD_SVC = 0;
    private static final int ID_OBD_PID = 1;
    private static final int ID_OBD_FRAMEID = 2;

    /** negative response fields */
    public static final int ID_NR_ID = 0;
    private static final int ID_NR_SVC = 1;
    private static final int ID_NR_CODE = 2;

    /**
     * Negative response parameters
     * List of telegram parameters in order of appearance
     */
    private static final int[][] NR_PARAMETERS =
    /*  START,  LEN,     PARAM-TYPE     // REMARKS */
    /* ------------------------------------------- */
	{{0, 2, PT_HEX},     // ID_NR_ID
	 {2, 2, PT_HEX},     // ID_NR_SVC
	 {4, 2, PT_HEX},     // ID_NR_CODE
	};

    /**
     * List of telegram parameters in order of appearance
     */
    private static final int[][] SVC_PARAMETERS =
    /*  START,  LEN,     PARAM-TYPE     // REMARKS */
    /* ------------------------------------------- */
	{{0, 2, PT_HEX},     // ID_OBD_SVC
	};

    /**
     * List of telegram parameters in order of appearance
     */
    private static final int[][] OBD_PARAMETERS =
    /*  START,  LEN,     PARAM-TYPE     // REMARKS */
    /* ------------------------------------------- */
	{{0, 2, PT_HEX},     // ID_OBD_SVC
	 {2, 2, PT_HEX},     // ID_OBD_PID
	};

    /**
     * List of telegram parameters in order of appearance
     */
    private static final int[][] FRZFRM_PARAMETERS =
    /*  START,  LEN,     PARAM-TYPE     // REMARKS */
    /* ------------------------------------------- */
	{{0, 2, PT_HEX},     // ID_OBD_SVC
	 {2, 2, PT_HEX},     // ID_OBD_PID
	 {4, 2, PT_HEX},     // ID_OBD_FRAMEID
	};

    private static final int ID_NUM_CODES = 0;
    public static final int ID_MSK_CODES = 1;
    /**
     * List of telegram parameters in order of appearance
     */
    private static final int[][] NUMCODE_PARAMETERS =
    /*  START,  LEN,     PARAM-TYPE     // REMARKS */
    /* ------------------------------------------- */
	{{4, 2, PT_HEX},     // ID_NUM_CODES
	 {6, 6, PT_HEX},     // ID_MSK_CODES
	};

    private static final String[] OBD_DESCRIPTORS =
	{
		"OBD Service",
		"OBD PID",
	};

    /** new style data items */
    public static final EcuDataItems dataItems = new EcuDataItems();

    /**
     * optional listener which is notified about freshly received data of a PID
     */
    public interface PidDataListener
    {
        /**
         * @param service service which answered: 01 for live data, 02 for freeze frame
         * @param pid PID which has just been received
         * @param timestampMs time the response arrived
         */
        void onPidData(int service, int pid, long timestampMs);
    }

    private static volatile PidDataListener pidDataListener = null;

    /**
     * register a listener for freshly received PID data
     *
     * @param listener listener to notify, or null to remove
     */
    public static void setPidDataListener(PidDataListener listener)
    {
        pidDataListener = listener;
    }

    /** OBD data items */
    public static PvList PidPvs = new PvList();
    /** OBD vehicle identification items */
    public static PvList VidPvs = new PvList();
    /** current fault codes */
    public static PvList tCodes = new PvList();
    /** list of known fault codes */
    private static final EcuCodeList knownCodes = EcuConversions.codeList;
    /** stack of ELM commands to be sent */
    static final Stack<String> cmdStack = new Stack<String>();
    /** freeze frame ID to request */
    private int freezeFrame_Id = 0;
    /** perform reset on NRC reception */
    private boolean resetOnNrc = false;

    /** Creates a new instance of ObdProt */
    ObdProt()
    {
        paddingChr = '0';
        // prepare PID PV list
        PidPvs.put(0, new EcuDataPv());
        VidPvs.put(0, new EcuDataPv());
        tCodes.put(0, new ObdCodeItem(0, "No trouble codes set"));
    }

    /**
     * set Freeze frame id to be requested
     * @param freezeFrame_Id ID of freeze frame to be requested
     */
    /** @return the freeze frame the page is asking for */
    public int getFreezeFrame_Id()
    {
        return freezeFrame_Id;
    }

    public void setFreezeFrame_Id(int freezeFrame_Id)
    {
        log.info(String.format("FreezeFrame ID: %d", freezeFrame_Id));
        this.freezeFrame_Id = freezeFrame_Id;
        setService(OBD_SVC_FREEZEFRAME, true);
    }

    /**
     * list of parameters for specific protocol
     * @return complete set of protocol parameters
     */
    public int[][] getTelegramParams()
    {
        return (getTelegramParams(msgService));
    }

    /**
     * list of parameters for specific protocol
     * @param service Service which this header is requested for
     * @return complete set of protocol parameters
     */
    private int[][] getTelegramParams(int service)
    {
        int fldMap[][];
        switch (service)
        {
            // negative response
            case OBD_ID_NRC:
                fldMap = NR_PARAMETERS;
                break;

            case OBD_SVC_FREEZEFRAME:
                fldMap = FRZFRM_PARAMETERS;
                break;

            case OBD_SVC_READ_CODES:
            case OBD_SVC_PENDINGCODES:
            case OBD_SVC_PERMACODES:
            case OBD_SVC_CLEAR_CODES:
                fldMap = SVC_PARAMETERS;
                break;

            default:
                fldMap = OBD_PARAMETERS;
        }
        return (fldMap);
    }


    /**
     * return message footer for protocol payload
     * @return buffer of message footer
     */
    public char[] getFooter()
    {
        return (emptyBuffer);
    }

    /**
     * create a new telegram header for selected payload data buffer
     * inclunding setting all ID's, sizes and validity issues
     * @param buffer buffer of payload data
     * @return buffer of new telegram header
     */
    protected char[] getNewHeader(char[] buffer)
    {
        return (getNewHeader(buffer, OBD_SVC_DATA, Integer.valueOf(0)));
    }

    /**
     * create a new telegram header inclunding setting all ID's, sizes and
     * validity issues
     * @param buffer buffer of payload data
     * @param type type of telegram content
     * @param id identifier for telegram (may be null)
     * @return buffer of new telegram header
     */
    @SuppressWarnings("fallthrough")
    protected char[] getNewHeader(char[] buffer, int type, Object id)
    {
        int[][] fldMap = getTelegramParams(type);
        char[] header = createEmptyBuffer(fldMap, '0');
        setParamValue(ID_OBD_SVC, fldMap, header, Integer.valueOf(type));
        switch (type)
        {
            // these commands do not require parametrs
            case OBD_SVC_READ_CODES:
            case OBD_SVC_PENDINGCODES:
            case OBD_SVC_PERMACODES:
            case OBD_SVC_CLEAR_CODES:
                break;

            // freezeframes require additional frame id
            case OBD_SVC_FREEZEFRAME:
                setParamValue(ID_OBD_FRAMEID, fldMap, header, freezeFrame_Id);
                // NO break here

                // all other commands require PID to be set
            default:
                setParamValue(ID_OBD_PID, fldMap, header, id);
        }
        return (header);
    }

    /**
     * list of parameter descriptions for specific protocol
     * @return complete set of protocol parameter description strings
     */
    protected String[] getParamDescriptors()
    {
        return (OBD_DESCRIPTORS);
    }

    /**
     * prepare process variables for each PID
     * @param pvList list of process vars
     */
    private void preparePidPvs(int obdService, PvList pvList)
    {
        // work on a copy, so the listeners below are told without the lock held
        ObdPid[] supported;
        synchronized (PID_LOCK)
        {
            supported = pidSupported.toArray(new ObdPid[pidSupported.size()]);
        }

        HashMap<String, EcuDataPv> newList = new HashMap<String, EcuDataPv>();
        for (ObdPid currPid : supported)
        {
            Vector<EcuDataItem> items = dataItems.getPidDataItems(obdService, currPid.intValue());
            // if no items defined, create dummy item
            if (items == null)
            {
                log.warning(String.format("unknown PID %02X", currPid.intValue()));

                // create new dummy item / OneToOne conversion
                Conversion[] dummyCnvs = {EcuConversions.dfltCnv, EcuConversions.dfltCnv};
                EcuDataItem newItem = new EcuDataItem(currPid.intValue(), 0, 0, 0, 32, 0xFFFFFFFF, dummyCnvs,
                                                      "%#08x", null, null, 0,
                                                      String.format("PID %02X", currPid.intValue()),
                                                      String.format("PID_%02X", currPid.intValue())
                                                     );
                dataItems.appendItemToService(obdService, newItem);

                // re-load data items for this PID
                items = dataItems.getPidDataItems(obdService, currPid.intValue());
            }
            // loop through all items found ...
            for (EcuDataItem pidPv : items)
            {
                if (pidPv != null)
                {
                    newList.put(pidPv.toString(), pidPv.pv);
                }
            }
        }
        pvList.putAll(newList, PvChangeEvent.PV_ADDED, false);
    }

    /**
     * mark all PIDs supported by the vehicle
     * @param start Start PID (multiple of 0x20) to process bitmask for
     * @param bitmask 32-Bit bitmask which indicates support for the next 32 PIDs
     */
    private void markSupportedPids(int obdService, int start, long bitmask,
                                   PvList pvList)
    {
        // the answer is also kept per computer: it is the car's fingerprint
        String computer = answerAddress != null ? answerAddress
                                                : SupportedPids.getLastAddress();
        SupportedPids.note(start, computer, bitmask);
        boolean complete;
        synchronized (PID_LOCK)
        {
            currSupportedPid = 0;

            // Clear PID list on initial bitmask (offset 0)
            if (start == 0)
            {
                pidSupported.clear();
            }

            // loop through bits and mark corresponding PIDs as supported
            for (int i = 0; i < 0x1F; i++)
            {
                if ((bitmask & (0x80000000L >> i)) != 0)
                {
                    pidSupported.add(new ObdPid(i + start + 1));
                }
            }

            log.fine(Long.toHexString(bitmask).toUpperCase()
                         + "(" + Long.toHexString(start) + "):"
                         + pidSupported);

            complete = (bitmask & 1) == 0;
            if (complete)
            {
                // the car has answered: the ask timer starts over next time
                lastSupportedRequestMs = 0L;
            }
            // if next block may be requested
            if (!complete)
            {
                // request next block
                cmdStack.add(String.format("%02X%02X", obdService, start + 0x20));
            }
        }
        if (complete)
        {
            // setup PID PVs, without the lock: the listeners may look at the
            // lists while they are being built
            preparePidPvs(obdService, pvList);
        }
    }

    /** Holds value of property numCodes. */
    private int numCodes;

    /** the fault lamp of the last PID 01 answer */
    private volatile boolean lampOn;
    /** the number of stored codes of the last PID 01 answer */
    private volatile int lampCodes;

    /**
     * Yaris Monitor: remember the lamp and the code count of a PID 01 answer.
     *
     * @param on the lamp bit of the answer
     * @param codes the number of codes the answer carries
     */
    private void noteLamp(boolean on, int codes)
    {
        lampOn = on;
        lampCodes = codes;
    }

    /** @return true when the last PID 01 answer said the lamp is on */
    public boolean isLampOn()
    {
        return lampOn;
    }

    /** @return the number of codes the last PID 01 answer carried */
    public int getLampCodes()
    {
        return lampCodes;
    }

    /**
     * One lock for the supported list, the wanted codes and everyone who reads
     * either of them. The protocol thread and the screens take the same lock, so
     * a list can never be read while it is being filled.
     */
    private static final Object PID_LOCK = new Object();

    /**
     * The PID codes the app wants to poll, empty when everything the car
     * supports is polled. They are kept as a request and matched with the
     * supported list every time a PID is chosen, so a car which reports its
     * PIDs again (or later than the request) still gets them polled.
     */
    private static int[] wantedPidCodes = new int[0];

    /**
     * Set the PID codes to poll for faster data update
     * @param pidCodes the PID codes to set
     */
    public static void setFixedPid(int[] pidCodes)
    {
        TreeSet<Integer> unique = new TreeSet<Integer>();
        if (pidCodes != null)
        {
            for (int code : pidCodes)
            {
                unique.add(Integer.valueOf(code));
            }
        }
        int[] codes = new int[unique.size()];
        int i = 0;
        for (Integer code : unique)
        {
            codes[i++] = code.intValue();
        }
        synchronized (PID_LOCK)
        {
            wantedPidCodes = codes;
            fallbackPids = new Vector<ObdPid>();
        }
    }

    public static void resetFixedPid()
    {
        synchronized (PID_LOCK)
        {
            wantedPidCodes = new int[0];
            fallbackPids = new Vector<ObdPid>();
        }
    }

    /**
     * The PID codes currently wanted, so a caller can extend the list without
     * losing what the user picked.
     *
     * @return the wanted PID codes, empty when the whole supported list is polled
     */
    public static int[] getFixedPidCodes()
    {
        synchronized (PID_LOCK)
        {
            return wantedPidCodes.clone();
        }
    }

    /**
     * stand-in PID objects for the wanted codes, used while the car has not
     * reported which PIDs it supports
     */
    private static Vector<ObdPid> fallbackPids = new Vector<ObdPid>();

    /** when the car was last asked which PIDs it supports */
    private static long lastSupportedRequestMs;

    /**
     * How often a car which does not answer the supported PID request is asked
     * again. Asking on every answer would hammer the adapter in a loop, and
     * never asking again would leave the app without the car's PID list for
     * ever.
     */
    public static final long SUPPORTED_RETRY_MS = 5000L;

    /**
     * @return the PIDs to poll: the wanted ones the car supports, all of them
     *         when nothing specific is wanted, or what the car has when it does
     *         not have the wanted ones
     */
    private static Vector<ObdPid> pidsToPoll()
    {
        if (wantedPidCodes.length == 0)
        {
            return pidSupported;
        }
        Vector<ObdPid> list = new Vector<ObdPid>();
        for (ObdPid pid : pidSupported)
        {
            if (Arrays.binarySearch(wantedPidCodes, pid.intValue()) >= 0)
            {
                list.add(pid);
            }
        }
        if (list.isEmpty() && !pidSupported.isEmpty())
        {
            // the car does not have the wanted PIDs: poll what it has, as before
            return pidSupported;
        }
        return list;
    }

    /**
     * @return the wanted codes as PIDs to poll while the car has not answered
     */
    private static Vector<ObdPid> fallbackPids()
    {
        if (fallbackPids.size() != wantedPidCodes.length)
        {
            fallbackPids = new Vector<ObdPid>();
            for (int code : wantedPidCodes)
            {
                fallbackPids.add(new ObdPid(code));
            }
        }
        return fallbackPids;
    }

    /**
     * get the next available supported PID
     * @return next available supported PID
     */
    Integer getNextSupportedPid()
    {
        Integer result = 0;
        synchronized (PID_LOCK)
        {
            /* get corresponding PID list, matched with what the car supports now */
            Vector<ObdPid> pidsToCheck = pidsToPoll();
            /* his point 1 after b14: a PID the car refused is left out until its time
               comes again, so the rest of the plan goes on without it */
            if (service == OBD_SVC_DATA)
            {
                long nowMs = now();
                Vector<ObdPid> allowed = new Vector<ObdPid>();
                for (ObdPid one : pidsToCheck)
                {
                    if (refusedPids.mayAsk(one.intValue(), nowMs))
                    {
                        allowed.add(one);
                    }
                }
                if (!allowed.isEmpty())
                {
                    pidsToCheck = allowed;
                }
            }
            if (pidsToCheck.isEmpty())
            {
                long now = now();
                if (now - lastSupportedRequestMs >= SUPPORTED_RETRY_MS)
                {
                    /* ask the car which PIDs it supports, but not on every answer */
                    lastSupportedRequestMs = now;
                    return 0;
                }
                if (wantedPidCodes.length == 0)
                {
                    return 0;
                }
                /* the car has not answered: recording continues with the codes
                   which were asked for, as it did before the list was kept */
                pidsToCheck = fallbackPids();
            }
            try
            {
                /* Yaris Monitor: honour poll groups and the TP / TP_B pair, for live
                   data only. Freeze frame keeps the original order. */
                if (service == OBD_SVC_DATA)
                {
                    Integer planned = PollPlanner.choose(pidsToCheck, now());
                    if (planned != null)
                    {
                        pidsWrapped = PollPlanner.wasWrapped();
                        return planned;
                    }
                }
                /* sort by next expected request */
                Collections.sort(pidsToCheck, ObdPid.requestSorter);
                ObdPid pid = pidsToCheck.firstElement();
                /* detect wrap around in PID list */
                pidsWrapped = pid.getNextRequest() != 0;
                /* mark PID as handled */
                pid.setNextRequest(now());
                /* and return first list element */
                result = pid.intValue();
            }
            catch(Exception e)
            {
                /* ignore */
            }

            return result;
        }
    }

    /**
     * handle OBD response telegram
     * @param buffer - telegram buffer
     * @return number of listeners notified
     */
    @Override
    @SuppressWarnings("fallthrough")
    public synchronized int handleTelegram(char[] buffer)
    {
        int result = 0;
        int msgPid;

        if (checkTelegram(buffer))
        {
            try
            {
                msgService = (Integer) getParamValue(ID_OBD_SVC, buffer);
                // check for negative result
                if (msgService == OBD_ID_NRC)
                {
                    // get NR service
                    int svc = (Integer) getParamValue(ID_NR_SVC, buffer);
                    // get NRC code
                    int nrcCode = (Integer) getParamValue(ID_NR_CODE, buffer);
                    // get NRC object
                    NRC nrc = NRC.get(nrcCode);
                    // create NRC error message
                    String error = nrc.toString(svc);
                    // log error
                    log.severe(error);
                    /* His point 1 after b14: a negative answer to a live request for one
                       PID only skips that PID. It never changes the service, never clears
                       a list and never touches a page which is reading, and the app shows
                       no dialog for it: it writes one line in the stall log instead. */
                    int refusedPid = refusedLivePid(svc);
                    /* his point 1 after b14: the car is not ready before the engine
                       starts. A refused 0100, or three different PIDs refused in a row,
                       put it in that state, and only 0100 is asked until it answers. */
                    if (refusedPid == 0)
                    {
                        long nowMs = now();
                        if (carReady.onMaskRefused(nowMs))
                        {
                            firePropertyChange(new PropertyChangeEvent(this, PROP_CAR_READY,
                                Boolean.TRUE, Boolean.FALSE));
                            /* his point 6 after b14: a page which is open follows
                               the state of the car by itself */
                            refreshCodesWaitingLine();
                        }
                        return result;
                    }
                    if (refusedPid >= 0)
                    {
                        long nowMs = now();
                        if (carReady.onPidRefused(refusedPid, nowMs))
                        {
                            firePropertyChange(new PropertyChangeEvent(this, PROP_CAR_READY,
                                Boolean.TRUE, Boolean.FALSE));
                            /* his point 6 after b14: a page which is open follows
                               the state of the car by itself */
                            refreshCodesWaitingLine();
                        }
                        refusedPids.note(refusedPid, nowMs);
                        firePropertyChange(new PropertyChangeEvent(this, PROP_PID_REFUSED,
                            Integer.valueOf(refusedPid),
                            String.format(java.util.Locale.US, "PID %02X refused (NRC %02X), "
                                + "asked again in %d s", Integer.valueOf(refusedPid),
                                Integer.valueOf(nrcCode), Long.valueOf(
                                    (refusedPids.refusals(refusedPid) >= RefusedPids.REFUSALS_BEFORE_LATER
                                        ? RefusedPids.LATER_WAIT_MS : RefusedPids.FIRST_WAIT_MS) / 1000L))));
                        return result;
                    }
                    // notify change listeners
                    firePropertyChange(new PropertyChangeEvent(this, PROP_NRC, nrc, error));
                    /* his point 1 after b14: a negative answer to a page's own request
                       ends only that request; the page goes on with the next one, so the
                       service is not switched off and no list is cleared */
                    if (svc != OBD_SVC_DATA)
                    {
                        return result;
                    }
                    // handle NRC reaction
                    switch(nrc.react)
                    {
                        case RESET:
                            if (isResetOnNrc())
                            {
                                // perform immediate reset because NRC reception
                                reset();
                            } else
                            {
                                // otherwise just switch off any active service
                                setService(OBD_SVC_NONE, true);
                            }
                            break;
    
                        case CANCEL:
                            // switch off any active service
                            setService(OBD_SVC_NONE, true);
                            break;
    
                        case REPEAT:
                            /* His point 1 after b14: 0x21 and 0x78 must not cause an
                               endless repeat. The same command is repeated at most twice,
                               then the request is let go and the plan goes on. */
                            String repeat = lastTxMsg == null ? ""
                                : new String(lastTxMsg).trim();
                            if (repeat.equals(repeatedCommand))
                            {
                                repeatedCount++;
                            }
                            else
                            {
                                repeatedCommand = repeat;
                                repeatedCount = 1;
                            }
                            if (repeatedCount <= 2 && lastTxMsg != null)
                            {
                                sendTelegram(lastTxMsg.toCharArray());
                            }
                            else
                            {
                                repeatedCommand = null;
                                repeatedCount = 0;
                            }
                            break;
                            
                        case SKIP:
                        case IGNORE:
                        default:
                            // Intentionally do noting
                    }
                    // handling finished
                    return result;
                }

                // positive response -> mask service ID
                msgService &= ~0x40;
                // check service of message
                switch (msgService)
                {
                    // OBD Data frame
                    case OBD_SVC_FREEZEFRAME:
                        // his point 7: the car answered, so a frame is there
                        noteFreezeFrameAnswer(true);
                        /* his fix after 0d802bba: the answer carries the frame number
                           (42 PID FRAME DATA), and an answer of another frame than the
                           one he chose has no place on the page */
                        if (!isTheChosenFrame(buffer))
                        {
                            break;
                        }
                        // no break here
                    case OBD_SVC_DATA:
                        msgPid = (Integer) getParamValue(ID_OBD_PID, buffer);
                        /* His point 1 after b14: the car answered, so it is ready again,
                           and the not-ready state and the waiting times of the refused
                           PIDs end here, before the answer is used. His battery rule:
                           any good answer sets the ten minutes back to zero, a page's
                           answer too, so a page left open while the engine runs can
                           never reach the stop. */
                        if (carReady.onGoodAnswer(now()))
                        {
                            refusedPids.clear();
                            firePropertyChange(new PropertyChangeEvent(this, PROP_CAR_READY,
                                Boolean.FALSE, Boolean.TRUE));
                            /* his point 6 after b14: a page which is open follows
                               the state of the car by itself */
                            refreshCodesWaitingLine();
                        }
                        switch (msgPid)
                        {
                            case 0x00:
                            case 0x20:
                            case 0x40:
                            case 0x60:
                            case 0x80:
                            case 0xA0:
                            case 0xC0:
                            case 0xE0:
                                // Check for optional message count byte, find offset to payload
                                int offset = (buffer.length % 4 == 0) ? 4 : 6;
                                // get payload data and mark the indicated supported PIDs
                                long msgPayload = Long.valueOf(new String(buffer, offset, 8), 16);
                                markSupportedPids(msgService, msgPid, msgPayload, PidPvs);
                                break;

                            // OBD number of fault codes
                            case 1:
                                /* Yaris Monitor: the first data byte carries the lamp in
                                   its highest bit and the number of codes in the rest, so
                                   both are read from the answer itself */
                                char[] lampBytes = hexToBytes(String.valueOf(getPayLoad(buffer)));
                                if (lampBytes != null && lampBytes.length > 0)
                                {
                                    int firstByte = lampBytes[0] & 0xFF;
                                    noteLamp((firstByte & 0x80) != 0, firstByte & 0x7F);
                                    // and kept per computer, so the engine's list is
                                    // never overwritten by another one's
                                    noteLamp(answerAddress, (firstByte & 0x80) != 0,
                                             firstByte & 0x7F);
                                }
                                msgPayload = ((Integer) getParamValue(ID_NUM_CODES,
                                                                      NUMCODE_PARAMETERS,
                                                                      buffer)).longValue();
                                setNumCodes(Long.valueOf(msgPayload).intValue());
                                // no break here ...
                            default:
                                long updatePeriod =
                                    dataItems.updateDataItems(msgService,
                                                            msgPid,
                                                            hexToBytes(String.valueOf(
                                                                    getPayLoad(buffer))));
                                if (msgService == OBD_SVC_DATA)
                                {
                                    // a live data answer proves the adapter is set up
                                    noteLiveDataAnswer();
                                }
                                /* Yaris Monitor: report fresh data with its arrival time and
                                   the service it belongs to, because a freeze frame answer
                                   is not a live reading */
                                PidDataListener dataListener = pidDataListener;
                                if (dataListener != null)
                                {
                                    dataListener.onPidData(msgService, msgPid,
                                                           System.currentTimeMillis());
                                }
                                /* Update expected request timestamp for PID */
                                synchronized (PID_LOCK)
                                {
                                    for( ObdPid pid : pidSupported)
                                    {
                                        if(pid.intValue()==msgPid)
                                        {
                                            pid.setNextRequest(now()+updatePeriod);
                                        }
                                    }
                                }
                                break;
                        }
                        break;

                    case OBD_SVC_CTRL_MODE: // Test control mode
                    case OBD_SVC_VEH_INFO:  // get vehicle information (mode 9)
                        msgPid = (Integer) getParamValue(ID_OBD_PID, buffer);
                        switch (msgPid)
                        {
                            case 0x00:
                            case 0x20:
                            case 0x40:
                            case 0x60:
                            case 0x80:
                            case 0xA0:
                            case 0xC0:
                            case 0xE0:
                                // Check for optional message count byte, find offset to payload
                                int offset = (buffer.length % 4 == 0) ? 4 : 6;
                                // get payload data and mark the indicated supported PIDs
                                long msgPayload = Long.valueOf(new String(buffer, offset, 8), 16);
                                markSupportedPids(msgService, msgPid, msgPayload, VidPvs);
                                break;

                            default:
                                /* Yaris Monitor: on CAN the first data byte of a 09 answer
                                   is the number of items, not data. Read as data it shows
                                   up as a first value (his BMW: 5134, which is 0x140E with
                                   0x14 the item count, twenty), so it is taken out here
                                   before the items are parsed. */
                                /* His point 3 after b14: the item count stays in the
                                   payload. The tables in pids.csv already put the count
                                   at offset 0 and the value after it - the VIN row is at
                                   offset 1 and is seventeen characters long - so taking
                                   the byte out here left the VIN one byte short and the
                                   page showed none. The page which shows the text drops
                                   the count itself, in ComputerRows.text(). */
                                String infoPayload = String.valueOf(getPayLoad(buffer));
                                /* his point 8 after b14: only the rows of 0902 and 0904 in
                                   pids.csv expect the count byte; every other 09 PID starts
                                   at offset 0, so the count would move every value by one
                                   byte (his BMW: the CVN read as 0x01112233 instead of
                                   0x11223344, and every counter of 0908 shifted). */
                                infoPayload = payloadWithoutTheCount(msgPid, infoPayload,
                                    isCanProtocol());
                                // kept per computer: the engine's answer must not be
                                // overwritten by the transmission computer's
                                noteVehicleInfo(msgPid, infoPayload);
                                long updatePeriod =
                                    dataItems.updateDataItems(msgService,
                                                                msgPid,
                                                                hexToBytes(infoPayload));
                                /* Update expected request timestamp for PID */
                                synchronized (PID_LOCK)
                                {
                                    for( ObdPid pid : pidSupported)
                                    {
                                        if(pid.intValue()==msgPid)
                                        {
                                            pid.setNextRequest(now()+updatePeriod);
                                        }
                                    }
                                }
                                break;
                        }
                        break;


                    // fault code response
                    case OBD_SVC_READ_CODES:
                    case OBD_SVC_PENDINGCODES:
                    case OBD_SVC_PERMACODES:
                        int currCode;
                        Integer key;
                        EcuCodeItem code;
                        int nCodes = 0;
                        // default DTC data to start at offset 2 (Byte 1)
                        int DTCOffs = 2;
                        
                        // If message contains optional number of codes (1 Byte) then set it ...
                        boolean hasNumCodes = ((buffer.length % 4) == 0);
                        if (hasNumCodes)
                        {
                            nCodes = Integer.valueOf(new String(buffer, 2, 2), 16);
                            setNumCodes(nCodes);
                            // DTC data starts at offset 4 (byte 2)
                            DTCOffs = 4;
                        }

                        // read in all trouble codes
                        for (int i = DTCOffs; i < buffer.length; i += 4)
                        {
                            key = Integer.valueOf(new String(buffer, i, 4), 16);
                            currCode = key.intValue();
                            if (currCode != 0)
                            {
                                if ((code = knownCodes.get(key)) == null)
                                {
                                    code = new ObdCodeItem(key.intValue(),
                                                           Messages.getString(
                                                           "customer.specific.trouble.code.see.manual"));
                                }
                                log.fine(String.format("+DFC: %04x: %s", key, code.toString()));
                                // Remember received message service to know code status
                                code.put(EcuCodeItem.FID_STATUS, Integer.valueOf(msgService));
                                // His K5 review, item 10: the code belongs to the computer
                                // which reported it. Two computers with the same code are
                                // two rows, and the page says which computer each one is.
                                Integer row = codeKey(answerAddress, currCode);
                                codeComputers.put(code, codeComputer(answerAddress));
                                tCodes.put(row, code);
                                /* his point 6 after b14: a real code takes the place of
                                   the line which said the page was still reading */
                                tCodes.remove(Integer.valueOf(0));
                                // if number of codes hasn't been delivered yet ...
                                if(!hasNumCodes)
                                {
                                    // increment number of detected codes
                                    nCodes++;
                                }
                            }
                        }
                        /* His review of 1383992a, point 6: "No trouble codes set" is only
                           true when no computer reported a code. A computer which has none
                           must not put that line beside another computer's real code. */
                        if (nCodes == 0 && !hasRealCodes())
                        {
                            tCodes.put(0, new ObdCodeItem(0, Messages.getString(
                                    "no.trouble.codes.set")));
                        }
                        break;

                    // clear code response
                    case OBD_SVC_CLEAR_CODES:
                        break;

                    default:
                        log.warning("Service not (yet) supported: " + msgService);
                }
            } catch (Exception e)
            {
                log.warning("'" + Arrays.toString(buffer) + "':" + e.getMessage());
            }
        }
        return (result);
    }

    /**
     * Notify all telegram Writers about new telegram
     * @param buffer - telegram buffer
     */
    @Override
    public void sendTelegram(char[] buffer)
    {
        // remember last sent message
        lastTxMsg = new String(buffer);
        if (hasTelegramWriter())
        {
            // a telegram which nobody receives is not a command on the line: it
            // would block the queue for ever with nothing to answer it
            noteTelegramSent();
        }
        super.sendTelegram(buffer);
    }

    /**
     * Getter for property numCodes.
     * @return Value of property numCodes.
     */
    public int getNumCodes()
    {
        return this.numCodes;
    }

    /**
     * Setter for property numCodes.
     * @param numCodes New value of property numCodes.
     */
    private void setNumCodes(int numCodes)
    {
        int old = this.numCodes;
        this.numCodes = numCodes;
        firePropertyChange(new PropertyChangeEvent(this,
                                                   PROP_NUM_CODES,
                                                   Integer.valueOf(old),
                                                   Integer.valueOf(numCodes)));
    }

    /**
     * Getter for property service.
     * @return Value of property service.
     */
    public int getService()
    {
        return this.service;
    }

    /**
     * True while the protocol still has requests to send. A service such as
     * reading fault codes leaves the service number set after it has finished,
     * so this is what tells a caller that the work is over.
     *
     * @return true when requests are still queued
     */
    public static synchronized boolean isBusy()
    {
        return !cmdStack.isEmpty();
    }

    /** true when the adapter sent a prompt after the last command went out */
    private static boolean answerArrived;

    /** true once a service 01 answer arrived, which proves the setup finished */
    private static boolean liveDataSeen;

    /**
     * One command at a time, and only after the prompt of the one before it.
     * <p>
     * The adapter answers a second command with STOPPED while it is still working
     * on the first one, and the protocol then has two chains which interrupt each
     * other for ever. So a command which went out and has not been answered yet
     * blocks the next one, and only the prompt opens the gate again.
     */
    /**
     * Which connection the link state belongs to. A demo run, a disconnect and the
     * next real connection share the same protocol object and the same static
     * fields, so an answer which was already being handled when a connection ended
     * would otherwise count for the connection which follows it. Every reset of the
     * link state starts a new session, and text which started in an older one is
     * dropped.
     */
    private static long session;

    /** @return the session the link state belongs to now */
    public static synchronized long currentSession()
    {
        return session;
    }

    private static boolean commandOutstanding;

    /** when the outstanding command went out, so a lost prompt cannot wedge it */
    private static long outstandingSinceMs;

    /** a command went out: its answer is still on its way */
    protected static synchronized void noteTelegramSent()
    {
        answerArrived = false;
        commandOutstanding = true;
        outstandingSinceMs = now();
    }

    /** the adapter sent a prompt, which is the end of the answer to a command */
    protected static synchronized void notePromptReceived()
    {
        answerArrived = true;
        commandOutstanding = false;
    }

    /**
     * @return true while a command is on the line and its prompt has not arrived
     */
    public static synchronized boolean isCommandOutstanding()
    {
        return commandOutstanding;
    }

    /**
     * @param nowMs the moment to measure from
     * @return how long the outstanding command has been on the line, or -1
     */
    public static synchronized long outstandingForMs(long nowMs)
    {
        return commandOutstanding ? Math.max(0L, nowMs - outstandingSinceMs) : -1L;
    }

    /**
     * Forget everything the link learned about the connection before this one.
     * <p>
     * The protocol object and these fields live as long as the app process, so a
     * demo run, a disconnect and the next real connection would otherwise share
     * the command which was on the line, its timestamp and the last answers: the
     * new connection would wait for a prompt which was never sent, or would count
     * a demo answer as its own. Called when a connection starts, when it ends, and
     * when demo mode starts or stops.
     */
    public static synchronized void resetLinkState()
    {
        // every connection is its own session: text which started in the one before
        // it must not count for this one
        session++;
        commandOutstanding = false;
        outstandingSinceMs = 0L;
        lastLiveAnswerMs = 0L;
        lastRxMs = 0L;
        answerArrived = false;
        // the answer of the connection before this one is not this connection's
        // answer: a NO DATA left there made the first prompt of a new setup look
        // like a car that is not answering, and the setup then waited for ever
        lastRxMsg = "";
        // a demo answer is not proof that a car was set up: the next connection has
        // to see its own live data before it may start reading
        liveDataSeen = false;
    }

    /**
     * Forget the command which is on the line, because its answer and its prompt
     * are lost and the queue has to go on. The caller decides when that is.
     */
    public static synchronized void clearOutstandingCommand()
    {
        commandOutstanding = false;
    }

    /**
     * True when the answer to the last sent command has arrived. The command
     * queue can be empty while that answer is still on its way, so the queue
     * alone does not say that a service is over.
     *
     * @return true when the last sent command has been answered
     */
    public static synchronized boolean isAnswerComplete()
    {
        return answerArrived;
    }

    /** forget the answer state, for a new connection */
    public static synchronized void resetAnswerState()
    {
        answerArrived = false;
        liveDataSeen = false;
        commandOutstanding = false;
        outstandingSinceMs = 0L;
        lastLiveAnswerMs = 0L;
        lastRxMs = 0L;
    }

    /** a live data answer arrived: the adapter is set up and reading */
    protected static synchronized void noteLiveDataAnswer()
    {
        liveDataSeen = true;
        lastLiveAnswerMs = now();
    }

    /** when a live data answer last arrived, 0 when none arrived yet */
    protected static long lastLiveAnswerMs;

    /** when anything last arrived from the adapter */
    protected static long lastRxMs;

    /** where the protocol takes its time from, so a test can drive it */
    public interface Clock
    {
        /** @return the moment, in milliseconds */
        long now();
    }

    private static final Clock SYSTEM_CLOCK = new Clock()
    {
        @Override
        public long now()
        {
            return System.currentTimeMillis();
        }
    };

    private static volatile Clock clock = SYSTEM_CLOCK;

    /**
     * @param newClock the clock to use, or null for the system clock
     */
    public static void setClock(Clock newClock)
    {
        clock = (newClock == null) ? SYSTEM_CLOCK : newClock;
    }

    /** @return the moment, from the clock in use */
    /** @return the moment the protocol works with, so the pages read the same clock */
    public static long currentTimeMs()
    {
        return now();
    }

    protected static long now()
    {
        return clock.now();
    }

    /** a telegram arrived from the adapter, whatever it said */
    protected static synchronized void noteTelegramReceived()
    {
        lastRxMs = now();
    }

    /** @return when a valid live data answer last arrived, 0 when none yet */
    public static synchronized long getLastLiveAnswerMs()
    {
        return lastLiveAnswerMs;
    }

    /** @return when anything last arrived from the adapter, 0 when none yet */
    public static synchronized long getLastRxMs()
    {
        return lastRxMs;
    }

    /**
     * True once a service 01 answer arrived on this connection. It is the second
     * proof that the adapter setup finished, next to the status event, because the
     * status is momentary and reads CONNECTED again after the first answer.
     *
     * @return true when live data was answered
     */
    public static synchronized boolean isLiveDataSeen()
    {
        return liveDataSeen;
    }

    /**
     * @return the PID codes the car reported as supported
     */
    public static int[] getSupportedPidCodes()
    {
        synchronized (PID_LOCK)
        {
            int[] codes = new int[pidSupported.size()];
            for (int i = 0; i < codes.length; i++)
            {
                codes[i] = pidSupported.get(i).intValue();
            }
            return codes;
        }
    }

    /**
     * reset all protocol settings
     */
    public void reset()
    {
        // switch off any active service
        setService(OBD_SVC_NONE, true);
        // clear command queue
        cmdStack.clear();
        // a new connection starts with no answer outstanding
        resetAnswerState();
        // his point 1 after b14: and it forgets which PIDs the last car refused
        refusedPids.clear();
        /* his point 6 after b14: a protocol reset is not a new car. A reconnect or a
           setup restart by the app keeps the waiting time, so the ten minutes do not
           begin again every three minutes with a sleeping car. Only a good answer of
           the car, or him pressing connect, sets it back. */
        synchronized (PID_LOCK)
        {
            // clear supported PIDs
            pidSupported.clear();
            // reset the wanted PIDs
            wantedPidCodes = new int[0];
            fallbackPids = new Vector<ObdPid>();
            lastSupportedRequestMs = 0L;
        }
        // Clear data items
        PidPvs.clear();
        tCodes.clear();
        VidPvs.clear();
    }

    /**
     * His point 6 after b14: the Fault Codes page is never blank. While the car is not
     * ready it says so, while it is being asked it says Reading..., and the answers
     * replace that line with the codes, with "No trouble codes set", or with
     * "The car did not answer".
     */
    static void refreshCodesWaitingLine()
    {
        if (tCodes.isEmpty() || tCodes.get(Integer.valueOf(0)) instanceof ObdCodeItem)
        {
            tCodes.put(0, new ObdCodeItem(0, Messages.getString(carReady.isReady()
                ? "reading.trouble.codes" : "car.not.ready.start.engine")));
        }
    }

    /**
     * clear data lists for selected service
     * @param obdService OBD service to clear lists for
     */
    private void clearDataLists(int obdService)
    {
        // clean up data lists
        switch (obdService)
        {
            case OBD_SVC_DATA:
            case OBD_SVC_FREEZEFRAME:
                // Clear data items
                synchronized (PID_LOCK)
                {
                    pidSupported.clear();
                }
                PidPvs.clear();
                // his point 7: a new look at the frame starts from nothing
                freezeFrameAnswered = false;
                break;

            case OBD_SVC_READ_CODES:
            case OBD_SVC_PENDINGCODES:
            case OBD_SVC_PERMACODES:
                tCodes.clear();
                codeComputers.clear();
                /* his point 6 after b14: the page is never blank */
                refreshCodesWaitingLine();
                break;

            case OBD_SVC_VEH_INFO:
            case OBD_SVC_CTRL_MODE:
                // Clear data items
                pidSupported.clear();
                VidPvs.clear();
                break;


        }
    }

    /**
     * His review of 1383992a, point 8: the three code requests go on the queue through
     * one method, so a command and its kind stay in one place. The protocol which knows
     * the kinds overrides this; here the plain queue is enough.
     */
    protected void queueCodeRequests()
    {
        cmdStack.add(String.format("%02X", OBD_SVC_READ_CODES));
        cmdStack.add(String.format("%02X", OBD_SVC_PENDINGCODES));
        cmdStack.add(String.format("%02X", OBD_SVC_PERMACODES));
    }

    /**
     * His point 1 after b14: was the request which the car refused a live request for one
     * PID? Only those are skipped on their own; a page's request is ended by the page.
     *
     * @param svc the service of the refused request
     * @return the PID, or -1 when the refusal belongs to something else
     */
    private int refusedLivePid(int svc)
    {
        if (svc != OBD_SVC_DATA || lastTxMsg == null)
        {
            return -1;
        }
        String command = new String(lastTxMsg).trim().toUpperCase(java.util.Locale.US);
        if (command.length() < 4 || !command.startsWith("01"))
        {
            return -1;
        }
        try
        {
            return Integer.parseInt(command.substring(2, 4), 16);
        }
        catch (NumberFormatException ex)
        {
            return -1;
        }
    }

    /**
     * His fix after 0d802bba: a freeze frame answer is 42 PID FRAME DATA, so the first
     * byte of the payload says which frame the car answered with.
     *
     * @param buffer the whole answer
     * @return true when it belongs to the frame the page is reading
     */
    private boolean isTheChosenFrame(char[] buffer)
    {
        String answer = buffer == null ? "" : String.valueOf(buffer).trim();
        // 42 PID FRAME DATA: the frame number sits behind the service and the PID
        if (answer.length() < 6)
        {
            return false;
        }
        try
        {
            return Integer.parseInt(answer.substring(4, 6), 16) == freezeFrame_Id;
        }
        catch (NumberFormatException ex)
        {
            return false;
        }
    }

    /** his review of 1383992a, point 7: the car answered the freeze frame request */
    private static volatile boolean freezeFrameAnswered;

    /**
     * His review of 1383992a, point 7: the page says "No freeze frame stored" when the
     * car answered and has none, and "No answer" when it said nothing at all.
     *
     * @param answered true when the car answered the freeze frame request, NO DATA
     *                 included, because that answer says the frame is not stored
     */
    public static void noteFreezeFrameAnswer(boolean answered)
    {
        freezeFrameAnswered = answered;
    }

    /** @return true when the car answered the freeze frame request */
    public static boolean isFreezeFrameAnswered()
    {
        return freezeFrameAnswered;
    }

    /**
     * His review of 1383992a, point 6: a real code sits in its own row, the line which
     * says that there are none sits in row 0.
     *
     * @return true when a computer reported a real code for this car
     */
    private static boolean hasRealCodes()
    {
        for (Object row : tCodes.keySet())
        {
            if (row instanceof Integer && ((Integer) row).intValue() != 0)
            {
                return true;
            }
        }
        return false;
    }

    /**
     * Setter for property service.
     *  This includes initialisation of the requested service to the vehicle
     * @param obdService New OBD service to be requested.
     * @param clearLists clear data list for this service
     */
    public void setService(int obdService, boolean clearLists)
    {
        this.service = obdService;
        pidsWrapped = false;
        // if lists shall be cleared
        if (clearLists)
        {
            // then do it
            clearDataLists(obdService);
        }

        // set specified OBD service
        switch (obdService)
        {
            case OBD_SVC_NONE:
                // sendCommand(CMD_RESET,0);
                break;

            case OBD_SVC_DATA:
            case OBD_SVC_FREEZEFRAME:
            case OBD_SVC_CTRL_MODE:
            case OBD_SVC_VEH_INFO:
                // read vehicle information
                // request for PID/TID's supported
                writeTelegram(emptyBuffer, obdService, 0);
                break;

            case OBD_SVC_READ_CODES:
            case OBD_SVC_PENDINGCODES:
            case OBD_SVC_PERMACODES:
                numCodes = 0;
                // Queue requests for reading all trouble codes
                queueCodeRequests();
                // read PID number of codes ...
                writeTelegram(emptyBuffer, OBD_SVC_DATA, 1);
                break;

            case OBD_SVC_CLEAR_CODES:
                // clear trouble codes
                writeTelegram(emptyBuffer, obdService, 0);
                // wait for codes to be cleared
                try
                {
                    Thread.sleep(500);
                } catch (InterruptedException e)
                {
                    // Intentionally do nothing
                }
                break;

            case OBD_SVC_O2_RESULT:
            case OBD_SVC_MON_RESULT:
            default:
                log.warning("Service not supported: " + obdService);
        }
    }
}
