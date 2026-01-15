package com.mmcentar.plavicelik;

import android.content.Context;
import android.content.res.Resources;
import android.graphics.Bitmap;
import android.graphics.BitmapFactory;
import android.graphics.Canvas;
import android.graphics.Color;
import android.graphics.Paint;
import android.graphics.Typeface;
import android.graphics.pdf.PdfDocument;
import android.os.Environment;
import android.util.Log;

import java.io.File;
import java.io.FileOutputStream;
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Exports Serbian eID data to PDF format matching the official government reader application
 *
 * This class uses the Arimo font, which is licensed under the Apache License 2.0.
 * Copyright 2020 The Arimo Project Authors (https://github.com/googlefonts/Arimo)
 * See res/raw/arimo_license.txt for the full license text.
 */
public class PdfExporter {
    private static final String TAG = "PdfExporter";

    // Page dimensions (A4 at 72 DPI: 210mm x 297mm)
    private static final int PAGE_WIDTH = 595;  // 210mm at 72 DPI
    private static final int PAGE_HEIGHT = 842;  // 297mm at 72 DPI

    // Margins: 20mm all around (20mm = 56.7pt at 72 DPI)
    private static final int MARGIN = 60;  // 57=20mm
    private static final int TOP_MARGIN = 60;  // 57=20mm
    private static final int BOTTOM_MARGIN = 77;  // 71=25mm

    // Font sizes (exact specifications)
    private static final float TITLE_SIZE = 13f;  // 13pt
    private static final float NORMAL_SIZE = 11f;  // 11pt for everything else
    private static final float FOOTER_SIZE = 9f;  // 9pt for footer note

    // Photo dimensions: 40mm x 55mm (at 72 DPI: 1mm = 2.834645669pt)
    private static final int PHOTO_WIDTH = 118;   // 40mm = 113.386pt
    private static final int PHOTO_HEIGHT = 163;  // 55mm = 155.905pt

    // Label column width: 32mm (narrower to force wrapping like official format)
    private static final int LABEL_COL_WIDTH = 132;  // 32mm = 90.709pt
    private static final float FIELD_PADDING = 8;  // ~3mm internal padding for labels

    // Line thickness: 1pt, pure black
    private static final int BORDER_COLOR = Color.BLACK;
    private static final float LINE_WIDTH = 1f;  // 1pt

    private final Context context;
    private Paint textPaint;
    private Paint titlePaint;
    private Paint headerPaint;
    private Paint footerPaint;
    private Paint borderPaint;
    private Paint fillPaint;

    public PdfExporter(Context context) {
        this.context = context;
        initializePaints();
    }

    private void initializePaints() {
        // Load Arial (or a font that's metric-compatible) from resources
        Typeface arialTypeface;
        try {
            arialTypeface = androidx.core.content.res.ResourcesCompat.getFont(context, R.font.arimo);
            Log.d(TAG, "Loaded Arimo font successfully");
        } catch (Exception e) {
            Log.w(TAG, "Failed to load Arimo font, using sans-serif fallback", e);
            arialTypeface = Typeface.create("sans-serif", Typeface.NORMAL);
        }

        // Regular text (11pt)
        textPaint = new Paint();
        textPaint.setColor(Color.BLACK);
        textPaint.setTextSize(NORMAL_SIZE);
        textPaint.setTypeface(arialTypeface);
        textPaint.setAntiAlias(true);
        textPaint.setSubpixelText(true);  // Enable subpixel text positioning for better spacing
        textPaint.setHinting(Paint.HINTING_OFF);  // Disable hinting for more accurate metrics
        textPaint.setLetterSpacing(0.0f);  // Default letter spacing (adjust if needed)
        textPaint.setFlags(textPaint.getFlags() | Paint.LINEAR_TEXT_FLAG);  // Linear text scaling

        // Title text (13pt)
        titlePaint = new Paint();
        titlePaint.setColor(Color.BLACK);
        titlePaint.setTextSize(TITLE_SIZE);
        titlePaint.setTypeface(arialTypeface);
        titlePaint.setAntiAlias(true);
        titlePaint.setSubpixelText(true);
        titlePaint.setHinting(Paint.HINTING_OFF);
        titlePaint.setLetterSpacing(0.02f);
        titlePaint.setFlags(titlePaint.getFlags() | Paint.LINEAR_TEXT_FLAG);

        // Header text (11pt, same as normal)
        headerPaint = new Paint();
        headerPaint.setColor(Color.BLACK);
        headerPaint.setTextSize(NORMAL_SIZE);
        headerPaint.setTypeface(arialTypeface);
        headerPaint.setAntiAlias(true);
        headerPaint.setSubpixelText(true);
        headerPaint.setHinting(Paint.HINTING_OFF);
        headerPaint.setLetterSpacing(0.0f);
        headerPaint.setFlags(headerPaint.getFlags() | Paint.LINEAR_TEXT_FLAG);

        // Footer text (9pt)
        footerPaint = new Paint();
        footerPaint.setColor(Color.BLACK);
        footerPaint.setTextSize(FOOTER_SIZE);
        footerPaint.setTypeface(arialTypeface);
        footerPaint.setAntiAlias(true);
        footerPaint.setSubpixelText(true);
        footerPaint.setHinting(Paint.HINTING_OFF);
        footerPaint.setLetterSpacing(-0.01f);
        footerPaint.setFlags(footerPaint.getFlags() | Paint.LINEAR_TEXT_FLAG);

        // Border (1pt, pure black)
        borderPaint = new Paint();
        borderPaint.setColor(BORDER_COLOR);
        borderPaint.setStyle(Paint.Style.STROKE);
        borderPaint.setStrokeWidth(LINE_WIDTH);
    }

    /**
     * Generate filename for eID export
     * @param eidInfo The eID information
     * @return Suggested filename in format "LK FirstName LastName YYYY-MM-DD.pdf"
     */
    public static String generateFileName(SerbianEidCard.EidInfo eidInfo) {
        // Format: "LK FirstName LastName YYYY-MM-DD.pdf"
        String firstName = eidInfo.givenName != null ? eidInfo.givenName : "Unknown";
        String lastName = eidInfo.surname != null ? eidInfo.surname : "Unknown";

        // Convert to Latin and capitalize properly
        firstName = normalizeNameForFilename(firstName);
        lastName = normalizeNameForFilename(lastName);

        SimpleDateFormat sdf = new SimpleDateFormat("yyyy-MM-dd", Locale.US);
        String dateStr = sdf.format(new Date());

        return "LK " + firstName + " " + lastName + " " + dateStr + ".pdf";
    }

    /**
     * Normalize a name for use in filename: convert Cyrillic to Latin, capitalize properly
     * @param name The name to normalize
     * @return Normalized name (e.g., "АНА МАРИЈА" -> "Ana Marija")
     */
    private static String normalizeNameForFilename(String name) {
        if (name == null || name.isEmpty()) {
            return name;
        }

        // Convert Cyrillic to Latin
        name = cyrillicToLatin(name);

        // Split by spaces to handle multi-part names
        String[] parts = name.split("\\s+");
        StringBuilder result = new StringBuilder();

        for (String part : parts) {
            if (part.isEmpty()) continue;

            // Capitalize first letter, lowercase the rest
            String normalized = part.substring(0, 1).toUpperCase(Locale.ROOT) +
                              part.substring(1).toLowerCase(Locale.ROOT);

            if (result.length() > 0) {
                result.append(" ");
            }
            result.append(normalized);
        }

        return result.toString();
    }

    /**
     * Convert Serbian Cyrillic text to Latin script
     * @param text Text in Cyrillic
     * @return Text in Latin script
     */
    private static String cyrillicToLatin(String text) {
        if (text == null) return null;

        // Serbian Cyrillic to Latin mapping
        String[][] mapping = {
            {"А", "A"}, {"а", "a"},
            {"Б", "B"}, {"б", "b"},
            {"В", "V"}, {"в", "v"},
            {"Г", "G"}, {"г", "g"},
            {"Д", "D"}, {"д", "d"},
            {"Ђ", "Đ"}, {"ђ", "đ"},
            {"Е", "E"}, {"е", "e"},
            {"Ж", "Ž"}, {"ж", "ž"},
            {"З", "Z"}, {"з", "z"},
            {"И", "I"}, {"и", "i"},
            {"Ј", "J"}, {"ј", "j"},
            {"К", "K"}, {"к", "k"},
            {"Л", "L"}, {"л", "l"},
            {"Љ", "Lj"}, {"љ", "lj"},
            {"М", "M"}, {"м", "m"},
            {"Н", "N"}, {"н", "n"},
            {"Њ", "Nj"}, {"њ", "nj"},
            {"О", "O"}, {"о", "o"},
            {"П", "P"}, {"п", "p"},
            {"Р", "R"}, {"р", "r"},
            {"С", "S"}, {"с", "s"},
            {"Т", "T"}, {"т", "t"},
            {"Ћ", "Ć"}, {"ћ", "ć"},
            {"У", "U"}, {"у", "u"},
            {"Ф", "F"}, {"ф", "f"},
            {"Х", "H"}, {"х", "h"},
            {"Ц", "C"}, {"ц", "c"},
            {"Ч", "Č"}, {"ч", "č"},
            {"Џ", "Dž"}, {"џ", "dž"},
            {"Ш", "Š"}, {"ш", "š"}
        };

        String result = text;
        for (String[] pair : mapping) {
            result = result.replace(pair[0], pair[1]);
        }

        return result;
    }

    /**
     * Export eID data to PDF at user-selected URI (for Storage Access Framework)
     * @param eidInfo The eID information to export
     * @param uri The URI where to save the PDF
     * @return true if successful, false otherwise
     */
    public boolean exportToPdf(SerbianEidCard.EidInfo eidInfo, android.net.Uri uri) {
        try {
            // Create PDF document
            PdfDocument document = new PdfDocument();
            PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create();
            PdfDocument.Page page = document.startPage(pageInfo);
            Canvas canvas = page.getCanvas();

            // Draw content
            drawContent(canvas, eidInfo);

            document.finishPage(page);

            // Write to URI using ContentResolver
            java.io.OutputStream outputStream = context.getContentResolver().openOutputStream(uri);
            if (outputStream != null) {
                document.writeTo(outputStream);
                outputStream.close();
                document.close();

                Log.d(TAG, "PDF created successfully at: " + uri.toString());
                return true;
            } else {
                Log.e(TAG, "Failed to open output stream for URI: " + uri);
                document.close();
                return false;
            }

        } catch (Exception e) {
            Log.e(TAG, "Failed to create PDF", e);
            return false;
        }
    }

    /**
     * Export eID data to PDF file (legacy method for direct file access)
     * @param eidInfo The eID information to export
     * @return File object of the created PDF, or null if failed
     */
    public File exportToPdf(SerbianEidCard.EidInfo eidInfo) {
        try {
            // Create file name
            String fileName = generateFileName(eidInfo);
            File pdfFile = new File(getOutputDirectory(), fileName);

            // Create PDF document
            PdfDocument document = new PdfDocument();
            PdfDocument.PageInfo pageInfo = new PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, 1).create();
            PdfDocument.Page page = document.startPage(pageInfo);
            Canvas canvas = page.getCanvas();

            // Draw content
            drawContent(canvas, eidInfo);

            document.finishPage(page);

            // Write to file
            document.writeTo(new FileOutputStream(pdfFile));
            document.close();

            Log.d(TAG, "PDF created successfully: " + pdfFile.getAbsolutePath());
            return pdfFile;

        } catch (Exception e) {
            Log.e(TAG, "Failed to create PDF", e);
            return null;
        }
    }

    private void drawContent(Canvas canvas, SerbianEidCard.EidInfo eidInfo) {
        float y = TOP_MARGIN;
        int x = MARGIN;

        // Top horizontal line
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);

        // Title (13pt, NOT bold) - with internal margin, vertically centered
        int titleAreaHeight = 30;  // Height of title area

        // Calculate vertical center position for text
        Paint.FontMetrics fm = titlePaint.getFontMetrics();
        float textHeight = fm.descent - fm.ascent;
        float textOffset = (textHeight / 2) - fm.descent;
        int titleY = (int)y + (titleAreaHeight / 2) + (int)textOffset;

        canvas.drawText("ČITAČ ELEKTRONSKE LIČNE KARTE: ŠTAMPA PODATAKA", x + FIELD_PADDING, titleY, titlePaint);
        y += titleAreaHeight;

        // Bottom horizontal line under title
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);
        y += 15;

        // Draw photo on the LEFT with border
        int photoX = x;
        int photoY = (int) y;
        drawPhotoSimple(canvas, eidInfo, photoX, photoY);

        y = photoY + PHOTO_HEIGHT + 10;

        // Horizontal line after photo
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);

        // "Podaci o građaninu" section header - with internal margin, vertically centered
        float sectionAreaHeight = 25;
        Paint sectionPaint = new Paint(textPaint);
        sectionPaint.setTextSize(NORMAL_SIZE);

        // Calculate vertical center position
        Paint.FontMetrics sectionFm = sectionPaint.getFontMetrics();
        float sectionTextHeight = sectionFm.descent - sectionFm.ascent;
        float sectionTextOffset = (sectionTextHeight / 2) - sectionFm.descent;
        float sectionY = y + (sectionAreaHeight / 2) + sectionTextOffset;

        canvas.drawText("Podaci o građaninu", x + FIELD_PADDING, sectionY, sectionPaint);
        y += sectionAreaHeight;

        // Horizontal line under section header
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);
        y += 3;

        // Personal data fields - using table layout with label column width
        int labelColWidth = LABEL_COL_WIDTH;  // Width for label column
        y = drawTableRow(canvas, "Prezime:", eidInfo.surname, x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Ime:", eidInfo.givenName, x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Ime jednog roditelja:", eidInfo.parentGivenName, x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Datum rođenja:", formatDate(eidInfo.dateOfBirth), x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Mesto rođenja, opština i država:", formatBirthPlace(eidInfo), x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Prebivalište i adresa stana:", formatResidenceAndAddress(eidInfo), x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Datum promene adrese:", formatAddressDateSimple(eidInfo), x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "JMBG:", eidInfo.personalNumber, x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Pol:", eidInfo.sex, x, y, labelColWidth);

        // Horizontal line
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);

        // "Podaci o dokumentu" section header - with internal margin, vertically centered
        sectionY = y + (sectionAreaHeight / 2) + sectionTextOffset;
        canvas.drawText("Podaci o dokumentu", x + FIELD_PADDING, sectionY, sectionPaint);
        y += sectionAreaHeight;

        // Horizontal line under section header
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);
        y += 3;

        // Document data fields - using same table layout
        y = drawTableRow(canvas, "Dokument izdaje:", eidInfo.issuingAuthority, x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Broj dokumenta:", eidInfo.documentRegNo, x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Datum izdavanja:", formatDate(eidInfo.issuingDate), x, y, labelColWidth) + 1;
        y = drawTableRow(canvas, "Važi do:", formatDate(eidInfo.expiryDate), x, y, labelColWidth);

        // Double horizontal line
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);
        y += 3;
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);

        // Timestamp - with internal padding and vertical centering
        int timestampAreaHeight = 28;
        SimpleDateFormat sdf = new SimpleDateFormat("dd.MM.yyyy", Locale.getDefault());
        String timestamp = "Datum štampe: " + sdf.format(new Date()) + ".";

        // Calculate vertical center position
        Paint.FontMetrics timestampFm = textPaint.getFontMetrics();
        float timestampTextHeight = timestampFm.descent - timestampFm.ascent;
        float timestampTextOffset = (timestampTextHeight / 2) - timestampFm.descent;
        int timestampY = (int)y + (timestampAreaHeight / 2) + (int)timestampTextOffset;

        canvas.drawText(timestamp, x + FIELD_PADDING, timestampY, textPaint);
        y += timestampAreaHeight;
        int slack = (PAGE_HEIGHT - BOTTOM_MARGIN - 34 - (int)y);
        if (slack > 0) {
            y += slack;
        }
        // Horizontal line
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);
        y += 15;

        // Footer disclaimer text (9pt) - using initialized footerPaint
        String footer = "U čipu lične karte, podaci o imenu i prezimenu imaoca lične karte ispisani su na nacionalnom pismu onako kako su " +
                       "ispisani na samom obrascu lične karte, dok su ostali podaci ispisani latiničkim pismom.";
        drawMultilineText(canvas, footer, x, (int)y, PAGE_WIDTH - MARGIN * 2, footerPaint);

        y += 19;
        canvas.drawLine(x, y, PAGE_WIDTH - MARGIN, y, borderPaint);
    }

    /**
     * Draw a table-like row with invisible borders and text wrapping in both columns
     * Labels in left column, values in right column with proper alignment
     */
    private float drawTableRow(Canvas canvas, String label, String value, float x, float y, int labelWidth) {
        if (value == null) value = "";

        Paint labelPaint = new Paint(textPaint);
        labelPaint.setTextSize(NORMAL_SIZE);

        // Calculate available widths for wrapping
        int labelAvailWidth = (int) (labelWidth - FIELD_PADDING*3/2);  // Subtract padding on both sides
        int valueAvailWidth = (int) ((PAGE_WIDTH - MARGIN - x - labelWidth) - FIELD_PADDING*3/2);

        // Wrap label text
        java.util.List<String> labelLines = wrapText(label, labelAvailWidth, labelPaint);

        // Wrap value text
        java.util.List<String> valueLines = wrapText(value, valueAvailWidth, textPaint);

        // Calculate row height based on the maximum number of lines
        float lineHeight = 13;
        float maxLines = Math.max(labelLines.size(), valueLines.size());
        float rowHeight = maxLines * lineHeight + 10f;

        // Draw label text (left column with padding)
        float labelX = x + FIELD_PADDING;
        float labelY = y + 13;
        for (String line : labelLines) {
            canvas.drawText(line, labelX, labelY, labelPaint);
            labelY += lineHeight;
        }

        // Draw value text (right column with padding)
        float valueX = x + labelWidth + FIELD_PADDING/2;
        float valueY = y + 13;
        for (String line : valueLines) {
            canvas.drawText(line, valueX, valueY, textPaint);
            valueY += lineHeight;
        }

        return y + rowHeight;
    }

    /**
     * Wrap text to fit within specified width
     */
    private java.util.List<String> wrapText(String text, int maxWidth, Paint paint) {
        java.util.List<String> lines = new java.util.ArrayList<>();
        if (text == null || text.isEmpty()) {
            return lines;
        }

        // Handle pre-existing line breaks
        String[] paragraphs = text.split("\n");
        for (String paragraph : paragraphs) {
            if (paragraph.isEmpty()) {
                lines.add("");
                continue;
            }

            String[] words = paragraph.split(" ");
            StringBuilder currentLine = new StringBuilder();

            for (String word : words) {
                String testLine = currentLine.length() == 0 ? word : currentLine + " " + word;
                float testWidth = paint.measureText(testLine);

                if (testWidth > maxWidth && currentLine.length() > 0) {
                    // Current line is full, save it and start new line
                    lines.add(currentLine.toString());
                    currentLine = new StringBuilder(word);
                } else {
                    currentLine = new StringBuilder(testLine);
                }
            }

            // Add the last line
            if (currentLine.length() > 0) {
                lines.add(currentLine.toString());
            }
        }

        return lines;
    }

    /**
     * Draw photo with simple border (official format)
     * Maintains aspect ratio, doesn't stretch - max dimensions 40x55mm
     * Uses original JPEG bytes when available for maximum quality
     */
    private void drawPhotoSimple(Canvas canvas, SerbianEidCard.EidInfo eidInfo, int x, int y) {
        try {
            Bitmap photo = eidInfo.photo;
            if (photo == null) {
                // Draw placeholder border
                canvas.drawRect(x, y, x + PHOTO_WIDTH, y + PHOTO_HEIGHT, borderPaint);
                return;
            }

            // If we have original JPEG bytes, decode them with highest quality settings
            if (eidInfo.photoJpegBytes != null && eidInfo.photoJpegBytes.length > 0) {
                Log.d(TAG, "Using original JPEG bytes for maximum quality: " + eidInfo.photoJpegBytes.length + " bytes");
                BitmapFactory.Options options = new BitmapFactory.Options();
                options.inPreferredConfig = Bitmap.Config.ARGB_8888;  // Highest quality
                options.inScaled = false;  // Don't scale during decode
                options.inDither = false;  // Don't dither
                options.inPreferQualityOverSpeed = true;  // Prefer quality

                photo = BitmapFactory.decodeByteArray(eidInfo.photoJpegBytes, 0, eidInfo.photoJpegBytes.length, options);
                if (photo == null) {
                    Log.w(TAG, "Failed to decode JPEG bytes, falling back to stored bitmap");
                    photo = eidInfo.photo;
                }
            }

            // Calculate scale to fit within PHOTO_WIDTH x PHOTO_HEIGHT without stretching
            float scaleW = (float) PHOTO_WIDTH / photo.getWidth();
            float scaleH = (float) PHOTO_HEIGHT / photo.getHeight();
            float scale = Math.min(scaleW, scaleH);  // Use minimum to avoid stretching

            int scaledWidth = (int) (photo.getWidth() * scale);
            int scaledHeight = (int) (photo.getHeight() * scale);

            // Use a paint with high quality filtering for best image quality
            Paint photoPaint = new Paint(Paint.FILTER_BITMAP_FLAG | Paint.ANTI_ALIAS_FLAG);
            photoPaint.setFilterBitmap(true);
            photoPaint.setDither(false);  // Don't dither for maximum quality

            // Draw border around the actual photo dimensions
            canvas.drawRect(x, y, x + scaledWidth, y + scaledHeight, borderPaint);

            // Draw the high-resolution bitmap directly to the canvas
            // Let the canvas handle the scaling - this preserves quality
            android.graphics.Rect srcRect = new android.graphics.Rect(0, 0, photo.getWidth(), photo.getHeight());
            android.graphics.Rect dstRect = new android.graphics.Rect(x, y, x + scaledWidth, y + scaledHeight);
            canvas.drawBitmap(photo, srcRect, dstRect, photoPaint);

        } catch (Exception e) {
            Log.e(TAG, "Error drawing photo", e);
            // Draw placeholder border with max dimensions
            canvas.drawRect(x, y, x + PHOTO_WIDTH, y + PHOTO_HEIGHT, borderPaint);
        }
    }

    /**
     * Draw multi-line text with word wrapping
     */
    private void drawMultilineText(Canvas canvas, String text, int x, int y, int maxWidth, Paint paint) {
        String[] words = text.split(" ");
        StringBuilder line = new StringBuilder();
        int lineY = y;

        for (String word : words) {
            String testLine = line.length() == 0 ? word : line + " " + word;
            float testWidth = paint.measureText(testLine);

            if (testWidth > maxWidth && line.length() > 0) {
                canvas.drawText(line.toString(), x, lineY, paint);
                lineY += 10;
                line = new StringBuilder(word);
            } else {
                line = new StringBuilder(testLine);
            }
        }

        if (line.length() > 0) {
            canvas.drawText(line.toString(), x, lineY, paint);
        }
    }

    private String formatDate(String date) {
        if (date == null || date.length() != 8) {
            return date;
        }
        // Convert DDMMYYYY to DD.MM.YYYY.
        return date.substring(0, 2) + "." + date.substring(2, 4) + "." + date.substring(4, 8) + ".";
    }

    private String formatBirthPlace(SerbianEidCard.EidInfo eidInfo) {
        StringBuilder sb = new StringBuilder();
        if (eidInfo.placeOfBirth != null && !eidInfo.placeOfBirth.isEmpty()) {
            sb.append(eidInfo.placeOfBirth);
        }
        if (eidInfo.communityOfBirth != null && !eidInfo.communityOfBirth.isEmpty()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(eidInfo.communityOfBirth);
        }
        if (eidInfo.stateOfBirth != null && !eidInfo.stateOfBirth.isEmpty()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(eidInfo.stateOfBirth);
        }
        return sb.toString();
    }

    /**
     * Format residence and address in official format:
     * "CITY, MUNICIPALITY, STREET NUMBER/FLOOR/APT" all on same line
     */
    private String formatResidenceAndAddress(SerbianEidCard.EidInfo eidInfo) {
        StringBuilder sb = new StringBuilder();

        // City, Municipality, Street Number/Floor/Apt
        if (eidInfo.place != null && !eidInfo.place.isEmpty()) {
            sb.append(eidInfo.place);
        }
        if (eidInfo.community != null && !eidInfo.community.isEmpty()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(eidInfo.community);
        }
        if (eidInfo.street != null && !eidInfo.street.isEmpty()) {
            if (sb.length() > 0) sb.append(", ");
            sb.append(eidInfo.street).append(" ");

            // Build house number with floor/apartment: e.g., "053/4/20"
            StringBuilder houseNum = new StringBuilder();
            if (eidInfo.houseNumber != null && !eidInfo.houseNumber.isEmpty()) {
                houseNum.append(eidInfo.houseNumber);
                if (eidInfo.houseLetter != null && !eidInfo.houseLetter.isEmpty()) {
                    houseNum.append(eidInfo.houseLetter);
                }
            }

            // Add floor and apartment with slashes
            if (eidInfo.floor != null && !eidInfo.floor.isEmpty()) {
                houseNum.append("/").append(eidInfo.floor);
            }
            if (eidInfo.apartmentNumber != null && !eidInfo.apartmentNumber.isEmpty()) {
                houseNum.append("/").append(eidInfo.apartmentNumber);
            }

            sb.append(houseNum.toString());
        }

        return sb.toString();
    }

    /**
     * Format address date simply for official format
     */
    private String formatAddressDateSimple(SerbianEidCard.EidInfo eidInfo) {
        if (eidInfo.addressDate != null && !eidInfo.addressDate.isEmpty()) {
            // Check if date is the invalid default value 01.01.0001
            if (eidInfo.addressDate.equals("01010001")) {
                return "Nije dostupan";
            }
            return formatDate(eidInfo.addressDate);
        }
        return "Nije dostupan";
    }

    private File getOutputDirectory() {
        // Use Downloads directory for PDFs
        File downloadsDir = Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS);
        if (!downloadsDir.exists()) {
            downloadsDir.mkdirs();
        }
        return downloadsDir;
    }
}

