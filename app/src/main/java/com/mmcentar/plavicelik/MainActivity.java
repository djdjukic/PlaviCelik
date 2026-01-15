package com.mmcentar.plavicelik;

import android.annotation.SuppressLint;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.hardware.usb.UsbDevice;
import android.hardware.usb.UsbManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.util.Log;
import android.view.Menu;
import android.view.MenuItem;

import androidx.activity.result.ActivityResultLauncher;
import androidx.activity.result.contract.ActivityResultContracts;
import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.fragment.app.Fragment;
import androidx.navigation.NavController;
import androidx.navigation.Navigation;
import androidx.navigation.ui.AppBarConfiguration;
import androidx.navigation.ui.NavigationUI;

import com.google.android.material.snackbar.Snackbar;
import com.mmcentar.plavicelik.databinding.ActivityMainBinding;

import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.ScheduledFuture;
import java.util.concurrent.TimeUnit;
import java.util.concurrent.atomic.AtomicBoolean;

import amlib.ccid.Reader;
import amlib.ccid.ReaderException;
import amlib.ccid.SCError;
import amlib.hw.HWType;
import amlib.hw.HardwareInterface;
import amlib.hw.ReaderHwException;

public class MainActivity extends AppCompatActivity {

    private static final String TAG = "Alcor-7816";
    private static final String ACTION_USB_PERMISSION = "com.alcorlink.smartcard.USB_PERMISSION";
    private static final long CARD_POLL_INTERVAL_MS = 500;
    private static final int REQUEST_STORAGE_PERMISSION = 100;

    // Activity Result Launcher for creating PDF documents
    private ActivityResultLauncher<Intent> createDocumentLauncher;

    // Listener interface for card events
    public interface CardStatusListener {
        void onReaderConnected();
        void onReaderDisconnected();
        void onCardInserted();
        void onCardRemoved();
        void onAtrRead(String atr);
        void onEidDataRead(SerbianEidCard.EidInfo eidInfo);
        void onError(String message);
        void onStatusChanged(String status);
    }

    private AppBarConfiguration appBarConfiguration;
    private ActivityMainBinding binding;
    private UsbManager uManager;
    private HardwareInterface mMyDev;
    private PendingIntent mPermissionIntent;
    private Reader mReader;
    private static final byte mSlotNum = 0;

    private ExecutorService executorService;
    private ScheduledExecutorService cardPollingExecutor;
    private ScheduledFuture<?> cardPollingFuture;
    private Handler mainHandler;
    private CardStatusListener cardStatusListener;

    private final AtomicBoolean isReaderOpen = new AtomicBoolean(false);
    private final AtomicBoolean isPerformingOperation = new AtomicBoolean(false);
    private volatile int lastCardStatus = SCError.READER_NO_CARD;
    private boolean showTechnicalDetails = false; // Track menu checkbox state
    private SerbianEidCard.EidInfo currentEidInfo = null; // Store current eID data for PDF export
    private BillingManager billingManager; // In-app purchase manager

    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.applyLanguage(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        // Initialize Activity Result Launcher for PDF creation
        createDocumentLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                if (result.getResultCode() == RESULT_OK && result.getData() != null) {
                    android.net.Uri uri = result.getData().getData();
                    if (uri != null) {
                        handlePdfSaveResult(uri);
                        performPdfExport(uri);
                    }
                }
            }
        );

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setSupportActionBar(binding.toolbar);

        // Handle edge-to-edge display - extend toolbar into status bar, handle FAB for nav bar
        androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
            androidx.core.graphics.Insets insets = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());

            // Add top padding to toolbar for status bar (extends navy blue into status bar)
            binding.toolbar.setPadding(
                binding.toolbar.getPaddingLeft(),
                insets.top,
                binding.toolbar.getPaddingRight(),
                binding.toolbar.getPaddingBottom()
            );

            // Adjust toolbar height to accommodate status bar padding
            android.view.ViewGroup.LayoutParams toolbarParams = binding.toolbar.getLayoutParams();
            int actionBarSize = 0;
            android.util.TypedValue tv = new android.util.TypedValue();
            if (getTheme().resolveAttribute(android.R.attr.actionBarSize, tv, true)) {
                actionBarSize = android.util.TypedValue.complexToDimensionPixelSize(tv.data, getResources().getDisplayMetrics());
            }
            toolbarParams.height = actionBarSize + insets.top;
            binding.toolbar.setLayoutParams(toolbarParams);

            // Don't consume insets - let them pass through to fragments for FAB positioning
            return windowInsets;
        });

        // Setup navigation after the view is fully laid out (FragmentContainerView requirement)
        binding.getRoot().post(() -> {
            NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
            appBarConfiguration = new AppBarConfiguration.Builder(navController.getGraph()).build();
            NavigationUI.setupActionBarWithNavController(this, navController, appBarConfiguration);
        });

        // Initialize executors and handler
        executorService = Executors.newSingleThreadExecutor();
        cardPollingExecutor = Executors.newSingleThreadScheduledExecutor();
        mainHandler = new Handler(Looper.getMainLooper());

        // Initialize billing
        initializeBilling();

        // Initialize USB
        mMyDev = new HardwareInterface(HWType.eUSB, this.getApplicationContext());
        uManager = (UsbManager) getSystemService(Context.USB_SERVICE);

        // Register broadcast receiver
        registerUsbReceiver();

        // Check for USB device
        handleUsbIntent(getIntent());
    }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        handleUsbIntent(intent);
    }

    @Override
    protected void onResume() {
        super.onResume();
        // Check if reader is not yet initialized but permission might have been granted
        if (!isReaderOpen.get()) {
            Log.d(TAG, "onResume: Reader not open, checking for device");
            findAndRequestPermission();
        }
    }

    private void handleUsbIntent(Intent intent) {
        String action = intent.getAction();

        if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
            Log.d(TAG, "USB device attached via intent");
            notifyStatus(getString(R.string.status_reader_connected));
        }

        // Enumerate devices
        findAndRequestPermission();
    }

    private void findAndRequestPermission() {
        UsbDevice uDev = null;

        for (UsbDevice device : uManager.getDeviceList().values()) {
            if (isAlcorReader(device)) {
                uDev = device;
                Log.d(TAG, "Found Alcor reader: " + device.getDeviceName());
                break;
            }
        }

        if (uDev != null) {
            if (uManager.hasPermission(uDev)) {
                Log.d(TAG, "Already has permission, initializing reader");
                onDevicePermissionGranted(uDev);
            } else {
                Log.d(TAG, "Requesting USB permission");
                uManager.requestPermission(uDev, mPermissionIntent);
            }
        } else {
            Log.e(TAG, "No Alcor reader found");
            notifyStatus(getString(R.string.status_waiting_reader));
        }
    }

    private boolean isAlcorReader(UsbDevice udev) {
        int vid = udev.getVendorId();
        int pid = udev.getProductId();

        if (vid == 0x058f) {
            return pid == 0x9540 || pid == 0x9520 || pid == 0x9522 || pid == 0x9525 || pid == 0x9526;
        } else if (vid == 0x2CE3) {
            return pid == 0x9571 || pid == 0x9572 || pid == 0x9563 || pid == 0x9573;
        }

        return false;
    }

    @SuppressLint("UnspecifiedRegisterReceiverFlag")
    private void registerUsbReceiver() {
        mPermissionIntent = PendingIntent.getBroadcast(
            this,
            0,
            new Intent(ACTION_USB_PERMISSION),
            PendingIntent.FLAG_IMMUTABLE
        );

        IntentFilter filter = new IntentFilter();
        filter.addAction(ACTION_USB_PERMISSION);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED);
        filter.addAction(UsbManager.ACTION_USB_DEVICE_DETACHED);

        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.TIRAMISU) {
            registerReceiver(mReceiver, filter, Context.RECEIVER_NOT_EXPORTED);
        } else {
            registerReceiver(mReceiver, filter);
        }
    }

    private final BroadcastReceiver mReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            String action = intent.getAction();
            Log.d(TAG, "Broadcast received: " + action);

            if (ACTION_USB_PERMISSION.equals(action)) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (intent.getBooleanExtra(UsbManager.EXTRA_PERMISSION_GRANTED, false)) {
                    if (device != null) {
                        Log.d(TAG, "Permission granted for " + device.getDeviceName());
                        onDevicePermissionGranted(device);
                    }
                } else {
                    Log.w(TAG, "Permission denied for device");
                    notifyError(getString(R.string.error_reader_init) + ": Permission denied");
                }
            } else if (UsbManager.ACTION_USB_DEVICE_ATTACHED.equals(action)) {
                Log.d(TAG, "USB device attached");
                findAndRequestPermission();
            } else if (UsbManager.ACTION_USB_DEVICE_DETACHED.equals(action)) {
                UsbDevice device = intent.getParcelableExtra(UsbManager.EXTRA_DEVICE);
                if (device != null && isAlcorReader(device)) {
                    Log.d(TAG, "Alcor reader detached");
                    onReaderDetached();
                }
            }
        }
    };

    private void onDevicePermissionGranted(UsbDevice device) {
        executorService.execute(() -> {
            int status = initReader(device);

            mainHandler.post(() -> {
                if (status == 0) {
                    Log.d(TAG, "Reader initialized successfully");
                    isReaderOpen.set(true);

                    if (cardStatusListener != null) {
                        cardStatusListener.onReaderConnected();
                    }

                    startCardPolling();
                } else {
                    Log.e(TAG, "Failed to initialize reader: " + status);
                    notifyError(getString(R.string.error_reader_init) + ": " +
                        SCError.errorCode2String(status));
                }
            });
        });
    }

    private int initReader(UsbDevice device) {
        Log.d(TAG, "Initializing reader");

        String mStrMessage;
        try {
            boolean init = mMyDev.Init(uManager, device);
            if (!init) {
                Log.e(TAG, "Device init fail");
                mStrMessage = "HardwareInterface.Init() failed";
                Log.e(TAG, mStrMessage);
                return -1;
            }
        } catch (ReaderHwException e) {
            mStrMessage = "Hardware exception: " + e.getMessage();
            Log.e(TAG, mStrMessage);
            return -1;
        }

        try {
            mReader = new Reader(mMyDev);
            int status = mReader.open();
            if (status != 0) {
                mStrMessage = "Reader.open() failed with status: " + status;
                Log.e(TAG, mStrMessage);
                return status;
            }
        } catch (ReaderException e) {
            mStrMessage = "Reader exception: " + e.getMessage();
            Log.e(TAG, mStrMessage);
            return -1;
        }

        mReader.setSlot(mSlotNum);
        return 0;
    }

    private void startCardPolling() {
        if (cardPollingFuture != null && !cardPollingFuture.isCancelled()) {
            return; // Already polling
        }

        // Check if card is already present before starting polling
        executorService.execute(() -> {
            try {
                int initialStatus = getSlotStatus();
                lastCardStatus = initialStatus;

                if (initialStatus == SCError.READER_SUCCESSFUL || initialStatus == SCError.READER_CARD_INACTIVE) {
                    // Card is already present
                    Log.d(TAG, "Card already present on reader initialization");
                    mainHandler.post(() -> {
                        if (cardStatusListener != null) {
                            cardStatusListener.onCardInserted();
                        }
                        readAtrAsync();
                    });
                } else {
                    // No card present
                    mainHandler.post(() -> notifyStatus(getString(R.string.status_insert_card)));
                }
            } catch (Exception e) {
                Log.e(TAG, "Error checking initial card status: " + e.getMessage());
                lastCardStatus = SCError.READER_NO_CARD;
                mainHandler.post(() -> notifyStatus(getString(R.string.status_insert_card)));
            }
        });

        cardPollingFuture = cardPollingExecutor.scheduleWithFixedDelay(
            this::pollCardStatus,
            CARD_POLL_INTERVAL_MS,  // Start after initial delay to avoid race with initial check
            CARD_POLL_INTERVAL_MS,
            TimeUnit.MILLISECONDS
        );

        Log.d(TAG, "Started card polling");
    }

    private void stopCardPolling() {
        if (cardPollingFuture != null) {
            cardPollingFuture.cancel(true);
            cardPollingFuture = null;
            Log.d(TAG, "Stopped card polling");
        }
    }

    private void pollCardStatus() {
        if (!isReaderOpen.get() || isPerformingOperation.get() || mReader == null) {
            return;
        }

        try {
            int currentStatus = getSlotStatus();

            if (currentStatus != lastCardStatus) {
                handleCardStatusChange(lastCardStatus, currentStatus);
                lastCardStatus = currentStatus;
            }
        } catch (Exception e) {
            Log.e(TAG, "Error polling card status: " + e.getMessage());
        }
    }

    private void handleCardStatusChange(int oldStatus, int newStatus) {
        Log.d(TAG, "Card status changed: " + oldStatus + " -> " + newStatus);

        mainHandler.post(() -> {
            if (newStatus == SCError.READER_SUCCESSFUL || newStatus == SCError.READER_CARD_INACTIVE) {
                // Card inserted
                if (oldStatus == SCError.READER_NO_CARD) {
                    if (cardStatusListener != null) {
                        cardStatusListener.onCardInserted();
                    }

                    // Automatically read ATR
                    readAtrAsync();
                }
            } else if (newStatus == SCError.READER_NO_CARD) {
                // Card removed
                if (oldStatus != SCError.READER_NO_CARD) {
                    currentEidInfo = null; // Clear eID data
                    if (cardStatusListener != null) {
                        cardStatusListener.onCardRemoved();
                    }
                }
            }
        });
    }

    private int getSlotStatus() {
        if (mReader == null) {
            return SCError.READER_NO_CARD;
        }

        byte[] pCardStatus = new byte[1];
        int ret = mReader.getCardStatus(pCardStatus);

        if (ret == SCError.READER_SUCCESSFUL) {
            if (pCardStatus[0] == Reader.SLOT_STATUS_CARD_ABSENT) {
                return SCError.READER_NO_CARD;
            } else if (pCardStatus[0] == Reader.SLOT_STATUS_CARD_INACTIVE) {
                return SCError.READER_CARD_INACTIVE;
            } else {
                return SCError.READER_SUCCESSFUL;
            }
        }

        return ret;
    }

    private void readAtrAsync() {
        if (!isReaderOpen.get() || isPerformingOperation.get()) {
            return;
        }

        notifyStatus(getString(R.string.status_reading_atr));

        executorService.execute(() -> {
            isPerformingOperation.set(true);

            try {
                int status = powerOn();

                if (status == SCError.READER_SUCCESSFUL) {
                    String atr = mReader.getAtrString();
                    Log.d(TAG, "ATR: " + atr);

                    mainHandler.post(() -> {
                        if (cardStatusListener != null) {
                            cardStatusListener.onAtrRead(atr);
                        }
                    });
                    Log.d(TAG, "Entering recognition of Serbian eID card");
                    // Check if this is a Serbian eID card
                    if (!SerbianEidCard.isSerbianEidCard(atr)) {
                        Log.w(TAG, "Not a recognized Serbian eID card, skipping data read");
                        mainHandler.post(() -> notifyStatus(getString(R.string.status_not_serbian_eid)));
                        int powerOffStatus = powerOff();
                        if (powerOffStatus != SCError.READER_SUCCESSFUL) {
                            Log.e(TAG, "Failed to power off card after ATR read");
                        }
                        return;
                    }

                    // Read Serbian eID data
                    try {
                        Log.d(TAG, "Reading Serbian eID data...");
                        notifyStatus(getString(R.string.status_reading_eid));

                        SerbianEidCard serbianEidCard = SerbianEidCard.fromAtrString(atr, mReader);
                        serbianEidCard.initialize();
                        SerbianEidCard.EidInfo eidInfo = serbianEidCard.readEidInfo();

                        Log.d(TAG, "Successfully read eID data");
                        Log.d(TAG, eidInfo.toString());

                        mainHandler.post(() -> {
                            currentEidInfo = eidInfo; // Store for PDF export
                            if (cardStatusListener != null) {
                                cardStatusListener.onEidDataRead(eidInfo);
                            }
                        });

                    } catch (Exception e) {
                        Log.e(TAG, "Failed to read eID data: " + e.getMessage(), e);
                        mainHandler.post(() -> notifyError("Failed to read eID data: " + e.getMessage()));
                    }

                    powerOff();
                } else {
                    String errorMsg = getString(R.string.error_atr_read) + ": " +
                        SCError.errorCode2String(status);
                    Log.e(TAG, errorMsg);

                    mainHandler.post(() -> notifyError(errorMsg));
                }
            } catch (Exception e) {
                Log.e(TAG, "Exception reading ATR: " + e.getMessage());
                mainHandler.post(() ->
                    notifyError(getString(R.string.error_atr_read) + ": " + e.getMessage())
                );
            } finally {
                isPerformingOperation.set(false);
            }
        });
    }

    private int powerOn() {
        Log.d(TAG, "Power on card");

        int result = getSlotStatus();
        if (result == SCError.READER_NO_CARD) {
            Log.d(TAG, "Card absent");
            return SCError.READER_NO_CARD;
        }

        // Try voltage query first
        result = powerOnVoltageQuery();
        if (result != SCError.READER_SUCCESSFUL) {
            result = mReader.setPower(Reader.CCID_POWERON);
        }

        Log.d(TAG, "Power on result: " + result);
        return result;
    }

    private int powerOnVoltageQuery() {
        int result;

        result = mReader.setPower(Reader.CCID_POWERON, Reader.VoltageSwitch.Voltage1_8);
        if (result == SCError.READER_SUCCESSFUL) {
            return result;
        }

        result = mReader.setPower(Reader.CCID_POWERON, Reader.VoltageSwitch.Voltage3);
        if (result == SCError.READER_SUCCESSFUL) {
            return result;
        }

        result = mReader.setPower(Reader.CCID_POWERON, Reader.VoltageSwitch.Auto);
        return result;
    }

    private int powerOff() {
        Log.d(TAG, "Power off card");

        int result = getSlotStatus();
        if (result == SCError.READER_NO_CARD) {
            Log.d(TAG, "Card absent");
            return SCError.READER_NO_CARD;
        }

        result = mReader.setPower(Reader.CCID_POWEROFF);
        Log.d(TAG, "Power off result: " + result);
        return result;
    }

    private void onReaderDetached() {
        stopCardPolling();
        closeReader();
        isReaderOpen.set(false);
        lastCardStatus = SCError.READER_NO_CARD;

        mainHandler.post(() -> {
            if (cardStatusListener != null) {
                cardStatusListener.onReaderDisconnected();
            }
        });
    }

    private void closeReader() {
        closeReader(true); // Default behavior: recreate for reconnection
    }

    private void closeReader(boolean recreateHardwareInterface) {
        if (mReader != null) {
            try {
                mReader.close();
                Log.d(TAG, "Reader closed");
            } catch (Exception e) {
                Log.e(TAG, "Error closing reader: " + e.getMessage());
            }
            mReader = null;
        }

        if (mMyDev != null) {
            try {
                mMyDev.Close();
                Log.d(TAG, "Hardware interface closed");
            } catch (Exception e) {
                Log.e(TAG, "Error closing hardware: " + e.getMessage());
            }

            if (recreateHardwareInterface) {
                // Recreate HardwareInterface for future reconnection
                mMyDev = new HardwareInterface(HWType.eUSB, this.getApplicationContext());
                Log.d(TAG, "HardwareInterface recreated for reconnection");
            } else {
                // Final cleanup - set to null without recreating
                mMyDev = null;
                Log.d(TAG, "Hardware interface fully released");
            }
        }
    }

    public void setCardStatusListener(CardStatusListener listener) {
        this.cardStatusListener = listener;

        // Sync the technical details state with the fragment
        if (listener instanceof FirstFragment) {
            ((FirstFragment) listener).setShowTechnicalDetails(showTechnicalDetails);
        }
    }

    private void notifyStatus(String status) {
        mainHandler.post(() -> {
            if (cardStatusListener != null) {
                cardStatusListener.onStatusChanged(status);
            }
        });
    }

    private void notifyError(String error) {
        mainHandler.post(() -> {
            if (cardStatusListener != null) {
                cardStatusListener.onError(error);
            }
        });
    }

    private void initializeBilling() {
        billingManager = new BillingManager(this);
        billingManager.setBillingListener(new BillingManager.BillingListener() {
            @Override
            public void onBillingReady() {
                Log.d(TAG, "Billing is ready");
            }

            @Override
            public void onPurchaseStatusChanged(boolean isPurchased) {
                Log.d(TAG, "Purchase status changed: " + isPurchased);
            }

            @Override
            public void onPurchaseSuccess() {
                Snackbar.make(binding.getRoot(), R.string.iap_purchase_success, Snackbar.LENGTH_LONG).show();
            }

            @Override
            public void onPurchaseFailed(String message) {
                Snackbar.make(binding.getRoot(), R.string.iap_purchase_failed, Snackbar.LENGTH_LONG).show();
                Log.e(TAG, "Purchase failed: " + message);
            }

            @Override
            public void onPurchaseCancelled() {
                Snackbar.make(binding.getRoot(), R.string.iap_purchase_cancelled, Snackbar.LENGTH_SHORT).show();
            }
        });
        billingManager.startConnection();
    }

    public void exportPdf() {
        if (currentEidInfo == null) {
            Snackbar.make(binding.getRoot(), R.string.error_no_eid_data, Snackbar.LENGTH_SHORT).show();
            return;
        }

        // Check if PDF export is purchased
        if (!billingManager.isPdfExportPurchased()) {
            showPurchaseDialog();
            return;
        }

        // Proceed with PDF export
        startPdfExport();
    }

    private void showPurchaseDialog() {
        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.iap_pdf_export_title)
            .setMessage(R.string.iap_pdf_export_description)
            .setPositiveButton(android.R.string.ok, (dialog, which) -> {
                if (billingManager.isBillingReady()) {
                    billingManager.launchPurchaseFlow();
                } else {
                    Snackbar.make(binding.getRoot(), R.string.iap_not_available, Snackbar.LENGTH_LONG).show();
                }
            })
            .setNegativeButton(android.R.string.cancel, null)
            .show();
    }

    private void startPdfExport() {

        // Generate suggested filename
        String suggestedFileName = PdfExporter.generateFileName(currentEidInfo);

        // Use Storage Access Framework to let user choose save location
        android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_CREATE_DOCUMENT);
        intent.addCategory(android.content.Intent.CATEGORY_OPENABLE);
        intent.setType("application/pdf");
        intent.putExtra(android.content.Intent.EXTRA_TITLE, suggestedFileName);

        // Try to restore last used directory, with Documents as default
        // Note: EXTRA_INITIAL_URI is just a hint. If the directory doesn't exist,
        // Android's file picker will automatically fall back to the nearest accessible parent
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            android.content.SharedPreferences prefs = getSharedPreferences("PlaviCelik", MODE_PRIVATE);
            String lastDocumentId = prefs.getString("last_save_directory", null);

            Log.d(TAG, "Last saved document ID from preferences: " + lastDocumentId);

            String documentIdToUse;

            if (lastDocumentId != null && !lastDocumentId.isEmpty()) {
                // Use the saved directory if we have one
                documentIdToUse = lastDocumentId;
                Log.d(TAG, "Using saved directory: " + documentIdToUse);
            } else {
                // Default to Documents folder (if it doesn't exist, Android will show parent directory)
                documentIdToUse = "primary:Documents";
                Log.d(TAG, "No saved directory, defaulting to Documents folder");
            }

            // Build URI for EXTRA_INITIAL_URI
            android.net.Uri initialUri = android.provider.DocumentsContract.buildDocumentUri(
                "com.android.externalstorage.documents",
                documentIdToUse
            );

            Log.d(TAG, "Setting EXTRA_INITIAL_URI to: " + initialUri);

            intent.putExtra(android.provider.DocumentsContract.EXTRA_INITIAL_URI, initialUri);
        }

        createDocumentLauncher.launch(intent);
    }

    private void handlePdfSaveResult(android.net.Uri uri) {
        // Save the parent directory for next time (API 26+)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O) {
            try {
                // Get the document ID from the URI
                String documentId = android.provider.DocumentsContract.getDocumentId(uri);
                Log.d(TAG, "Full document ID: " + documentId);

                // Extract the parent path from the document ID
                // Document ID format is typically "primary:Documents/filename.pdf"
                // We want to save just "primary:Documents" part
                int lastSlash = documentId.lastIndexOf('/');
                if (lastSlash != -1) {
                    String parentDocumentId = documentId.substring(0, lastSlash);

                    // Save just the document ID string (not a full URI)
                    android.content.SharedPreferences prefs = getSharedPreferences("PlaviCelik", MODE_PRIVATE);
                    prefs.edit().putString("last_save_directory", parentDocumentId).apply();

                    Log.d(TAG, "Saved parent directory: " + parentDocumentId);
                } else {
                    // No slash means it's in the root, save as-is
                    Log.d(TAG, "No parent directory found in: " + documentId);
                }
            } catch (Exception e) {
                // If we can't extract the directory, just skip saving it
                Log.w(TAG, "Could not save last directory", e);
            }
        }
    }

    private void performPdfExport(android.net.Uri uri) {
        if (currentEidInfo == null) {
            Snackbar.make(binding.getRoot(), R.string.error_no_eid_data, Snackbar.LENGTH_SHORT).show();
            return;
        }

        executorService.execute(() -> {
            PdfExporter exporter = new PdfExporter(this);
            boolean success = exporter.exportToPdf(currentEidInfo, uri);

            mainHandler.post(() -> {
                if (success) {
                    Snackbar snackbar = Snackbar.make(binding.getRoot(), R.string.success_pdf_saved, Snackbar.LENGTH_LONG);
                    snackbar.setAction(R.string.pdf_open_button_label, v -> {
                        // Open the PDF with the default viewer
                        Intent intent = new Intent(Intent.ACTION_VIEW);
                        intent.setDataAndType(uri, "application/pdf");
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        try {
                            startActivity(intent);
                        } catch (android.content.ActivityNotFoundException e) {
                            Snackbar.make(binding.getRoot(), "No PDF viewer found", Snackbar.LENGTH_SHORT).show();
                        }
                    });
                    snackbar.setAnchorView(null); // Don't anchor to FAB - appear at bottom
                    snackbar.show();
                } else {
                    Snackbar.make(binding.getRoot(), R.string.error_pdf_export, Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);

        // Not needed anymore with SAF, but keep for compatibility
        if (requestCode == REQUEST_STORAGE_PERMISSION) {
            if (grantResults.length > 0 && grantResults[0] == android.content.pm.PackageManager.PERMISSION_GRANTED) {
                exportPdf();
            } else {
                Snackbar.make(binding.getRoot(), R.string.error_storage_permission, Snackbar.LENGTH_LONG).show();
            }
        }
    }

    @Override
    protected void onDestroy() {
        super.onDestroy();

        Log.d(TAG, "Activity destroying, cleaning up resources");

        // Unregister receiver
        try {
            unregisterReceiver(mReceiver);
        } catch (Exception e) {
            Log.e(TAG, "Error unregistering receiver: " + e.getMessage());
        }

        // Stop polling and close reader (don't recreate hardware interface)
        stopCardPolling();
        closeReader(false); // Final cleanup - don't recreate

        // Shutdown executors
        if (cardPollingExecutor != null) {
            cardPollingExecutor.shutdownNow();
        }
        if (executorService != null) {
            executorService.shutdownNow();
        }

        // End billing connection
        if (billingManager != null) {
            billingManager.endConnection();
        }
    }

    @Override
    public boolean onCreateOptionsMenu(Menu menu) {
        getMenuInflater().inflate(R.menu.menu_main, menu);

        // Restore technical details checkbox state
        MenuItem technicalItem = menu.findItem(R.id.action_show_technical);
        if (technicalItem != null) {
            technicalItem.setChecked(showTechnicalDetails);
        }

        // Set checked language item based on current preference
        String currentLanguage = LocaleHelper.getLanguage(this);
        int languageItemId = switch (currentLanguage) {
            case LocaleHelper.LANGUAGE_ENGLISH -> R.id.language_english;
            case LocaleHelper.LANGUAGE_SERBIAN -> R.id.language_serbian;
            default -> R.id.language_system;
        };
        MenuItem languageItem = menu.findItem(languageItemId);
        if (languageItem != null) {
            languageItem.setChecked(true);
        }

        return true;
    }

    @Override
    public boolean onOptionsItemSelected(MenuItem item) {
        int id = item.getItemId();

        if (id == R.id.action_show_technical) {
            // Toggle the checkbox
            item.setChecked(!item.isChecked());
            showTechnicalDetails = item.isChecked(); // Store state

            // Update the FirstFragment to show/hide technical details
            Fragment fragment = getSupportFragmentManager().findFragmentById(R.id.nav_host_fragment_content_main);
            if (fragment != null) {
                Fragment currentFragment = fragment.getChildFragmentManager().getPrimaryNavigationFragment();
                if (currentFragment instanceof FirstFragment) {
                    ((FirstFragment) currentFragment).setShowTechnicalDetails(item.isChecked());
                }
            }
            return true;
        } else if (id == R.id.language_system || id == R.id.language_english || id == R.id.language_serbian) {
            // Handle language selection
            String languageCode;
            if (id == R.id.language_english) {
                languageCode = LocaleHelper.LANGUAGE_ENGLISH;
            } else if (id == R.id.language_serbian) {
                languageCode = LocaleHelper.LANGUAGE_SERBIAN;
            } else {
                languageCode = LocaleHelper.LANGUAGE_SYSTEM;
            }

            // Save language preference
            LocaleHelper.setLanguage(this, languageCode);

            // Mark item as checked
            item.setChecked(true);

            // Recreate activity to apply new language
            recreate();
            return true;
        } else if (id == R.id.action_licenses) {
            showLicensesDialog();
            return true;
        } else if (id == R.id.action_about) {
            showAboutDialog();
            return true;
        }

        return super.onOptionsItemSelected(item);
    }

    private void showAboutDialog() {
        // Get app version
        String version = "1.0";
        try {
            version = getPackageManager().getPackageInfo(getPackageName(), 0).versionName;
        } catch (Exception e) {
            Log.e(TAG, "Could not get version name", e);
        }

        // Build dialog message
        String message = getString(R.string.about_description) + "\n\n" +
                        getString(R.string.about_version, version) + "\n" +
                        getString(R.string.about_developer);

        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.about_title)
            .setMessage(message)
            .setPositiveButton(R.string.about_website, (dialog, which) -> {
                // Open website
                String url = getString(R.string.reader_info_url);
                android.content.Intent intent = new android.content.Intent(android.content.Intent.ACTION_VIEW);
                intent.setData(android.net.Uri.parse(url));
                startActivity(intent);
            })
            .setNegativeButton(R.string.about_close, null)
            .show();
    }

    private void showLicensesDialog() {
        // Build dialog message with license info
        String message = getString(R.string.licenses_arimo_title) + "\n" +
                        getString(R.string.licenses_arimo_info);

        new androidx.appcompat.app.AlertDialog.Builder(this)
            .setTitle(R.string.licenses_title)
            .setMessage(message)
            .setPositiveButton(R.string.licenses_view_full, (dialog, which) -> {
                // Open the full license text
                showFullLicenseDialog();
            })
            .setNegativeButton(R.string.licenses_close, null)
            .show();
    }

    private void showFullLicenseDialog() {
        // Read the full license from raw resources
        try {
            java.io.InputStream inputStream = getResources().openRawResource(R.raw.arimo_license);
            java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(inputStream));
            StringBuilder fullLicense = new StringBuilder();
            String line;
            while ((line = reader.readLine()) != null) {
                fullLicense.append(line).append("\n");
            }
            reader.close();

            // Create a scrollable dialog with the full license text
            android.widget.ScrollView scrollView = new android.widget.ScrollView(this);
            android.widget.TextView textView = new android.widget.TextView(this);
            textView.setText(fullLicense.toString());
            textView.setTextSize(12);
            textView.setTypeface(android.graphics.Typeface.MONOSPACE);
            int padding = (int) (16 * getResources().getDisplayMetrics().density);
            textView.setPadding(padding, padding, padding, padding);
            scrollView.addView(textView);

            new androidx.appcompat.app.AlertDialog.Builder(this)
                .setTitle(R.string.licenses_arimo_title)
                .setView(scrollView)
                .setPositiveButton(R.string.licenses_close, null)
                .show();
        } catch (Exception e) {
            Log.e(TAG, "Failed to read license file", e);
            android.widget.Toast.makeText(this, "Failed to load license", android.widget.Toast.LENGTH_SHORT).show();
        }
    }

    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        return NavigationUI.navigateUp(navController, appBarConfiguration)
                || super.onSupportNavigateUp();
    }
}


