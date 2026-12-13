package com.mmcentar.plavicelik;

import android.graphics.Bitmap;
import android.util.Log;

import androidx.annotation.NonNull;

import java.io.Serializable;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

import amlib.ccid.Reader;

/**
 * Abstract base class for reading Serbian eID cards
 * Supports both Apollo v2.43 (older cards) and Gemalto MultiApp ID (newer cards)
 */
public abstract class SerbianEidCard {
    protected static final String TAG = "SerbianIdCard";

    // File identifiers
    protected static final byte[] DOCUMENT_FILE = {0x0F, 0x02};
    protected static final byte[] PERSONAL_FILE = {0x0F, 0x03};
    protected static final byte[] RESIDENCE_FILE = {0x0F, 0x04};
    protected static final byte[] PHOTO_FILE = {0x0F, 0x06};

    protected static final int BLOCK_SIZE = 0xFF;

    protected final Reader reader;

    protected SerbianEidCard(Reader reader) {
        this.reader = reader;
    }

    /**
     * Known ATRs for Serbian eID cards
     */
    public enum CardType {
        GEMALTO,
        APOLLO,
        UNKNOWN
    }

    // Gemalto (2014+ cards)
    // multiple variants

    // 3B FF 94 00 00 81 31 80 43 80 31 80 65 B0 85 02 01 F3 12 0F FF 82 90 00 79
    private static final byte[] GEMALTO_ATR_1 = {
        (byte) 0x3B, (byte) 0xFF, (byte) 0x94, (byte) 0x00, (byte) 0x00, (byte) 0x81, (byte) 0x31,
        (byte) 0x80, (byte) 0x43, (byte) 0x80, (byte) 0x31, (byte) 0x80, (byte) 0x65, (byte) 0xB0,
        (byte) 0x85, (byte) 0x02, (byte) 0x01, (byte) 0xF3, (byte) 0x12, (byte) 0x0F, (byte) 0xFF,
        (byte) 0x82, (byte) 0x90, (byte) 0x00, (byte) 0x79
    };

    // 3B 9E 96 80 31 FE 45 53 43 45 20 38 2E 30 2D 43 31 56 30 0D 0A 6F
    private static final byte[] GEMALTO_ATR_2 = {
        (byte) 0x3B, (byte) 0x9E, (byte) 0x96, (byte) 0x80, (byte) 0x31, (byte) 0xFE, (byte) 0x45,
        (byte) 0x53, (byte) 0x43, (byte) 0x45, (byte) 0x20, (byte) 0x38, (byte) 0x2E, (byte) 0x30,
        (byte) 0x2D, (byte) 0x43, (byte) 0x31, (byte) 0x56, (byte) 0x30, (byte) 0x0D, (byte) 0x0A,
        (byte) 0x6F
    };

    // 3B F9 96 00 00 80 31 FE 45 53 43 45 37 20 47 43 4E 33 5E
    private static final byte[] GEMALTO_ATR_3 = {
        (byte) 0x3B, (byte) 0xF9, (byte) 0x96, (byte) 0x00, (byte) 0x00, (byte) 0x80, (byte) 0x31,
        (byte) 0xFE, (byte) 0x45, (byte) 0x53, (byte) 0x43, (byte) 0x45, (byte) 0x37, (byte) 0x20,
        (byte) 0x47, (byte) 0x43, (byte) 0x4E, (byte) 0x33, (byte) 0x5E
    };

    // 3B 9D 13 81 31 60 37 80 31 C0 69 4D 54 43 4F 53 73 02 02 04 40
    private static final byte[] GEMALTO_ATR_4 = {
        (byte) 0x3B, (byte) 0x9D, (byte) 0x13, (byte) 0x81, (byte) 0x31, (byte) 0x60, (byte) 0x37,
        (byte) 0x80, (byte) 0x31, (byte) 0xC0, (byte) 0x69, (byte) 0x4D, (byte) 0x54, (byte) 0x43,
        (byte) 0x4F, (byte) 0x53, (byte) 0x73, (byte) 0x02, (byte) 0x02, (byte) 0x04, (byte) 0x40
    };

    // 3B 9E 96 80 31 FE 45 53 43 45 20 38 2E 30 2D 43 32 56 30 0D 0A 6C
    private static final byte[] GEMALTO_ATR_5 = {
        (byte) 0x3B, (byte) 0x9E, (byte) 0x96, (byte) 0x80, (byte) 0x31, (byte) 0xFE, (byte) 0x45,
        (byte) 0x53, (byte) 0x43, (byte) 0x45, (byte) 0x20, (byte) 0x38, (byte) 0x2E, (byte) 0x30,
        (byte) 0x2D, (byte) 0x43, (byte) 0x32, (byte) 0x56, (byte) 0x30, (byte) 0x0D, (byte) 0x0A,
        (byte) 0x6C
    };

    // 3B F9 96 00 00 80 31 FE 45 53 43 45 37 20 20 00 20 20 07
    private static final byte[] GEMALTO_ATR_6 = {
        (byte) 0x3B, (byte) 0xF9, (byte) 0x96, (byte) 0x00, (byte) 0x00, (byte) 0x80, (byte) 0x31,
        (byte) 0xFE, (byte) 0x45, (byte) 0x53, (byte) 0x43, (byte) 0x45, (byte) 0x37, (byte) 0x20,
        (byte) 0x20, (byte) 0x00, (byte) 0x20, (byte) 0x20, (byte) 0x07
    };

    // 3B F9 96 00 00 80 31 FE 45 53 43 45 37 20 47 4E 33 5E
    private static final byte[] GEMALTO_ATR_7 = {
        (byte) 0x3B, (byte) 0xF9, (byte) 0x96, (byte) 0x00, (byte) 0x00, (byte) 0x80, (byte) 0x31,
        (byte) 0xFE, (byte) 0x45, (byte) 0x53, (byte) 0x43, (byte) 0x45, (byte) 0x37, (byte) 0x20,
        (byte) 0x47, (byte) 0x4E, (byte) 0x33, (byte) 0x5E
    };

    // Apollo (pre-2014 cards)
    // 3B B9 18 00 81 31 FE 9E 80 73 FF 61 40 83 00 00 00 DF
    private static final byte[] APOLLO_ATR = {
            (byte) 0x3B, (byte) 0xB9, (byte) 0x18, (byte) 0x00, (byte) 0x81, (byte) 0x31, (byte) 0xFE,
            (byte) 0x9E, (byte) 0x80, (byte) 0x73, (byte) 0xFF, (byte) 0x61, (byte) 0x40, (byte) 0x83,
            (byte) 0x00, (byte) 0x00, (byte) 0x00, (byte) 0xDF
    };


    /**
     * Factory method to create the appropriate card instance based on ATR
     */
    public static SerbianEidCard fromAtr(byte[] atr, Reader reader) throws Exception {
        CardType type = detectCardType(atr);

        return switch (type) {
            case GEMALTO -> {
                Log.d(TAG, "Detected card type: GEMALTO");
                yield new GemaltoEidCard(reader);
            }
            case APOLLO -> {
                Log.d(TAG, "Detected card type: APOLLO");
                yield new ApolloEidCard(reader);
            }
            default -> throw new Exception("Unknown card type - not a Serbian eID card");
        };
    }

    /**
     * Factory method to create the appropriate card instance based on ATR string
     */
    public static SerbianEidCard fromAtrString(String atrString, Reader reader) throws Exception {
        byte[] atr = parseAtrString(atrString);
        return fromAtr(atr, reader);
    }

    /**
     * Parse ATR string (hex format like "3B FF 94 00...") to byte array
     */
    private static byte[] parseAtrString(String atrString) {
        String[] hexBytes = atrString.trim().split("\\s+");
        byte[] atr = new byte[hexBytes.length];
        for (int i = 0; i < hexBytes.length; i++) {
            atr[i] = (byte) Integer.parseInt(hexBytes[i], 16);
        }
        return atr;
    }

    /**
     * Check if ATR matches known Serbian eID cards
     */
    public static boolean isSerbianEidCard(byte[] atr) {
        Log.d(TAG, "Checking if ATR corresponds to Serbian eID card (by bytes):");
        return detectCardType(atr) != CardType.UNKNOWN;
    }

    /**
     * Check if ATR string matches known Serbian eID cards
     */
    public static boolean isSerbianEidCard(String atrString) {
        if (BuildConfig.DEBUG) {
            Log.d(TAG, "Checking if ATR string corresponds to Serbian eID card: " + atrString);
        }
        try {
            byte[] atr = parseAtrString(atrString);
            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Parsed ATR bytes: " + Arrays.toString(atr));
            }
            return isSerbianEidCard(atr);
        } catch (Exception e) {
            return false;
        }
    }

    /**
     * Detect card type from ATR - exact matching only
     */
    public static CardType detectCardType(byte[] atr) {
        if (Arrays.equals(atr, GEMALTO_ATR_1)) return CardType.GEMALTO;
        if (Arrays.equals(atr, GEMALTO_ATR_2)) return CardType.GEMALTO;
        if (Arrays.equals(atr, GEMALTO_ATR_3)) return CardType.GEMALTO;
        if (Arrays.equals(atr, GEMALTO_ATR_4)) return CardType.GEMALTO;
        if (Arrays.equals(atr, GEMALTO_ATR_5)) return CardType.GEMALTO;
        if (Arrays.equals(atr, GEMALTO_ATR_6)) return CardType.GEMALTO;
        if (Arrays.equals(atr, GEMALTO_ATR_7)) return CardType.GEMALTO;
        if (Arrays.equals(atr, APOLLO_ATR)) return CardType.APOLLO;
        return CardType.UNKNOWN;
    }

    /**
     * Initialize card-specific setup (e.g., selecting AID for Gemalto)
     */
    public abstract void initialize() throws Exception;

    /**
     * Read all data from Serbian eID card
     */
    public EidInfo readEidInfo() throws Exception {
        EidInfo info = new EidInfo();

        try {
            // Store ATR
            try {
                info.cardAtr = reader.getAtrString();
            } catch (Exception e) {
                Log.w(TAG, "Could not get ATR string: " + e.getMessage());
            }

            Log.d(TAG, "Reading document data...");
            Map<Integer, byte[]> documentData = readFile(DOCUMENT_FILE);
            parseDocumentData(info, documentData);

            Log.d(TAG, "Reading personal data...");
            Map<Integer, byte[]> personalData = readFile(PERSONAL_FILE);
            parsePersonalData(info, personalData);

            Log.d(TAG, "Reading residence data...");
            Map<Integer, byte[]> residenceData = readFile(RESIDENCE_FILE);
            parseResidenceData(info, residenceData);

            Log.d(TAG, "Reading photo...");
            byte[] photoBytes = readPhotoFile();
            if (photoBytes != null && photoBytes.length > 0) {
                Log.d(TAG, "Decoding JPEG bytes to Bitmap: " + photoBytes.length + " bytes");

                // Store the original JPEG bytes for high-quality PDF export
                info.photoJpegBytes = photoBytes;

                info.photo = android.graphics.BitmapFactory.decodeByteArray(photoBytes, 0, photoBytes.length);
                if (info.photo != null) {
                    Log.d(TAG, "Bitmap decoded successfully: " + info.photo.getWidth() + "x" + info.photo.getHeight());
                } else {
                    Log.w(TAG, "BitmapFactory returned null - JPEG decoding failed");
                }
            } else {
                Log.w(TAG, "Photo bytes are null or empty");
            }

            Log.d(TAG, "Successfully read all eID data");
            return info;

        } catch (Exception e) {
            Log.e(TAG, "Error reading eID data", e);
            throw new Exception("Failed to read eID data: " + e.getMessage(), e);
        }
    }

    /**
     * Read a file from the card (implementation specific)
     */
    protected abstract Map<Integer, byte[]> readFile(byte[] fileId) throws Exception;

    /**
     * Read photo file from the card (implementation specific)
     */
    protected abstract byte[] readPhotoFile() throws Exception;

    /**
     * Parse document data using base-relative offsets.
     * Both Apollo and Gemalto share the same tag numbering scheme.
     *   base+1 = doc reg no, +4 = issuing date, +5 = expiry date, +6 = issuing authority
     */
    protected void parseDocumentData(EidInfo info, Map<Integer, byte[]> data) {
        if (data.isEmpty()) return;
        int base = baseTag(data);
        Log.d(TAG, "Document file base tag: 0x" + Integer.toHexString(base));
        info.documentRegNo    = getByOffset(data, base, 1);
        info.issuingDate      = getByOffset(data, base, 4);
        info.expiryDate       = getByOffset(data, base, 5);
        info.issuingAuthority = getByOffset(data, base, 6);
    }

    /**
     * Parse personal data using base-relative offsets.
     *   base+0 = personal number, +1 = surname, +2 = given name, +3 = parent given name,
     *   +4 = sex, +5 = place of birth, +6 = municipality of birth,
     *   +7 = state of birth, +8 = date of birth
     */
    protected void parsePersonalData(EidInfo info, Map<Integer, byte[]> data) {
        if (data.isEmpty()) return;
        int base = baseTag(data);
        Log.d(TAG, "Personal file base tag: 0x" + Integer.toHexString(base));
        info.personalNumber      = getByOffset(data, base, 0);
        info.surname             = getByOffset(data, base, 1);
        info.givenName           = getByOffset(data, base, 2);
        info.parentGivenName     = getByOffset(data, base, 3);
        info.sex                 = getByOffset(data, base, 4);
        info.placeOfBirth        = getByOffset(data, base, 5);
        info.municipalityOfBirth = getByOffset(data, base, 6);
        info.stateOfBirth        = getByOffset(data, base, 7);
        info.dateOfBirth         = getByOffset(data, base, 8);
    }

    /**
     * Parse residence data using base-relative offsets.
     *   base+0 = state, +1 = municipality, +2 = place, +3 = street, +4 = house number,
     *   +5 = house letter, +6 = entrance, +7 = floor, +10 = apartment number,
     *   +12 = address date
     */
    protected void parseResidenceData(EidInfo info, Map<Integer, byte[]> data) {
        if (data.isEmpty()) return;
        int base = baseTag(data);
        Log.d(TAG, "Residence file base tag: 0x" + Integer.toHexString(base));
        info.state           = getByOffset(data, base, 0);
        info.municipality    = getByOffset(data, base, 1);
        info.place           = getByOffset(data, base, 2);
        info.street          = getByOffset(data, base, 3);
        info.houseNumber     = getByOffset(data, base, 4);
        info.houseLetter     = getByOffset(data, base, 5);
        info.entrance        = getByOffset(data, base, 6);
        info.floor           = getByOffset(data, base, 7);
        info.apartmentNumber = getByOffset(data, base, 10);
        info.addressDate     = getByOffset(data, base, 12);
    }

    /**
     * Parse TLV (Tag-Length-Value) encoded data
     * Format: [tag 16bit LE] [len 16bit LE] [len bytes of data] ...
     */
    protected Map<Integer, byte[]> parseTlv(byte[] bytes) {
        Map<Integer, byte[]> result = new HashMap<>();

        if (bytes == null || bytes.length == 0) {
            Log.w(TAG, "parseTlv called with null or empty bytes");
            return result;
        }

        // Log first 32 bytes as hex for diagnostics
        if (BuildConfig.DEBUG) {
            StringBuilder hexDump = new StringBuilder("parseTlv raw first bytes (" + bytes.length + " total): ");
            for (int i = 0; i < Math.min(32, bytes.length); i++) {
                hexDump.append(String.format("%02X ", bytes[i] & 0xFF));
            }
            Log.d(TAG, hexDump.toString());
        }

        ByteBuffer buffer = ByteBuffer.wrap(bytes).order(ByteOrder.LITTLE_ENDIAN);

        while (buffer.remaining() > 4) {
            int posBeforeTag = buffer.position();
            char tag = buffer.getChar();  // 16-bit tag (LE)
            char length = buffer.getChar();  // 16-bit length (LE)

            Log.d(TAG, String.format("  TLV entry at offset %d: tag=0x%04X (%d), length=%d",
                    posBeforeTag, (int) tag, (int) tag, (int) length));

            if (tag == 0) {
                // Zero tag means we've hit zero-padding at the end of the file — stop parsing.
                Log.d(TAG, "  tag=0 encountered, stopping parse (zero padding)");
                break;
            }

            if (length > buffer.remaining()) {
                Log.w(TAG, "Invalid TLV length: " + (int) length + ", remaining: " + buffer.remaining()
                        + " — stopping parse. Check if tags are big-endian on this card.");
                break;
            }

            byte[] value = new byte[(int) length];
            buffer.get(value);

            // Log value as string and hex for short values
            if (BuildConfig.DEBUG && length <= 32) {
                String asString = new String(value, java.nio.charset.StandardCharsets.UTF_8).trim();
                StringBuilder valHex = new StringBuilder();
                for (byte b : value) valHex.append(String.format("%02X ", b & 0xFF));
                Log.d(TAG, "    value (str): \"" + asString + "\"  hex: " + valHex);
            }

            result.put((int) tag, value);
        }

        Log.d(TAG, "Parsed " + result.size() + " TLV entries");
        //noinspection ConstantValue
        if (result.isEmpty() && bytes.length > 0) {
            Log.w(TAG, "parseTlv returned 0 entries despite " + bytes.length
                    + " bytes of data — the TLV format may not match (wrong endianness or unexpected structure)");
        }
        return result;
    }

    /**
     * Returns the smallest non-zero tag key present in the map, which serves as the
     * base from which all field offsets are calculated.
     * Tag 0 is skipped — it only appears from zero-padded trailing bytes in fixed-size files.
     */
    protected int baseTag(Map<Integer, byte[]> data) {
        int base = Integer.MAX_VALUE;
        for (int key : data.keySet()) {
            if (key != 0 && key < base) base = key;
        }
        return base;
    }

    /** Look up a value by (base + offset). */
    protected String getByOffset(Map<Integer, byte[]> data, int base, int offset) {
        return getString(data, base + offset);
    }

    /**
     * Helper to get string value from TLV data
     */
    protected String getString(Map<Integer, byte[]> data, int tag) {
        byte[] value = data.get(tag);
        if (value == null) return null;
        return new String(value, java.nio.charset.StandardCharsets.UTF_8).trim();
    }

    /**
     * Data container for Serbian eID information
     */
    public static class EidInfo implements Serializable {
        // Technical details
        public String cardAtr;  // Answer To Reset

        // Document data
        public String documentRegNo;
        public String issuingDate;
        public String expiryDate;
        public String issuingAuthority;

        // Personal data
        public String personalNumber;
        public String surname;
        public String givenName;
        public String parentGivenName;
        public String sex;
        public String placeOfBirth;
        public String municipalityOfBirth;
        public String stateOfBirth;
        public String dateOfBirth;

        // Residence data
        public String state;
        public String municipality;
        public String place;
        public String street;
        public String houseNumber;
        public String houseLetter;
        public String entrance;
        public String floor;
        public String apartmentNumber;
        public String addressDate;

        // Photo (transient because Bitmap is not Serializable)
        public transient Bitmap photo;

        // Original JPEG bytes from card (for high-quality PDF export)
        public transient byte[] photoJpegBytes;

        @NonNull
        @Override
        public String toString() {
            StringBuilder sb = new StringBuilder();

            sb.append("Document:\n");
            sb.append("  Document No: ").append(documentRegNo).append("\n");
            sb.append("  Issued: ").append(issuingDate).append("\n");
            sb.append("  Expires: ").append(expiryDate).append("\n");
            sb.append("  Authority: ").append(issuingAuthority).append("\n");

            sb.append("\nPersonal:\n");
            sb.append("  Name: ").append(givenName).append(" (").append(parentGivenName).append(") ").append(surname).append("\n");
            sb.append("  Personal No: ").append(personalNumber).append("\n");
            sb.append("  Sex: ").append(sex).append("\n");
            sb.append("  Born: ").append(dateOfBirth).append(", ").append(placeOfBirth);
            if (municipalityOfBirth != null && !municipalityOfBirth.isEmpty()) {
                sb.append(", ").append(municipalityOfBirth);
            }
            if (stateOfBirth != null && !stateOfBirth.isEmpty()) {
                sb.append(", ").append(stateOfBirth);
            }
            sb.append("\n");

            sb.append("\nResidence:\n");
            sb.append("  Address: ").append(street).append(" ").append(houseNumber);
            if (houseLetter != null && !houseLetter.isEmpty()) {
                sb.append(houseLetter);
            }
            if (entrance != null && !entrance.isEmpty()) {
                sb.append(", entrance ").append(entrance);
            }
            if (floor != null && !floor.isEmpty()) {
                sb.append(", floor ").append(floor);
            }
            if (apartmentNumber != null && !apartmentNumber.isEmpty()) {
                sb.append(", apt ").append(apartmentNumber);
            }
            sb.append("\n");
            sb.append("  ").append(place).append(", ").append(municipality).append(", ").append(state).append("\n");
            if (addressDate != null && !addressDate.isEmpty()) {
                sb.append("  Address date: ").append(addressDate).append("\n");
            }

            return sb.toString();
        }
    }
}

