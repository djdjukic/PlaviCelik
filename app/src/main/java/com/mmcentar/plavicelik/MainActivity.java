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
import com.google.android.play.core.appupdate.AppUpdateManager;
import com.google.android.play.core.appupdate.AppUpdateManagerFactory;
import com.google.android.play.core.appupdate.AppUpdateOptions;
import com.google.android.play.core.install.InstallStateUpdatedListener;
import com.google.android.play.core.install.model.AppUpdateType;
import com.google.android.play.core.install.model.InstallStatus;
import com.google.android.play.core.install.model.UpdateAvailability;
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
    private boolean isTestMode = false; // Track if we're in test mode

    // In-app update
    private AppUpdateManager appUpdateManager;
    private ActivityResultLauncher<androidx.activity.result.IntentSenderRequest> updateLauncher;
    private final InstallStateUpdatedListener installStateUpdatedListener = state -> {
        if (state.installStatus() == InstallStatus.DOWNLOADED) {
            showUpdateReadySnackbar();
        }
    };


    @Override
    protected void attachBaseContext(Context newBase) {
        super.attachBaseContext(LocaleHelper.applyLanguage(newBase));
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);


        // Initialize Activity Result Launcher for PDF creation
        // NOTE: On Xiaomi devices, you may see an error in logcat:
        // "ActivityThread: fail in deliverResultsIfNeeded java.lang.NullPointerException"
        // This is a MIUI framework bug in their ActivityThread implementation.
        // The exception is caught internally by MIUI and doesn't affect functionality.
        // The file picker works correctly and PDFs are saved successfully.
        createDocumentLauncher = registerForActivityResult(
            new ActivityResultContracts.StartActivityForResult(),
            result -> {
                // Add null safety checks for robustness
                if (result == null) {
                    Log.w(TAG, "Activity result is null, skipping");
                    return;
                }

                if (result.getResultCode() == RESULT_OK) {
                    Intent data = result.getData();
                    if (data != null) {
                        android.net.Uri uri = data.getData();
                        if (uri != null) {
                            handlePdfSaveResult(uri);
                            performPdfExport(uri);
                        } else {
                            Log.w(TAG, "URI is null in activity result");
                        }
                    } else {
                        Log.w(TAG, "Result data is null");
                    }
                }
            }
        );

        // Initialize in-app update components
        appUpdateManager = AppUpdateManagerFactory.create(this);
        appUpdateManager.registerListener(installStateUpdatedListener);
        updateLauncher = registerForActivityResult(
            new ActivityResultContracts.StartIntentSenderForResult(),
            result -> {
                if (result.getResultCode() != RESULT_OK) {
                    Log.w(TAG, "In-app update flow cancelled or failed, result code: " + result.getResultCode());
                }
            }
        );

        binding = ActivityMainBinding.inflate(getLayoutInflater());
        setContentView(binding.getRoot());
        setSupportActionBar(binding.toolbar);

        // Handle edge-to-edge display differently based on Android version
        // API 27+: Transparent status bar, toolbar extends into status bar area
        // API 21-26: Solid navy status bar, toolbar sits below it (no padding needed)
        if (android.os.Build.VERSION.SDK_INT >= android.os.Build.VERSION_CODES.O_MR1) {
            // API 27+: Edge-to-edge with transparent status bar

            // Explicitly set status bar appearance (helps with MIUI and other custom Android skins)
            // Use WindowInsetsControllerCompat for better compatibility
            androidx.core.view.WindowCompat.setDecorFitsSystemWindows(getWindow(), false);
            androidx.core.view.WindowInsetsControllerCompat windowInsetsController =
                androidx.core.view.WindowCompat.getInsetsController(getWindow(), getWindow().getDecorView());

            // Always use light icons (white) on dark navy toolbar background
            windowInsetsController.setAppearanceLightStatusBars(false);
            windowInsetsController.setAppearanceLightNavigationBars(false);

            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
                androidx.core.graphics.Insets insets = windowInsets.getInsets(androidx.core.view.WindowInsetsCompat.Type.systemBars());

                // Add padding to toolbar for status bar (top) and navigation bar (right in landscape)
                // This prevents the overflow menu (three dots) from being cut off under nav bar
                binding.toolbar.setPadding(
                    insets.left,   // Left padding for nav bar on left in landscape
                    insets.top,    // Top padding for status bar
                    insets.right,  // Right padding for nav bar on right in landscape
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
        } else {
            // API 21-26: Solid status bar, standard toolbar height, only handle nav bar insets
            androidx.core.view.ViewCompat.setOnApplyWindowInsetsListener(binding.getRoot(), (v, windowInsets) -> {
                // Only pass through insets to fragments for FAB positioning with nav bar
                // Don't modify toolbar since status bar is solid and toolbar sits below it
                return windowInsets;
            });
        }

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


        // Initialize USB
        mMyDev = new HardwareInterface(HWType.eUSB, this.getApplicationContext());
        uManager = (UsbManager) getSystemService(Context.USB_SERVICE);

        // Register broadcast receiver
        registerUsbReceiver();

        // Check for USB device
        handleUsbIntent(getIntent());

        // Check for available app updates (flexible flow)
        checkForFlexibleUpdate();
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

        // If a flexible update was downloaded while the app was in the background,
        // prompt the user to complete the installation.
        if (appUpdateManager != null) {
            appUpdateManager.getAppUpdateInfo().addOnSuccessListener(appUpdateInfo -> {
                if (appUpdateInfo.installStatus() == InstallStatus.DOWNLOADED) {
                    showUpdateReadySnackbar();
                }
            });
        }
    }

    @Override
    public void onConfigurationChanged(@NonNull android.content.res.Configuration newConfig) {
        super.onConfigurationChanged(newConfig);
        Log.d(TAG, "Configuration changed - Activity NOT recreated");
        // Activity is not recreated, so card reader state and data are preserved automatically.
        // This handles orientation, screen size, AND locale changes.
        // No need to save/restore state or re-read the card.

        // Refresh the UI to apply new locale strings
        invalidateOptionsMenu(); // Refresh menu items with new language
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

    /**
     * Detect if the device is a Xiaomi device (MIUI/HyperOS)
     * Xiaomi devices have a bug in ActivityImpl.onResume() that interferes with recreate()
     */
    private boolean isXiaomiDevice() {
        String manufacturer = android.os.Build.MANUFACTURER.toLowerCase(java.util.Locale.ROOT);
        String brand = android.os.Build.BRAND.toLowerCase(java.util.Locale.ROOT);

        // Check for Xiaomi, Redmi, POCO, and Black Shark (all Xiaomi sub-brands)
        return manufacturer.contains("xiaomi") ||
               brand.contains("xiaomi") ||
               brand.contains("redmi") ||
               brand.contains("poco") ||
               brand.contains("blackshark");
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

                    // Exit test mode if we're in it (real reader takes precedence)
                    if (isTestMode) {
                        Log.d(TAG, "Real card reader connected - exiting test mode");
                        isTestMode = false;
                        currentEidInfo = null;

                        // Hide Exit Test Mode FAB
                        if (cardStatusListener instanceof FirstFragment) {
                            ((FirstFragment) cardStatusListener).hideExitTestModeFab();
                        }
                    }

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
                        // Only auto-read if we don't already have card data (e.g., after orientation change)
                        if (currentEidInfo == null) {
                            readAtrAsync();
                        } else {
                            Log.d(TAG, "Skipping auto-read - card data already available from saved state");
                        }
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

                    // Automatically read ATR only if we don't have card data
                    // (Data persists in memory since Activity is not recreated on config changes)
                    if (currentEidInfo == null) {
                        readAtrAsync();
                    }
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
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "ATR: " + atr);
                    }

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
                        if (BuildConfig.DEBUG) {
                            Log.d(TAG, eidInfo.toString());
                        }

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


    @SuppressWarnings("BooleanMethodIsAlwaysInverted")
    public boolean isInTestMode() {
        return isTestMode;
    }

    public void enterTestMode() {
        Log.d(TAG, "Entering test mode");

        isTestMode = true;

        // Load sample eID data from YAML file
        SerbianEidCard.EidInfo testEidInfo = loadSampleEidData();
        if (testEidInfo == null) {
            Log.e(TAG, "Failed to load sample data");
            Snackbar.make(binding.getRoot(), "Failed to load test data", Snackbar.LENGTH_SHORT).show();
            isTestMode = false;
            return;
        }

        currentEidInfo = testEidInfo;

        // Notify listener with test data
        mainHandler.post(() -> {
            if (cardStatusListener != null) {
                // Hide card reader info with slide animation
                if (cardStatusListener instanceof FirstFragment) {
                    ((FirstFragment) cardStatusListener).hideReaderInfo();
                }

                cardStatusListener.onStatusChanged(getString(R.string.status_test_mode));
                cardStatusListener.onAtrRead("");
                cardStatusListener.onEidDataRead(testEidInfo);

                // Show Exit Test Mode FAB
                if (cardStatusListener instanceof FirstFragment) {
                    ((FirstFragment) cardStatusListener).showExitTestModeFab();
                }
            }
        });
    }

    private SerbianEidCard.EidInfo loadSampleEidData() {
        try {
            // Read YAML file from raw resources
            java.io.InputStream yamlStream = getResources().openRawResource(R.raw.sample_person);
            java.io.BufferedReader reader = new java.io.BufferedReader(new java.io.InputStreamReader(yamlStream));

            SerbianEidCard.EidInfo eidInfo = new SerbianEidCard.EidInfo();
            String line;
            String currentSection = "";

            while ((line = reader.readLine()) != null) {
                line = line.trim();

                // Skip comments and empty lines
                if (line.startsWith("#") || line.isEmpty()) {
                    continue;
                }

                // Detect sections
                switch (line) {
                    case "personal:" -> {
                        currentSection = "personal";
                        continue;
                    }
                    case "residence:" -> {
                        currentSection = "residence";
                        continue;
                    }
                    case "document:" -> {
                        currentSection = "document";
                        continue;
                    }
                }

                // Parse key-value pairs
                if (line.contains(":")) {
                    String[] parts = line.split(":", 2);
                    if (parts.length == 2) {
                        String key = parts[0].trim();
                        String value = parts[1].trim().replace("\"", "");

                        // Parse based on section and key
                        switch (currentSection) {
                            case "personal":
                                switch (key) {
                                    case "surname": eidInfo.surname = value; break;
                                    case "given_name": eidInfo.givenName = value; break;
                                    case "parent_given_name": eidInfo.parentGivenName = value; break;
                                    case "personal_number": eidInfo.personalNumber = value; break;
                                    case "sex": eidInfo.sex = value; break;
                                    case "date_of_birth": eidInfo.dateOfBirth = value; break;
                                    case "place_of_birth": eidInfo.placeOfBirth = value; break;
                                    case "municipality_of_birth": eidInfo.municipalityOfBirth = value; break;
                                    case "state_of_birth": eidInfo.stateOfBirth = value; break;
                                }
                                break;
                            case "residence":
                                switch (key) {
                                    case "state": eidInfo.state = value; break;
                                    case "municipality": eidInfo.municipality = value; break;
                                    case "place": eidInfo.place = value; break;
                                    case "street": eidInfo.street = value; break;
                                    case "house_number": eidInfo.houseNumber = value; break;
                                    case "house_letter": eidInfo.houseLetter = value; break;
                                    case "entrance": eidInfo.entrance = value; break;
                                    case "floor": eidInfo.floor = value; break;
                                    case "apartment_number": eidInfo.apartmentNumber = value; break;
                                    case "address_date": eidInfo.addressDate = value; break;
                                }
                                break;
                            case "document":
                                switch (key) {
                                    case "document_reg_no": eidInfo.documentRegNo = value; break;
                                    case "issuing_date": eidInfo.issuingDate = value; break;
                                    case "expiry_date": eidInfo.expiryDate = value; break;
                                    case "issuing_authority": eidInfo.issuingAuthority = value; break;
                                }
                                break;
                        }
                    }
                }
            }
            reader.close();

            // Load photo from JPG file
            try {
                java.io.InputStream photoStream = getResources().openRawResource(R.raw.sample_photo);
                android.graphics.Bitmap photoBitmap = android.graphics.BitmapFactory.decodeStream(photoStream);
                eidInfo.photo = photoBitmap;
                photoStream.close();

                // Also convert to JPEG bytes for PDF export
                java.io.ByteArrayOutputStream baos = new java.io.ByteArrayOutputStream();
                photoBitmap.compress(android.graphics.Bitmap.CompressFormat.JPEG, 90, baos);
                eidInfo.photoJpegBytes = baos.toByteArray();
            } catch (Exception e) {
                Log.w(TAG, "Failed to load sample photo: " + e.getMessage());
            }

            return eidInfo;

        } catch (Exception e) {
            Log.e(TAG, "Error loading sample data: " + e.getMessage(), e);
            return null;
        }
    }

    public void exitTestMode() {
        Log.d(TAG, "Exiting test mode");

        isTestMode = false;
        currentEidInfo = null;

        // Notify listener to reset UI
        mainHandler.post(() -> {
            if (cardStatusListener != null) {
                // First, animate cards out
                cardStatusListener.onCardRemoved();
                cardStatusListener.onStatusChanged(getString(R.string.status_waiting_reader));
            }

            // Hide Exit Test Mode FAB immediately
            if (cardStatusListener instanceof FirstFragment) {
                ((FirstFragment) cardStatusListener).hideExitTestModeFab();
            }

            // Wait for card removal animations to complete (500ms) before showing card reader info
            if (!isReaderOpen.get() && cardStatusListener instanceof FirstFragment) {
                mainHandler.postDelayed(() -> {
                    if (cardStatusListener instanceof FirstFragment) {
                        ((FirstFragment) cardStatusListener).showReaderInfo();
                    }
                }, 500); // Wait for card out animations to complete
            }
        });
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

    public void exportPdf() {
        if (currentEidInfo == null) {
            Snackbar.make(binding.getRoot(), R.string.error_no_eid_data, Snackbar.LENGTH_SHORT).show();
            return;
        }

        // Proceed with PDF export
        startPdfExport();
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

            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Last saved document ID from preferences: " + lastDocumentId);
            }

            String documentIdToUse;

            if (lastDocumentId != null && !lastDocumentId.isEmpty()) {
                // Use the saved directory if we have one
                documentIdToUse = lastDocumentId;
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "Using saved directory: " + documentIdToUse);
                }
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

            if (BuildConfig.DEBUG) {
                Log.d(TAG, "Setting EXTRA_INITIAL_URI to: " + initialUri);
            }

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
                if (BuildConfig.DEBUG) {
                    Log.d(TAG, "Full document ID: " + documentId);
                }

                // Extract the parent path from the document ID
                // Document ID format is typically "primary:Documents/filename.pdf"
                // We want to save just "primary:Documents" part
                int lastSlash = documentId.lastIndexOf('/');
                if (lastSlash != -1) {
                    String parentDocumentId = documentId.substring(0, lastSlash);

                    // Save just the document ID string (not a full URI)
                    android.content.SharedPreferences prefs = getSharedPreferences("PlaviCelik", MODE_PRIVATE);
                    prefs.edit().putString("last_save_directory", parentDocumentId).apply();

                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "Saved parent directory: " + parentDocumentId);
                    }
                } else {
                    // No slash means it's in the root, save as-is
                    if (BuildConfig.DEBUG) {
                        Log.d(TAG, "No parent directory found in: " + documentId);
                    }
                }
            } catch (Exception e) {
                // If we can't extract the directory, just skip saving it
                if (BuildConfig.DEBUG) {
                    Log.w(TAG, "Could not save last directory", e);
                } else {
                    Log.w(TAG, "Could not save last directory");
                }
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
                    snackbar.show();
                } else {
                    Snackbar.make(binding.getRoot(), R.string.error_pdf_export, Snackbar.LENGTH_LONG).show();
                }
            });
        });
    }


    @Override
    protected void onDestroy() {
        super.onDestroy();

        Log.d(TAG, "Activity destroying, cleaning up resources");

        // Unregister in-app update listener
        if (appUpdateManager != null) {
            appUpdateManager.unregisterListener(installStateUpdatedListener);
        }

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

            // Save language preference and recreate the Activity to apply it.
            // commit() is used instead of apply() so we can verify the write succeeded
            // before calling recreate(), and to avoid any potential race between an async
            // write and the Activity teardown (apply() only guarantees in-memory update
            // immediately; the disk flush is deferred).
            boolean saved = LocaleHelper.setLanguage(this, languageCode);
            if (!saved) {
                Log.w(TAG, "Failed to save language preference");
                return true;
            }

            // Mark item as checked
            item.setChecked(true);

            // Xiaomi HyperOS 2 has a bug in ActivityImpl.onResume() during
            // handleRelaunchActivityLocally that causes a ClassCastException and leaves
            // the status bar white. Use an Intent-based restart to avoid this.
            // All other devices use the standard recreate() approach.
            if (isXiaomiDevice()) {
                Log.d(TAG, "Xiaomi device detected - using Intent-based restart for language change");
                Intent intent = new Intent(this, MainActivity.class);
                intent.addFlags(Intent.FLAG_ACTIVITY_CLEAR_TASK | Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_NO_ANIMATION);
                startActivity(intent);
                finish();
                overridePendingTransition(0, 0);
            } else {
                Log.d(TAG, "Applying language change via recreate()");
                recreate();
            }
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

    private void checkForFlexibleUpdate() {
        if (appUpdateManager == null) return;
        appUpdateManager.getAppUpdateInfo().addOnSuccessListener(appUpdateInfo -> {
            if (appUpdateInfo.updateAvailability() == UpdateAvailability.UPDATE_AVAILABLE
                    && appUpdateInfo.isUpdateTypeAllowed(AppUpdateType.FLEXIBLE)) {
                try {
                    appUpdateManager.startUpdateFlowForResult(
                        appUpdateInfo,
                        updateLauncher,
                        AppUpdateOptions.newBuilder(AppUpdateType.FLEXIBLE).build()
                    );
                } catch (Exception e) {
                    Log.e(TAG, "Failed to start flexible update flow: " + e.getMessage());
                }
            }
        }).addOnFailureListener(e -> Log.w(TAG, "Failed to get app update info: " + e.getMessage()));
    }

    private void showUpdateReadySnackbar() {
        Snackbar.make(binding.getRoot(), R.string.update_downloaded, Snackbar.LENGTH_INDEFINITE)
            .setAction(R.string.update_restart, v -> {
                if (appUpdateManager != null) {
                    appUpdateManager.completeUpdate();
                }
            })
            .show();
    }

    @Override
    public boolean onSupportNavigateUp() {
        NavController navController = Navigation.findNavController(this, R.id.nav_host_fragment_content_main);
        return NavigationUI.navigateUp(navController, appBarConfiguration)
                || super.onSupportNavigateUp();
    }
}




