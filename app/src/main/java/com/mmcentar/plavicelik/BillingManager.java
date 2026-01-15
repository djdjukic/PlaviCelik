package com.mmcentar.plavicelik;

import android.app.Activity;
import android.util.Log;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

import com.android.billingclient.api.AcknowledgePurchaseParams;
import com.android.billingclient.api.BillingClient;
import com.android.billingclient.api.BillingClientStateListener;
import com.android.billingclient.api.BillingFlowParams;
import com.android.billingclient.api.BillingResult;
import com.android.billingclient.api.PendingPurchasesParams;
import com.android.billingclient.api.ProductDetails;
import com.android.billingclient.api.Purchase;
import com.android.billingclient.api.PurchasesUpdatedListener;
import com.android.billingclient.api.QueryProductDetailsParams;
import com.android.billingclient.api.QueryPurchasesParams;

import java.util.ArrayList;
import java.util.List;

/**
 * Manager class for handling Google Play Billing operations
 */
public class BillingManager implements PurchasesUpdatedListener {

    private static final String TAG = "BillingManager";

    // Product ID for PDF export feature (you'll need to create this in Google Play Console)
    public static final String PRODUCT_PDF_EXPORT = "pdf_export_feature";

    // Google Play test product IDs (these always work for testing)
    // Use "android.test.purchased" for successful test purchase
    // Use "android.test.canceled" to test cancellation
    // Use "android.test.item_unavailable" to test unavailable items
    private static final String TEST_PRODUCT_PURCHASED = "android.test.purchased";

    // Set to true to use test product ID for development
    // This is automatically set based on build type (debug = true, release = false)
    private static final boolean USE_TEST_PRODUCT = BuildConfig.USE_IAP_TEST_MODE;

    // Set to true to bypass IAP entirely for debug builds (always purchased)
    private static final boolean BYPASS_IAP = BuildConfig.BYPASS_IAP_FOR_DEBUG;

    private final BillingClient billingClient;
    private final Activity activity;
    private BillingListener billingListener;
    private ProductDetails pdfExportProductDetails;
    private boolean isPdfExportPurchased = false;
    private boolean isBillingReady = false;

    public interface BillingListener {
        void onBillingReady();
        void onPurchaseStatusChanged(boolean isPurchased);
        void onPurchaseSuccess();
        void onPurchaseFailed(String message);
        void onPurchaseCancelled();
    }

    public BillingManager(Activity activity) {
        this.activity = activity;

        // Billing Library v8 requires PendingPurchasesParams
        PendingPurchasesParams pendingPurchasesParams = PendingPurchasesParams.newBuilder()
                .enableOneTimeProducts()
                .build();

        this.billingClient = BillingClient.newBuilder(activity)
                .setListener(this)
                .enablePendingPurchases(pendingPurchasesParams)
                .build();
    }

    public void setBillingListener(BillingListener listener) {
        this.billingListener = listener;
    }

    /**
     * Initialize billing client and connect to Google Play
     */
    public void startConnection() {
        // Log the current mode
        if (BYPASS_IAP) {
            Log.i(TAG, "=== IAP DEBUG BYPASS MODE ENABLED ===");
            Log.i(TAG, "PDF export is always available in this build");
            Log.i(TAG, "To test real IAP, set BYPASS_IAP_FOR_DEBUG = false in build.gradle");
            // In bypass mode, mark as purchased immediately
            isPdfExportPurchased = true;
            if (billingListener != null) {
                billingListener.onBillingReady();
                billingListener.onPurchaseStatusChanged(true);
            }
            return; // Don't connect to billing service in bypass mode
        }

        billingClient.startConnection(new BillingClientStateListener() {
            @Override
            public void onBillingSetupFinished(@NonNull BillingResult billingResult) {
                if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                    isBillingReady = true;
                    Log.d(TAG, "Billing client connected successfully");

                    // Query existing purchases
                    queryPurchases();

                    // Query product details
                    queryProductDetails();

                    if (billingListener != null) {
                        billingListener.onBillingReady();
                    }
                } else {
                    Log.e(TAG, "Billing setup failed: " + billingResult.getDebugMessage());
                    isBillingReady = false;
                }
            }

            @Override
            public void onBillingServiceDisconnected() {
                isBillingReady = false;
                Log.w(TAG, "Billing service disconnected. Attempting to reconnect...");
                // Try to reconnect
                startConnection();
            }
        });
    }

    /**
     * Query existing purchases to check if PDF export is already purchased
     */
    private void queryPurchases() {
        if (!isBillingReady) {
            return;
        }

        QueryPurchasesParams params = QueryPurchasesParams.newBuilder()
                .setProductType(BillingClient.ProductType.INAPP)
                .build();

        billingClient.queryPurchasesAsync(params, (billingResult, purchases) -> {
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                handlePurchases(purchases);
            } else {
                Log.e(TAG, "Query purchases failed: " + billingResult.getDebugMessage());
            }
        });
    }

    /**
     * Query product details from Google Play
     */
    private void queryProductDetails() {
        if (!isBillingReady) {
            Log.w(TAG, "Cannot query product details - billing not ready");
            return;
        }

        // Use test product ID during development, real product ID in production
        String productId = USE_TEST_PRODUCT ? TEST_PRODUCT_PURCHASED : PRODUCT_PDF_EXPORT;
        Log.d(TAG, "Querying product details for: " + productId + (USE_TEST_PRODUCT ? " (TEST MODE)" : ""));

        List<QueryProductDetailsParams.Product> productList = new ArrayList<>();
        productList.add(
                QueryProductDetailsParams.Product.newBuilder()
                        .setProductId(productId)
                        .setProductType(BillingClient.ProductType.INAPP)
                        .build()
        );

        QueryProductDetailsParams params = QueryProductDetailsParams.newBuilder()
                .setProductList(productList)
                .build();

        billingClient.queryProductDetailsAsync(params, (billingResult, queryProductDetailsResult) -> {
            Log.d(TAG, "Product details query response code: " + billingResult.getResponseCode());
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                List<ProductDetails> productDetailsList = queryProductDetailsResult.getProductDetailsList();
                if (productDetailsList != null && !productDetailsList.isEmpty()) {
                    pdfExportProductDetails = productDetailsList.get(0);
                    Log.d(TAG, "Product details retrieved: " + pdfExportProductDetails.getTitle());
                } else {
                    Log.w(TAG, "No product details found for: " + productId);
                    if (USE_TEST_PRODUCT) {
                        Log.i(TAG, "Test mode: Product details may not be available for test products, but purchase flow should still work");
                        // For test products, we can proceed without full product details
                        // The billing flow will use the product ID directly
                    } else {
                        Log.w(TAG, "Make sure you have created the product in Google Play Console");
                    }
                }
            } else {
                Log.e(TAG, "Query product details failed: " + billingResult.getDebugMessage() +
                      " (code: " + billingResult.getResponseCode() + ")");
                if (USE_TEST_PRODUCT) {
                    Log.i(TAG, "Test mode: Continuing despite query failure - test products may not support queryProductDetails");
                }
            }
        });
    }

    /**
     * Handle purchases and check if PDF export is purchased
     */
    private void handlePurchases(@Nullable List<Purchase> purchases) {
        if (purchases == null || purchases.isEmpty()) {
            Log.d(TAG, "No purchases found");
            isPdfExportPurchased = false;
            if (billingListener != null) {
                billingListener.onPurchaseStatusChanged(false);
            }
            return;
        }

        Log.d(TAG, "Processing " + purchases.size() + " purchase(s)");
        String targetProductId = USE_TEST_PRODUCT ? TEST_PRODUCT_PURCHASED : PRODUCT_PDF_EXPORT;

        for (Purchase purchase : purchases) {
            Log.d(TAG, "Purchase found: " + purchase.getProducts() + ", state: " + purchase.getPurchaseState());

            if (purchase.getProducts().contains(targetProductId) || purchase.getProducts().contains(PRODUCT_PDF_EXPORT)) {
                if (purchase.getPurchaseState() == Purchase.PurchaseState.PURCHASED) {
                    isPdfExportPurchased = true;

                    // Acknowledge the purchase if not already acknowledged
                    if (!purchase.isAcknowledged()) {
                        Log.d(TAG, "Acknowledging purchase");
                        acknowledgePurchase(purchase);
                    } else {
                        Log.d(TAG, "Purchase already acknowledged");
                    }

                    if (billingListener != null) {
                        billingListener.onPurchaseStatusChanged(true);
                    }

                    Log.d(TAG, "PDF export feature is purchased");
                } else if (purchase.getPurchaseState() == Purchase.PurchaseState.PENDING) {
                    Log.d(TAG, "Purchase is pending");
                }
                break;
            }
        }
    }

    /**
     * Acknowledge a purchase
     */
    private void acknowledgePurchase(Purchase purchase) {
        AcknowledgePurchaseParams params = AcknowledgePurchaseParams.newBuilder()
                .setPurchaseToken(purchase.getPurchaseToken())
                .build();

        billingClient.acknowledgePurchase(params, billingResult -> {
            if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK) {
                Log.d(TAG, "Purchase acknowledged successfully");
            } else {
                Log.e(TAG, "Failed to acknowledge purchase: " + billingResult.getDebugMessage());
            }
        });
    }

    /**
     * Launch purchase flow for PDF export
     */
    public void launchPurchaseFlow() {
        if (!isBillingReady) {
            Log.e(TAG, "Cannot launch purchase flow - billing not ready");
            if (billingListener != null) {
                billingListener.onPurchaseFailed("Billing not ready");
            }
            return;
        }

        if (pdfExportProductDetails == null) {
            Log.e(TAG, "Cannot launch purchase flow - product details not loaded");
            if (billingListener != null) {
                billingListener.onPurchaseFailed("Product not available. Make sure the product is created in Google Play Console.");
            }
            return;
        }

        Log.d(TAG, "Launching purchase flow for: " + pdfExportProductDetails.getProductId());

        List<BillingFlowParams.ProductDetailsParams> productDetailsParamsList = new ArrayList<>();
        productDetailsParamsList.add(
                BillingFlowParams.ProductDetailsParams.newBuilder()
                        .setProductDetails(pdfExportProductDetails)
                        .build()
        );

        BillingFlowParams billingFlowParams = BillingFlowParams.newBuilder()
                .setProductDetailsParamsList(productDetailsParamsList)
                .build();

        BillingResult billingResult = billingClient.launchBillingFlow(activity, billingFlowParams);

        if (billingResult.getResponseCode() != BillingClient.BillingResponseCode.OK) {
            Log.e(TAG, "Failed to launch billing flow: " + billingResult.getDebugMessage() +
                  " (code: " + billingResult.getResponseCode() + ")");
            if (billingListener != null) {
                billingListener.onPurchaseFailed(billingResult.getDebugMessage());
            }
        } else {
            Log.d(TAG, "Billing flow launched successfully");
        }
    }

    /**
     * Called when purchases are updated (after purchase flow)
     */
    @Override
    public void onPurchasesUpdated(@NonNull BillingResult billingResult, @Nullable List<Purchase> purchases) {
        Log.d(TAG, "onPurchasesUpdated: response code = " + billingResult.getResponseCode());

        if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.OK && purchases != null) {
            Log.d(TAG, "Purchase successful, processing " + purchases.size() + " purchase(s)");
            handlePurchases(purchases);
            if (billingListener != null) {
                billingListener.onPurchaseSuccess();
            }
        } else if (billingResult.getResponseCode() == BillingClient.BillingResponseCode.USER_CANCELED) {
            Log.d(TAG, "User cancelled purchase");
            if (billingListener != null) {
                billingListener.onPurchaseCancelled();
            }
        } else {
            Log.e(TAG, "Purchase failed: " + billingResult.getDebugMessage() +
                  " (code: " + billingResult.getResponseCode() + ")");
            if (billingListener != null) {
                billingListener.onPurchaseFailed(billingResult.getDebugMessage());
            }
        }
    }

    /**
     * Check if PDF export is purchased
     */
    public boolean isPdfExportPurchased() {
        // In debug mode with bypass enabled, always return true
        if (BYPASS_IAP) {
            Log.d(TAG, "Debug bypass mode: PDF export is always available");
            return true;
        }
        return isPdfExportPurchased;
    }

    /**
     * Check if billing is ready
     */
    public boolean isBillingReady() {
        return isBillingReady;
    }

    /**
     * Clean up billing client
     */
    public void endConnection() {
        if (billingClient != null && billingClient.isReady()) {
            billingClient.endConnection();
            Log.d(TAG, "Billing client disconnected");
        }
    }
}

