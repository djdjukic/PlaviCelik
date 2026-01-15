package com.mmcentar.plavicelik;

import android.util.Log;

import java.util.HashMap;
import java.util.Map;

import amlib.ccid.Reader;
import amlib.ccid.SCError;

/**
 * Implementation for Apollo v2.43 cards (issued before Aug 2014)
 * These are the older Serbian eID cards
 */
public class ApolloEidCard extends SerbianEidCard {

    // Apollo uses standard tag numbers
    private static final int TAG_DOC_REG_NO = 101;
    private static final int TAG_ISSUING_DATE = 102;
    private static final int TAG_EXPIRY_DATE = 103;
    private static final int TAG_ISSUING_AUTHORITY = 104;

    private static final int TAG_PERSONAL_NUMBER = 201;
    private static final int TAG_SURNAME = 202;
    private static final int TAG_GIVEN_NAME = 203;
    private static final int TAG_PARENT_GIVEN_NAME = 204;
    private static final int TAG_SEX = 205;

    private static final int TAG_PLACE_OF_BIRTH = 301;
    private static final int TAG_MUNICIPALITY_OF_BIRTH = 302;
    private static final int TAG_STATE_OF_BIRTH = 303;
    private static final int TAG_DATE_OF_BIRTH = 305;

    private static final int TAG_STATE = 401;
    private static final int TAG_MUNICIPALITY = 402;
    private static final int TAG_PLACE = 403;
    private static final int TAG_STREET = 404;
    private static final int TAG_HOUSE_NUMBER = 405;
    private static final int TAG_HOUSE_LETTER = 406;
    private static final int TAG_ENTRANCE = 407;
    private static final int TAG_FLOOR = 408;
    private static final int TAG_APARTMENT_NUMBER = 409;
    private static final int TAG_ADDRESS_DATE = 410;

    public ApolloEidCard(Reader reader) {
        super(reader);
    }

    @Override
    public void initialize() {
        // Apollo cards don't need special initialization
        Log.d(TAG, "Apollo card ready");
    }

    @Override
    protected Map<Integer, byte[]> readFile(byte[] fileId) throws Exception {
        Log.d(TAG, "Reading Apollo file: " + String.format("%02X %02X", fileId[0], fileId[1]));

        byte[] response = new byte[258];
        int[] responseLen = new int[1];

        // SELECT FILE (no Le parameter for Apollo)
        byte[] selectCmd = new byte[]{
            (byte) 0x00, (byte) 0xA4, (byte) 0x08, (byte) 0x00, (byte) 0x02,
            fileId[0], fileId[1]
        };

        int result = reader.transmit(selectCmd, selectCmd.length, response, responseLen);
        if (result != SCError.READER_SUCCESSFUL) {
            throw new Exception("Failed to select file: " + SCError.errorCode2String(result));
        }

        if (responseLen[0] < 2 || response[responseLen[0] - 2] != (byte) 0x90) {
            throw new Exception("SELECT failed");
        }

        // Read 6-byte header
        byte[] readCmd = new byte[]{
            (byte) 0x00, (byte) 0xB0, (byte) 0x00, (byte) 0x00, (byte) 0x06
        };

        result = reader.transmit(readCmd, readCmd.length, response, responseLen);
        if (result != SCError.READER_SUCCESSFUL) {
            throw new Exception("Failed to read header: " + SCError.errorCode2String(result));
        }

        if (responseLen[0] < 8) {  // 6 data + 2 status
            throw new Exception("Header read too short");
        }

        // Check if file is empty (filled with 0xFF)
        boolean isEmpty = true;
        for (int i = 0; i < 6; i++) {
            if (response[i] != (byte) 0xFF) {
                isEmpty = false;
                break;
            }
        }

        if (isEmpty) {
            Log.d(TAG, "File is empty");
            return new HashMap<>();
        }

        // Parse length from bytes 4-5 (BIG-ENDIAN for Apollo!)
        int fileLength = ((response[5] & 0xFF) << 8) | (response[4] & 0xFF);
        Log.d(TAG, "File length from header: " + fileLength);

        // Read file content starting at offset 6
        int offset = 6;
        int length = fileLength;

        java.io.ByteArrayOutputStream contentStream = new java.io.ByteArrayOutputStream();

        while (length > 0) {
            int toRead = Math.min(BLOCK_SIZE, length);

            readCmd = new byte[]{
                (byte) 0x00, (byte) 0xB0,
                (byte) ((offset >> 8) & 0xFF), (byte) (offset & 0xFF),
                (byte) toRead
            };

            result = reader.transmit(readCmd, readCmd.length, response, responseLen);
            if (result != SCError.READER_SUCCESSFUL) {
                throw new Exception("Failed to read at offset " + offset);
            }

            int dataLen = responseLen[0] - 2;
            if (dataLen > 0) {
                contentStream.write(response, 0, dataLen);
                offset += dataLen;
                length -= dataLen;
            } else {
                break;
            }
        }

        byte[] fileContent = contentStream.toByteArray();
        Log.d(TAG, "Read total " + fileContent.length + " bytes");

        return parseTlv(fileContent);
    }

    @Override
    protected byte[] readPhotoFile() {
        // Select photo file
        byte[] selectCmd = new byte[]{
            (byte) 0x00, (byte) 0xA4, (byte) 0x08, (byte) 0x00, (byte) 0x02,
            PHOTO_FILE[0], PHOTO_FILE[1]
        };

        byte[] response = new byte[258];
        int[] responseLen = new int[1];

        int result = reader.transmit(selectCmd, selectCmd.length, response, responseLen);
        if (result != SCError.READER_SUCCESSFUL) {
            Log.w(TAG, "Failed to select photo file");
            return null;
        }

        // Check SELECT status
        if (responseLen[0] < 2 || response[responseLen[0] - 2] != (byte) 0x90) {
            Log.w(TAG, "Photo file SELECT failed");
            return null;
        }

        // Read 6-byte header
        byte[] readCmd = new byte[]{
            (byte) 0x00, (byte) 0xB0, (byte) 0x00, (byte) 0x00, (byte) 0x06
        };

        result = reader.transmit(readCmd, readCmd.length, response, responseLen);
        if (result != SCError.READER_SUCCESSFUL || responseLen[0] < 8) {
            Log.w(TAG, "Failed to read photo header");
            return null;
        }

        // Check if empty (filled with 0xFF)
        boolean isEmpty = true;
        for (int i = 0; i < 6; i++) {
            if (response[i] != (byte) 0xFF) {
                isEmpty = false;
                break;
            }
        }

        if (isEmpty) {
            Log.w(TAG, "Photo file is empty");
            return null;
        }

        // Parse file length from header (big-endian at bytes 4-5)
        int fileLength = ((response[5] & 0xFF) << 8) | (response[4] & 0xFF);
        Log.d(TAG, "Photo file length from header: " + fileLength);

        // Sanity check
        if (fileLength <= 10 || fileLength > 50000) {
            Log.w(TAG, "Invalid photo file length: " + fileLength);
            return null;
        }

        // Read entire file content starting at offset 6
        java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
        int offset = 6;
        int remainingLength = fileLength;

        while (remainingLength > 0) {
            int toRead = Math.min(BLOCK_SIZE, remainingLength);
            readCmd = new byte[]{
                (byte) 0x00, (byte) 0xB0,
                (byte) ((offset >> 8) & 0xFF), (byte) (offset & 0xFF),
                (byte) toRead
            };

            result = reader.transmit(readCmd, readCmd.length, response, responseLen);
            if (result != SCError.READER_SUCCESSFUL) {
                Log.w(TAG, "Failed to read photo data at offset " + offset);
                return null;
            }

            int dataLen = responseLen[0] - 2;
            if (dataLen > 0) {
                out.write(response, 0, dataLen);
                offset += dataLen;
                remainingLength -= dataLen;
            } else {
                break;
            }
        }

        byte[] fileContent = out.toByteArray();

        // Log first 20 bytes to debug structure
        if (fileContent.length > 0) {
            StringBuilder hexDump = new StringBuilder("Photo file first bytes: ");
            for (int i = 0; i < Math.min(20, fileContent.length); i++) {
                hexDump.append(String.format("%02X ", fileContent[i] & 0xFF));
            }
            Log.d(TAG, hexDump.toString());
        }

        // File content should be TLV: [tag 2 bytes LE][length 2 bytes LE][JPEG data]
        if (fileContent.length < 4) {
            Log.w(TAG, "Photo file content too short");
            return null;
        }

        // Parse TLV header
        int tag = (fileContent[0] & 0xFF) | ((fileContent[1] & 0xFF) << 8);
        int length = (fileContent[2] & 0xFF) | ((fileContent[3] & 0xFF) << 8);
        Log.d(TAG, String.format("Photo TLV: tag=0x%04X, length=%d", tag, length));

        // Extract JPEG data after TLV header
        if (fileContent.length < 4 + length) {
            Log.w(TAG, "Photo file shorter than declared TLV length");
            return null;
        }

        byte[] photoData = new byte[length];
        System.arraycopy(fileContent, 4, photoData, 0, length);

        // Check for JPEG magic bytes
        if (photoData.length > 2 && photoData[0] == (byte) 0xFF && photoData[1] == (byte) 0xD8) {
            Log.d(TAG, "Photo is valid JPEG, length: " + photoData.length);
            return photoData;
        } else {
            Log.w(TAG, "Photo data doesn't start with JPEG magic bytes, first bytes: " +
                  String.format("%02X %02X", photoData[0] & 0xFF, photoData[1] & 0xFF));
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

