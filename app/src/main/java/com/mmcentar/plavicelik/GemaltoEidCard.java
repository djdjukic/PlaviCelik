package com.mmcentar.plavicelik;

import android.util.Log;

import java.util.Map;

import amlib.ccid.Reader;
import amlib.ccid.SCError;

/**
 * Implementation for Gemalto MultiApp ID cards (issued after Aug 2014)
 * These cards require AID selection before reading data
 */
public class GemaltoEidCard extends SerbianEidCard {

    // Gemalto application identifier (AID)
    // F3 81 00 00 02 53 45 52 49 44 01
    private static final byte[] GEMALTO_AID = {
        (byte) 0xF3, (byte) 0x81, (byte) 0x00, (byte) 0x00, (byte) 0x02,
        (byte) 0x53, (byte) 0x45, (byte) 0x52, (byte) 0x49, (byte) 0x44, (byte) 0x01
    };

    // Gemalto-specific tag numbers
    private static final int TAG_DOC_REG_NO = 1546;
    private static final int TAG_ISSUING_DATE = 1549;
    private static final int TAG_EXPIRY_DATE = 1550;
    private static final int TAG_ISSUING_AUTHORITY = 1551;

    private static final int TAG_PERSONAL_NUMBER = 1558;
    private static final int TAG_SURNAME = 1559;
    private static final int TAG_GIVEN_NAME = 1560;
    private static final int TAG_PARENT_GIVEN_NAME = 1561;
    private static final int TAG_SEX = 1562;
    private static final int TAG_PLACE_OF_BIRTH = 1563;
    private static final int TAG_MUNICIPALITY_OF_BIRTH = 1564;
    private static final int TAG_STATE_OF_BIRTH = 1565;
    private static final int TAG_DATE_OF_BIRTH = 1566;

    private static final int TAG_STATE = 1568;
    private static final int TAG_MUNICIPALITY = 1569;
    private static final int TAG_PLACE = 1570;
    private static final int TAG_STREET = 1571;
    private static final int TAG_HOUSE_NUMBER = 1572;
    private static final int TAG_HOUSE_LETTER = 1573;
    private static final int TAG_ENTRANCE = 1574;
    private static final int TAG_FLOOR = 1575;
    private static final int TAG_APARTMENT_NUMBER = 1578;
    private static final int TAG_ADDRESS_DATE = 1580;

    public GemaltoEidCard(Reader reader) {
        super(reader);
    }

    /**
     * Get the AID as a formatted hex string for display
     */
    public static String getAidString() {
        StringBuilder sb = new StringBuilder();
        for (int i = 0; i < GEMALTO_AID.length; i++) {
            if (i > 0) sb.append(" ");
            sb.append(String.format("%02X", GEMALTO_AID[i] & 0xFF));
        }
        return sb.toString();
    }

    @Override
    public void initialize() throws Exception {
        selectApplication();
    }

    /**
     * Select Gemalto application by AID
     */
    private void selectApplication() throws Exception {
        Log.d(TAG, "Selecting Gemalto application AID: " + getAidString());

        // SELECT command with AID
        // P1=04, P2=00 means "Select by DF name (AID)"
        byte[] selectAidCmd = new byte[]{
            (byte) 0x00, (byte) 0xA4, (byte) 0x04, (byte) 0x00, (byte) GEMALTO_AID.length
        };

        // Combine command with AID
        byte[] fullCmd = new byte[selectAidCmd.length + GEMALTO_AID.length];
        System.arraycopy(selectAidCmd, 0, fullCmd, 0, selectAidCmd.length);
        System.arraycopy(GEMALTO_AID, 0, fullCmd, selectAidCmd.length, GEMALTO_AID.length);

        byte[] response = new byte[258];
        int[] responseLen = new int[1];

        int result = reader.transmit(fullCmd, fullCmd.length, response, responseLen);
        if (result != SCError.READER_SUCCESSFUL) {
            throw new Exception("Failed to select AID: " + SCError.errorCode2String(result));
        }

        // Check response status (last 2 bytes)
        if (responseLen[0] < 2) {
            throw new Exception("AID selection response too short");
        }

        byte sw1 = response[responseLen[0] - 2];
        byte sw2 = response[responseLen[0] - 1];

        Log.d(TAG, String.format("AID selection status: %02X %02X", sw1 & 0xFF, sw2 & 0xFF));

        // Log response data if available (may contain FCI - File Control Information)
        if (responseLen[0] > 2) {
            StringBuilder hexDump = new StringBuilder("AID selection response data: ");
            for (int i = 0; i < responseLen[0] - 2 && i < 32; i++) {
                hexDump.append(String.format("%02X ", response[i] & 0xFF));
            }
            Log.d(TAG, hexDump.toString());
        }

        // Accept 0x90 0x00 (success) or 0x61 XX (more data available)
        if (sw1 == (byte) 0x90 && sw2 == 0x00) {
            Log.d(TAG, "Gemalto application selected successfully");
        } else if (sw1 == (byte) 0x61) {
            // 61 XX means more data available - retrieve it with GET RESPONSE
            Log.d(TAG, String.format("Gemalto application selected successfully (%d bytes available)", sw2 & 0xFF));

            // Retrieve the additional data (may contain useful info about the application)
            byte[] getResponseCmd = new byte[]{
                (byte) 0x00, (byte) 0xC0, (byte) 0x00, (byte) 0x00, sw2
            };

            result = reader.transmit(getResponseCmd, getResponseCmd.length, response, responseLen);
            if (result == SCError.READER_SUCCESSFUL && responseLen[0] > 2) {
                StringBuilder fciDump = new StringBuilder("Application FCI data: ");
                for (int i = 0; i < responseLen[0] - 2 && i < 64; i++) {
                    fciDump.append(String.format("%02X ", response[i] & 0xFF));
                }
                Log.d(TAG, fciDump.toString());
            }
        } else {
            throw new Exception("AID selection failed with status: " +
                String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));
        }
    }

    @Override
    protected Map<Integer, byte[]> readFile(byte[] fileId) throws Exception {
        Log.d(TAG, "Selecting file: " + String.format("%02X %02X", fileId[0], fileId[1]));

        byte[] response = new byte[258];
        int[] responseLen = new int[1];

        // SELECT FILE with Le=4 to get file info
        byte[] selectCmd = new byte[]{
            (byte) 0x00, (byte) 0xA4, (byte) 0x08, (byte) 0x00, (byte) 0x02,
            fileId[0], fileId[1], (byte) 0x04
        };

        int result = reader.transmit(selectCmd, selectCmd.length, response, responseLen);
        Log.d(TAG, "SELECT result: " + SCError.errorCode2String(result) + ", responseLen: " + responseLen[0]);

        if (result != SCError.READER_SUCCESSFUL || responseLen[0] < 2) {
            throw new Exception("Failed to select file: " + SCError.errorCode2String(result));
        }

        byte sw1 = response[responseLen[0] - 2];
        byte sw2 = response[responseLen[0] - 1];
        Log.d(TAG, "SELECT status: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));

        // Accept 90 00 (success) or 61 XX (more data available)
        if (sw1 != (byte) 0x90 && sw1 != (byte) 0x61) {
            throw new Exception("SELECT failed: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));
        }

        // If 61 XX, we need to use GET RESPONSE to get the file info
        int fileLength;
        if (sw1 == (byte) 0x61) {
            // GET RESPONSE command to retrieve the data
            byte[] getResponseCmd = new byte[]{
                (byte) 0x00, (byte) 0xC0, (byte) 0x00, (byte) 0x00, sw2
            };

            result = reader.transmit(getResponseCmd, getResponseCmd.length, response, responseLen);
            if (result != SCError.READER_SUCCESSFUL || responseLen[0] < 2) {
                throw new Exception("GET RESPONSE failed: " + SCError.errorCode2String(result));
            }

            sw1 = response[responseLen[0] - 2];
            sw2 = response[responseLen[0] - 1];
            Log.d(TAG, "GET RESPONSE status: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));

            if (sw1 != (byte) 0x90) {
                throw new Exception("GET RESPONSE failed: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));
            }
        }

        // Parse file length from response (4 bytes before status)
        int dataLen = responseLen[0] - 2;
        if (dataLen < 4) {
            throw new Exception("SELECT response too short: " + dataLen);
        }

        // File info is at beginning of response: bytes 2-3 contain length (big-endian)
        fileLength = ((response[2] & 0xFF) << 8) | (response[3] & 0xFF);
        Log.d(TAG, "File length from SELECT: " + fileLength);

        // Now read the file content using READ BINARY
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int offset = 0;
        boolean firstRead = true;
        int remainingLength = fileLength;

        while (remainingLength > 0) {
            int toRead = Math.min(remainingLength, BLOCK_SIZE);

            byte[] readCmd = new byte[]{
                (byte) 0x00, (byte) 0xB0,
                (byte) ((offset >> 8) & 0xFF), (byte) (offset & 0xFF),
                (byte) toRead
            };

            result = reader.transmit(readCmd, readCmd.length, response, responseLen);

            if (result != SCError.READER_SUCCESSFUL) {
                Log.w(TAG, "READ at offset " + offset + " failed: " + SCError.errorCode2String(result));
                break;
            }

            sw1 = response[responseLen[0] - 2];
            sw2 = response[responseLen[0] - 1];

            if (sw1 != (byte) 0x90 && sw1 != (byte) 0x62) {  // 62 = warning, but data returned
                Log.w(TAG, "READ status: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));
                break;
            }

            dataLen = responseLen[0] - 2;

            if (firstRead) {
                // First read: parse actual content length from data
                // Bytes 2-3 contain outer length (big-endian)
                if (dataLen >= 4) {
                    int actualLength = ((response[3] & 0xFF) << 8) | (response[2] & 0xFF);
                    Log.d(TAG, "Actual content length from first read: " + actualLength);
                }

                // Skip first 4 bytes (outer tag+length wrapper for Gemalto)
                int skip = 4;
                if (dataLen > skip) {
                    out.write(response, skip, dataLen - skip);
                }
                firstRead = false;
            } else {
                // Subsequent reads: write all data
                out.write(response, 0, dataLen);
            }

            offset += dataLen;
            remainingLength -= dataLen;
        }

        byte[] fileContent = out.toByteArray();
        Log.d(TAG, "Read total " + fileContent.length + " bytes");

        return parseTlv(fileContent);
    }

    @Override
    protected byte[] readPhotoFile() {
        // Select photo file
        byte[] selectCmd = new byte[]{
            (byte) 0x00, (byte) 0xA4, (byte) 0x08, (byte) 0x00, (byte) 0x02,
            PHOTO_FILE[0], PHOTO_FILE[1], (byte) 0x04
        };

        byte[] response = new byte[258];
        int[] responseLen = new int[1];

        int result = reader.transmit(selectCmd, selectCmd.length, response, responseLen);
        if (result != SCError.READER_SUCCESSFUL || responseLen[0] < 2) {
            Log.w(TAG, "Failed to select photo file");
            return null;
        }

        // Check SELECT status - accept 90 00 or 61 XX
        byte sw1 = response[responseLen[0] - 2];
        byte sw2 = response[responseLen[0] - 1];
        Log.d(TAG, "Photo SELECT status: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));

        if (sw1 != (byte) 0x90 && sw1 != (byte) 0x61) {
            Log.w(TAG, "Photo file SELECT failed with status: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));
            return null;
        }

        // If 61 XX, use GET RESPONSE to get file info
        int fileLength;
        if (sw1 == (byte) 0x61) {
            byte[] getResponseCmd = new byte[]{
                (byte) 0x00, (byte) 0xC0, (byte) 0x00, (byte) 0x00, sw2
            };

            result = reader.transmit(getResponseCmd, getResponseCmd.length, response, responseLen);
            if (result != SCError.READER_SUCCESSFUL || responseLen[0] < 2) {
                Log.w(TAG, "Photo GET RESPONSE failed");
                return null;
            }

            sw1 = response[responseLen[0] - 2];
            sw2 = response[responseLen[0] - 1];
            Log.d(TAG, "Photo GET RESPONSE status: " + String.format("%02X %02X", sw1 & 0xFF, sw2 & 0xFF));

            if (sw1 != (byte) 0x90) {
                Log.w(TAG, "Photo GET RESPONSE failed");
                return null;
            }
        }

        // Get file length from response (bytes 2-3, big-endian)
        int dataLen = responseLen[0] - 2;
        if (dataLen < 4) {
            Log.w(TAG, "SELECT response too short for photo");
            return null;
        }

        fileLength = ((response[2] & 0xFF) << 8) | (response[3] & 0xFF);
        Log.d(TAG, "Photo file length from SELECT: " + fileLength);

        if (fileLength <= 4 || fileLength > 50000) {
            Log.w(TAG, "Invalid photo file length: " + fileLength);
            return null;
        }

        // Read the entire file
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int offset = 0;
        int remainingLength = fileLength;
        boolean firstRead = true;

        while (remainingLength > 0) {
            int toRead = Math.min(remainingLength, BLOCK_SIZE);
            byte[] readCmd = new byte[]{
                (byte) 0x00, (byte) 0xB0,
                (byte) ((offset >> 8) & 0xFF), (byte) (offset & 0xFF),
                (byte) toRead
            };

            result = reader.transmit(readCmd, readCmd.length, response, responseLen);
            if (result != SCError.READER_SUCCESSFUL) {
                Log.w(TAG, "Failed to read photo data at offset " + offset);
                return null;
            }

            sw1 = response[responseLen[0] - 2];
            if (sw1 != (byte) 0x90 && sw1 != (byte) 0x62) {
                Log.w(TAG, "Photo read status: " + String.format("%02X", sw1 & 0xFF));
                break;
            }

            dataLen = responseLen[0] - 2;

            if (firstRead && dataLen >= 4) {
                // Skip first 4 bytes (outer TLV wrapper)
                out.write(response, 4, dataLen - 4);
                firstRead = false;
            } else {
                out.write(response, 0, dataLen);
            }

            offset += dataLen;
            remainingLength -= dataLen;
        }

        byte[] photoData = out.toByteArray();

        // Log first 20 bytes to debug structure
        if (photoData.length > 0) {
            StringBuilder hexDump = new StringBuilder("Photo data first bytes: ");
            for (int i = 0; i < Math.min(20, photoData.length); i++) {
                hexDump.append(String.format("%02X ", photoData[i] & 0xFF));
            }
            Log.d(TAG, hexDump.toString());
        }

        // The photo data should be TLV encoded: [tag 2 bytes LE][length 2 bytes LE][JPEG data]
        if (photoData.length < 4) {
            Log.w(TAG, "Photo data too short: " + photoData.length);
            return null;
        }

        // Parse TLV header
        int tag = (photoData[0] & 0xFF) | ((photoData[1] & 0xFF) << 8);
        int length = (photoData[2] & 0xFF) | ((photoData[3] & 0xFF) << 8);
        Log.d(TAG, String.format("Photo TLV: tag=0x%04X, length=%d", tag, length));

        // Extract JPEG data after TLV header
        if (photoData.length < 4 + length) {
            Log.w(TAG, "Photo data shorter than declared length");
            return null;
        }

        byte[] jpegData = new byte[length];
        System.arraycopy(photoData, 4, jpegData, 0, length);

        // Verify JPEG magic bytes
        if (jpegData.length > 2 && jpegData[0] == (byte) 0xFF && jpegData[1] == (byte) 0xD8) {
            Log.d(TAG, "Photo is valid JPEG, length: " + jpegData.length);
            return jpegData;
        } else {
            Log.w(TAG, "Photo data doesn't start with JPEG magic bytes after TLV header");
            if (jpegData.length > 2) {
                Log.w(TAG, String.format("First bytes: %02X %02X", jpegData[0] & 0xFF, jpegData[1] & 0xFF));
            }
            return null;
        }
    }

    @Override
    protected void parseDocumentData(EidInfo info, Map<Integer, byte[]> data) {

        info.documentRegNo = getString(data, TAG_DOC_REG_NO);
        info.issuingDate = getString(data, TAG_ISSUING_DATE);
        info.expiryDate = getString(data, TAG_EXPIRY_DATE);
        info.issuingAuthority = getString(data, TAG_ISSUING_AUTHORITY);
    }

    @Override
    protected void parsePersonalData(EidInfo info, Map<Integer, byte[]> data) {
        info.personalNumber = getString(data, TAG_PERSONAL_NUMBER);
        info.surname = getString(data, TAG_SURNAME);
        info.givenName = getString(data, TAG_GIVEN_NAME);
        info.parentGivenName = getString(data, TAG_PARENT_GIVEN_NAME);
        info.sex = getString(data, TAG_SEX);
        info.placeOfBirth = getString(data, TAG_PLACE_OF_BIRTH);
        info.municipalityOfBirth = getString(data, TAG_MUNICIPALITY_OF_BIRTH);
        info.stateOfBirth = getString(data, TAG_STATE_OF_BIRTH);
        info.dateOfBirth = getString(data, TAG_DATE_OF_BIRTH);
    }

    @Override
    protected void parseResidenceData(EidInfo info, Map<Integer, byte[]> data) {
        info.state = getString(data, TAG_STATE);
        info.municipality = getString(data, TAG_MUNICIPALITY);
        info.place = getString(data, TAG_PLACE);
        info.street = getString(data, TAG_STREET);
        info.houseNumber = getString(data, TAG_HOUSE_NUMBER);
        info.houseLetter = getString(data, TAG_HOUSE_LETTER);
        info.entrance = getString(data, TAG_ENTRANCE);
        info.floor = getString(data, TAG_FLOOR);
        info.apartmentNumber = getString(data, TAG_APARTMENT_NUMBER);
        info.addressDate = getString(data, TAG_ADDRESS_DATE);
    }
}

